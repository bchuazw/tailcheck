import { describe, expect, it } from './expect';
import { assess, headline, isTrustedListing, VerdictInput } from '../src/verdict';

// Real snapshots taken from CoinGecko on-chain data on 2026-12-09.
const BONK: VerdictInput = {
  mint: 'DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263',
  hasMarket: true,
  priceUsd: 0.0000018946,
  fdvUsd: 166_712_000,
  liquidityUsd: 1_306_940,
  volume24hUsd: 533_879,
  change24hPct: -1.9,
  marketAgeHours: 23_880,
  trades24h: { buys: 529, sells: 646, buyers: 228, sellers: 253 },
  holdersCount: 1_015_315,
  top10Pct: 40.97,
  holdersChange7dPct: -0.6,
  mintAuthority: false,
  freezeAuthority: false,
  honeypot: 'unknown',
  devHoldingPct: 0,
  gtScore: 56.6,
  gtVerified: true,
  coingeckoCoinId: 'bonk',
};

const JUP: VerdictInput = {
  mint: 'JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN',
  hasMarket: true,
  priceUsd: 0.1997,
  fdvUsd: 1_369_938_990,
  liquidityUsd: 3_228_610,
  volume24hUsd: 2_247_892,
  change24hPct: -0.13,
  marketAgeHours: 23_884,
  trades24h: { buys: 292, sells: 448, buyers: 94, sellers: 87 },
  holdersCount: 824_795,
  top10Pct: 64.7,
  mintAuthority: false,
  freezeAuthority: false,
  honeypot: 'unknown',
  devHoldingPct: 0,
  gtScore: 89.6,
  gtVerified: true,
  coingeckoCoinId: 'jupiter-exchange-solana',
};

const USDC: VerdictInput = {
  mint: 'EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v',
  hasMarket: true,
  priceUsd: 0.9994,
  fdvUsd: 8_690_524_421,
  liquidityUsd: 299_164_000,
  volume24hUsd: 500_501_167,
  change24hPct: -0.4,
  marketAgeHours: 22.9, // CoinGecko's top pools for USDC happen to be young: must not flag USDC as "new"
  trades24h: { buys: 175, sells: 379, buyers: 6, sellers: 4 },
  holdersCount: 9_682_746,
  top10Pct: 44.1,
  mintAuthority: true,
  freezeAuthority: true,
  honeypot: 'unknown',
  devHoldingPct: null,
  gtScore: 79.2,
  gtVerified: true,
  coingeckoCoinId: 'usd-coin',
};

const WIF: VerdictInput = {
  mint: 'EKpQGSJtjMFqKZ9KQanSqYXRcF8fBopzLHYxdM65zcjm',
  hasMarket: true,
  liquidityUsd: 2_375_600,
  fdvUsd: 117_292_172,
  volume24hUsd: 274_837,
  marketAgeHours: 26_747,
  trades24h: { buys: 673, sells: 1100, buyers: 52, sellers: 57 },
  holdersCount: 264_939,
  top10Pct: 45.1,
  mintAuthority: false,
  freezeAuthority: false,
  honeypot: 'unknown',
  devHoldingPct: 0,
  gtScore: 77.5,
  gtVerified: true,
  coingeckoCoinId: 'dogwifcoin',
};

// A fresh pump.fun token (11 minutes old, $1.4k in the bonding curve).
const FRESH_PUMP: VerdictInput = {
  mint: '5C9eevEUNRrYnv82a9gihVA77qZNAZwnz64qyumUpump',
  hasMarket: true,
  priceUsd: 0.0000019239,
  fdvUsd: 3847,
  liquidityUsd: 1422,
  volume24hUsd: 2500,
  change24hPct: -7,
  marketAgeHours: 0.18,
  trades24h: { buys: 12, sells: 6, buyers: 3, sellers: 3 },
  holdersCount: null,
  top10Pct: null,
  mintAuthority: false,
  freezeAuthority: false,
  honeypot: 'unknown',
  devHoldingPct: 0,
  gtScore: 19.7,
  gtVerified: false,
  coingeckoCoinId: null,
};

// Fixture: the textbook rug setup from the brief.
const RUG: VerdictInput = {
  mint: 'RuGXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX',
  hasMarket: true,
  priceUsd: 0.0001,
  fdvUsd: 100_000,
  liquidityUsd: 20_000,
  volume24hUsd: 50_000,
  marketAgeHours: 2,
  trades24h: { buys: 200, sells: 150, buyers: 120, sellers: 90 },
  holdersCount: 300,
  top10Pct: 80,
  mintAuthority: true,
  freezeAuthority: false,
  honeypot: 'unknown',
  devHoldingPct: 3,
  gtScore: 30,
  gtVerified: false,
  coingeckoCoinId: null,
};

const codes = (i: VerdictInput) => assess(i).reasons.map((r) => r.code);

describe('verdict engine: real tokens', () => {
  it('BONK is lower risk with no red flags', () => {
    const v = assess(BONK);
    expect(v.level).toBe('low');
    expect(v.reasons.some((r) => r.severity === 'bad')).toBe(false);
    expect(v.headline).toMatch(/^Lower risk/);
  });

  it('JUP is lower risk; concentration is a soft note for an established token', () => {
    const v = assess(JUP);
    expect(v.level).toBe('low');
    const top = v.reasons.find((r) => r.code === 'TOP10_CONCENTRATED');
    expect(top?.severity).toBe('warn');
  });

  it('USDC is lower risk: issuer authorities are explained, not red flags; not flagged as new', () => {
    const v = assess(USDC);
    expect(v.level).toBe('low');
    expect(v.reasons.find((r) => r.code === 'MINT_AUTHORITY')?.severity).toBe('warn');
    expect(v.reasons.find((r) => r.code === 'FREEZE_AUTHORITY')?.severity).toBe('warn');
    expect(codes(USDC)).not.toContain('NEW_MARKET');
  });

  it('WIF is lower risk', () => {
    expect(assess(WIF).level).toBe('low');
  });

  it('a minutes-old pump.fun token with $1.4k liquidity is high risk', () => {
    const v = assess(FRESH_PUMP);
    expect(v.level).toBe('high');
    expect(codes(FRESH_PUMP)).toEqual(expect.arrayContaining(['LIQUIDITY_VERY_LOW', 'NEW_MARKET', 'GT_SCORE_LOW']));
  });
});

describe('verdict engine: fixtures', () => {
  it('2-hour-old pool + live mint authority + 80% top-10 is high risk with 3 red flags', () => {
    const v = assess(RUG);
    expect(v.level).toBe('high');
    expect(v.headline).toBe('High risk: 3 red flags');
    expect(v.reasons.filter((r) => r.severity === 'bad').map((r) => r.code).sort()).toEqual(['MINT_AUTHORITY', 'NEW_MARKET', 'TOP10_CONCENTRATED']);
    expect(v.riskScore).toBeGreaterThanOrEqual(60);
  });

  it('a 10-hour-old token with $28k liquidity is not "lower risk"', () => {
    const v = assess({ mint: 'x', hasMarket: true, marketAgeHours: 10, liquidityUsd: 28_000, mintAuthority: false, freezeAuthority: false });
    expect(v.level).toBe('caution');
  });

  it('honeypot always means high risk', () => {
    const v = assess({ ...BONK, honeypot: 'yes' });
    expect(v.level).toBe('high');
    expect(v.reasons[0].code).toBe('HONEYPOT');
  });

  it('no pool / no data means unknown', () => {
    const v = assess({ mint: 'x', hasMarket: false });
    expect(v.level).toBe('unknown');
    expect(v.headline).toMatch(/^Unknown/);
    expect(codes({ mint: 'x', hasMarket: false })).toEqual(['NO_MARKET']);
  });

  it('every reason carries its points and the risk score is their clamped sum', () => {
    for (const i of [BONK, JUP, USDC, WIF, FRESH_PUMP, RUG]) {
      const v = assess(i);
      for (const r of v.reasons) expect(typeof r.points).toBe('number');
      const sum = v.reasons.reduce((s, r) => s + r.points, 0);
      expect(v.riskScore).toBe(Math.max(0, Math.min(100, sum)));
    }
    const rug = assess(RUG);
    expect(rug.reasons.find((r) => r.code === 'MINT_AUTHORITY')?.points).toBe(30);
    expect(assess(BONK).reasons.find((r) => r.code === 'MINT_REVOKED')?.points).toBe(0);
    expect(assess(BONK).reasons.filter((r) => r.severity === 'good').every((r) => r.points <= 0)).toBe(true);
  });

  it('missing data never produces reasons', () => {
    const v = assess({ mint: 'x', hasMarket: true });
    expect(v.reasons).toEqual([]);
    expect(v.level).toBe('low');
  });

  it('live mint authority on an unknown small token is a red flag with a plain explanation', () => {
    const v = assess({ mint: 'x', hasMarket: true, liquidityUsd: 80_000, mintAuthority: true });
    const r = v.reasons.find((x) => x.code === 'MINT_AUTHORITY')!;
    expect(r.severity).toBe('bad');
    expect(r.detail).toBe('The creator can still mint new tokens, which can dilute your holding to zero.');
    expect(v.level).toBe('caution');
  });

  it('live freeze authority on a small token is a red flag', () => {
    expect(assess({ mint: 'x', hasMarket: true, freezeAuthority: true }).reasons[0]).toMatchObject({ code: 'FREEZE_AUTHORITY', severity: 'bad' });
  });

  it('detects dumping: many more sellers than buyers', () => {
    const v = assess({ mint: 'x', hasMarket: true, trades24h: { buys: 40, sells: 160, buyers: 20, sellers: 90 } });
    expect(v.reasons.map((r) => r.code)).toContain('SELL_PRESSURE');
  });

  it('does not call ordinary two-way trading dumping', () => {
    expect(codes(JUP)).not.toContain('SELL_PRESSURE');
  });

  it('developer holdings: 25% is bad, 8% is a warning', () => {
    expect(assess({ mint: 'x', hasMarket: true, devHoldingPct: 25 }).reasons[0]).toMatchObject({ code: 'DEV_HOLDING', severity: 'bad' });
    expect(assess({ mint: 'x', hasMarket: true, devHoldingPct: 8 }).reasons[0]).toMatchObject({ code: 'DEV_HOLDING', severity: 'warn' });
  });

  it('thin liquidity versus valuation is flagged for small markets only', () => {
    expect(codes({ mint: 'x', hasMarket: true, liquidityUsd: 60_000, fdvUsd: 20_000_000 })).toContain('LIQUIDITY_THIN_VS_FDV');
    expect(codes(JUP)).not.toContain('LIQUIDITY_THIN_VS_FDV');
  });

  it('falling holders and price crash are flagged', () => {
    const c = codes({ mint: 'x', hasMarket: true, holdersChange7dPct: -25, change24hPct: -70 });
    expect(c).toEqual(expect.arrayContaining(['HOLDERS_FALLING', 'PRICE_CRASH']));
  });

  it('reasons are ordered bad, warn, good and every reason has a title and one-sentence detail', () => {
    const v = assess(RUG);
    const sev = v.reasons.map((r) => r.severity);
    expect([...sev].sort((a, b) => ['bad', 'warn', 'good'].indexOf(a) - ['bad', 'warn', 'good'].indexOf(b))).toEqual(sev);
    for (const r of [...v.reasons, ...assess(BONK).reasons, ...assess(USDC).reasons]) {
      expect(r.title.length).toBeGreaterThan(3);
      expect(r.detail).toMatch(/\.$/);
    }
  });

  it('riskScore is clamped to 0..100', () => {
    const v = assess({ ...RUG, honeypot: 'yes', freezeAuthority: true, devHoldingPct: 50, liquidityUsd: 100 });
    expect(v.riskScore).toBe(100);
    expect(assess(BONK).riskScore).toBe(0);
  });

  it('headlines never claim certainty', () => {
    expect(headline('low', 0, 0)).toBe('Lower risk: no red flags found');
    expect(headline('caution', 1, 2)).toBe('Caution: 1 red flag, 2 warnings');
    expect(headline('high', 3, 0)).toBe('High risk: 3 red flags');
    expect(headline('high', 0, 4)).toBe('High risk: 4 warning signs');
    for (const l of ['low', 'caution', 'high', 'unknown'] as const) expect(headline(l, 1, 1)).not.toMatch(/safe|guarantee/i);
  });
});

describe('established protocol tokens with planned emissions', () => {
  // SKR snapshot, 2026-12-09: listed + verified, 10 months old, 46k holders, $511k liquidity, mint authority live.
  const SKR: VerdictInput = {
    mint: 'SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3', hasMarket: true, priceUsd: 0.0088, fdvUsd: 88_000_000,
    liquidityUsd: 511_200, volume24hUsd: 104_100, change24hPct: 4.1, marketAgeHours: 323 * 24,
    trades24h: { buys: 956, sells: 990, buyers: 134, sellers: 163 }, holdersCount: 46_211, top10Pct: 61.5,
    holdersChange7dPct: -0.3, mintAuthority: true, freezeAuthority: false, honeypot: 'unknown', devHoldingPct: 0,
    gtScore: 70, gtVerified: true, coingeckoCoinId: 'seeker',
  };
  it('explains mint authority as a warning, not a red flag', () => {
    const v = assess(SKR);
    const r = v.reasons.find((x) => x.code === 'MINT_AUTHORITY');
    expect(r?.severity).toBe('warn');
    expect(v.reasons.filter((x) => x.severity === 'bad').length).toBe(0);
  });
  it('stays "lower risk" when its liquidity dips just under $500k (no flapping alerts)', () => {
    // Live 2026-12-10: $492k liquidity made SKR flip to Caution on three issuer-explained warnings.
    const v = assess({ ...SKR, liquidityUsd: 492_446 });
    expect(v.level).toBe('low');
    expect(v.reasons.some((r) => r.code === 'LIQUIDITY_THIN_VS_FDV')).toBe(false);
  });
  it('still flags an unlisted young token with live minting', () => {
    const v = assess({ ...SKR, coingeckoCoinId: null, gtVerified: false, marketAgeHours: 30, holdersCount: 800 });
    expect(v.reasons.find((x) => x.code === 'MINT_AUTHORITY')?.severity).toBe('bad');
  });
});

describe('fresh launchpad tokens', () => {
  // RUMORS snapshot, 2026-12-09: pump.fun mint, 10.7 h old, $19.6k liquidity, +394% in 24 h, authorities revoked.
  const RUMORS: VerdictInput = {
    mint: 'CV8u678L71xAv21rGRjnaxvXkHsXvsb99w8z1NCNpump', hasMarket: true, priceUsd: 0.00013, fdvUsd: 120_192,
    liquidityUsd: 19_618, volume24hUsd: 2_900_000, change24hPct: 394.1, marketAgeHours: 10.7,
    trades24h: { buys: 9000, sells: 8000, buyers: 2000, sellers: 1500 }, holdersCount: 2511, top10Pct: 25,
    holdersChange7dPct: 83, mintAuthority: false, freezeAuthority: false, honeypot: 'unknown', devHoldingPct: 0,
    gtScore: 71.9, gtVerified: false, coingeckoCoinId: null,
  };
  it('is not "lower risk" just because the authorities are revoked', () => {
    const v = assess(RUMORS);
    expect(v.level === 'caution' || v.level === 'high').toBe(true);
    expect(v.reasons.some((r) => r.code === 'LAUNCHPAD_EARLY')).toBe(true);
    expect(v.reasons.some((r) => r.code === 'PUMPED')).toBe(true);
  });
  it('a 10x day is a red flag', () => {
    expect(assess({ ...RUMORS, change24hPct: 1200 }).reasons.find((r) => r.code === 'PUMPED')?.severity).toBe('bad');
  });
  it('does not apply launchpad rules to old pump.fun graduates', () => {
    expect(assess({ ...RUMORS, marketAgeHours: 60 * 24, change24hPct: 5 }).reasons.some((r) => r.code === 'LAUNCHPAD_EARLY')).toBe(false);
  });
});

describe('several warnings add up', () => {
  it('three warnings are at least caution even when good signals offset the score', () => {
    const v = assess({
      mint: 'h649hRTwuLGWh68BzEq8EZqburVdLoiX8ckRcV3pump', hasMarket: true, priceUsd: 0.000227, fdvUsd: 227_000,
      liquidityUsd: 35_700, volume24hUsd: 950_600, change24hPct: -43.8, marketAgeHours: 6 * 24,
      trades24h: { buys: 3000, sells: 3200, buyers: 900, sellers: 950 }, holdersCount: 4000, top10Pct: 20,
      holdersChange7dPct: 30, mintAuthority: false, freezeAuthority: false, honeypot: 'unknown', devHoldingPct: 0,
      gtScore: 75, gtVerified: false, coingeckoCoinId: null,
    });
    expect(v.reasons.filter((r) => r.severity === 'warn').length >= 3).toBe(true);
    expect(v.level).toBe('caution');
  });
});

describe('calibration (independent review, 2026-12-10)', () => {
  // Bonk 2.0 snapshot: listed, 2.8 years old, $6.2k liquidity, hardly traded.
  const BONK2: VerdictInput = {
    mint: '6yiDKPDbqWLGAEBkDvVg6UNrKsLsPVkLbA1TJo4KCdzP', hasMarket: true, liquidityUsd: 6_187, fdvUsd: 40_000,
    volume24hUsd: 300, marketAgeHours: 24_349, mintAuthority: false, freezeAuthority: false, honeypot: 'unknown',
    coingeckoCoinId: 'bonk-2-0',
  };
  it('a long-dead listed coin with $6k liquidity is never "lower risk"', () => {
    expect(assess(BONK2).level).toBe('caution');
  });
  it('a CoinGecko listing only counts after a week of trading', () => {
    const fresh: VerdictInput = { mint: 'TWOxxxxpump', hasMarket: true, liquidityUsd: 90_000, marketAgeHours: 15, coingeckoCoinId: 'two' };
    expect(isTrustedListing(fresh)).toBe(false);
    expect(assess(fresh).reasons.some((r) => r.code === 'LISTED')).toBe(false);
    expect(isTrustedListing({ ...fresh, marketAgeHours: 8 * 24 })).toBe(true);
    expect(isTrustedListing(BONK)).toBe(true);
    expect(isTrustedListing({ ...BONK, coingeckoCoinId: null })).toBe(false);
  });
  it('real warning signs still add up to caution', () => {
    const v = assess({ mint: 'x', hasMarket: true, liquidityUsd: 80_000, top10Pct: 60, devHoldingPct: 8, change24hPct: -35 });
    expect(v.level).toBe('caution');
  });
});
