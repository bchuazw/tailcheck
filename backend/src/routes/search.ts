// GET /v1/search?q=<name or ticker>: find Solana tokens by name / ticker, so people can type "bonk"
// instead of pasting a mint. CoinGecko-listed coins (with a Solana mint) first, then on-chain pool
// matches by liquidity. Results that copy a listed coin's ticker are marked `copycat`.

import { cached } from '../cache';
import { cg, cgFetch, idToAddress, Json } from '../coingecko';
import { attribution, decodeEntities, Env, HttpError, num, round } from '../http';
import { cgSearch, coinInfo } from '../impostor';
import { cleanImage } from '../market';
import { isValidAddress } from '../validate';

export const SEARCH_CACHE_SEC = 300;
export const SEARCH_LIMIT = 8;
/** CoinGecko /search coins resolved to a Solana mint per query (each /coins call is cached 1 h). */
const MAX_LISTED_LOOKUPS = 4;
const QUOTES = new Set([
  'So11111111111111111111111111111111111111112', // wSOL
  'EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v', // USDC
  'Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB', // USDT
]);

export interface SearchResult {
  mint: string;
  name: string | null;
  symbol: string | null;
  imageUrl: string | null;
  listed: boolean;
  marketCapRank: number | null;
  liquidityUsd: number | null;
  priceUsd: number | null;
  copycat: boolean;
}

interface PoolToken {
  mint: string;
  name: string | null;
  symbol: string | null;
  imageUrl: string | null;
  coingeckoId: string | null;
  liquidityUsd: number;
  priceUsd: number | null;
}

/** Tokens from /onchain/search/pools: the non-quote side of each pool, liquidity summed per mint. */
export function poolTokens(j: Json): PoolToken[] {
  const tokens = new Map<string, Json>();
  for (const t of Array.isArray(j?.included) ? j.included : []) if (t?.type === 'token' && typeof t.id === 'string') tokens.set(t.id, t.attributes ?? {});
  const out = new Map<string, PoolToken>();
  for (const p of Array.isArray(j?.data) ? j.data : []) {
    const baseId = p?.relationships?.base_token?.data?.id;
    const quoteId = p?.relationships?.quote_token?.data?.id;
    const base = idToAddress(baseId);
    const quote = idToAddress(quoteId);
    let mint: string | null = null;
    let price: number | null = null;
    let tokId: string | undefined;
    if (base && !QUOTES.has(base)) {
      mint = base;
      price = num(p?.attributes?.base_token_price_usd);
      tokId = baseId;
    } else if (quote && !QUOTES.has(quote)) {
      mint = quote;
      price = num(p?.attributes?.quote_token_price_usd);
      tokId = quoteId;
    }
    if (!mint || !isValidAddress(mint)) continue;
    const a = tokens.get(tokId!) ?? {};
    const reserve = num(p?.attributes?.reserve_in_usd) ?? 0;
    const prev = out.get(mint);
    if (prev) {
      prev.liquidityUsd += reserve;
      prev.priceUsd ??= price;
      continue;
    }
    out.set(mint, {
      mint,
      name: decodeEntities(a.name ?? null),
      symbol: decodeEntities(a.symbol ?? null),
      imageUrl: cleanImage(a.image_url),
      coingeckoId: typeof a.coingecko_coin_id === 'string' ? a.coingecko_coin_id : null,
      liquidityUsd: reserve,
      priceUsd: price,
    });
  }
  return [...out.values()];
}

/** Listed first (by market-cap rank, then liquidity), then the rest by liquidity; copycats marked. */
export function rankResults(listed: SearchResult[], onchain: SearchResult[]): SearchResult[] {
  const seen = new Set<string>();
  const rank = (r: SearchResult) => r.marketCapRank ?? Number.MAX_SAFE_INTEGER;
  const all = [
    ...[...listed, ...onchain.filter((r) => r.listed)].sort((a, b) => rank(a) - rank(b) || (b.liquidityUsd ?? 0) - (a.liquidityUsd ?? 0)),
    ...onchain.filter((r) => !r.listed).sort((a, b) => (b.liquidityUsd ?? 0) - (a.liquidityUsd ?? 0)),
  ].filter((r) => (seen.has(r.mint) ? false : (seen.add(r.mint), true)));
  const listedSymbols = new Map<string, string>(); // lower-cased symbol -> mint of the best listed coin
  for (const r of all) if (r.listed && r.symbol && !listedSymbols.has(r.symbol.toLowerCase())) listedSymbols.set(r.symbol.toLowerCase(), r.mint);
  return all.slice(0, SEARCH_LIMIT).map((r) => {
    const owner = r.symbol ? listedSymbols.get(r.symbol.toLowerCase()) : undefined;
    return { ...r, copycat: owner !== undefined && owner !== r.mint };
  });
}

export async function getSearch(env: Env, rawQ: string | null, ctx?: ExecutionContext) {
  const q = (rawQ ?? '').trim().replace(/^\$/, '');
  if (isValidAddress(String(q))) {
    return { query: q, results: [{ mint: q, name: null, symbol: null, imageUrl: null, listed: false, marketCapRank: null, liquidityUsd: null, priceUsd: null, copycat: false }], attribution: attribution(env) };
  }
  if (q.length < 2 || q.length > 40) throw new HttpError(400, 'invalid_query', 'q must be 2 to 40 characters (a token name, ticker or address).');

  return cached(
    `resp:search:${q.toLowerCase()}`,
    SEARCH_CACHE_SEC,
    async () => {
      // Both lookups are best-effort; only when both fail is it an error.
      let failures = 0;
      const [search, pools] = await Promise.all([
        cgSearch(env, q, ctx).catch(() => (failures++, null)),
        cgFetch(env, `/onchain/search/pools?query=${encodeURIComponent(q)}&network=solana&include=base_token,quote_token&page=1`).catch(() => (failures++, null)),
      ]);
      if (failures === 2) throw new HttpError(502, 'upstream_error', 'Market data is temporarily unavailable.');

      const onchainTokens = poolTokens(pools);
      // Mints the pool search already tied to a CoinGecko coin id save a /coins lookup.
      const mintById = new Map<string, PoolToken>();
      for (const t of onchainTokens) if (t.coingeckoId && !mintById.has(t.coingeckoId)) mintById.set(t.coingeckoId, t);

      const coins: Json[] = (Array.isArray(search?.coins) ? search.coins : []).filter((c: Json) => typeof c?.id === 'string').slice(0, MAX_LISTED_LOOKUPS);
      const listedRaw = await Promise.all(
        coins.map(async (c) => {
          const known = mintById.get(c.id);
          const mint = known?.mint ?? (await coinInfo(env, c.id, ctx).catch(() => null))?.solana ?? null;
          if (!mint) return null;
          return {
            mint,
            name: typeof c.name === 'string' ? c.name : known?.name ?? null,
            symbol: typeof c.symbol === 'string' ? c.symbol : known?.symbol ?? null,
            imageUrl: cleanImage(c.large) ?? cleanImage(c.thumb) ?? known?.imageUrl ?? null,
            listed: true,
            marketCapRank: typeof c.market_cap_rank === 'number' ? c.market_cap_rank : null,
            liquidityUsd: known ? round(known.liquidityUsd) : null,
            priceUsd: known?.priceUsd ?? null,
            copycat: false,
          } satisfies SearchResult;
        }),
      );
      const listed = listedRaw.filter((r): r is NonNullable<typeof r> => r !== null);

      // Price / liquidity for listed coins the pool search did not cover (one cached call).
      const missing = listed.filter((r) => r.liquidityUsd === null).map((r) => r.mint);
      if (missing.length) {
        const sp = await cg.simplePrice(env, missing, ctx).catch(() => null);
        const a = sp?.data?.attributes;
        for (const r of listed) {
          if (r.liquidityUsd !== null) continue;
          r.priceUsd = num(a?.token_prices?.[r.mint]);
          r.liquidityUsd = round(num(a?.total_reserve_in_usd?.[r.mint]));
        }
      }

      const onchain: SearchResult[] = onchainTokens.map((t) => ({
        mint: t.mint,
        name: t.name,
        symbol: t.symbol,
        imageUrl: t.imageUrl,
        listed: !!t.coingeckoId,
        marketCapRank: null,
        liquidityUsd: round(t.liquidityUsd),
        priceUsd: t.priceUsd,
        copycat: false,
      }));
      // A pool's reserve_in_usd can be wildly inflated for copycats (thin pools priced off a famous
      // ticker), so every result's liquidity and price come from the token-level figures that the
      // token page also uses (one cached simple-price call for all mints).
      const all = [...new Set([...listed, ...onchain].map((r) => r.mint))];
      if (all.length) {
        const sp = await cg.simplePrice(env, all, ctx).catch(() => null);
        const a = sp?.data?.attributes;
        if (a) {
          for (const r of [...listed, ...onchain]) {
            const liq = num(a.total_reserve_in_usd?.[r.mint]);
            const price = num(a.token_prices?.[r.mint]);
            if (liq !== null) r.liquidityUsd = round(liq);
            if (price !== null) r.priceUsd = price;
          }
        }
      }
      return { query: q, results: rankResults(listed, onchain), updatedAt: new Date().toISOString(), attribution: attribution(env) };
    },
    ctx,
  );
}
