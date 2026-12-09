// GET /v1/wallet/{owner}?cluster=mainnet|devnet: holdings, empty + dust accounts, SGT check.

import { isSeekerGenesisTokenMint } from '@solana-mobile/skr-genesis-token';
import { getBase64Encoder } from '@solana/kit';
import { cached, store } from '../cache';
import { cg, Json } from '../coingecko';
import { attribution, Env, HttpError, num, round } from '../http';
import { isValidAddress } from '../validate';
import { Cluster, getMultipleAccounts, rpc, TOKEN_2022_PROGRAM, TOKEN_PROGRAM } from '../rpc';
import { liteTokens } from './lite';

export const WSOL = 'So11111111111111111111111111111111111111112';
export const DUST_USD = 1;
const MAX_PRICED_MINTS = 200;
const MAX_FALLBACK_ACCOUNTS = 600;

export interface ParsedTokenAccount {
  account: string;
  program: 'token' | 'token2022';
  programId: string;
  lamports: number;
  mint: string;
  owner: string;
  amount: string;
  decimals: number;
  uiAmount: number;
  state: string;
  isNative: boolean;
  closeAuthority: string | null;
  extensions: Json[];
}

export function parseTokenAccount(pubkey: string, acc: Json): ParsedTokenAccount | null {
  const parsed = acc?.data?.parsed;
  if (!parsed || parsed.type !== 'account') return null;
  const info = parsed.info ?? {};
  const programId = acc.owner as string;
  if (programId !== TOKEN_PROGRAM && programId !== TOKEN_2022_PROGRAM) return null;
  const ta = info.tokenAmount ?? {};
  return {
    account: pubkey,
    program: programId === TOKEN_PROGRAM ? 'token' : 'token2022',
    programId,
    lamports: Number(acc.lamports ?? 0),
    mint: info.mint,
    owner: info.owner,
    amount: String(ta.amount ?? '0'),
    decimals: Number(ta.decimals ?? 0),
    uiAmount: num(ta.uiAmountString) ?? num(ta.uiAmount) ?? 0,
    state: info.state ?? 'initialized',
    isNative: !!info.isNative,
    closeAuthority: info.closeAuthority ?? null,
    extensions: Array.isArray(info.extensions) ? info.extensions : [],
  };
}

/** Why an account cannot be closed by `owner` (null = closable once empty). */
export function closeBlocker(a: ParsedTokenAccount, owner: string): string | null {
  if (a.owner !== owner) return 'not owned by this wallet';
  if (a.state === 'frozen') return 'account is frozen';
  if (a.closeAuthority && a.closeAuthority !== owner) return 'another address controls closing this account';
  for (const e of a.extensions) {
    if (e?.extension === 'transferFeeAmount' && Number(e?.state?.withheldAmount ?? 0) > 0) return 'account holds withheld transfer fees';
    if (e?.extension === 'confidentialTransferAccount') return 'confidential-transfer accounts are not supported';
  }
  return null;
}

/** Why an account's balance must not be burned by the cleanup flow (null = burnable). */
export function burnBlocker(a: ParsedTokenAccount): string | null {
  if (a.isNative) return 'wrapped SOL is closed, not burned';
  if (a.amount === '0') return 'account is already empty';
  if (a.decimals === 0) return 'looks like an NFT or collectible; not burned automatically';
  return null;
}

/**
 * Fallback account discovery for mainnet when no reachable RPC indexes token accounts by owner:
 * Jupiter's public holdings endpoint lists the owner's token accounts (including empty ones). It is
 * used only as a list of addresses; every account is then read from chain with getMultipleAccounts.
 */
async function accountsViaJupiter(env: Env, owner: string, programId: string): Promise<{ pubkey: string; account: Json }[]> {
  let res: Response;
  try {
    res = await fetch(`https://lite-api.jup.ag/ultra/v1/holdings/${owner}`, { signal: AbortSignal.timeout(10000) });
  } catch {
    throw new HttpError(503, 'rpc_unavailable', 'The Solana network is busy right now. Please try again shortly.');
  }
  if (!res.ok) throw new HttpError(503, 'rpc_unavailable', 'The Solana network is busy right now. Please try again shortly.');
  const j = (await res.json().catch(() => null)) as Json;
  const addrs: string[] = [];
  for (const list of Object.values(j?.tokens ?? {}) as Json[][]) {
    for (const a of list ?? []) if (a?.programId === programId && isValidAddress(a?.account)) addrs.push(a.account);
  }
  const unique = [...new Set(addrs)].slice(0, MAX_FALLBACK_ACCOUNTS); // keep within Workers subrequest limits
  const accs = await getMultipleAccounts(env, 'mainnet', unique, 'jsonParsed');
  return unique.map((pubkey, i) => ({ pubkey, account: accs[i] })).filter((x) => x.account);
}

async function accountsForProgram(env: Env, cluster: Cluster, owner: string, programId: string): Promise<{ pubkey: string; account: Json }[]> {
  try {
    const r = await rpc<{ value: Json[] }>(env, cluster, 'getTokenAccountsByOwner', [owner, { programId }, { encoding: 'jsonParsed', commitment: 'confirmed' }], 15000, 10);
    return r.value;
  } catch (e) {
    if (cluster === 'mainnet' && e instanceof HttpError && e.code === 'rpc_unavailable') {
      console.warn('token accounts via Jupiter fallback', programId.slice(0, 6));
      return accountsViaJupiter(env, owner, programId);
    }
    throw e;
  }
}

export async function fetchTokenAccounts(env: Env, cluster: Cluster, owner: string): Promise<ParsedTokenAccount[]> {
  const [a, b] = await Promise.all([TOKEN_PROGRAM, TOKEN_2022_PROGRAM].map((programId) => accountsForProgram(env, cluster, owner, programId)));
  return [...a, ...b].map((x) => parseTokenAccount(x.pubkey, x.account)).filter((x): x is ParsedTokenAccount => !!x);
}

/**
 * Seeker Genesis Token check (mainnet only), using Solana Mobile's official decoder from
 * @solana-mobile/skr-genesis-token: a held (non-zero) Token-2022 mint whose TokenGroupMember
 * extension points at the SGT group and whose MetadataPointer points at the same address.
 * Returns the set of SGT mints held.
 */
export async function seekerGenesisMints(env: Env, accounts: ParsedTokenAccount[]): Promise<Set<string>> {
  const out = new Set<string>();
  const candidates = [...new Set(accounts.filter((a) => a.program === 'token2022' && a.amount !== '0' && a.decimals === 0).map((a) => a.mint))];
  if (candidates.length === 0) return out;
  const mints = await getMultipleAccounts(env, 'mainnet', candidates, 'base64');
  const enc = getBase64Encoder();
  mints.forEach((m: Json, i: number) => {
    if (m && m.owner === TOKEN_2022_PROGRAM && Array.isArray(m.data) && isSeekerGenesisTokenMint(enc.encode(m.data[0]) as Uint8Array)) out.add(candidates[i]);
  });
  return out;
}

export async function getWallet(env: Env, owner: string, cluster: Cluster, fresh: boolean, ctx?: ExecutionContext) {
  const key = `resp:wallet:${cluster}:${owner}`;
  const build = () => buildWallet(env, owner, cluster, ctx);
  if (fresh) {
    const v = await build();
    store(key, v, 20, ctx);
    return v;
  }
  return cached(key, 20, build, ctx);
}

async function buildWallet(env: Env, owner: string, cluster: Cluster, ctx?: ExecutionContext) {
  const [balance, accounts] = await Promise.all([
    rpc<{ value: number }>(env, cluster, 'getBalance', [owner, { commitment: 'confirmed' }]),
    fetchTokenAccounts(env, cluster, owner),
  ]);

  const held = accounts.filter((a) => a.amount !== '0');
  const heldMints = [...new Set(held.map((a) => a.mint))];
  const pricedMints = cluster === 'mainnet' ? heldMints.slice(0, MAX_PRICED_MINTS) : [];
  const pricedSet = new Set(pricedMints);

  const [lite, sgtMints, solPrice] = await Promise.all([
    pricedMints.length ? liteTokens(env, pricedMints, { ctx, cluster }) : Promise.resolve(new Map()),
    cluster === 'mainnet' ? seekerGenesisMints(env, accounts).catch(() => new Set<string>()) : Promise.resolve(new Set<string>()),
    cluster === 'mainnet'
      ? cg
          .simplePrice(env, [WSOL], ctx)
          .then((r) => num(r?.data?.attributes?.token_prices?.[WSOL]))
          .catch(() => null)
      : Promise.resolve(null),
  ]);

  const tokens = held.map((a) => {
    const t = lite.get(a.mint);
    const priceUsd = t?.priceUsd ?? null;
    const valueUsd = priceUsd !== null ? a.uiAmount * priceUsd : null;
    return {
      mint: a.mint,
      account: a.account,
      program: a.program,
      amount: a.amount,
      uiAmount: a.uiAmount,
      decimals: a.decimals,
      symbol: t?.market?.symbol ?? (sgtMints.has(a.mint) ? 'SGT' : null),
      name: t?.market?.name ?? (sgtMints.has(a.mint) ? 'Seeker Genesis Token' : null),
      imageUrl: t?.market?.imageUrl ?? null,
      priceUsd,
      valueUsd: round(valueUsd),
      level: t?.level ?? 'unknown',
      _a: a,
      _priced: pricedSet.has(a.mint) || cluster === 'devnet',
      _liq: t?.liquidityUsd ?? null,
      // Did the price call for this mint's chunk answer? If it failed, "no price" is unknown, not dust.
      _priceOk: cluster === 'devnet' || (t?.priceOk ?? false),
    };
  });
  tokens.sort((x, y) => (y.valueUsd ?? -1) - (x.valueUsd ?? -1));

  const emptyAccounts = accounts
    .filter((a) => a.amount === '0' && !closeBlocker(a, owner))
    .map((a) => ({ account: a.account, mint: a.mint, program: a.program, lamports: a.lamports }));

  const dustAccounts = tokens
    .filter((t) => {
      if (!t._priced || !t._priceOk || burnBlocker(t._a) || closeBlocker(t._a, owner)) return false;
      const noMarket = t.priceUsd === null || !t._liq;
      return noMarket || (t.valueUsd ?? 0) < DUST_USD;
    })
    .map((t) => ({ account: t.account, mint: t.mint, program: t.program, uiAmount: t.uiAmount, valueUsd: t.valueUsd, symbol: t.symbol, lamports: t._a.lamports }));

  const sol = balance.value / 1e9;
  const tokensUsd = tokens.reduce((s, t) => s + (t.valueUsd ?? 0), 0);
  const reclaimLamports = emptyAccounts.reduce((s, a) => s + a.lamports, 0) + dustAccounts.reduce((s, a) => s + a.lamports, 0);

  return {
    owner,
    cluster,
    sol,
    solPriceUsd: solPrice,
    tokens: tokens.map(({ _a, _priced, _liq, _priceOk, ...t }) => t),
    emptyAccounts,
    dustAccounts,
    totalUsd: round(tokensUsd + (solPrice ? sol * solPrice : 0)),
    reclaimableSol: reclaimLamports / 1e9,
    reclaimableEmptySol: emptyAccounts.reduce((s, a) => s + a.lamports, 0) / 1e9,
    seekerGenesis: sgtMints.size > 0,
    updatedAt: new Date().toISOString(),
    attribution: attribution(env),
  };
}
