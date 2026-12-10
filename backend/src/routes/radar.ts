// GET /v1/radar?kind=trending|new|seeker: top ~20 Solana pools with a verdict per token, or (seeker)
// Solana Mobile's own token next to the tokens copying its ticker right now.

import { cached } from '../cache';
import { cg, cgFetch, idToAddress, Json } from '../coingecko';
import { attribution, decodeEntities, Env, HttpError, num, round } from '../http';
import { listedBySymbol } from '../impostor';
import { cleanImage, parseInfo, parsePool, parseTokenMarket, TokenMarket } from '../market';
import { assess } from '../verdict';
import { fullLevel, LevelSource } from './lite';
import { poolTokens } from './search';
import type { StoredLevel } from './token';

/**
 * The Seeker tab. SKR is the Solana Mobile ecosystem token, airdropped to Seeker owners, so fakes
 * that copy its ticker target exactly those people. The real mint comes from CoinGecko's listing
 * (/search + /coins/{id}); the copies from CoinGecko's on-chain pool search.
 */
export const SEEKER = { symbol: 'SKR', queries: ['SKR', 'seeker'], maxCopies: 8 } as const;

type RadarRow = Awaited<ReturnType<typeof buildRadar>>['pools'][number] | Awaited<ReturnType<typeof buildSeeker>>['pools'][number];
type RadarBody = { kind: string; pools: RadarRow[]; [extra: string]: unknown };

export async function getRadar(env: Env, kindRaw: string | null, ctx?: ExecutionContext) {
  const kind = kindRaw ?? 'trending';
  if (kind !== 'trending' && kind !== 'new' && kind !== 'seeker') throw new HttpError(400, 'invalid_kind', 'kind must be "trending", "new" or "seeker".');
  const body = await cached<RadarBody>(`resp:radar:${kind}`, 180, () => (kind === 'seeker' ? buildSeeker(env, ctx) : buildRadar(env, kind, ctx)), ctx);
  // The list is cached for 3 minutes; a full check made since then (the user opened the token page)
  // wins, with level and headline taken together so a row always matches its token page.
  const pools = await Promise.all(
    body.pools.map(async (p) => {
      const full = await fullLevel(p.mint);
      return full ? { ...p, level: full.level, headline: full.headline, levelSource: 'full' as LevelSource } : p;
    }),
  );
  return { ...body, pools };
}

async function buildRadar(env: Env, kind: 'trending' | 'new', ctx?: ExecutionContext) {
  const res = await cg.pools(env, kind, ctx);
  const data: Json[] = res?.data ?? [];
  const tokens = new Map<string, Json>();
  for (const inc of res?.included ?? []) if (inc?.type === 'token') tokens.set(inc.id, inc.attributes ?? {});

  const seen = new Set<string>();
  const rows = data
    .map((p) => ({ p, mint: idToAddress(p?.relationships?.base_token?.data?.id) }))
    .filter((r): r is { p: Json; mint: string } => !!r.mint && !seen.has(r.mint) && !!seen.add(r.mint))
    .slice(0, 20);

  const now = Date.now();
  // Token-level market data (total liquidity across pools, oldest pool) in one multi call, so the
  // radar judges the token the same way /v1/token does rather than by this one pool.
  const markets = new Map<string, TokenMarket>();
  if (rows.length) {
    const r = await cg.multi(env, rows.map((x) => x.mint), ctx).catch(() => null);
    for (const d of r?.data ?? []) {
      const m = parseTokenMarket(d, r.included, now);
      if (m.mint) markets.set(m.mint, m);
    }
  }

  const pools = await Promise.all(
    rows.map(async ({ p, mint }) => {
      const a = p.attributes ?? {};
      const pool = parsePool(p, mint, now);
      const t = tokens.get(`solana_${mint}`) ?? {};
      const m = markets.get(mint);
      const liquidityUsd = m?.liquidityUsd ?? pool.reserveUsd;
      const poolAge = pool.ageHours;
      const marketAgeHours = m?.marketAgeHours != null && (poolAge == null || m.marketAgeHours > poolAge) ? m.marketAgeHours : poolAge;
      let v: StoredLevel | null = await fullLevel(mint);
      const levelSource: LevelSource = v ? 'full' : 'lite';
      if (!v) {
        const info = parseInfo(await cg.tokenInfo(env, mint, ctx).catch(() => null));
        v = assess({
          mint,
          hasMarket: true,
          priceUsd: Number(a.base_token_price_usd) || null,
          fdvUsd: m?.fdvUsd ?? (Number(a.fdv_usd) || null),
          liquidityUsd,
          volume24hUsd: m?.volume24hUsd ?? pool.volume24hUsd,
          change24hPct: pool.change24hPct,
          marketAgeHours,
          trades24h: pool.trades24h,
          holdersCount: info?.holdersCount,
          top10Pct: info?.top10Pct,
          mintAuthority: info?.mintAuthority,
          freezeAuthority: info?.freezeAuthority,
          honeypot: info?.honeypot,
          devHoldingPct: info?.devHoldingPct,
          gtScore: info?.gtScore,
          gtVerified: info?.gtVerified,
          coingeckoCoinId: t.coingecko_coin_id ?? info?.coingeckoCoinId ?? null,
        });
      }
      return {
        mint,
        name: decodeEntities(t.name ?? null),
        symbol: decodeEntities(t.symbol ?? null),
        imageUrl: cleanImage(t.image_url),
        poolAddress: pool.address,
        dex: pool.dex,
        priceUsd: Number(a.base_token_price_usd) || null,
        change1hPct: round(pool.change1hPct, 4),
        change24hPct: round(pool.change24hPct, 4),
        liquidityUsd: round(liquidityUsd),
        volume24hUsd: round(pool.volume24hUsd),
        ageHours: pool.ageHours === null ? null : Math.round(pool.ageHours * 100) / 100,
        level: v.level,
        headline: v.headline,
        levelSource,
      };
    }),
  );
  return { kind, pools, updatedAt: new Date(now).toISOString(), attribution: attribution(env) };
}

/** Solana Mobile's SKR first, then up to 8 unlisted tokens that use its ticker, each with a verdict. */
async function buildSeeker(env: Env, ctx?: ExecutionContext) {
  const now = Date.now();
  const original = await listedBySymbol(env, SEEKER.symbol, ctx).catch(() => null);
  const real = original?.best;
  if (!original || !real) throw new HttpError(502, 'upstream_error', 'Market data is temporarily unavailable.');

  const searches = await Promise.all(
    SEEKER.queries.map((q) => cgFetch(env, `/onchain/search/pools?query=${encodeURIComponent(q)}&network=solana&include=base_token,quote_token&page=1`).catch(() => null)),
  );
  const found = new Map<string, ReturnType<typeof poolTokens>[number]>();
  for (const s of searches) {
    for (const t of poolTokens(s)) {
      const prev = found.get(t.mint);
      if (!prev) found.set(t.mint, { ...t });
      else prev.liquidityUsd = Math.max(prev.liquidityUsd, t.liquidityUsd);
    }
  }
  const sym = SEEKER.symbol.toLowerCase();
  // A copy: same ticker, a different mint, and not a coin CoinGecko lists in its own right.
  const copies = [...found.values()]
    .filter((t) => !t.coingeckoId && !original.solanaMints.includes(t.mint) && (t.symbol ?? '').trim().toLowerCase() === sym)
    .sort((a, b) => b.liquidityUsd - a.liquidityUsd)
    .slice(0, SEEKER.maxCopies);
  const mints = [real.mint, ...copies.map((c) => c.mint)];

  const [multi, sp] = await Promise.all([cg.multi(env, mints, ctx).catch(() => null), cg.simplePrice(env, mints, ctx).catch(() => null)]);
  const markets = new Map<string, TokenMarket>();
  for (const d of multi?.data ?? []) {
    const m = parseTokenMarket(d, multi.included, now);
    if (m.mint) markets.set(m.mint, m);
  }
  const a = sp?.data?.attributes;

  const pools = await Promise.all(
    mints.map(async (mint, idx) => {
      const isReal = idx === 0;
      const m = markets.get(mint);
      const pt = found.get(mint);
      const priceUsd = num(a?.token_prices?.[mint]) ?? m?.priceUsd ?? pt?.priceUsd ?? null;
      const reserve = num(a?.total_reserve_in_usd?.[mint]);
      const liquidityUsd = reserve !== null && reserve > 0 ? reserve : m?.liquidityUsd ?? pt?.liquidityUsd ?? null;
      const change24hPct = num(a?.h24_price_change_percentage?.[mint]) ?? m?.mainPool?.change24hPct ?? null;
      const volume24hUsd = num(a?.h24_volume_usd?.[mint]) ?? m?.volume24hUsd ?? null;
      let v: StoredLevel | null = await fullLevel(mint);
      const levelSource: LevelSource = v ? 'full' : 'lite';
      if (!v) {
        const info = parseInfo(await cg.tokenInfo(env, mint, ctx).catch(() => null));
        v = assess({
          mint,
          hasMarket: priceUsd !== null && (liquidityUsd ?? 0) > 0,
          priceUsd,
          fdvUsd: m?.fdvUsd,
          liquidityUsd,
          volume24hUsd,
          change24hPct,
          marketAgeHours: m?.marketAgeHours,
          trades24h: m?.mainPool?.trades24h ?? null,
          holdersCount: info?.holdersCount,
          top10Pct: info?.top10Pct,
          mintAuthority: info?.mintAuthority,
          freezeAuthority: info?.freezeAuthority,
          honeypot: info?.honeypot,
          devHoldingPct: info?.devHoldingPct,
          gtScore: info?.gtScore,
          gtVerified: info?.gtVerified,
          coingeckoCoinId: isReal ? real.coingeckoId : null,
          impostorOf: isReal ? null : { symbol: real.symbol, name: real.name },
        });
      }
      return {
        mint,
        name: decodeEntities(m?.name ?? pt?.name ?? (isReal ? real.name : null)),
        symbol: decodeEntities(m?.symbol ?? pt?.symbol ?? (isReal ? real.symbol : null)),
        imageUrl: m?.imageUrl ?? pt?.imageUrl ?? null,
        poolAddress: m?.mainPool?.address ?? null,
        dex: m?.mainPool?.dex ?? null,
        priceUsd,
        change1hPct: round(m?.mainPool?.change1hPct ?? null, 4),
        change24hPct: round(change24hPct, 4),
        liquidityUsd: round(liquidityUsd),
        volume24hUsd: round(volume24hUsd),
        ageHours: m?.marketAgeHours == null ? null : Math.round(m.marketAgeHours * 100) / 100,
        level: v.level,
        headline: v.headline,
        levelSource,
        role: isReal ? ('real' as const) : ('copycat' as const),
      };
    }),
  );
  return {
    kind: 'seeker' as const,
    pools,
    real: { mint: real.mint, symbol: real.symbol, name: real.name, coingeckoId: real.coingeckoId },
    updatedAt: new Date(now).toISOString(),
    attribution: attribution(env),
  };
}
