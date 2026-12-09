// Token-2022 traps, impostor and exit reasons in the verdict engine, plus their pure helpers.
import { readFileSync } from 'node:fs';
import { floatToRaw, toRaw } from '../src/routes/exit';
import { isSpamName, walletThreats, ParsedTokenAccount } from '../src/routes/wallet';
import { parseMintAccount, parseToken2022, Token2022Info } from '../src/token2022';
import { assess, trapCodes, token2022Reasons, VerdictInput } from '../src/verdict';
import { describe, expect, it } from './expect';

const fx = (name: string) => JSON.parse(readFileSync(new URL(`./fixtures/${name}.json`, import.meta.url), 'utf8'));
const PYUSD = '2b1kV6DkPAnxd5ixfnxCpjxmKwqjjaYmCZfHsFu24GXo';

const NONE: Token2022Info = {
  extensions: [],
  permanentDelegate: null,
  transferFeeBps: null,
  transferFeeMax: null,
  transferHookProgram: null,
  nonTransferable: false,
  defaultFrozen: false,
  metadataUpdateAuthority: null,
  name: null,
  symbol: null,
};

// An ordinary unlisted, mid-sized token with nothing else wrong.
const PLAIN: VerdictInput = {
  mint: 'Fake1111111111111111111111111111111111111111',
  hasMarket: true,
  priceUsd: 0.01,
  fdvUsd: 2_000_000,
  liquidityUsd: 400_000,
  volume24hUsd: 300_000,
  change24hPct: 2,
  marketAgeHours: 60 * 24,
  trades24h: { buys: 400, sells: 380, buyers: 200, sellers: 190 },
  holdersCount: 3000,
  top10Pct: 35,
  mintAuthority: false,
  freezeAuthority: false,
  honeypot: 'unknown',
  devHoldingPct: 0,
  gtScore: 50,
  gtVerified: false,
  coingeckoCoinId: null,
};

const reason = (i: VerdictInput, code: string) => assess(i).reasons.find((r) => r.code === code);

describe('Token-2022 mint parsing (real PYUSD mint account)', () => {
  it('reads the program and every extension', () => {
    const m = parseMintAccount(fx('pyusd_mint'))!;
    expect(m.program).toBe('token2022');
    expect(m.decimals).toBe(6);
    expect(m.mintAuthority).toBe(true);
    const t = m.token2022!;
    expect(t.extensions).toEqual(expect.arrayContaining(['permanentDelegate', 'transferFeeConfig', 'transferHook', 'tokenMetadata', 'metadataPointer']));
    expect(t.permanentDelegate).toBe('2apBGMsS6ti9RyF5TwQTDswXBWskiJP2LD4cUEDqYJjk');
    expect(t.transferFeeBps).toBe(0); // fee config present, fee 0
    expect(t.transferHookProgram).toBeNull(); // hook authority set, but no program
    expect(t.symbol).toBe('PYUSD');
  });
  it('legacy SPL Token mints have no token2022 info', () => {
    const acc = { owner: 'TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA', data: { parsed: { type: 'mint', info: { decimals: 5, mintAuthority: null, freezeAuthority: null } } } };
    expect(parseMintAccount(acc)).toMatchObject({ program: 'token', token2022: null, mintAuthority: false });
  });
  it('picks the higher of the current and scheduled transfer fee and converts the cap', () => {
    const t = parseToken2022({
      decimals: 6,
      extensions: [
        {
          extension: 'transferFeeConfig',
          state: { olderTransferFee: { epoch: 1, maximumFee: 0, transferFeeBasisPoints: 0 }, newerTransferFee: { epoch: 900, maximumFee: 5_000_000, transferFeeBasisPoints: 250 } },
        },
      ],
    });
    expect(t.transferFeeBps).toBe(250);
    expect(t.transferFeeMax).toBe(5);
  });
});

describe('Token-2022 trap reasons', () => {
  it('PYUSD (known issuer): permanent delegate is explained, not a red flag', () => {
    const t = parseMintAccount(fx('pyusd_mint'))!.token2022;
    const v = assess({ ...PLAIN, mint: PYUSD, mintAuthority: true, freezeAuthority: true, coingeckoCoinId: 'paypal-usd', liquidityUsd: 50_000_000, token2022: t });
    const r = v.reasons.find((x) => x.code === 'PERMANENT_DELEGATE')!;
    expect(r.severity).toBe('warn');
    expect(r.points).toBe(6);
    expect(v.level).not.toBe('high');
    expect(v.reasons.some((x) => x.code === 'TRANSFER_FEE' || x.code === 'TRANSFER_HOOK' || x.code === 'METADATA_MUTABLE')).toBe(false);
    expect(trapCodes(token2022Reasons(t, true))).toEqual([]);
  });
  it('an unknown token with a permanent delegate is always high risk', () => {
    const v = assess({ ...PLAIN, token2022: { ...NONE, extensions: ['permanentDelegate'], permanentDelegate: 'Dele1111111111111111111111111111111111111111' } });
    expect(v.level).toBe('high');
    expect(v.reasons[0]).toMatchObject({
      code: 'PERMANENT_DELEGATE',
      severity: 'bad',
      points: 60,
      title: 'Creator can take your tokens',
      detail: "This token has a permanent delegate: its creator can move or burn tokens straight out of any holder's wallet.",
    });
  });
  it('transfer fee: up to 5% is a warning, above is a red flag; the cap is mentioned', () => {
    const fee = (bps: number, max: number | null = null) => ({ ...PLAIN, token2022: { ...NONE, transferFeeBps: bps, transferFeeMax: max } });
    expect(reason(fee(300), 'TRANSFER_FEE')).toMatchObject({ severity: 'warn', points: 10, title: 'Every transfer costs 3%' });
    expect(reason(fee(500), 'TRANSFER_FEE')).toMatchObject({ severity: 'warn', points: 10 });
    expect(reason(fee(1000, 2500), 'TRANSFER_FEE')).toMatchObject({ severity: 'bad', points: 30, title: 'Every transfer costs 10%', detail: /capped at 2.5k tokens/ });
    expect(reason(fee(125), 'TRANSFER_FEE')!.title).toBe('Every transfer costs 1.25%');
    expect(reason(fee(0), 'TRANSFER_FEE')).toBe(undefined);
  });
  it('transfer hook, non-transferable, default-frozen and mutable metadata', () => {
    expect(reason({ ...PLAIN, token2022: { ...NONE, transferHookProgram: 'Hook111111111111111111111111111111111111111' } }, 'TRANSFER_HOOK')).toMatchObject({
      severity: 'warn',
      points: 12,
      title: 'Transfers run custom code',
      detail: /block or tax sells/,
    });
    expect(reason({ ...PLAIN, token2022: { ...NONE, nonTransferable: true } }, 'NON_TRANSFERABLE')).toMatchObject({ severity: 'bad', points: 40, title: "This token can't be transferred or sold" });
    expect(reason({ ...PLAIN, token2022: { ...NONE, defaultFrozen: true } }, 'DEFAULT_FROZEN')).toMatchObject({ severity: 'bad', points: 30, title: 'New holders start frozen' });
    const meta = { ...NONE, metadataUpdateAuthority: 'Upd1111111111111111111111111111111111111111' };
    expect(reason({ ...PLAIN, token2022: meta }, 'METADATA_MUTABLE')).toMatchObject({ severity: 'warn', points: 4, title: 'Name and logo can still be changed' });
    // established tokens: no metadata note
    expect(reason({ ...PLAIN, token2022: meta, liquidityUsd: 5_000_000, coingeckoCoinId: 'x' }, 'METADATA_MUTABLE')).toBe(undefined);
  });
  it('a plain SPL token (no token2022 info) gets none of these reasons', () => {
    const v = assess(PLAIN);
    expect(v.reasons.some((r) => ['PERMANENT_DELEGATE', 'TRANSFER_FEE', 'TRANSFER_HOOK', 'NON_TRANSFERABLE', 'DEFAULT_FROZEN', 'METADATA_MUTABLE'].includes(r.code))).toBe(false);
  });
  it('trapCodes lists the traps but not the metadata note', () => {
    const t = { ...NONE, permanentDelegate: 'D', transferFeeBps: 100, metadataUpdateAuthority: 'U' };
    expect(trapCodes(token2022Reasons(t, false)).sort()).toEqual(['PERMANENT_DELEGATE', 'TRANSFER_FEE']);
  });
});

describe('impostor and exit reasons', () => {
  it('flags a same-ticker copy of a listed coin', () => {
    const v = assess({ ...PLAIN, impostorOf: { symbol: 'bonk', name: 'Bonk' } });
    expect(v.reasons[0]).toMatchObject({
      code: 'IMPOSTOR',
      severity: 'bad',
      points: 35,
      title: 'Not the real $BONK',
      detail: 'CoinGecko lists a different $BONK on Solana (Bonk). This one is a separate token that copies its ticker.',
    });
    expect(v.level).not.toBe('low');
  });
  it('never flags a listed coin as an impostor', () => {
    expect(reason({ ...PLAIN, coingeckoCoinId: 'bonk', impostorOf: { symbol: 'BONK', name: 'Bonk' } }, 'IMPOSTOR')).toBe(undefined);
  });
  it('no sell route is a red flag; a big $100 price impact is a warning', () => {
    expect(reason({ ...PLAIN, exit: { routeFound: false, priceImpactPct: null, inUsd: 100 } }, 'NO_EXIT_ROUTE')).toMatchObject({
      severity: 'bad',
      points: 40,
      title: 'No way to sell right now',
      detail: 'Jupiter found no route to sell this token for SOL.',
    });
    // minutes-old tokens are often not indexed by Jupiter yet: no red flag for them
    expect(reason({ ...PLAIN, marketAgeHours: 0.05, exit: { routeFound: false, priceImpactPct: null, inUsd: 100 } }, 'NO_EXIT_ROUTE')).toBe(undefined);
    expect(reason({ ...PLAIN, marketAgeHours: null, exit: { routeFound: false, priceImpactPct: null, inUsd: 100 } }, 'NO_EXIT_ROUTE')!.points).toBe(40);
    expect(reason({ ...PLAIN, exit: { routeFound: true, priceImpactPct: 14.6, inUsd: 100 } }, 'EXIT_PRICE_IMPACT')).toMatchObject({
      severity: 'warn',
      points: 10,
      title: 'Selling $100 moves the price 15%',
    });
    expect(reason({ ...PLAIN, exit: { routeFound: true, priceImpactPct: 4, inUsd: 100 } }, 'EXIT_PRICE_IMPACT')).toBe(undefined);
  });
});

describe('exit amount helpers', () => {
  it('converts UI amounts to raw units exactly', () => {
    const s = (v: bigint | null) => (v === null ? null : v.toString());
    expect(s(toRaw('1000000', 5))).toBe('100000000000');
    expect(s(toRaw('12.5', 6))).toBe('12500000');
    expect(s(toRaw('0.000001', 6))).toBe('1');
    expect(s(toRaw('0.0000001', 6))).toBeNull(); // more decimals than the token has
    expect(s(toRaw('1e5', 6))).toBeNull();
    expect(s(floatToRaw(100 / 0.5, 5))).toBe('20000000');
    expect(s(floatToRaw(2.5, 6))).toBe('2500000');
    expect(s(floatToRaw(-1, 5))).toBeNull();
  });
});

describe('wallet threat sweep', () => {
  const acct = (over: Partial<ParsedTokenAccount>): ParsedTokenAccount => ({
    account: 'Acc', program: 'token', programId: 'TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA', lamports: 2039280, mint: 'Mint', owner: 'Me', amount: '5', decimals: 0,
    uiAmount: 5, state: 'initialized', isNative: false, closeAuthority: null, extensions: [], delegate: null, delegatedAmount: '0', delegatedUi: 0, ...over,
  });
  it('spots spam names without flagging normal ones', () => {
    expect(isSpamName('Visit bonk-rewards.xyz to claim')).toBe(true);
    expect(isSpamName('$500 USDC', 'Claim at usdc-drop.com')).toBe(true);
    expect(isSpamName('JUP', 'Jupiter')).toBe(false);
    expect(isSpamName('Bonk', 'Bonk')).toBe(false);
    expect(isSpamName(null, null)).toBe(false);
  });
  it('reports delegates, traps, frozen balances and spam', () => {
    const meta = new Map([
      ['M1', { symbol: 'BONK', name: 'Bonk', traps: [], listed: true }],
      ['M2', { symbol: 'TRAP', name: 'Trap', traps: ['PERMANENT_DELEGATE'], listed: false }],
      ['M3', { symbol: 'FRZ', name: 'Frozen', traps: [], listed: false }],
      ['M4', { symbol: 'GIFT', name: 'Visit gift-sol.app', traps: [], listed: false }],
    ]);
    const t = walletThreats(
      [
        acct({ account: 'A1', mint: 'M1', delegate: 'Spender', delegatedAmount: '1000000', delegatedUi: 1_000_000 }),
        acct({ account: 'A2', mint: 'M2' }),
        acct({ account: 'A3', mint: 'M3', state: 'frozen' }),
        acct({ account: 'A4', mint: 'M4' }),
      ],
      meta,
    );
    expect(t.map((x) => x.kind)).toEqual(['delegate', 'trap', 'frozen', 'spam']);
    expect(t[0]).toMatchObject({ account: 'A1', mint: 'M1', symbol: 'BONK', delegate: 'Spender', delegatedAmount: 1_000_000, detail: /Someone can still spend up to 1M of your \$BONK/ });
  });
});
