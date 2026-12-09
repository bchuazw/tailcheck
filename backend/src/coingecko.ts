// Thin CoinGecko Pro API client (on-chain / GeckoTerminal endpoints). The key only ever lives in the
// Worker secret and the request header; upstream errors are mapped to generic messages.

import { cached } from './cache';
import { Env, HttpError } from './http';

const BASE = 'https://pro-api.coingecko.com/api/v3';
const NET = 'solana';
const TIMEOUT_MS = 8000;

/* eslint-disable @typescript-eslint/no-explicit-any */
export type Json = any;

/** Fetch a CoinGecko path. Returns null on 404, throws HttpError(502/503) on other failures. */
export async function cgFetch(env: Env, path: string): Promise<Json | null> {
  if (!env.COINGECKO_API_KEY) throw new HttpError(503, 'not_configured', 'Market data is not configured on this server.');
  let res: Response;
  try {
    res = await fetch(BASE + path, {
      headers: { 'x-cg-pro-api-key': env.COINGECKO_API_KEY, accept: 'application/json' },
      signal: AbortSignal.timeout(TIMEOUT_MS),
    });
  } catch {
    throw new HttpError(504, 'upstream_timeout', 'Market data took too long to respond. Please try again.');
  }
  if (res.status === 404) return null;
  if (res.status === 429) throw new HttpError(503, 'upstream_busy', 'Market data is busy right now. Please try again in a minute.');
  if (!res.ok) throw new HttpError(502, 'upstream_error', 'Market data is temporarily unavailable.');
  try {
    return await res.json();
  } catch {
    throw new HttpError(502, 'upstream_error', 'Market data is temporarily unavailable.');
  }
}

type Ctx = ExecutionContext | undefined;

export const cg = {
  tokenWithPools: (env: Env, mint: string, ctx?: Ctx) =>
    cached(`cg:tok:${mint}`, 60, () => cgFetch(env, `/onchain/networks/${NET}/tokens/${mint}?include=top_pools`), ctx),

  tokenInfo: (env: Env, mint: string, ctx?: Ctx) =>
    cached(`cg:info:${mint}`, 120, () => cgFetch(env, `/onchain/networks/${NET}/tokens/${mint}/info`), ctx),

  holdersChart: (env: Env, mint: string, ctx?: Ctx) =>
    cached(`cg:hc:${mint}`, 120, () => cgFetch(env, `/onchain/networks/${NET}/tokens/${mint}/holders_chart?days=7`), ctx),

  /** 1-day chart: 15-minute candles of the given pool, priced in `mint`. */
  ohlcv1d: (env: Env, pool: string, mint: string, ctx?: Ctx) =>
    cached(
      `cg:ohlcv:${pool}:${mint}`,
      120,
      () => cgFetch(env, `/onchain/networks/${NET}/pools/${pool}/ohlcv/minute?aggregate=15&limit=96&currency=usd&token=${mint}`),
      ctx,
    ),

  /** Up to 50 tokens (Analyst plan) per call, with the top pool for each. */
  multi: (env: Env, mints: string[], ctx?: Ctx) => {
    const key = [...mints].sort().join(',');
    return cached(`cg:multi:${key}`, 60, () => cgFetch(env, `/onchain/networks/${NET}/tokens/multi/${mints.join(',')}?include=top_pools`), ctx);
  },

  /** Up to 100 tokens per call: price, 24h change, 24h volume, reserve. */
  simplePrice: (env: Env, mints: string[], ctx?: Ctx) => {
    const key = [...mints].sort().join(',');
    return cached(
      `cg:simple:${key}`,
      60,
      () =>
        cgFetch(
          env,
          `/onchain/simple/networks/${NET}/token_price/${mints.join(',')}?include_24hr_price_change=true&include_total_reserve_in_usd=true&include_24hr_vol=true`,
        ),
      ctx,
    );
  },

  pools: (env: Env, kind: 'trending' | 'new', ctx?: Ctx) =>
    cached(
      `cg:pools:${kind}`,
      120,
      () => cgFetch(env, `/onchain/networks/${NET}/${kind === 'trending' ? 'trending_pools' : 'new_pools'}?include=base_token,dex&page=1`),
      ctx,
    ),
};

/** "solana_<addr>" -> "<addr>" */
export function idToAddress(id: string | undefined | null): string | null {
  if (!id) return null;
  const i = id.indexOf('_');
  return i >= 0 ? id.slice(i + 1) : id;
}
