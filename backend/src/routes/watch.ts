// GET /v1/watch?mints=a,b,c (<= 30): cheap bulk prices + lite verdicts for widgets and alert jobs.

import { cached } from '../cache';
import { attribution, Env, HttpError, round } from '../http';
import { isValidAddress } from '../validate';
import { liteTokens } from './lite';
import { getToken } from './token';

export const MAX_WATCH = 30;

export function parseMints(raw: string | null): string[] {
  if (!raw) throw new HttpError(400, 'missing_mints', 'Pass ?mints=<mint>,<mint>,... (up to 30).');
  const mints = [...new Set(raw.split(',').map((s) => s.trim()).filter(Boolean))];
  if (mints.length === 0) throw new HttpError(400, 'missing_mints', 'Pass ?mints=<mint>,<mint>,... (up to 30).');
  if (mints.length > MAX_WATCH) throw new HttpError(400, 'too_many_mints', `At most ${MAX_WATCH} mints per request.`);
  const bad = mints.filter((m) => !isValidAddress(m));
  if (bad.length) throw new HttpError(400, 'invalid_mint', `Not a valid Solana address: ${String(bad[0]).slice(0, 60)}`);
  return mints;
}

export async function getWatch(env: Env, rawMints: string | null, ctx?: ExecutionContext) {
  const mints = parseMints(rawMints);
  const key = `resp:watch:${[...mints].sort().join(',')}`;
  return cached(
    key,
    45,
    async () => {
      const lite = await liteTokens(env, mints, { ctx });
      // Watchlists drive "risk went up" alerts, so every level here comes from the full check (the
      // same one the token page shows). Full checks are cached 60 s; run at most 5 at a time.
      const full = new Map<string, { level: string; headline: string }>();
      const need = mints.filter((m) => lite.get(m)?.levelSource !== 'full');
      let next = 0;
      await Promise.all(Array.from({ length: Math.min(5, need.length) }, async () => {
        while (next < need.length) {
          const m = need[next++];
          try {
            const r = await getToken(env, m, ctx);
            const partial = (r?.verdict?.reasons ?? []).some((x: { code?: string }) => x.code === 'DATA_PARTIAL');
            if (r?.verdict?.level && !partial) full.set(m, { level: r.verdict.level, headline: r.verdict.headline });
          } catch {
            /* keep the lite level */
          }
        }
      }));
      const tokens: Record<string, unknown> = {};
      for (const mint of mints) {
        const t = lite.get(mint);
        tokens[mint] = {
          symbol: t?.market?.symbol ?? null,
          name: t?.market?.name ?? null,
          imageUrl: t?.market?.imageUrl ?? null,
          priceUsd: t?.priceUsd ?? null,
          change24hPct: round(t?.change24hPct ?? null, 4),
          liquidityUsd: round(t?.liquidityUsd ?? null),
          mintAuthority: t?.mintAuthority ?? null,
          freezeAuthority: t?.freezeAuthority ?? null,
          level: full.get(mint)?.level ?? t?.level ?? 'unknown',
          levelSource: full.has(mint) ? 'full' : (t?.levelSource ?? 'lite'),
        };
      }
      return { tokens, updatedAt: new Date().toISOString(), attribution: attribution(env) };
    },
    ctx,
  );
}
