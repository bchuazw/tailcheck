// Impostor / same-ticker check: is there a CoinGecko-listed Solana coin with this token's symbol but a
// different mint? Uses CoinGecko /search and /coins/{id} (platforms.solana), cached for 1 hour.

import { cached } from './cache';
import { cg, cgFetch, Json } from './coingecko';
import { Env, num, round } from './http';
import { isValidAddress } from './validate';

export const IMPOSTOR_CACHE_SEC = 3600;
/** How many exact-symbol matches (best market-cap rank first) are looked up with /coins/{id}. */
const MAX_CANDIDATES = 3;

export interface ListedCoin {
  mint: string;
  name: string;
  symbol: string;
  coingeckoId: string;
  marketCapUsd: number | null;
  liquidityUsd: number | null;
}

interface Original {
  /** Best-ranked listed coin with this symbol that has a Solana mint (null if none). */
  best: ListedCoin | null;
  /** Every Solana mint among the candidates (a token matching any of them is not an impostor). */
  solanaMints: string[];
}

/** Lean copy of /coins/{id}: only what the check needs is cached. */
function coinSummary(id: string, c: Json) {
  const sol = c?.platforms?.solana ?? c?.detail_platforms?.solana?.contract_address ?? null;
  return {
    id,
    name: typeof c?.name === 'string' ? c.name : id,
    symbol: typeof c?.symbol === 'string' ? c.symbol.toUpperCase() : '',
    solana: isValidAddress(sol) ? sol : null,
    marketCapUsd: num(c?.market_data?.market_cap?.usd),
  };
}

export type CoinInfo = ReturnType<typeof coinSummary>;

/** /coins/{id}, reduced to name / symbol / Solana mint / market cap, cached 1 hour. */
export function coinInfo(env: Env, id: string, ctx?: ExecutionContext): Promise<CoinInfo> {
  return cached(
    `cg:coin:${id}`,
    IMPOSTOR_CACHE_SEC,
    async () =>
      coinSummary(id, await cgFetch(env, `/coins/${encodeURIComponent(id)}?localization=false&tickers=false&market_data=true&community_data=false&developer_data=false&sparkline=false`)),
    ctx,
  );
}

/** CoinGecko /search, cached 1 hour per lower-cased query. */
export function cgSearch(env: Env, query: string, ctx?: ExecutionContext): Promise<Json> {
  const q = query.trim().toLowerCase();
  return cached(`cg:search:${q}`, IMPOSTOR_CACHE_SEC, async () => (await cgFetch(env, `/search?query=${encodeURIComponent(q)}`)) ?? { coins: [] }, ctx);
}

/** The listed Solana coin(s) with this exact symbol (case-insensitive). Throws on upstream failure. */
export async function listedBySymbol(env: Env, symbol: string, ctx?: ExecutionContext): Promise<Original> {
  const sym = symbol.trim().toLowerCase();
  return cached(
    `original:${sym}`,
    IMPOSTOR_CACHE_SEC,
    async (): Promise<Original> => {
      const search = await cgSearch(env, sym, ctx);
      const rank = (c: Json) => (typeof c?.market_cap_rank === 'number' ? c.market_cap_rank : Number.MAX_SAFE_INTEGER);
      const candidates: Json[] = (Array.isArray(search?.coins) ? search.coins : [])
        .filter((c: Json) => typeof c?.id === 'string' && typeof c?.symbol === 'string' && c.symbol.trim().toLowerCase() === sym)
        .sort((a: Json, b: Json) => rank(a) - rank(b))
        .slice(0, MAX_CANDIDATES);
      if (candidates.length === 0) return { best: null, solanaMints: [] };
      const coins = await Promise.all(candidates.map((c) => coinInfo(env, c.id, ctx)));
      const onSolana = coins.filter((c) => c.solana);
      const top = onSolana[0];
      if (!top) return { best: null, solanaMints: [] };
      // Liquidity of the real one (best-effort; the card can show "the real one has $X liquidity").
      const sp = await cg.simplePrice(env, [top.solana!], ctx).catch(() => null);
      const liq = num(sp?.data?.attributes?.total_reserve_in_usd?.[top.solana!]);
      return {
        best: { mint: top.solana!, name: top.name, symbol: top.symbol || symbol.toUpperCase(), coingeckoId: top.id, marketCapUsd: round(top.marketCapUsd), liquidityUsd: round(liq) },
        solanaMints: onSolana.map((c) => c.solana!),
      };
    },
    ctx,
  );
}

/**
 * The listed coin this token copies the ticker of, or null. Only for tokens that are not listed on
 * CoinGecko themselves; never flags the real mint (or any listed coin's Solana mint).
 */
export async function findImpostorOf(env: Env, mint: string, symbol: string | null, coingeckoCoinId: string | null, ctx?: ExecutionContext): Promise<ListedCoin | null> {
  if (coingeckoCoinId || !symbol) return null;
  const sym = symbol.trim();
  if (!sym || sym.length > 20) return null;
  const o = await listedBySymbol(env, sym, ctx);
  if (!o.best || o.solanaMints.includes(mint)) return null;
  return o.best;
}
