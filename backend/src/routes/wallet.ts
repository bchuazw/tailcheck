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
  /** Address approved to spend from this account (SPL Approve), or null. */
  delegate: string | null;
  /** Raw amount the delegate may still spend ("0" when none). */
  delegatedAmount: string;
  delegatedUi: number;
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
    delegate: typeof info.delegate === 'string' ? info.delegate : null,
    delegatedAmount: String(info.delegatedAmount?.amount ?? '0'),
    delegatedUi: num(info.delegatedAmount?.uiAmountString) ?? num(info.delegatedAmount?.uiAmount) ?? 0,
  };
}

/** Why a delegate approval on this account cannot be revoked by `owner` (null = revocable). */
export function revokeBlocker(a: ParsedTokenAccount, owner: string): string | null {
  if (a.owner !== owner) return 'not owned by this wallet';
  if (!a.delegate) return 'no delegate to revoke';
  if (a.state === 'frozen') return 'account is frozen';
  return null;
}

/** Token names / tickers that advertise a website or a "claim" are spam airdrops (phishing bait). */
const SPAM_DOMAIN = /\b[a-z0-9-]+\.(com|io|xyz|net|org|app|fun|site|gg|live|online|top|vip|club|pro|cc|link|me)\b/i;
const SPAM_WORDS = /\b(claim|airdrop|visit|reward|voucher|https?:\/\/|www\.|t\.me\/)/i;
export function isSpamName(...texts: (string | null | undefined)[]): boolean {
  return texts.some((t) => typeof t === 'string' && (SPAM_DOMAIN.test(t) || SPAM_WORDS.test(t)));
}

export type ThreatKind = 'delegate' | 'trap' | 'spam' | 'frozen';
export interface Threat {
  kind: ThreatKind;
  account: string;
  mint: string;
  symbol: string | null;
  detail: string;
  /** 'delegate' only: who can spend, and how much (token units). */
  delegate?: string;
  delegatedAmount?: number;
}

function fmtTokens(n: number): string {
  if (n >= 1e9) return `${Number((n / 1e9).toPrecision(3))}B`;
  if (n >= 1e6) return `${Number((n / 1e6).toPrecision(3))}M`;
  if (n >= 1e3) return `${Number((n / 1e3).toPrecision(3))}k`;
  return `${Number(n.toPrecision(4))}`;
}

/**
 * Wallet threat sweep: live spending approvals (delegates), tokens whose creator can take them
 * (permanent delegate), frozen balances and spam airdrops. Pure; `meta` gives symbol / name / traps
 * per mint, `listed` marks mints CoinGecko lists (never called spam).
 */
export function walletThreats(
  accounts: ParsedTokenAccount[],
  meta: Map<string, { symbol: string | null; name: string | null; traps: string[]; listed: boolean }>,
): Threat[] {
  const out: Threat[] = [];
  for (const a of accounts) {
    const m = meta.get(a.mint);
    const symbol = m?.symbol ?? null;
    const sym = symbol ? `$${symbol}` : 'this token';
    if (a.delegate && a.delegatedAmount !== '0') {
      out.push({
        kind: 'delegate',
        account: a.account,
        mint: a.mint,
        symbol,
        detail: `Someone can still spend up to ${fmtTokens(a.delegatedUi)} of your ${sym}. Revoke the approval unless you still use the app that asked for it.`,
        delegate: a.delegate,
        delegatedAmount: a.delegatedUi,
      });
    }
    if (a.amount === '0') continue;
    if (m?.traps.includes('PERMANENT_DELEGATE')) {
      out.push({ kind: 'trap', account: a.account, mint: a.mint, symbol, detail: `The creator of ${sym} can move or burn tokens straight out of your wallet (permanent delegate).` });
    }
    if (a.state === 'frozen') {
      out.push({ kind: 'frozen', account: a.account, mint: a.mint, symbol, detail: `Your ${sym} is frozen: you can't send or sell it until the issuer unfreezes it.` });
    }
    if (m && !m.listed && isSpamName(m.symbol, m.name)) {
      out.push({
        kind: 'spam',
        account: a.account,
        mint: a.mint,
        symbol,
        detail: `${sym} looks like a spam airdrop: its name advertises a website or a "claim". Don't visit it or sign anything it asks for; you can burn it and get the rent back.`,
      });
    }
  }
  return out;
}

/** Names for mints CoinGecko does not know (Jupiter's public token list), best-effort, max 100. */
async function jupiterNames(mints: string[]): Promise<Map<string, { symbol: string | null; name: string | null }>> {
  const out = new Map<string, { symbol: string | null; name: string | null }>();
  if (mints.length === 0) return out;
  try {
    const res = await fetch(`https://lite-api.jup.ag/tokens/v2/search?query=${mints.slice(0, 100).join(',')}`, { signal: AbortSignal.timeout(4000) });
    if (!res.ok) return out;
    const list = (await res.json()) as Json[];
    for (const t of Array.isArray(list) ? list : []) {
      if (typeof t?.id === 'string') out.set(t.id, { symbol: typeof t.symbol === 'string' ? t.symbol : null, name: typeof t.name === 'string' ? t.name : null });
    }
  } catch {
    /* names are optional */
  }
  return out;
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

  // Names for held mints CoinGecko does not know (spam airdrops usually): the on-mint Token-2022
  // metadata, else Jupiter's public token list (best-effort, mainnet only).
  const unnamed = cluster === 'mainnet' ? heldMints.filter((m) => !lite.get(m)?.market?.symbol && !lite.get(m)?.token2022?.symbol && !sgtMints.has(m)) : [];
  const jupNames = await jupiterNames(unnamed);

  const tokens = held.map((a) => {
    const t = lite.get(a.mint);
    const priceUsd = t?.priceUsd ?? null;
    const valueUsd = priceUsd !== null ? a.uiAmount * priceUsd : null;
    const traps: string[] = t?.traps ?? [];
    const jn = jupNames.get(a.mint);
    const level = traps.includes('PERMANENT_DELEGATE') ? 'high' : (t?.level ?? 'unknown');
    return {
      mint: a.mint,
      account: a.account,
      program: a.program,
      amount: a.amount,
      uiAmount: a.uiAmount,
      decimals: a.decimals,
      symbol: t?.market?.symbol ?? (sgtMints.has(a.mint) ? 'SGT' : null) ?? t?.token2022?.symbol ?? jn?.symbol ?? null,
      name: t?.market?.name ?? (sgtMints.has(a.mint) ? 'Seeker Genesis Token' : null) ?? t?.token2022?.name ?? jn?.name ?? null,
      imageUrl: t?.market?.imageUrl ?? null,
      priceUsd,
      valueUsd: round(valueUsd),
      level,
      traps,
      _listed: !!t?.market?.coingeckoCoinId,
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

  const meta = new Map<string, { symbol: string | null; name: string | null; traps: string[]; listed: boolean }>();
  for (const t of tokens) if (!meta.has(t.mint)) meta.set(t.mint, { symbol: t.symbol, name: t.name, traps: t.traps, listed: t._listed });
  for (const a of accounts) {
    if (!meta.has(a.mint)) {
      const t = lite.get(a.mint);
      meta.set(a.mint, { symbol: t?.market?.symbol ?? null, name: t?.market?.name ?? null, traps: [], listed: !!t?.market?.coingeckoCoinId });
    }
  }
  const threats = walletThreats(accounts, meta);

  return {
    owner,
    cluster,
    sol,
    solPriceUsd: solPrice,
    tokens: tokens.map(({ _a, _priced, _liq, _priceOk, _listed, ...t }) => t),
    threats,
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
