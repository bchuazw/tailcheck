// POST /v1/reclaim/build: unsigned transactions that close empty token accounts and burn-then-close
// dust accounts, returning the rent to the owner. Every account is re-checked on chain.

import { getBurnCheckedInstruction as burnToken, getCloseAccountInstruction as closeToken, getRevokeInstruction as revokeToken } from '@solana-program/token';
import {
  getBurnCheckedInstruction as burnToken22,
  getCloseAccountInstruction as closeToken22,
  getRevokeInstruction as revokeToken22,
} from '@solana-program/token-2022';
import {
  address,
  appendTransactionMessageInstructions,
  compileTransaction,
  createNoopSigner,
  createTransactionMessage,
  getBase64EncodedWireTransaction,
  getTransactionEncoder,
  pipe,
  setTransactionMessageFeePayerSigner,
  setTransactionMessageLifetimeUsingBlockhash,
  type Blockhash,
  type Instruction,
} from '@solana/kit';
import { cg } from '../coingecko';
import { Env, HttpError, json, num } from '../http';
import { Cluster, getMultipleAccounts, parseCluster, rpc, TOKEN_PROGRAM } from '../rpc';
import { isValidAddress } from '../validate';
import { burnBlocker, closeBlocker, parseTokenAccount, ParsedTokenAccount, revokeBlocker } from './wallet';

export const MAX_RECLAIM_ACCOUNTS = 100;
export const MAX_TX_BYTES = 1232;
/** Safety net: refuse to burn balances worth more than this (the wallet route calls < $1 "dust"). */
export const BURN_MAX_USD = 2;
const COMPUTE_BUDGET = address('ComputeBudget111111111111111111111111111111');
const PRIORITY_MICROLAMPORTS = 20_000n;

function u32le(n: number): number[] {
  return [n & 0xff, (n >> 8) & 0xff, (n >> 16) & 0xff, (n >>> 24) & 0xff];
}
function u64le(n: bigint): number[] {
  const out: number[] = [];
  for (let i = 0n; i < 8n; i++) out.push(Number((n >> (8n * i)) & 0xffn));
  return out;
}
function computeBudgetIxs(ops: number): Instruction[] {
  const units = Math.min(1_400_000, 6_000 + ops * 5_000);
  return [
    { programAddress: COMPUTE_BUDGET, data: new Uint8Array([2, ...u32le(units)]) },
    { programAddress: COMPUTE_BUDGET, data: new Uint8Array([3, ...u64le(PRIORITY_MICROLAMPORTS)]) },
  ];
}

interface Op {
  account: ParsedTokenAccount;
  burn: boolean;
  /** Revoke the account's delegate approval (the account stays open). */
  revoke?: boolean;
}

function opInstructions(op: Op, owner: string): Instruction[] {
  const signer = createNoopSigner(address(owner));
  const acct = address(op.account.account);
  const isLegacy = op.account.programId === TOKEN_PROGRAM;
  if (op.revoke) {
    const input = { source: acct, owner: signer };
    return [isLegacy ? revokeToken(input) : revokeToken22(input)];
  }
  const ixs: Instruction[] = [];
  if (op.burn) {
    const input = { account: acct, mint: address(op.account.mint), authority: signer, amount: BigInt(op.account.amount), decimals: op.account.decimals };
    ixs.push(isLegacy ? burnToken(input) : burnToken22(input));
  }
  const closeInput = { account: acct, destination: address(owner), owner: signer };
  ixs.push(isLegacy ? closeToken(closeInput) : closeToken22(closeInput));
  return ixs;
}

function buildTx(owner: string, blockhash: { blockhash: string; lastValidBlockHeight: bigint }, ops: Op[]) {
  const signer = createNoopSigner(address(owner));
  const ixs = [...computeBudgetIxs(ops.length), ...ops.flatMap((o) => opInstructions(o, owner))];
  const msg = pipe(
    createTransactionMessage({ version: 'legacy' }),
    (m) => setTransactionMessageFeePayerSigner(signer, m),
    (m) => setTransactionMessageLifetimeUsingBlockhash({ blockhash: blockhash.blockhash as Blockhash, lastValidBlockHeight: blockhash.lastValidBlockHeight }, m),
    (m) => appendTransactionMessageInstructions(ixs, m),
  );
  const tx = compileTransaction(msg);
  const size = getTransactionEncoder().encode(tx).length;
  return { tx, size };
}

/** Greedily pack ops into as few transactions as fit the 1232-byte limit. */
export function packTransactions(owner: string, blockhash: { blockhash: string; lastValidBlockHeight: bigint }, ops: Op[]): string[] {
  const out: string[] = [];
  let batch: Op[] = [];
  for (const op of ops) {
    const trial = [...batch, op];
    const { size } = buildTx(owner, blockhash, trial);
    if (size <= MAX_TX_BYTES) {
      batch = trial;
      continue;
    }
    if (batch.length === 0) throw new HttpError(500, 'tx_too_large', 'Could not fit an instruction into a transaction.');
    out.push(getBase64EncodedWireTransaction(buildTx(owner, blockhash, batch).tx));
    batch = [op];
  }
  if (batch.length) out.push(getBase64EncodedWireTransaction(buildTx(owner, blockhash, batch).tx));
  return out;
}

interface Body {
  owner?: unknown;
  cluster?: unknown;
  close?: unknown;
  burnAndClose?: unknown;
  /** Token accounts whose delegate approval should be revoked (SPL Revoke; the account stays open). */
  revoke?: unknown;
  /**
   * Devnet only. Public devnet RPCs refuse or rate-limit cloud servers, so the phone (which can reach
   * them) may send what it read itself: a finalized blockhash and the jsonParsed account objects
   * (exactly as getMultipleAccounts returns them) keyed by address. Not accepted on mainnet, where
   * every account is re-read on chain.
   */
  snapshot?: { blockhash?: unknown; lastValidBlockHeight?: unknown; accounts?: unknown };
}

function addrList(v: unknown, name: string): string[] {
  if (v === undefined || v === null) return [];
  if (!Array.isArray(v)) throw new HttpError(400, 'invalid_body', `${name} must be an array of account addresses.`);
  for (const a of v) if (!isValidAddress(a)) throw new HttpError(400, 'invalid_account', `${name} contains an invalid address.`);
  return v as string[];
}

export async function buildReclaim(env: Env, body: Body, clusterParam: string | null) {
  if (!body || typeof body !== 'object') throw new HttpError(400, 'invalid_body', 'Expected a JSON body.');
  if (!isValidAddress(body.owner)) throw new HttpError(400, 'invalid_owner', 'owner must be a valid Solana address.');
  const owner = body.owner;
  const cluster: Cluster = parseCluster((typeof body.cluster === 'string' ? body.cluster : null) ?? clusterParam);
  const close = addrList(body.close, 'close');
  const burnAndClose = addrList(body.burnAndClose, 'burnAndClose');
  const revokeReq = addrList(body.revoke, 'revoke');
  const closing = [...close, ...burnAndClose];
  if (closing.length + revokeReq.length === 0) throw new HttpError(400, 'nothing_to_do', 'Pass at least one account in close, burnAndClose or revoke.');
  if (new Set(closing).size !== closing.length || new Set(revokeReq).size !== revokeReq.length) {
    throw new HttpError(400, 'duplicate_accounts', 'Each account may appear only once.');
  }
  // Closing an account also drops its delegate, so a revoke for an account being closed is skipped.
  const closingSet = new Set(closing);
  const preSkipped = revokeReq.filter((a) => closingSet.has(a)).map((account) => ({ account, reason: 'account is closed in this request, which also removes the delegate' }));
  const revoke = revokeReq.filter((a) => !closingSet.has(a));
  const all = [...closing, ...revoke];
  if (all.length > MAX_RECLAIM_ACCOUNTS) throw new HttpError(400, 'too_many_accounts', `At most ${MAX_RECLAIM_ACCOUNTS} accounts per request.`);

  // Re-check every account on chain (devnet may use the phone's own snapshot instead).
  const snap = body.snapshot;
  let accs: any[];
  let bh: { value: { blockhash: string; lastValidBlockHeight: number } };
  if (cluster === 'devnet' && snap && typeof snap === 'object') {
    if (typeof snap.blockhash !== 'string' || !isValidAddress(snap.blockhash) || typeof snap.lastValidBlockHeight !== 'number' || !snap.accounts || typeof snap.accounts !== 'object') {
      throw new HttpError(400, 'invalid_snapshot', 'snapshot needs blockhash, lastValidBlockHeight and accounts.');
    }
    const byAddr = snap.accounts as Record<string, unknown>;
    accs = all.map((a) => (byAddr[a] && typeof byAddr[a] === 'object' ? byAddr[a] : null));
    bh = { value: { blockhash: snap.blockhash, lastValidBlockHeight: snap.lastValidBlockHeight } };
  } else {
    [accs, bh] = await Promise.all([
      getMultipleAccounts(env, cluster, all, 'jsonParsed'),
      rpc<{ value: { blockhash: string; lastValidBlockHeight: number } }>(env, cluster, 'getLatestBlockhash', [{ commitment: 'finalized' }]),
    ]);
  }
  // Accounts that cannot be reclaimed are skipped with a reason; the rest are still built.
  const skipped: { account: string; reason: string }[] = [...preSkipped];
  let ops: Op[] = [];
  all.forEach((addr, i) => {
    const burn = i >= close.length && i < closing.length;
    const parsed = accs[i] ? parseTokenAccount(addr, accs[i]) : null;
    if (!parsed) return skipped.push({ account: addr, reason: 'not a token account (or it no longer exists)' });
    if (i >= closing.length) {
      const rb = revokeBlocker(parsed, owner);
      if (rb) return skipped.push({ account: addr, reason: rb });
      return ops.push({ account: parsed, burn: false, revoke: true });
    }
    const blocker = closeBlocker(parsed, owner) ?? (burn ? burnBlocker(parsed) : parsed.amount !== '0' && !parsed.isNative ? 'account still holds tokens; use burnAndClose' : null);
    if (blocker) return skipped.push({ account: addr, reason: blocker });
    ops.push({ account: parsed, burn });
  });

  // Never burn something that is worth real money (mainnet only; devnet has no prices). Fails
  // closed: if prices cannot be fetched, burning is refused (pure close requests still work).
  if (cluster === 'mainnet' && ops.some((o) => o.burn)) {
    const mints = [...new Set(ops.filter((o) => o.burn).map((o) => o.account.mint))];
    const prices = new Map<string, number>();
    for (let i = 0; i < mints.length; i += 100) {
      const r = await cg.simplePrice(env, mints.slice(i, i + 100)).catch(() => null);
      if (!r) throw new HttpError(503, 'prices_unavailable', 'Prices are unavailable right now, so burning is paused. Closing empty accounts still works.');
      for (const [k, v] of Object.entries(r?.data?.attributes?.token_prices ?? {})) if (num(v) !== null) prices.set(k, num(v)!);
    }
    ops = ops.filter((o) => {
      const p = o.burn ? prices.get(o.account.mint) : undefined;
      if (p !== undefined && o.account.uiAmount * p >= BURN_MAX_USD) {
        skipped.push({ account: o.account.account, reason: `balance is worth about $${(o.account.uiAmount * p).toFixed(2)}; sell it instead of burning` });
        return false;
      }
      return true;
    });
  }

  // Partial success: build what is valid and report the rest; 400 only when nothing is valid.
  if (ops.length === 0) {
    return json(
      { error: 'invalid_accounts', message: `${skipped.length} account(s) cannot be reclaimed: ${skipped[0].reason}.`, invalid: skipped },
      400,
    );
  }

  const blockhash = { blockhash: bh.value.blockhash, lastValidBlockHeight: BigInt(bh.value.lastValidBlockHeight) };
  const transactions = packTransactions(owner, blockhash, ops);
  const lamports = ops.filter((o) => !o.revoke).reduce((s, o) => s + o.account.lamports, 0);
  return json({
    owner,
    cluster,
    transactions,
    reclaimSol: lamports / 1e9,
    count: ops.length,
    closed: ops.filter((o) => !o.burn && !o.revoke).length,
    burned: ops.filter((o) => o.burn).length,
    revoked: ops.filter((o) => o.revoke).length,
    skipped,
    blockhash: bh.value.blockhash,
    lastValidBlockHeight: bh.value.lastValidBlockHeight,
  });
}
