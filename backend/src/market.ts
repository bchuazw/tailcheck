// Parsers that turn CoinGecko on-chain JSON into the shapes the routes and the verdict engine use.

import { idToAddress, Json } from './coingecko';
import { decodeEntities, num } from './http';
import type { Trades } from './verdict';

export interface PoolSummary {
  address: string;
  dex: string | null;
  createdAt: string | null;
  ageHours: number | null;
  reserveUsd: number | null;
  volume24hUsd: number | null;
  change1hPct: number | null;
  change24hPct: number | null;
  /** Trades from the point of view of `mint` (null when the token is the quote side). */
  trades24h: Trades | null;
  tokenIsBase: boolean;
}

export interface TokenMarket {
  mint: string;
  name: string | null;
  symbol: string | null;
  imageUrl: string | null;
  decimals: number | null;
  priceUsd: number | null;
  fdvUsd: number | null;
  marketCapUsd: number | null;
  liquidityUsd: number | null;
  volume24hUsd: number | null;
  coingeckoCoinId: string | null;
  pools: PoolSummary[];
  /** Best pool for display: most-traded pool where the token is the base side. */
  mainPool: PoolSummary | null;
  /** Age of the oldest known pool = how long the token has been trading. */
  marketAgeHours: number | null;
}

export function ageHours(iso: string | null | undefined, now = Date.now()): number | null {
  if (!iso) return null;
  const t = Date.parse(iso);
  if (!Number.isFinite(t)) return null;
  return Math.max(0, (now - t) / 3_600_000);
}

export function cleanImage(url: unknown): string | null {
  if (typeof url !== 'string' || !url || url === 'missing.png' || url.endsWith('/missing.png')) return null;
  return url.startsWith('http') ? url : null;
}

export function parsePool(p: Json, mint: string, now = Date.now()): PoolSummary {
  const a = p?.attributes ?? {};
  const baseId = idToAddress(p?.relationships?.base_token?.data?.id);
  const tokenIsBase = baseId === mint;
  const t = a.transactions?.h24;
  let trades: Trades | null = null;
  if (t && tokenIsBase) {
    trades = { buys: num(t.buys) ?? 0, sells: num(t.sells) ?? 0, buyers: num(t.buyers) ?? 0, sellers: num(t.sellers) ?? 0 };
  } else if (t && !tokenIsBase) {
    // Buying the base token = selling the quote token.
    trades = { buys: num(t.sells) ?? 0, sells: num(t.buys) ?? 0, buyers: num(t.sellers) ?? 0, sellers: num(t.buyers) ?? 0 };
  }
  return {
    address: a.address ?? idToAddress(p?.id) ?? '',
    dex: p?.relationships?.dex?.data?.id ?? null,
    createdAt: a.pool_created_at ?? null,
    ageHours: ageHours(a.pool_created_at, now),
    reserveUsd: num(a.reserve_in_usd),
    volume24hUsd: num(a.volume_usd?.h24),
    change1hPct: tokenIsBase ? num(a.price_change_percentage?.h1) : null,
    change24hPct: tokenIsBase ? num(a.price_change_percentage?.h24) : null,
    trades24h: trades,
    tokenIsBase,
  };
}

/** Parse `/tokens/{mint}?include=top_pools` or one element of `/tokens/multi` (+ its included pools). */
export function parseTokenMarket(tokenData: Json, included: Json[] | undefined, now = Date.now()): TokenMarket {
  const a = tokenData?.attributes ?? {};
  const mint: string = a.address ?? idToAddress(tokenData?.id) ?? '';
  const poolIds = new Set<string>((tokenData?.relationships?.top_pools?.data ?? []).map((d: Json) => d.id));
  const pools = (included ?? []).filter((x) => x?.type === 'pool' && poolIds.has(x.id)).map((p) => parsePool(p, mint, now));

  // Main pool = most-traded pool where the token is the base side (reserve figures can be noisy
  // for concentrated-liquidity pools; 24h volume reflects where people actually trade).
  const byActivity = [...pools].sort((x, y) => (y.volume24hUsd ?? 0) - (x.volume24hUsd ?? 0) || (y.reserveUsd ?? 0) - (x.reserveUsd ?? 0));
  const mainPool = byActivity.find((p) => p.tokenIsBase) ?? byActivity[0] ?? null;
  const ages = pools.map((p) => p.ageHours).filter((h): h is number => h !== null);
  const totalReserve = num(a.total_reserve_in_usd);
  const liquidityUsd = totalReserve && totalReserve > 0 ? totalReserve : mainPool?.reserveUsd ?? (pools.length ? 0 : null);
  const tokVol = num(a.volume_usd?.h24);
  const poolVol = pools.reduce((s, p) => s + (p.volume24hUsd ?? 0), 0);

  return {
    mint,
    name: decodeEntities(a.name ?? null),
    symbol: decodeEntities(a.symbol ?? null),
    imageUrl: cleanImage(a.image_url),
    decimals: num(a.decimals),
    priceUsd: num(a.price_usd),
    fdvUsd: num(a.fdv_usd),
    marketCapUsd: num(a.market_cap_usd),
    liquidityUsd,
    volume24hUsd: tokVol ?? (pools.length ? poolVol : null),
    coingeckoCoinId: a.coingecko_coin_id ?? null,
    pools,
    mainPool,
    marketAgeHours: ages.length ? Math.max(...ages) : null,
  };
}

export interface TokenInfo {
  gtScore: number | null;
  gtVerified: boolean | null;
  holdersCount: number | null;
  top10Pct: number | null;
  mintAuthority: boolean | null;
  freezeAuthority: boolean | null;
  honeypot: 'yes' | 'no' | 'unknown';
  devHoldingPct: number | null;
  coingeckoCoinId: string | null;
  name: string | null;
  symbol: string | null;
  imageUrl: string | null;
  links: { website: string | null; twitter: string | null; telegram: string | null };
}

const yesNo = (v: unknown): boolean | null => (v === 'yes' ? true : v === 'no' ? false : null);

export function parseInfo(info: Json | null): TokenInfo | null {
  const a = info?.data?.attributes;
  if (!a) return null;
  const hp = a.is_honeypot;
  const tw = typeof a.twitter_handle === 'string' && a.twitter_handle ? a.twitter_handle.replace(/^@/, '') : null;
  const tg = typeof a.telegram_handle === 'string' && a.telegram_handle ? a.telegram_handle.replace(/^@/, '') : null;
  const site = Array.isArray(a.websites) && typeof a.websites[0] === 'string' ? a.websites[0] : null;
  return {
    gtScore: num(a.gt_score),
    gtVerified: typeof a.gt_verified === 'boolean' ? a.gt_verified : null,
    holdersCount: num(a.holders?.count),
    top10Pct: num(a.holders?.distribution_percentage?.top_10),
    mintAuthority: yesNo(a.mint_authority),
    freezeAuthority: yesNo(a.freeze_authority),
    honeypot: hp === 'yes' || hp === 'no' ? hp : 'unknown',
    devHoldingPct: num(a.developer_holding_percentage),
    coingeckoCoinId: a.coingecko_coin_id ?? null,
    name: decodeEntities(a.name ?? null),
    symbol: decodeEntities(a.symbol ?? null),
    imageUrl: cleanImage(a.image_url),
    links: {
      website: site,
      twitter: tw ? (tw.startsWith('http') ? tw : `https://x.com/${tw}`) : null,
      telegram: tg ? (tg.startsWith('http') ? tg : `https://t.me/${tg}`) : null,
    },
  };
}

/** Percent change in holder count between the first and last snapshot of the 7-day chart. */
export function holdersChange(hc: Json | null): number | null {
  const list = hc?.data?.attributes?.token_holders_list;
  if (!Array.isArray(list) || list.length < 2) return null;
  const first = num(list[0]?.[1]);
  const last = num(list[list.length - 1]?.[1]);
  if (!first || first <= 0 || last === null) return null;
  return Math.round(((last - first) / first) * 1000) / 10;
}

/** OHLCV list (newest first) -> [[unixSec, close], ...] ascending. */
export function chartPoints(ohlcv: Json | null): [number, number][] {
  const list = ohlcv?.data?.attributes?.ohlcv_list;
  if (!Array.isArray(list)) return [];
  return list
    .map((r: Json) => [num(r?.[0]), num(r?.[4])] as [number | null, number | null])
    .filter((r): r is [number, number] => r[0] !== null && r[1] !== null)
    .sort((x, y) => x[0] - y[0]);
}
