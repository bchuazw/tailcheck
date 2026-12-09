// GET /v1/radar?kind=trending|new: top ~20 Solana pools with a verdict per token.

import { cached } from '../cache';
import { cg, idToAddress, Json } from '../coingecko';
import { attribution, decodeEntities, Env, HttpError, round } from '../http';
import { cleanImage, parseInfo, parsePool, parseTokenMarket, TokenMarket } from '../market';
import { assess } from '../verdict';
import { fullLevel, LevelSource } from './lite';
import type { StoredLevel } from './token';

export async function getRadar(env: Env, kindRaw: string | null, ctx?: ExecutionContext) {
  const kind = kindRaw ?? 'trending';
  if (kind !== 'trending' && kind !== 'new') throw new HttpError(400, 'invalid_kind', 'kind must be "trending" or "new".');
  const body = await cached(`resp:radar:${kind}`, 180, () => buildRadar(env, kind, ctx), ctx);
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
