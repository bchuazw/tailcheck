// Shared "lite" data for many mints at once (watch list, wallet): 1 CoinGecko multi call per 50
// mints, 1 simple-price call per 100 mints, 1 RPC getMultipleAccounts per 100 mints for authorities.
// The level reuses a cached full verdict when one exists, otherwise runs the same engine on the
// subset of inputs available in bulk.

import { peek } from '../cache';
import { cg, Json } from '../coingecko';
import { Env, num } from '../http';
import { parseTokenMarket, TokenMarket } from '../market';
import { Cluster, getMultipleAccounts } from '../rpc';
import { parseMintAccount, Token2022Info } from '../token2022';
import { assess, isEstablished, Level, token2022Reasons, trapCodes, Verdict, VerdictInput } from '../verdict';
import { levelKey, StoredLevel, verdictKey } from './token';

export type LevelSource = 'full' | 'lite';

/**
 * The level of the last full /v1/token check (5-minute verdict, else the 6-hour level copy), or
 * null when only a lite level could be computed.
 */
export async function fullLevel(mint: string): Promise<StoredLevel | null> {
  // Level and headline always come from the same stored check; an entry without both is ignored.
  const ok = (v: StoredLevel | undefined): v is StoredLevel => !!v && typeof v.level === 'string' && typeof v.headline === 'string';
  const verdict = await peek<Verdict>(verdictKey(mint));
  const v = ok(verdict) ? verdict : await peek<StoredLevel>(levelKey(mint));
  return ok(v) ? { level: v.level, headline: v.headline } : null;
}

export interface LiteToken {
  mint: string;
  market: TokenMarket | null;
  priceUsd: number | null;
  change24hPct: number | null;
  liquidityUsd: number | null;
  mintAuthority: boolean | null;
  freezeAuthority: boolean | null;
  level: Level;
  headline: string | null;
  levelSource: LevelSource;
  /** true when the price lookup covering this mint answered (a missing price then means "no price"). */
  priceOk: boolean;
  /** Token-2022 extensions of the mint (null for SPL Token mints or when the mint read failed). */
  token2022: Token2022Info | null;
  /** Token-2022 trap codes (e.g. PERMANENT_DELEGATE), [] when none. */
  traps: string[];
}

type MintAuth = { mintAuthority: boolean | null; freezeAuthority: boolean | null; token2022?: Token2022Info | null };

function chunks<T>(a: T[], n: number): T[][] {
  const out: T[][] = [];
  for (let i = 0; i < a.length; i += n) out.push(a.slice(i, i + n));
  return out;
}

export async function liteTokens(
  env: Env,
  mints: string[],
  opts: { ctx?: ExecutionContext; cluster?: Cluster; authorities?: Map<string, MintAuth> } = {},
): Promise<Map<string, LiteToken>> {
  const { ctx } = opts;
  const out = new Map<string, LiteToken>();
  if (mints.length === 0) return out;

  const simpleChunks = chunks(mints, 100);
  const [multis, simples, auth] = await Promise.all([
    Promise.all(chunks(mints, 50).map((c) => cg.multi(env, c, ctx).catch(() => null))),
    Promise.all(simpleChunks.map((c) => cg.simplePrice(env, c, ctx).catch(() => null))),
    opts.authorities
      ? Promise.resolve(opts.authorities)
      : getMultipleAccounts(env, opts.cluster ?? 'mainnet', mints, 'jsonParsed')
          .then((accs) => {
            const m = new Map<string, MintAuth>();
            accs.forEach((a: Json, i: number) => {
              const p = parseMintAccount(a);
              if (p) m.set(mints[i], { mintAuthority: p.mintAuthority, freezeAuthority: p.freezeAuthority, token2022: p.token2022 });
            });
            return m;
          })
          .catch(() => new Map<string, MintAuth>()),
  ]);

  const markets = new Map<string, TokenMarket>();
  for (const r of multis) {
    if (!r?.data) continue;
    for (const d of r.data) {
      const m = parseTokenMarket(d, r.included);
      if (m.mint) markets.set(m.mint, m);
    }
  }
  const price = new Map<string, number>();
  const change = new Map<string, number>();
  const reserve = new Map<string, number>();
  const vol = new Map<string, number>();
  const priceOk = new Set<string>();
  simples.forEach((s, i) => {
    if (s) for (const mint of simpleChunks[i]) priceOk.add(mint);
  });
  for (const s of simples) {
    const a = s?.data?.attributes;
    if (!a) continue;
    for (const [k, v] of Object.entries(a.token_prices ?? {})) if (num(v) !== null) price.set(k, num(v)!);
    for (const [k, v] of Object.entries(a.h24_price_change_percentage ?? {})) if (num(v) !== null) change.set(k, num(v)!);
    for (const [k, v] of Object.entries(a.total_reserve_in_usd ?? {})) if (num(v) !== null) reserve.set(k, num(v)!);
    for (const [k, v] of Object.entries(a.h24_volume_usd ?? {})) if (num(v) !== null) vol.set(k, num(v)!);
  }

  await Promise.all(
    mints.map(async (mint) => {
      const m = markets.get(mint) ?? null;
      const a = auth.get(mint);
      const priceUsd = price.get(mint) ?? m?.priceUsd ?? null;
      const liq = reserve.get(mint);
      const liquidityUsd = liq !== undefined && liq > 0 ? liq : m?.liquidityUsd ?? null;
      const change24hPct = change.get(mint) ?? m?.mainPool?.change24hPct ?? null;
      const full = await fullLevel(mint);
      const input: VerdictInput = {
        mint,
        hasMarket: priceUsd !== null && (liquidityUsd ?? 0) > 0,
        priceUsd,
        fdvUsd: m?.fdvUsd,
        liquidityUsd,
        volume24hUsd: vol.get(mint) ?? m?.volume24hUsd,
        change24hPct,
        marketAgeHours: m?.marketAgeHours,
        trades24h: m?.mainPool?.trades24h ?? null,
        mintAuthority: a?.mintAuthority ?? null,
        freezeAuthority: a?.freezeAuthority ?? null,
        coingeckoCoinId: m?.coingeckoCoinId,
        token2022: a?.token2022 ?? null,
      };
      const v = full ?? assess(input);
      const token2022 = a?.token2022 ?? null;
      out.set(mint, {
        token2022,
        traps: trapCodes(token2022Reasons(token2022, isEstablished(input))),
        mint,
        market: m,
        priceUsd,
        change24hPct,
        liquidityUsd,
        mintAuthority: a?.mintAuthority ?? null,
        freezeAuthority: a?.freezeAuthority ?? null,
        level: v.level,
        headline: v.headline,
        levelSource: full ? 'full' : 'lite',
        priceOk: priceOk.has(mint),
      });
    }),
  );
  return out;
}
