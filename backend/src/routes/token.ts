// GET /v1/token/{mint}: full token check with verdict and 1-day chart.

import { cached, store } from '../cache';
import { cg, cgFetch, Json } from '../coingecko';
import { attribution, Env, HttpError, num, round } from '../http';
import { findImpostorOf, ListedCoin } from '../impostor';
import { chartPoints, holdersChange, parseInfo, parseTokenMarket } from '../market';
import { MintAccount, readMint, token2022Json } from '../token2022';
import { assess, headline, Level, Reason, Verdict } from '../verdict';
import { EXIT_DEFAULT_USD, exitForUsd } from './exit';

const WSOL = 'So11111111111111111111111111111111111111112';
/** Impostor lookups are cached for an hour; on a cold cache, give up after this long. */
const IMPOSTOR_TIMEBOX_MS = 5000;

/** Resolve to null instead of waiting longer than `ms` (or on failure). */
function timebox<T>(p: Promise<T>, ms: number): Promise<T | null> {
  let timer: ReturnType<typeof setTimeout> | undefined;
  const t = new Promise<null>((r) => {
    timer = setTimeout(() => r(null), ms);
  });
  return Promise.race([p.catch(() => null), t]).finally(() => clearTimeout(timer));
}

export const verdictKey = (mint: string) => `verdict:${mint}`;
/** Long-lived copy of the last full verdict's level (watch / radar prefer it over a lite level). */
export const levelKey = (mint: string) => `level:${mint}`;
export const LEVEL_TTL_SEC = 6 * 3600;
export const PARTIAL_TTL_SEC = 15;
export interface StoredLevel {
  level: Level;
  headline: string;
}

export const DATA_PARTIAL: Reason = {
  code: 'DATA_PARTIAL',
  severity: 'warn',
  title: 'Some checks unavailable',
  detail: 'CoinGecko did not return holder and honeypot data this time, so this verdict is incomplete. Refresh in a minute.',
  points: 0,
};

/** Mark a verdict as incomplete: adds DATA_PARTIAL and never lets it read as "Lower risk". */
export function withPartialData(v: Verdict): Verdict {
  const order = { bad: 0, warn: 1, good: 2 } as const;
  const reasons = [...v.reasons, DATA_PARTIAL].sort((a, b) => order[a.severity] - order[b.severity]);
  const level: Level = v.level === 'low' ? 'caution' : v.level;
  const bad = reasons.filter((r) => r.severity === 'bad').length;
  const warn = reasons.filter((r) => r.severity === 'warn').length;
  return { ...v, level, headline: headline(level, bad, warn), reasons };
}

export const isPartial = (body: Json): boolean => !!body?.verdict?.reasons?.some((r: Reason) => r.code === 'DATA_PARTIAL');


export async function buildToken(env: Env, mint: string, ctx?: ExecutionContext): Promise<Json> {
  // A 404 from /info resolves to null ("no info"); any other failure means the holder / honeypot /
  // dev checks are missing, so the verdict is marked partial instead of looking cleaner than it is.
  let infoFailed = false;
  const [tok, infoRaw, hc, simple] = await Promise.all([
    cg.tokenWithPools(env, mint, ctx),
    cg.tokenInfo(env, mint, ctx).catch(() => {
      infoFailed = true;
      return null;
    }),
    cg.holdersChart(env, mint, ctx).catch(() => null),
    cg.simplePrice(env, mint === WSOL ? [mint] : [mint, WSOL], ctx).catch(() => null),
  ]);
  if (!tok?.data && !infoRaw?.data) {
    throw new HttpError(404, 'token_not_found', 'CoinGecko has no data for this token on Solana.');
  }

  const now = Date.now();
  const m = tok?.data ? parseTokenMarket(tok.data, tok.included, now) : null;
  const info = parseInfo(infoRaw);
  const pool = m?.mainPool ?? null;
  const hasMarket = !!m && (m.priceUsd !== null || (m.pools.length > 0 && (m.liquidityUsd ?? 0) > 0));

  const sAttr = simple?.data?.attributes;
  const change24hPct = num(sAttr?.h24_price_change_percentage?.[mint]) ?? pool?.change24hPct ?? null;
  const solPriceUsd = num(sAttr?.token_prices?.[WSOL]);
  const coingeckoCoinId = m?.coingeckoCoinId ?? info?.coingeckoCoinId ?? null;
  const symbol = m?.symbol ?? info?.symbol ?? null;

  // 1-day chart from the main pool; if that pool is too young/quiet for a useful chart, try the
  // next most-traded pool (at most one extra call).
  const loadChart = async () => {
    let chart: [number, number][] = [];
    const chartPools = m ? [pool, ...m.pools.filter((p) => p !== pool).sort((x, y) => (y.volume24hUsd ?? 0) - (x.volume24hUsd ?? 0))].filter(Boolean).slice(0, 2) : [];
    for (const cp of chartPools) {
      try {
        const pts = chartPoints(await cg.ohlcv1d(env, cp!.address, mint, ctx));
        if (pts.length > chart.length) chart = pts;
      } catch {
        /* keep what we have */
      }
      if (chart.length >= 24) break;
    }
    return chart;
  };

  // In parallel with the chart: the mint account (authorities fallback + Token-2022 extensions), a
  // time-boxed Jupiter $100 sell quote, and the same-ticker check (unlisted tokens only).
  const [mintAcc, exit, impostor, chart] = await Promise.all([
    readMint(env, mint, ctx).catch((): MintAccount | null | undefined => undefined),
    hasMarket ? exitForUsd(mint, m?.decimals ?? null, m?.priceUsd ?? null, solPriceUsd) : Promise.resolve(null),
    timebox<ListedCoin | null>(findImpostorOf(env, mint, symbol, coingeckoCoinId, ctx), IMPOSTOR_TIMEBOX_MS),
    loadChart(),
  ]);

  const mintAuthority = info?.mintAuthority ?? mintAcc?.mintAuthority ?? null;
  const freezeAuthority = info?.freezeAuthority ?? mintAcc?.freezeAuthority ?? null;
  const token2022 = mintAcc?.token2022 ?? null;

  const holdersChange7d = holdersChange(hc);

  const assessed: Verdict = assess({
    mint,
    hasMarket,
    priceUsd: m?.priceUsd,
    fdvUsd: m?.fdvUsd,
    liquidityUsd: m?.liquidityUsd,
    volume24hUsd: m?.volume24hUsd,
    change24hPct,
    marketAgeHours: m?.marketAgeHours,
    trades24h: pool?.trades24h ?? null,
    holdersCount: info?.holdersCount,
    top10Pct: info?.top10Pct,
    holdersChange7dPct: holdersChange7d,
    mintAuthority,
    freezeAuthority,
    honeypot: info?.honeypot ?? 'unknown',
    devHoldingPct: info?.devHoldingPct,
    gtScore: info?.gtScore,
    gtVerified: info?.gtVerified,
    coingeckoCoinId,
    token2022,
    impostorOf: impostor ? { symbol: impostor.symbol, name: impostor.name } : null,
    exit: exit ? { routeFound: exit.routeFound, priceImpactPct: exit.priceImpactPct, inUsd: EXIT_DEFAULT_USD } : null,
  });
  const verdict = infoFailed ? withPartialData(assessed) : assessed;

  return {
    mint,
    name: m?.name ?? info?.name ?? null,
    // A CoinGecko-listed coin is shown with its official ticker in capitals (BONK, not "Bonk"), so the
    // real token never looks like its copycats.
    symbol: coingeckoCoinId && symbol ? String(symbol).toUpperCase() : symbol,
    /** True when this exact address is the coin CoinGecko lists (not just a token with the same name). */
    listed: !!coingeckoCoinId,
    /** How long the token has been trading (its oldest pool), which can be older than the main pool. */
    marketAgeHours: m?.marketAgeHours === null || m?.marketAgeHours === undefined ? null : Math.round(m.marketAgeHours * 10) / 10,
    imageUrl: info?.imageUrl ?? m?.imageUrl ?? null,
    priceUsd: m?.priceUsd ?? null,
    change24hPct: round(change24hPct, 4),
    fdvUsd: round(m?.fdvUsd ?? null),
    marketCapUsd: round(m?.marketCapUsd ?? null),
    liquidityUsd: round(m?.liquidityUsd ?? null),
    volume24hUsd: round(m?.volume24hUsd ?? null),
    pool: pool
      ? { address: pool.address, dex: pool.dex, createdAt: pool.createdAt, ageHours: pool.ageHours === null ? null : Math.round(pool.ageHours * 10) / 10 }
      : null,
    trades24h: pool?.trades24h ?? null,
    holders: info && (info.holdersCount !== null || info.top10Pct !== null || holdersChange7d !== null)
      ? { count: info.holdersCount, top10Pct: round(info.top10Pct, 4), change7dPct: holdersChange7d }
      : null,
    mintAuthority,
    freezeAuthority,
    honeypot: info?.honeypot ?? 'unknown',
    devHoldingPct: info?.devHoldingPct ?? null,
    gtScore: info?.gtScore === null || info?.gtScore === undefined ? null : Math.round(info.gtScore * 10) / 10,
    gtVerified: info?.gtVerified ?? null,
    coingeckoCoinId,
    links: info?.links ?? { website: null, twitter: null, telegram: null },
    tokenProgram: mintAcc ? mintAcc.program : null,
    token2022: token2022Json(token2022),
    impostorOf: impostor ?? null,
    exit: exit ?? null,
    verdict,
    chart: { range: '1d', points: chart },
    updatedAt: new Date(now).toISOString(),
    attribution: attribution(env),
  };
}

const NOT_FOUND = { notFound: true };

export async function getToken(env: Env, mint: string, ctx?: ExecutionContext): Promise<Json> {
  const body = await cached(
    `resp:token:${mint}`,
    (b: Json) => (isPartial(b) ? PARTIAL_TTL_SEC : 60),
    async () => {
      try {
        const b = await buildToken(env, mint, ctx);
        if (!isPartial(b)) {
          // Share the full verdict with the cheap routes (watch / wallet / radar) for 5 minutes, and
          // its level for 6 hours so alert jobs compare like with like.
          store(verdictKey(mint), b.verdict, 300, ctx);
          store(levelKey(mint), { level: b.verdict.level, headline: b.verdict.headline } satisfies StoredLevel, LEVEL_TTL_SEC, ctx);
        }
        return b;
      } catch (e) {
        if (e instanceof HttpError && e.status === 404) return NOT_FOUND; // negative-cache unknown mints
        throw e;
      }
    },
    ctx,
  );
  if (body?.notFound) {
    // People often share pool links (GeckoTerminal, DexScreener pairs). Resolve a pool address to its token.
    const token = await poolToken(env, mint);
    if (token && token !== mint) return { ...(await getToken(env, token, ctx)), resolvedFrom: { pool: mint } };
    throw new HttpError(404, 'token_not_found', 'CoinGecko has no data for this token on Solana.');
  }
  return body;
}

const QUOTES = new Set([
  'So11111111111111111111111111111111111111112', // wSOL
  'EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v', // USDC
  'Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB', // USDT
]);

/** The traded token of a Solana pool address (the side that is not SOL/USDC/USDT), or null. */
async function poolToken(env: Env, pool: string): Promise<string | null> {
  try {
    const p = await cached(`pooltok:${pool}`, 3600, async () => (await cgFetch(env, `/onchain/networks/solana/pools/${pool}`)) ?? { none: true });
    const rel = p?.data?.relationships;
    const id = (x: any): string | null => (typeof x?.data?.id === 'string' ? x.data.id.replace(/^solana_/, '') : null);
    const base = id(rel?.base_token);
    const quote = id(rel?.quote_token);
    if (base && !QUOTES.has(base)) return base;
    if (quote && !QUOTES.has(quote)) return quote;
    return base;
  } catch {
    return null;
  }
}
