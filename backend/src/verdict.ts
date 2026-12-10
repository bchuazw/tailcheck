// Tailcheck verdict engine: turns CoinGecko on-chain data into a plain-language, evidence-based
// risk verdict. Pure functions only (no I/O) so it is easy to unit-test.
//
// Design rules:
// - Every reason is backed by a specific data point and explained in one sentence a non-trader gets.
// - Missing data never counts against a token; it simply produces no reason (and "unknown" when
//   there is no market at all).
// - We never claim certainty: "Lower risk", never "safe".

import type { Token2022Info } from './token2022';

export type Severity = 'good' | 'warn' | 'bad';
export type Level = 'low' | 'caution' | 'high' | 'unknown';

export interface Reason {
  code: string;
  severity: Severity;
  title: string;
  detail: string;
  /** Points this reason added to the risk score (negative for good signs, 0 when none). */
  points: number;
}

export interface Verdict {
  level: Level;
  riskScore: number;
  headline: string;
  reasons: Reason[];
}

export interface Trades {
  buys: number;
  sells: number;
  buyers: number;
  sellers: number;
}

export interface VerdictInput {
  mint: string;
  /** True when at least one trading pool / price exists. */
  hasMarket: boolean;
  priceUsd?: number | null;
  fdvUsd?: number | null;
  liquidityUsd?: number | null;
  volume24hUsd?: number | null;
  change24hPct?: number | null;
  /** Age of the oldest known pool (how long the token has been trading). */
  marketAgeHours?: number | null;
  trades24h?: Trades | null;
  holdersCount?: number | null;
  top10Pct?: number | null;
  holdersChange7dPct?: number | null;
  mintAuthority?: boolean | null;
  freezeAuthority?: boolean | null;
  honeypot?: 'yes' | 'no' | 'unknown' | null;
  devHoldingPct?: number | null;
  gtScore?: number | null;
  gtVerified?: boolean | null;
  coingeckoCoinId?: string | null;
  /** Token-2022 mint extensions (null / absent for SPL Token mints or when the mint was not read). */
  token2022?: Token2022Info | null;
  /** A CoinGecko-listed Solana coin with the same ticker but a different mint. */
  impostorOf?: { symbol: string; name: string } | null;
  /** Jupiter quote to sell about `inUsd` of the token for SOL (absent when not checked / timed out). */
  exit?: { routeFound: boolean; priceImpactPct: number | null; inUsd: number } | null;
}

/** Thresholds in one place so they are easy to review (also rendered in API.md). */
export const T = {
  liquidityVeryLow: 5_000,
  liquidityLow: 50_000,
  lowerRiskMinLiquidity: 25_000, // never "Lower risk" below this much liquidity
  listedTrustHours: 7 * 24, // a CoinGecko listing counts as a trust signal after a week of trading
  liquidityDeep: 1_000_000,
  thinVsFdvRatio: 0.02, // liquidity < 2% of FDV ...
  thinVsFdvMaxLiquidity: 500_000, // ... only flagged for small markets
  newPoolBadHours: 6,
  youngPoolHours: 24,
  newPoolWarnHours: 72,
  matureMarketHours: 180 * 24,
  ageIrrelevantHolders: 50_000,
  top10Bad: 80,
  top10Warn: 50,
  top10Good: 30,
  devBad: 20,
  devWarn: 5,
  sellPressureMinTrades: 30,
  sellPressureTxRatio: 2,
  sellPressureSellerRatio: 1.5,
  crashBad: -50,
  crashWarn: -30,
  lowVolume: 1_000,
  lowTrades: 10,
  fewHolders: 100,
  manyHolders: 10_000,
  holdersFalling: -10,
  holdersGrowing: 10,
  transferFeeBadBps: 500, // transfer fees above 5% are a red flag
  exitImpactWarn: 10, // % price impact of a $100 sell
  exitIndexHours: 1, // "no route" is ignored for markets younger than this (Jupiter indexing lag)
  pumpedWarn: 200,
  pumpedBad: 1000,
  launchpadEarlyHours: 7 * 24,
  gtLow: 25,
  gtHigh: 70,
  highScore: 60,
  cautionScore: 25,
} as const;

/** Points added to the risk score per reason (good reasons subtract). */
const POINTS: Record<string, number> = {
  HONEYPOT: 60,
  MINT_AUTHORITY: 30,
  MINT_AUTHORITY_ISSUER: 6,
  FREEZE_AUTHORITY: 30,
  FREEZE_AUTHORITY_ISSUER: 6,
  LIQUIDITY_VERY_LOW: 25,
  LIQUIDITY_LOW: 12,
  LIQUIDITY_THIN_VS_FDV: 10,
  NEW_MARKET_BAD: 20,
  NEW_MARKET_YOUNG: 15,
  NEW_MARKET_WARN: 8,
  TOP10_BAD: 25,
  TOP10_WARN: 10,
  TOP10_WARN_ESTABLISHED: 4,
  DEV_HOLDING_BAD: 25,
  DEV_HOLDING_WARN: 10,
  SELL_PRESSURE: 12,
  PRICE_CRASH_BAD: 20,
  PRICE_CRASH_WARN: 8,
  LOW_ACTIVITY: 8,
  PUMPED_WARN: 12,
  PUMPED_BAD: 20,
  LAUNCHPAD_EARLY: 12,
  FEW_HOLDERS: 10,
  HOLDERS_FALLING: 10,
  GT_SCORE_LOW: 10,
  NO_MARKET: 0,
  PERMANENT_DELEGATE: 60,
  PERMANENT_DELEGATE_ISSUER: 6,
  TRANSFER_FEE_WARN: 10,
  TRANSFER_FEE_BAD: 30,
  TRANSFER_HOOK: 12,
  NON_TRANSFERABLE: 40,
  DEFAULT_FROZEN: 30,
  METADATA_MUTABLE: 4,
  IMPOSTOR: 35,
  NO_EXIT_ROUTE: 40,
  EXIT_PRICE_IMPACT: 10,
  // good: the absence of a red flag (revoked authorities, no honeypot) is shown to the user but
  // does not lower the score; only positive evidence (depth, age, breadth, listing) does.
  MINT_REVOKED: 0,
  FREEZE_REVOKED: 0,
  HONEYPOT_NO: 0,
  LIQUIDITY_DEEP: -5,
  MATURE_MARKET: -5,
  HOLDERS_SPREAD: -3,
  MANY_HOLDERS: -3,
  HOLDERS_GROWING: -2,
  GT_SCORE_HIGH: -5,
  LISTED: -5,
};

/**
 * Tokens whose issuer intentionally keeps mint/freeze authority (regulated stablecoins, liquid
 * staking tokens whose supply is controlled by an on-chain program). For these the authority
 * flags are explained, not treated as red flags.
 */
export const KNOWN_ISSUER_MINTS = new Set<string>([
  'EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v', // USDC (Circle)
  'Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB', // USDT (Tether)
  '2b1kV6DkPAnxd5ixfnxCpjxmKwqjjaYmCZfHsFu24GXo', // PYUSD (Paxos)
  '2u1tszSeqZ3qBWF3uNGPFc8TzMk2tdiwknnRMWGWjGWH', // USDG (Paxos)
  'HzwqbKZw8HxMN6bF2yFZNrht3c2iXXzpKcFu7uBEDKtr', // EURC (Circle)
  'mSoLzYCxHdYgdzU16g5QSh3i5K3z3KZK7ytfqcJm7So', // mSOL (Marinade stake pool)
  'J1toso1uCk3RLmjorhTtrVwY9HJ7X8V9yYac6Y7kGCPn', // JitoSOL (stake pool)
  'bSo13r4TkiE4KumL71LsHTPpL2euBYLFx6h9HP3piy1', // bSOL (stake pool)
  'jupSoLaHXQiZZTSfEWMTRRgpnyFm8f6sZdosWBjx93v', // jupSOL (stake pool)
  '5oVNBeEEQvYi1cX3ir8Dx5n1P7pdxydbGF2X4TxVusJm', // INF (Sanctum)
  'cbbtcf3aa214zXHbiAZQwf4122FBYbraNdFqgw4iMij', // cbBTC (Coinbase)
]);

export function fmtUsd(n: number): string {
  const a = Math.abs(n);
  if (a >= 1e9) return `$${(n / 1e9).toFixed(1)}B`;
  if (a >= 1e6) return `$${(n / 1e6).toFixed(1)}M`;
  if (a >= 1e3) return `$${(n / 1e3).toFixed(1)}k`;
  if (a >= 1) return `$${n.toFixed(0)}`;
  return `$${n.toFixed(2)}`;
}

function fmtPct(n: number, digits = 0): string {
  return `${n.toFixed(digits)}%`;
}

function fmtAge(hours: number): string {
  if (hours < 1) return `${Math.max(1, Math.round(hours * 60))} minutes`;
  if (hours < 48) return `${Math.round(hours)} hour${Math.round(hours) === 1 ? '' : 's'}`;
  return `${Math.round(hours / 24)} days`;
}

const isNum = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v);

/** "Established": issuer known, or listed on CoinGecko / GT-verified with deep liquidity. */
export function isEstablished(i: VerdictInput): boolean {
  if (KNOWN_ISSUER_MINTS.has(i.mint)) return true;
  const deep = isNum(i.liquidityUsd) && i.liquidityUsd >= T.liquidityDeep;
  if (deep && (!!i.coingeckoCoinId || i.gtVerified === true)) return true;
  // A CoinGecko-listed, verified project with a long, broad market (e.g. a protocol token with
  // planned emissions such as SKR) is also established even when its pools are shallower.
  const listedAndVerified = !!i.coingeckoCoinId && i.gtVerified === true;
  const broad = isNum(i.holdersCount) && i.holdersCount >= 10_000;
  const mature = isNum(i.marketAgeHours) && i.marketAgeHours >= 90 * 24;
  const liquid = isNum(i.liquidityUsd) && i.liquidityUsd >= 100_000;
  return listedAndVerified && broad && mature && liquid;
}

/**
 * A CoinGecko listing that is worth trusting: an established token, or a listed coin that has been
 * trading for at least a week. Brand-new listings (CoinGecko tracks some launchpad tokens within
 * hours) are not treated as "the real one" or as a good sign yet.
 */
export function isTrustedListing(i: VerdictInput): boolean {
  if (!i.coingeckoCoinId) return false;
  if (isEstablished(i)) return true;
  return isNum(i.marketAgeHours) && i.marketAgeHours >= T.listedTrustHours;
}

/** Warnings that only explain an issuer's known powers on an established token (not real warning signs). */
function isSoftWarning(r: Reason): boolean {
  if (r.severity !== 'warn') return false;
  if (r.code === 'MINT_AUTHORITY' || r.code === 'FREEZE_AUTHORITY' || r.code === 'PERMANENT_DELEGATE') return true; // 'warn' only when issuer-explained
  return r.code === 'TOP10_CONCENTRATED' && r.points === POINTS.TOP10_WARN_ESTABLISHED;
}

const fmtBps = (bps: number) => `${Number((bps / 100).toFixed(2))}%`;

function fmtAmount(n: number): string {
  if (n >= 1e6) return `${Number((n / 1e6).toPrecision(3))}M`;
  if (n >= 1e3) return `${Number((n / 1e3).toPrecision(3))}k`;
  return `${Number(n.toPrecision(3))}`;
}

/**
 * Reasons from Token-2022 mint extensions. Shared by the full check and the lite (watch / wallet)
 * verdicts. `established` softens the permanent-delegate flag the same way issuer authorities are.
 */
export function token2022Reasons(t: Token2022Info | null | undefined, established: boolean): Reason[] {
  const out: Reason[] = [];
  if (!t) return out;
  const add = (code: string, severity: Severity, title: string, detail: string, pointsKey = code) =>
    out.push({ code, severity, title, detail, points: POINTS[pointsKey] ?? 0 });
  if (t.permanentDelegate) {
    if (established) {
      add(
        'PERMANENT_DELEGATE',
        'warn',
        'Issuer can move or burn tokens',
        "The issuer keeps a permanent delegate that can move or burn tokens in any holder's wallet, which regulated issuers keep for legal recovery.",
        'PERMANENT_DELEGATE_ISSUER',
      );
    } else {
      add('PERMANENT_DELEGATE', 'bad', 'Creator can take your tokens', "This token has a permanent delegate: its creator can move or burn tokens straight out of any holder's wallet.");
    }
  }
  if (t.nonTransferable) {
    add('NON_TRANSFERABLE', 'bad', "This token can't be transferred or sold", 'The token is marked non-transferable on chain, so once you hold it you cannot send or sell it.');
  }
  if (t.defaultFrozen) {
    add('DEFAULT_FROZEN', 'bad', 'New holders start frozen', "Every new holder's tokens start frozen until the creator unfreezes them, so you may be unable to sell what you buy.");
  }
  if (t.transferFeeBps !== null && t.transferFeeBps > 0) {
    const bad = t.transferFeeBps > T.transferFeeBadBps;
    const cap = t.transferFeeMax !== null ? ` (capped at ${fmtAmount(t.transferFeeMax)} tokens per transfer)` : '';
    add(
      'TRANSFER_FEE',
      bad ? 'bad' : 'warn',
      `Every transfer costs ${fmtBps(t.transferFeeBps)}`,
      `The token takes a ${fmtBps(t.transferFeeBps)} fee on every transfer${cap}, including when you buy and sell, and the creator can change it.`,
      bad ? 'TRANSFER_FEE_BAD' : 'TRANSFER_FEE_WARN',
    );
  }
  if (t.transferHookProgram) {
    add('TRANSFER_HOOK', 'warn', 'Transfers run custom code', "Every transfer runs the creator's own program, which can block or tax sells.");
  }
  if (t.metadataUpdateAuthority && !established) {
    add('METADATA_MUTABLE', 'warn', 'Name and logo can still be changed', 'The creator can still change the token name, ticker and logo, a trick used to impersonate other tokens.');
  }
  return out;
}

/** Token-2022 trap codes for wallet rows (the issuer-explained delegate and metadata are not traps). */
export function trapCodes(reasons: Reason[]): string[] {
  const traps = new Set(['PERMANENT_DELEGATE', 'NON_TRANSFERABLE', 'DEFAULT_FROZEN', 'TRANSFER_FEE', 'TRANSFER_HOOK']);
  return reasons.filter((r) => traps.has(r.code) && !(r.code === 'PERMANENT_DELEGATE' && r.severity !== 'bad')).map((r) => r.code);
}

export function assess(i: VerdictInput): Verdict {
  const reasons: Reason[] = [];
  let score = 0;
  const add = (code: string, severity: Severity, title: string, detail: string, pointsKey = code) => {
    const points = POINTS[pointsKey] ?? 0;
    reasons.push({ code, severity, title, detail, points });
    score += points;
  };
  const established = isEstablished(i);
  const knownIssuer = KNOWN_ISSUER_MINTS.has(i.mint);

  // --- Contract-level powers -------------------------------------------------------------
  if (i.honeypot === 'yes') {
    add('HONEYPOT', 'bad', 'You may not be able to sell', "CoinGecko's honeypot check flags this token: buyers may be blocked from selling it.");
  } else if (i.honeypot === 'no') {
    add('HONEYPOT_NO', 'good', 'Selling looks possible', "CoinGecko's honeypot check did not find anything that blocks selling.");
  }

  if (i.mintAuthority === true) {
    if (established) {
      add(
        'MINT_AUTHORITY',
        'warn',
        'Issuer can create more tokens',
        knownIssuer
          ? 'The issuer keeps the power to create new tokens, which is normal for stablecoins and staking tokens but means supply is not fixed.'
          : 'Someone can still create new tokens; for a large, established token this is often intentional, but it means supply is not fixed.',
        'MINT_AUTHORITY_ISSUER',
      );
    } else {
      add('MINT_AUTHORITY', 'bad', 'Creator can print more tokens', 'The creator can still mint new tokens, which can dilute your holding to zero.');
    }
  } else if (i.mintAuthority === false) {
    add('MINT_REVOKED', 'good', 'Supply is fixed', 'Nobody can create new tokens, so your share cannot be diluted by surprise minting.');
  }

  if (i.freezeAuthority === true) {
    if (established) {
      add(
        'FREEZE_AUTHORITY',
        'warn',
        'Issuer can freeze accounts',
        knownIssuer
          ? 'The issuer can freeze any holder\'s tokens, which regulated stablecoins keep for legal reasons.'
          : 'Someone can freeze holders\' tokens; established projects sometimes keep this power, but it can lock your tokens.',
        'FREEZE_AUTHORITY_ISSUER',
      );
    } else {
      add('FREEZE_AUTHORITY', 'bad', 'Creator can freeze your tokens', 'The creator can freeze your tokens at any time so you can no longer sell or move them.');
    }
  } else if (i.freezeAuthority === false) {
    add('FREEZE_REVOKED', 'good', 'Tokens cannot be frozen', 'Nobody has the power to freeze your tokens in your wallet.');
  }

  // --- Token-2022 extensions -------------------------------------------------------------
  const t22 = token2022Reasons(i.token2022, established);
  for (const r of t22) {
    reasons.push(r);
    score += r.points;
  }
  const delegateTrap = t22.some((r) => r.code === 'PERMANENT_DELEGATE' && r.severity === 'bad');

  // --- Impostor ----------------------------------------------------------------------------
  if (i.impostorOf && !i.coingeckoCoinId) {
    const sym = i.impostorOf.symbol.toUpperCase();
    add('IMPOSTOR', 'bad', `Not the real $${sym}`, `CoinGecko lists a different $${sym} on Solana (${i.impostorOf.name}). This one is a separate token that copies its ticker.`);
  }

  // --- Can I sell? (Jupiter quote) -----------------------------------------------------------
  if (i.exit) {
    // Jupiter needs a few minutes to index brand-new launchpad tokens, so "no route" on a market
    // younger than an hour is not evidence of a trap (the `exit` object still says routeFound false).
    const tooNewToJudge = isNum(i.marketAgeHours) && i.marketAgeHours < T.exitIndexHours;
    if (!i.exit.routeFound && !tooNewToJudge) {
      add('NO_EXIT_ROUTE', 'bad', 'No way to sell right now', 'Jupiter found no route to sell this token for SOL.');
    } else if (isNum(i.exit.priceImpactPct) && i.exit.priceImpactPct > T.exitImpactWarn) {
      const usd = fmtUsd(i.exit.inUsd);
      add(
        'EXIT_PRICE_IMPACT',
        'warn',
        `Selling ${usd} moves the price ${fmtPct(i.exit.priceImpactPct)}`,
        `Jupiter's best route to sell ${usd} of this token for SOL has a ${fmtPct(i.exit.priceImpactPct)} price impact, so you would get much less than the market price.`,
      );
    }
  }

  // --- Market depth ------------------------------------------------------------------------
  if (!i.hasMarket) {
    add('NO_MARKET', 'warn', 'No trading pool found', 'CoinGecko found no active trading pool for this token, so there may be no way to sell it.');
  }

  if (isNum(i.liquidityUsd) && i.hasMarket) {
    const L = i.liquidityUsd;
    if (L < T.liquidityVeryLow) {
      add('LIQUIDITY_VERY_LOW', 'bad', 'Almost no liquidity', `Only ${fmtUsd(L)} is available to trade against, so even a small sale can crash the price.`);
    } else if (L < T.liquidityLow) {
      add('LIQUIDITY_LOW', 'warn', 'Low liquidity', `Only ${fmtUsd(L)} is available to trade against, so prices can swing hard when people buy or sell.`);
    } else if (L >= T.liquidityDeep) {
      add('LIQUIDITY_DEEP', 'good', 'Deep liquidity', `${fmtUsd(L)} is available to trade against, so normal-sized trades barely move the price.`);
    }
    // Established tokens (deep, broad, long-running markets) are judged on those instead.
    if (!established && isNum(i.fdvUsd) && i.fdvUsd > 0 && L < T.thinVsFdvMaxLiquidity && L >= T.liquidityVeryLow && L / i.fdvUsd < T.thinVsFdvRatio) {
      add(
        'LIQUIDITY_THIN_VS_FDV',
        'warn',
        'Valuation far above liquidity',
        `The token is valued at ${fmtUsd(i.fdvUsd)} but only ${fmtUsd(L)} can actually be traded, so the price is easy to push around.`,
      );
    }
  }

  // --- Age -----------------------------------------------------------------------------------
  // Pool age is only a proxy for token age: a widely held token (or a known issuer) that shows up
  // with a fresh top pool is not a new token, so the "new" flags are skipped for those.
  const widelyHeld = knownIssuer || (isNum(i.holdersCount) && i.holdersCount >= T.ageIrrelevantHolders);
  if (isNum(i.marketAgeHours)) {
    const h = i.marketAgeHours;
    if (widelyHeld && h < T.newPoolWarnHours) {
      // no age reason
    } else if (h < T.newPoolBadHours) {
      add('NEW_MARKET', 'bad', 'Brand-new token', `Trading started only ${fmtAge(h)} ago; most rug pulls happen in the first hours.`, 'NEW_MARKET_BAD');
    } else if (h < T.youngPoolHours) {
      add('NEW_MARKET', 'warn', 'Very young token', `Trading started only ${fmtAge(h)} ago, so there is almost no track record to judge it by.`, 'NEW_MARKET_YOUNG');
    } else if (h < T.newPoolWarnHours) {
      add('NEW_MARKET', 'warn', 'Young token', `Trading started ${fmtAge(h)} ago, so there is little track record to judge it by.`, 'NEW_MARKET_WARN');
    } else if (h >= T.matureMarketHours) {
      add('MATURE_MARKET', 'good', 'Long trading history', `This token has been trading for ${fmtAge(h)}.`);
    }
  }

  // --- Launchpad and hype ----------------------------------------------------------------------
  // Launchpad tokens (pump.fun "...pump", LetsBonk "...bonk" vanity mints) revoke mint and freeze
  // authority by design, so those checks always pass for them; what matters is how new they are.
  const launchpad = /(pump|bonk)$/.test(i.mint);
  if (!established && launchpad && isNum(i.marketAgeHours) && i.marketAgeHours < T.launchpadEarlyHours) {
    add(
      'LAUNCHPAD_EARLY',
      'warn',
      'Fresh launchpad token',
      `Launched on a meme-coin launchpad ${fmtAge(i.marketAgeHours)} ago. Most of these tokens lose most of their value within days, even when the basic safety checks pass.`,
    );
  }
  if (!established && isNum(i.change24hPct) && i.change24hPct >= T.pumpedWarn) {
    const big = i.change24hPct >= T.pumpedBad;
    add(
      'PUMPED',
      big ? 'bad' : 'warn',
      `Already up ${fmtPct(i.change24hPct)} today`,
      'Buying right after a spike usually means buying from early holders who are taking profit, and moves this big often reverse fast.',
      big ? 'PUMPED_BAD' : 'PUMPED_WARN',
    );
  }

  // --- Holders -----------------------------------------------------------------------------
  if (isNum(i.top10Pct)) {
    const p = i.top10Pct;
    if (p >= T.top10Bad) {
      add('TOP10_CONCENTRATED', 'bad', 'A few wallets own almost everything', `The top 10 wallets hold ${fmtPct(p)} of the supply and could crash the price by selling.`, 'TOP10_BAD');
    } else if (p >= T.top10Warn) {
      if (established) {
        add(
          'TOP10_CONCENTRATED',
          'warn',
          'Supply is concentrated',
          `The top 10 wallets hold ${fmtPct(p)} of the supply; for established tokens these are often exchanges or treasuries, but big holders can still move the price.`,
          'TOP10_WARN_ESTABLISHED',
        );
      } else {
        add('TOP10_CONCENTRATED', 'warn', 'Supply is concentrated', `The top 10 wallets hold ${fmtPct(p)} of the supply, so a few sellers could move the price a lot.`, 'TOP10_WARN');
      }
    } else if (p < T.top10Good) {
      add('HOLDERS_SPREAD', 'good', 'Ownership is spread out', `The top 10 wallets hold only ${fmtPct(p)} of the supply.`);
    }
  }

  if (isNum(i.devHoldingPct)) {
    const d = i.devHoldingPct;
    if (d >= T.devBad) {
      add('DEV_HOLDING', 'bad', 'Creator holds a large stake', `The creator's wallet holds ${fmtPct(d, 1)} of the supply and could dump it on buyers.`, 'DEV_HOLDING_BAD');
    } else if (d >= T.devWarn) {
      add('DEV_HOLDING', 'warn', 'Creator still holds tokens', `The creator's wallet holds ${fmtPct(d, 1)} of the supply, which they could sell at any time.`, 'DEV_HOLDING_WARN');
    }
  }

  if (isNum(i.holdersCount)) {
    if (i.holdersCount < T.fewHolders) {
      add('FEW_HOLDERS', 'warn', 'Very few holders', `Only ${i.holdersCount} wallets hold this token, so there are few buyers if you want to sell.`);
    } else if (i.holdersCount >= T.manyHolders) {
      add('MANY_HOLDERS', 'good', 'Widely held', `${i.holdersCount.toLocaleString('en-US')} wallets hold this token.`);
    }
  }

  if (isNum(i.holdersChange7dPct)) {
    const c = i.holdersChange7dPct;
    if (c <= T.holdersFalling) {
      add('HOLDERS_FALLING', 'warn', 'Holders are leaving', `The number of holders fell ${fmtPct(Math.abs(c), 1)} over the last 7 days.`);
    } else if (c >= T.holdersGrowing) {
      add('HOLDERS_GROWING', 'good', 'Holders are growing', `The number of holders grew ${fmtPct(c, 1)} over the last 7 days.`);
    }
  }

  // --- Trading behaviour --------------------------------------------------------------------
  const t = i.trades24h;
  if (t && i.hasMarket) {
    const total = t.buys + t.sells;
    if (
      total >= T.sellPressureMinTrades &&
      t.sells >= T.sellPressureTxRatio * Math.max(1, t.buys) &&
      t.sellers >= T.sellPressureSellerRatio * Math.max(1, t.buyers)
    ) {
      add('SELL_PRESSURE', 'warn', 'More sellers than buyers', `In the last 24 hours ${t.sellers} wallets sold versus ${t.buyers} that bought, which can mean holders are heading for the exit.`);
    }
  }

  if (isNum(i.change24hPct) && i.hasMarket) {
    const c = i.change24hPct;
    if (c <= T.crashBad) {
      add('PRICE_CRASH', 'bad', 'Price crashed today', `The price fell ${fmtPct(Math.abs(c))} in the last 24 hours.`, 'PRICE_CRASH_BAD');
    } else if (c <= T.crashWarn) {
      add('PRICE_CRASH', 'warn', 'Big price drop today', `The price fell ${fmtPct(Math.abs(c))} in the last 24 hours.`, 'PRICE_CRASH_WARN');
    }
  }

  if (i.hasMarket) {
    const lowVol = isNum(i.volume24hUsd) && i.volume24hUsd < T.lowVolume;
    const lowTrades = t ? t.buys + t.sells < T.lowTrades : false;
    if (lowVol || lowTrades) {
      add(
        'LOW_ACTIVITY',
        'warn',
        'Hardly any trading',
        lowVol && isNum(i.volume24hUsd)
          ? `Only ${fmtUsd(i.volume24hUsd)} was traded in the last 24 hours, so it may be hard to sell at a fair price.`
          : `Only ${t ? t.buys + t.sells : 0} trades happened in the last 24 hours, so it may be hard to sell at a fair price.`,
      );
    }
  }

  // --- CoinGecko signals -------------------------------------------------------------------
  if (isNum(i.gtScore)) {
    if (i.gtScore < T.gtLow) {
      add('GT_SCORE_LOW', 'warn', 'Low CoinGecko trust score', `GeckoTerminal's trust score is ${Math.round(i.gtScore)}/100, based on its liquidity, trading, age, info and holders.`);
    } else if (i.gtScore >= T.gtHigh) {
      add('GT_SCORE_HIGH', 'good', 'High CoinGecko trust score', `GeckoTerminal's trust score is ${Math.round(i.gtScore)}/100.`);
    }
  }
  const trustedListing = isTrustedListing(i);
  if (trustedListing || (!i.coingeckoCoinId && i.gtVerified === true)) {
    add(
      'LISTED',
      'good',
      trustedListing ? 'Listed on CoinGecko' : 'Verified on GeckoTerminal',
      trustedListing
        ? 'CoinGecko tracks this token as a listed coin, and it has an established trading history.'
        : "The token's info has been verified on GeckoTerminal.",
    );
  }

  // --- Level, score, headline -----------------------------------------------------------------
  const order: Record<Severity, number> = { bad: 0, warn: 1, good: 2 };
  reasons.sort((a, b) => order[a.severity] - order[b.severity]);
  const bad = reasons.filter((r) => r.severity === 'bad').length;
  const warn = reasons.filter((r) => r.severity === 'warn').length;
  const hardWarn = reasons.filter((r) => r.severity === 'warn' && !isSoftWarning(r)).length;
  const riskScore = Math.max(0, Math.min(100, Math.round(score)));

  let level: Level;
  if (i.honeypot === 'yes' || delegateTrap) level = 'high';
  else if (!i.hasMarket) level = 'unknown';
  else if (bad >= 2 || riskScore >= T.highScore) level = 'high';
  else if (bad === 1 || riskScore >= T.cautionScore || hardWarn >= 3) level = 'caution';
  else if (isNum(i.liquidityUsd) && i.liquidityUsd < T.lowerRiskMinLiquidity) level = 'caution'; // too thin to call lower risk
  else level = 'low';

  return { level, riskScore, headline: headline(level, bad, warn), reasons };
}

const plural = (n: number, one: string, many: string) => `${n} ${n === 1 ? one : many}`;

export function headline(level: Level, bad: number, warn: number): string {
  switch (level) {
    case 'high':
      return bad > 0 ? `High risk: ${plural(bad, 'red flag', 'red flags')}` : `High risk: ${plural(warn, 'warning sign', 'warning signs')}`;
    case 'caution':
      if (bad > 0 && warn > 0) return `Caution: ${plural(bad, 'red flag', 'red flags')}, ${plural(warn, 'warning', 'warnings')}`;
      if (bad > 0) return `Caution: ${plural(bad, 'red flag', 'red flags')}`;
      return `Caution: ${plural(warn, 'warning sign', 'warning signs')}`;
    case 'low':
      return warn > 0 ? `Lower risk: no red flags, ${plural(warn, 'thing', 'things')} to note` : 'Lower risk: no red flags found';
    default:
      return bad > 0 ? `Unknown: no trading data, ${plural(bad, 'red flag', 'red flags')}` : 'Unknown: not enough data to judge';
  }
}
