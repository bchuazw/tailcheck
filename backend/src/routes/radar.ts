// GET /v1/radar?kind=trending|new: top ~20 Solana pools with a verdict per token.

import { cached, peek } from '../cache';
import { cg, idToAddress, Json } from '../coingecko';
import { attribution, decodeEntities, Env, HttpError, round } from '../http';
import { cleanImage, parseInfo, parsePool } from '../market';
import { assess, Verdict } from '../verdict';
import { verdictKey } from './token';

export async function getRadar(env: Env, kindRaw: string | null, ctx?: ExecutionContext) {
  const kind = kindRaw ?? 'trending';
  if (kind !== 'trending' && kind !== 'new') throw new HttpError(400, 'invalid_kind', 'kind must be "trending" or "new".');
  return cached(`resp:radar:${kind}`, 180, () => buildRadar(env, kind, ctx), ctx);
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
  const pools = await Promise.all(
    rows.map(async ({ p, mint }) => {
      const a = p.attributes ?? {};
      const pool = parsePool(p, mint, now);
      const t = tokens.get(`solana_${mint}`) ?? {};
      let v = await peek<Verdict>(verdictKey(mint));
      if (!v) {
        const info = parseInfo(await cg.tokenInfo(env, mint, ctx).catch(() => null));
        const liquidityUsd = pool.reserveUsd;
        v = assess({
          mint,
          hasMarket: true,
          priceUsd: Number(a.base_token_price_usd) || null,
          fdvUsd: Number(a.fdv_usd) || null,
          liquidityUsd,
          volume24hUsd: pool.volume24hUsd,
          change24hPct: pool.change24hPct,
          marketAgeHours: pool.ageHours,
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
        liquidityUsd: round(pool.reserveUsd),
        volume24hUsd: round(pool.volume24hUsd),
        ageHours: pool.ageHours === null ? null : Math.round(pool.ageHours * 100) / 100,
        level: v.level,
        headline: v.headline,
      };
    }),
  );
  return { kind, pools, updatedAt: new Date(now).toISOString(), attribution: attribution(env) };
}
