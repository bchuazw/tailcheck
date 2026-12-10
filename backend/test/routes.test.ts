import { generateKeyPairSync, sign as edSign } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { getAddressDecoder, getBase64Encoder, getCompiledTransactionMessageDecoder, getTransactionDecoder } from '@solana/kit';
import { clearCache } from '../src/cache';
import { handle } from '../src/index';
import { SIWS_DOMAIN } from '../src/routes/siws';
import { beforeEach, describe, expect, it } from './expect';

const fx = (name: string) => JSON.parse(readFileSync(new URL(`./fixtures/${name}.json`, import.meta.url), 'utf8'));
const BONK = 'DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263';
const OWNER = '9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM';
const STRANGER = 'JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN';
const DUST_MINT = '4NS4nxNunN7KJ1oe2PRCnh1KbBBut2fTqYHqU7Gtpump';
const EMPTY = 'ebJUXievtPC8zSSsEPgWUdBJj16gsp47WJHYcosU5o9';
const DUST = 'mDXxmJ4XR3EPsuFbyVLzir7YVCgsBoxii3ACQWbuUa3';
const BIG = 'pu1ipAaPj7HSbTQPdXdKG9hpcwDkH6Ub7o9rhHAAvqo';
const T22_EMPTY = '1YukAxo5AycHTrGApBbHyfzSysboifD4YBtGGwwTStU';
const FOREIGN = 'TB5FCqbNsnuLQgEjUuPaT9qtVPTT4U1A8rvi7qzEj2M';
const TOKEN = 'TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA';
const TOKEN22 = 'TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb';
const SECRET = 'test-secret-key-should-never-leak';
const env = { COINGECKO_API_KEY: SECRET, ATTRIBUTION_UTM: 'tailcheck' };

function tokenAccount(owner: string, mint: string, amount: string, decimals: number, program = TOKEN, extra: Record<string, unknown> = {}) {
  return {
    lamports: 2039280,
    owner: program,
    executable: false,
    data: {
      program: program === TOKEN ? 'spl-token' : 'spl-token-2022',
      parsed: {
        type: 'account',
        info: {
          mint,
          owner,
          state: 'initialized',
          isNative: false,
          tokenAmount: { amount, decimals, uiAmount: Number(amount) / 10 ** decimals, uiAmountString: String(Number(amount) / 10 ** decimals) },
          ...extra,
        },
      },
    },
  };
}

function mintAccount(program: string, info: Record<string, unknown> = {}) {
  return {
    lamports: 1461600,
    owner: program,
    executable: false,
    data: {
      program: program === TOKEN ? 'spl-token' : 'spl-token-2022',
      parsed: { type: 'mint', info: { decimals: 6, isInitialized: true, mintAuthority: null, freezeAuthority: null, supply: '1000000000000', ...info } },
    },
  };
}

const addr = (n: number) => getAddressDecoder().decode(new Uint8Array(32).fill(n));
// Extra tokens CoinGecko "knows" (clones of the BONK market data with another mint / symbol, unlisted).
const FAKE_BONK = addr(101); // copies the $BONK ticker
const FAKE_BONK2 = addr(102);
const NOMATCH = addr(103); // ticker no listed coin uses
const TRAP_MINT = addr(104); // Token-2022 with a permanent delegate + 10% fee
const NOROUTE = addr(105); // Jupiter finds no route
const THIN = addr(106); // Jupiter: 18% price impact for $100
const SPAM_MINT = addr(107);
const EXTRA_TOKENS: Record<string, string> = { [FAKE_BONK]: 'Bonk', [FAKE_BONK2]: 'BONK', [NOMATCH]: 'ZZQX', [TRAP_MINT]: 'TRAPX', [NOROUTE]: 'NORT', [THIN]: 'THIN' };
const WSOL_MINT = 'So11111111111111111111111111111111111111112';
// The Seeker tab: Solana Mobile's SKR (listed), two unlisted copies of its ticker, a listed coin that
// happens to share the ticker, and an unrelated "SEEKR" token.
const REAL_SKR = addr(110);
const FAKE_SKR = addr(111);
const FAKE_SKR2 = addr(112);
const SEEKR = addr(113);
const LISTED_SKR = addr(114);
const SKR_TOKENS: [string, string, string, string | null, number][] = [
  [REAL_SKR, 'Seeker', 'SKR', 'seeker', 491000],
  [FAKE_SKR, 'Seeker', 'SKR', null, 40],
  [FAKE_SKR2, 'Seeker Airdrop', 'skr', null, 10],
  [SEEKR, 'Seeker Cat', 'SEEKR', null, 900],
  [LISTED_SKR, 'Skyrim Coin', 'SKR', 'skyrim-coin', 5000],
];
/** /onchain/search/pools answer for "skr" / "seeker": one SOL pool per token above. */
function skrPools() {
  return {
    data: SKR_TOKENS.map(([mint, name, , , liq], i) => ({
      id: `solana_${addr(120 + i)}`,
      type: 'pool',
      attributes: { address: addr(120 + i), name: `${name} / SOL`, base_token_price_usd: '0.02', quote_token_price_usd: '60.5', reserve_in_usd: String(liq), pool_created_at: '2026-12-01T00:00:00Z' },
      relationships: { base_token: { data: { id: `solana_${mint}`, type: 'token' } }, quote_token: { data: { id: `solana_${WSOL_MINT}`, type: 'token' } }, dex: { data: { id: 'raydium', type: 'dex' } } },
    })),
    included: SKR_TOKENS.map(([mint, name, symbol, cgId]) => ({ id: `solana_${mint}`, type: 'token', attributes: { address: mint, name, symbol, image_url: null, coingecko_coin_id: cgId } })),
  };
}

/** bonk_token fixture re-labelled as another (unlisted) mint. */
function cloneToken(mint: string, symbol: string) {
  const t = fx('bonk_token');
  t.data.id = `solana_${mint}`;
  t.data.attributes.address = mint;
  t.data.attributes.symbol = symbol;
  t.data.attributes.coingecko_coin_id = null;
  return t;
}

// Accounts "on chain" for the mocked RPC.
let CHAIN: Record<string, unknown> = {};
let cgCalls: string[] = [];
let jupCalls: string[] = [];
let cgFail = false;
/** Fail (HTTP 500) only CoinGecko calls whose URL contains this string. */
let cgFailMatch: string | null = null;
/** Strip BONK's CoinGecko coin id (the real mint must still never be called an impostor). */
let bonkUnlisted = false;

function resetChain() {
  CHAIN = {
    [EMPTY]: tokenAccount(OWNER, BONK, '0', 5),
    [DUST]: tokenAccount(OWNER, DUST_MINT, '42069000000', 6),
    [BIG]: tokenAccount(OWNER, BONK, '100000000000000', 5), // 1e9 BONK ~ $1,900
    [T22_EMPTY]: tokenAccount(OWNER, DUST_MINT, '0', 6, TOKEN22),
    [FOREIGN]: tokenAccount(STRANGER, BONK, '0', 5),
    [BONK]: mintAccount(TOKEN, { decimals: 5 }),
    [TRAP_MINT]: mintAccount(TOKEN22, {
      extensions: [
        { extension: 'permanentDelegate', state: { delegate: STRANGER } },
        {
          extension: 'transferFeeConfig',
          state: {
            olderTransferFee: { epoch: 1, maximumFee: '18446744073709551615', transferFeeBasisPoints: 1000 },
            newerTransferFee: { epoch: 1, maximumFee: '18446744073709551615', transferFeeBasisPoints: 1000 },
          },
        },
      ],
    }),
  };
}

const rpcResult = (method: string, params: any[]): unknown => {
  switch (method) {
    case 'getBalance':
      return { context: { slot: 1 }, value: 1_500_000_000 };
    case 'getTokenAccountsByOwner': {
      const [owner, { programId }] = params;
      return {
        context: { slot: 1 },
        value: Object.entries(CHAIN)
          .filter(([, a]: [string, any]) => a.owner === programId && a.data.parsed.info.owner === owner)
          .map(([pubkey, account]) => ({ pubkey, account })),
      };
    }
    case 'getMultipleAccounts':
      return { context: { slot: 1 }, value: params[0].map((a: string) => CHAIN[a] ?? null) };
    case 'getLatestBlockhash':
      return { context: { slot: 1 }, value: { blockhash: 'EkSnNWid2cvwEVnVx9aBqawnmiCNiDgp3gUdkDPTKN1N', lastValidBlockHeight: 1000 } };
    case 'sendTransaction':
      return '5VERv8NMvzbJMEkV8xnrLkEaWRtSz9CosKDYjCJjBRnbJLgp8uirBgmQpjKhoR4tjF3ZpRzrFmBV6UjKdiSZkQUW';
    case 'getSignatureStatuses':
      return { context: { slot: 1 }, value: [{ slot: 5, confirmations: null, err: null, confirmationStatus: 'finalized' }] };
    default:
      throw new Error('unexpected rpc ' + method);
  }
};

const okJson = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } });

globalThis.fetch = (async (input: RequestInfo | URL, init?: RequestInit) => {
  const url = String(input instanceof Request ? input.url : input);
  if (url.startsWith('https://pro-api.coingecko.com')) {
    const headers = new Headers(init?.headers);
    if (headers.get('x-cg-pro-api-key') !== SECRET) return okJson({ error: 'no key' }, 401);
    cgCalls.push(url);
    if (cgFail || (cgFailMatch && url.includes(cgFailMatch))) return okJson({ status: { error_message: `internal detail ${SECRET}` } }, 500);
    const u = new URL(url);
    const p = u.pathname.replace('/api/v3', '');
    if (p === `/onchain/networks/solana/tokens/${BONK}`) {
      const t = fx('bonk_token');
      if (bonkUnlisted) t.data.attributes.coingecko_coin_id = null;
      return okJson(t);
    }
    if (p === `/onchain/networks/solana/tokens/${BONK}/info`) {
      const t = fx('bonk_info');
      if (bonkUnlisted) t.data.attributes.coingecko_coin_id = null;
      return okJson(t);
    }
    for (const [m, sym] of Object.entries(EXTRA_TOKENS)) if (p === `/onchain/networks/solana/tokens/${m}`) return okJson(cloneToken(m, sym));
    const q = (u.searchParams.get('query') ?? '').toLowerCase();
    if (p === '/search' && q === 'skr') return okJson({ coins: [{ id: 'seeker', name: 'Seeker', symbol: 'SKR', market_cap_rank: 250 }, { id: 'skyrim-coin', name: 'Skyrim Coin', symbol: 'SKR', market_cap_rank: 4000 }] });
    if (p === '/search') return okJson(q === 'bonk' ? fx('search_bonk') : { coins: [] });
    if (p === '/coins/bonk') return okJson(fx('coin_bonk'));
    if (p === '/coins/seeker') return okJson({ id: 'seeker', symbol: 'skr', name: 'Seeker', platforms: { solana: REAL_SKR }, market_data: { market_cap: { usd: 120000000 } } });
    if (p === '/coins/skyrim-coin') return okJson({ id: 'skyrim-coin', symbol: 'skr', name: 'Skyrim Coin', platforms: { solana: LISTED_SKR }, market_data: { market_cap: { usd: 90000 } } });
    if (p === '/onchain/search/pools') return okJson(q === 'bonk' ? fx('search_pools_bonk') : q === 'skr' || q === 'seeker' ? skrPools() : { data: [], included: [] });
    if (p.startsWith('/coins/')) return okJson({ id: p.slice(7), symbol: 'bonk', name: 'Bonk elsewhere', platforms: { base: '0x1234' }, market_data: { market_cap: { usd: 1000 } } });
    if (p === `/onchain/networks/solana/tokens/${BONK}/holders_chart`) return okJson(fx('bonk_hc'));
    if (p.includes('/ohlcv/')) return okJson(fx('ohlcv'));
    if (p.startsWith('/onchain/simple/networks/solana/token_price/')) {
      const s = fx('simple');
      s.data.attributes.token_prices[DUST_MINT] = '0.000004';
      s.data.attributes.total_reserve_in_usd[DUST_MINT] = '1500';
      s.data.attributes.token_prices[WSOL_MINT] = '60.5';
      return okJson(s);
    }
    if (p.startsWith('/onchain/networks/solana/tokens/multi/')) {
      const t = fx('bonk_token');
      const data = p.includes(BONK) ? [t.data] : [];
      for (const [mint, name, symbol, cgId] of SKR_TOKENS) {
        if (!p.includes(mint)) continue;
        const c = cloneToken(mint, symbol).data;
        c.attributes.name = name;
        c.attributes.coingecko_coin_id = cgId;
        data.push(c);
      }
      return okJson({ data, included: t.included });
    }
    if (p === '/onchain/networks/solana/new_pools' || p === '/onchain/networks/solana/trending_pools') return okJson(fx('new'));
    if (p.endsWith('/info') && !p.includes(STRANGER)) return okJson({ data: { attributes: { mint_authority: 'no', freeze_authority: 'no', holders: { count: 50 } } } });
    return okJson({ errors: [{ status: '404' }] }, 404);
  }
  if (url.startsWith('https://lite-api.jup.ag/swap/v1/quote')) {
    jupCalls.push(url);
    const u = new URL(url);
    const inMint = u.searchParams.get('inputMint');
    if (inMint === NOROUTE) return okJson({ error: 'Could not find any route', errorCode: 'COULD_NOT_FIND_ANY_ROUTE' }, 400);
    return okJson({
      inputMint: inMint,
      inAmount: u.searchParams.get('amount'),
      outAmount: '31240482',
      priceImpactPct: inMint === THIN ? '0.183' : '0.0034',
      routePlan: [{ swapInfo: { label: 'Whirlpool' } }, { swapInfo: { label: 'Meteora DLMM' } }, { swapInfo: { label: 'Whirlpool' } }],
    });
  }
  if (url.startsWith('https://lite-api.jup.ag/tokens/v2/search')) {
    return okJson([{ id: SPAM_MINT, name: 'Visit claim-bonk.xyz', symbol: 'CLAIM' }]);
  }
  if (url.includes('solana')) {
    const body = JSON.parse(String(init?.body));
    return okJson({ jsonrpc: '2.0', id: body.id, result: rpcResult(body.method, body.params) });
  }
  throw new Error('unexpected fetch ' + url);
}) as typeof fetch;

let ipCounter = 0;
async function call(method: string, path: string, body?: unknown, ip?: string) {
  const res = await handle(
    new Request('https://api.test' + path, {
      method,
      body: body === undefined ? undefined : typeof body === 'string' ? body : JSON.stringify(body),
      headers: { 'cf-connecting-ip': ip ?? `10.0.0.${++ipCounter % 250}`, 'content-type': 'application/json' },
    }),
    env as never,
  );
  const text = await res.text();
  expect(text.includes(SECRET)).toBe(false);
  return { status: res.status, body: JSON.parse(text) };
}

beforeEach(() => {
  clearCache();
  cgCalls = [];
  cgFail = false;
  cgFailMatch = null;
  bonkUnlisted = false;
  jupCalls = [];
  resetChain();
});

describe('health + errors', () => {
  it('GET /v1/health', async () => {
    const r = await call('GET', '/v1/health');
    expect(r.status).toBe(200);
    expect(r.body).toMatchObject({ ok: true, coingecko: 'configured', attribution: { text: 'Powered by CoinGecko API' } });
  });
  it('unknown route is a JSON 404', async () => {
    const r = await call('GET', '/v2/nope');
    expect(r.status).toBe(404);
    expect(r.body).toMatchObject({ error: 'not_found' });
  });
  it('rate limits at 120 requests per minute per IP with JSON 429', async () => {
    let last = 0;
    for (let i = 0; i < 121; i++) last = (await call('GET', '/v1/health', undefined, '192.168.1.1')).status;
    expect(last).toBe(429);
    const r = await call('GET', '/v1/health', undefined, '192.168.1.1');
    expect(r.body).toMatchObject({ error: 'rate_limited' });
  });
});

describe('GET /v1/token/{mint}', () => {
  it('returns the full contract for BONK', async () => {
    const r = await call('GET', `/v1/token/${BONK}`);
    expect(r.status).toBe(200);
    const b = r.body;
    expect(b).toMatchObject({ mint: BONK, symbol: 'BONK', mintAuthority: false, freezeAuthority: false, honeypot: 'unknown', coingeckoCoinId: 'bonk', gtVerified: true });
    for (const k of ['priceUsd', 'change24hPct', 'fdvUsd', 'marketCapUsd', 'liquidityUsd', 'volume24hUsd', 'gtScore', 'devHoldingPct']) {
      expect(typeof b[k]).toBe('number');
    }
    expect(typeof b.pool.address).toBe('string');
    expect(typeof b.pool.ageHours).toBe('number');
    expect(Object.keys(b.trades24h).sort()).toEqual(['buyers', 'buys', 'sellers', 'sells']);
    expect(b.holders.count).toBe(1015315);
    expect(typeof b.holders.change7dPct).toBe('number');
    expect(b.verdict.level).toBe('low');
    expect(b.chart.range).toBe('1d');
    expect(b.chart.points.length).toBeGreaterThan(10);
    expect(b.chart.points[0][0]).toBeLessThan(b.chart.points[1][0]);
    expect(b.links.twitter).toBe('https://x.com/bonk_inu');
    expect(b.attribution.url).toMatch(/^https:\/\/www\.coingecko\.com\/en\/api\//);
  });
  it('caches: a second request makes no new CoinGecko calls', async () => {
    await call('GET', `/v1/token/${BONK}`);
    const n = cgCalls.length;
    await call('GET', `/v1/token/${BONK}`);
    expect(cgCalls.length).toBe(n);
  });
  it('400 for invalid base58', async () => {
    const r = await call('GET', '/v1/token/not-a-mint0OIl');
    expect(r.status).toBe(400);
    expect(r.body).toMatchObject({ error: 'invalid_mint' });
  });
  it('404 for a valid address CoinGecko does not know', async () => {
    const r = await call('GET', `/v1/token/${STRANGER}`);
    expect(r.status).toBe(404);
    expect(r.body).toMatchObject({ error: 'token_not_found' });
  });
  it('upstream failure is a generic 502 that does not leak upstream text', async () => {
    cgFail = true;
    const r = await call('GET', `/v1/token/${BONK}`);
    expect(r.status).toBe(502);
    expect(r.body).toEqual({ error: 'upstream_error', message: 'Market data is temporarily unavailable.' });
  });
});

describe('GET /v1/watch', () => {
  it('returns lite data keyed by mint, including unknown mints', async () => {
    const r = await call('GET', `/v1/watch?mints=${BONK},${STRANGER}`);
    expect(r.status).toBe(200);
    expect(r.body.tokens[BONK]).toMatchObject({ symbol: 'Bonk', level: 'low' });
    expect(typeof r.body.tokens[BONK].priceUsd).toBe('number');
    expect(r.body.tokens[STRANGER]).toMatchObject({ priceUsd: null, level: 'unknown' });
    expect(r.body.attribution.text).toBe('Powered by CoinGecko API');
  });
  it('rejects more than 30 mints and invalid mints', async () => {
    const many = Array.from({ length: 31 }, (_, i) => getAddressDecoder().decode(new Uint8Array(32).fill(i + 1))).join(',');
    expect((await call('GET', `/v1/watch?mints=${many}`)).status).toBe(400);
    expect((await call('GET', `/v1/watch?mints=abc`)).body).toMatchObject({ error: 'invalid_mint' });
    expect((await call('GET', `/v1/watch`)).body).toMatchObject({ error: 'missing_mints' });
  });
});

describe('GET /v1/radar', () => {
  it('returns up to 20 pools with a level each', async () => {
    const r = await call('GET', '/v1/radar?kind=new');
    expect(r.status).toBe(200);
    expect(r.body.pools.length).toBeGreaterThan(5);
    const p = r.body.pools[0];
    for (const k of ['mint', 'name', 'symbol', 'priceUsd', 'change1hPct', 'change24hPct', 'liquidityUsd', 'volume24hUsd', 'ageHours', 'level', 'headline']) {
      expect(k in p).toBe(true);
    }
    expect(['low', 'caution', 'high', 'unknown']).toContain(p.level);
  });
  it('400 for a bad kind', async () => {
    expect((await call('GET', '/v1/radar?kind=hot')).status).toBe(400);
  });
});

describe('GET /v1/radar?kind=seeker', () => {
  it('puts the real SKR first, then only unlisted tokens that copy its ticker, each flagged', async () => {
    const r = await call('GET', '/v1/radar?kind=seeker');
    expect(r.status).toBe(200);
    expect(r.body.real).toMatchObject({ mint: REAL_SKR, symbol: 'SKR', coingeckoId: 'seeker' });
    const [first, ...copies] = r.body.pools;
    expect(first).toMatchObject({ mint: REAL_SKR, role: 'real' });
    expect(first.level === 'high').toBe(false);
    // Most liquid copy first; the listed "Skyrim Coin" and the "SEEKR" ticker are not copies.
    expect(copies.map((c: { mint: string }) => c.mint)).toEqual([FAKE_SKR, FAKE_SKR2]);
    for (const c of copies) {
      expect(c.role).toBe('copycat');
      expect(['caution', 'high']).toContain(c.level);
      expect(c.headline).toMatch(/red flag/);
    }
    expect(r.body.attribution.text).toBe('Powered by CoinGecko API');
  });
  it('502 when CoinGecko cannot say which SKR is the real one', async () => {
    cgFailMatch = '/search';
    const r = await call('GET', '/v1/radar?kind=seeker');
    expect(r.status).toBe(502);
    expect(r.body).toMatchObject({ error: 'upstream_error' });
  });
});

describe('GET /v1/wallet/{owner}', () => {
  it('splits holdings into tokens, empty and dust accounts', async () => {
    const r = await call('GET', `/v1/wallet/${OWNER}`);
    expect(r.status).toBe(200);
    const b = r.body;
    expect(b).toMatchObject({ owner: OWNER, cluster: 'mainnet', sol: 1.5, seekerGenesis: false });
    expect(b.tokens.map((t: any) => t.account).sort()).toEqual([BIG, DUST].sort());
    expect(b.tokens[0].account).toBe(BIG); // sorted by value
    expect(b.emptyAccounts.map((a: any) => a.account).sort()).toEqual([EMPTY, T22_EMPTY].sort());
    expect(b.emptyAccounts.find((a: any) => a.account === T22_EMPTY).program).toBe('token2022');
    expect(b.dustAccounts.map((a: any) => a.account)).toEqual([DUST]);
    expect(b.reclaimableSol).toBe((2039280 * 3) / 1e9);
    expect(typeof b.totalUsd).toBe('number');
  });
  it('devnet skips prices and treats unpriced balances as dust', async () => {
    const r = await call('GET', `/v1/wallet/${OWNER}?cluster=devnet`);
    expect(r.body.cluster).toBe('devnet');
    expect(r.body.dustAccounts.length).toBe(2);
    expect(cgCalls.length).toBe(0);
  });
  it('400 for bad owner or cluster', async () => {
    expect((await call('GET', '/v1/wallet/xyz')).status).toBe(400);
    expect((await call('GET', `/v1/wallet/${OWNER}?cluster=testnet`)).body).toMatchObject({ error: 'invalid_cluster' });
  });
});

function decodeTx(b64: string) {
  const tx = getTransactionDecoder().decode(getBase64Encoder().encode(b64));
  const msg = getCompiledTransactionMessageDecoder().decode(tx.messageBytes);
  return { tx, msg };
}

describe('POST /v1/reclaim/build', () => {
  it('builds an unsigned tx: close empty + burn-and-close dust, fee payer = owner', async () => {
    const r = await call('POST', '/v1/reclaim/build', { owner: OWNER, cluster: 'mainnet', close: [EMPTY, T22_EMPTY], burnAndClose: [DUST] });
    expect(r.status).toBe(200);
    expect(r.body.count).toBe(3);
    expect(r.body.reclaimSol).toBe((2039280 * 3) / 1e9);
    expect(r.body.transactions.length).toBe(1);
    const { tx, msg } = decodeTx(r.body.transactions[0]);
    expect(msg.staticAccounts[0]).toBe(OWNER); // fee payer
    expect(Object.keys(tx.signatures)).toEqual([OWNER]);
    const programs = msg.instructions.map((ix) => msg.staticAccounts[ix.programAddressIndex]);
    // 2 compute-budget + close + close + burn + close
    expect(programs.filter((p) => p === TOKEN).length).toBe(3);
    expect(programs.filter((p) => p === TOKEN22).length).toBe(1);
    const opcodes = msg.instructions.filter((ix) => msg.staticAccounts[ix.programAddressIndex] !== 'ComputeBudget111111111111111111111111111111').map((ix) => ix.data![0]);
    expect(opcodes).toEqual([9, 9, 15, 9]); // CloseAccount, CloseAccount, BurnChecked, CloseAccount
  });
  it('splits many accounts into multiple transactions under 1232 bytes', async () => {
    const many: string[] = [];
    for (let i = 0; i < 60; i++) {
      const a = getAddressDecoder().decode(new Uint8Array(32).fill(0).map((_, j) => (j === 0 ? i + 1 : j)));
      CHAIN[a] = tokenAccount(OWNER, getAddressDecoder().decode(new Uint8Array(32).fill(200 + (i % 50))), '0', 6);
      many.push(a);
    }
    const r = await call('POST', '/v1/reclaim/build', { owner: OWNER, close: many });
    expect(r.status).toBe(200);
    expect(r.body.transactions.length).toBeGreaterThan(1);
    for (const t of r.body.transactions) expect(getBase64Encoder().encode(t).length).toBeLessThan(1233);
    expect(r.body.count).toBe(60);
  });
  it('rejects accounts that are not the owner’s, not empty, or too valuable to burn', async () => {
    const a = await call('POST', '/v1/reclaim/build', { owner: OWNER, close: [FOREIGN] });
    expect(a.status).toBe(400);
    expect(a.body.invalid[0]).toMatchObject({ account: FOREIGN, reason: 'not owned by this wallet' });
    const b = await call('POST', '/v1/reclaim/build', { owner: OWNER, close: [DUST] });
    expect(b.body.invalid[0].reason).toMatch(/still holds tokens/);
    const c = await call('POST', '/v1/reclaim/build', { owner: OWNER, burnAndClose: [BIG] });
    expect(c.body.invalid[0].reason).toMatch(/worth about/);
  });
  it('validates the body', async () => {
    expect((await call('POST', '/v1/reclaim/build', { owner: 'bad', close: [EMPTY] })).body).toMatchObject({ error: 'invalid_owner' });
    expect((await call('POST', '/v1/reclaim/build', { owner: OWNER })).body).toMatchObject({ error: 'nothing_to_do' });
    expect((await call('POST', '/v1/reclaim/build', { owner: OWNER, close: [EMPTY, EMPTY] })).body).toMatchObject({ error: 'duplicate_accounts' });
    expect((await call('POST', '/v1/reclaim/build', '{nope')).body).toMatchObject({ error: 'invalid_json' });
    expect((await call('GET', '/v1/reclaim/build')).status).toBe(405);
  });
});

describe('send + tx status', () => {
  it('refuses an unsigned transaction', async () => {
    const built = await call('POST', '/v1/reclaim/build', { owner: OWNER, close: [EMPTY] });
    const r = await call('POST', '/v1/send?cluster=mainnet', { tx: built.body.transactions[0] });
    expect(r.status).toBe(400);
    expect(r.body).toMatchObject({ error: 'unsigned_tx' });
  });
  it('forwards a signed transaction and returns the signature', async () => {
    const built = await call('POST', '/v1/reclaim/build', { owner: OWNER, close: [EMPTY] });
    const bytes = new Uint8Array(getBase64Encoder().encode(built.body.transactions[0]));
    bytes.fill(7, 1, 65); // fake signature bytes (the mocked node accepts it)
    const r = await call('POST', '/v1/send?cluster=devnet', { tx: Buffer.from(bytes).toString('base64') });
    expect(r.status).toBe(200);
    expect(typeof r.body.signature).toBe('string');
  });
  it('rejects garbage', async () => {
    expect((await call('POST', '/v1/send', { tx: 'aGVsbG8=' })).body).toMatchObject({ error: 'invalid_tx' });
    expect((await call('POST', '/v1/send', {})).body).toMatchObject({ error: 'invalid_tx' });
  });
  it('GET /v1/tx/{signature}', async () => {
    const sig = '5VERv8NMvzbJMEkV8xnrLkEaWRtSz9CosKDYjCJjBRnbJLgp8uirBgmQpjKhoR4tjF3ZpRzrFmBV6UjKdiSZkQUW';
    const r = await call('GET', `/v1/tx/${sig}?cluster=devnet`);
    expect(r.body).toMatchObject({ status: 'finalized' });
    expect((await call('GET', '/v1/tx/abc')).status).toBe(400);
  });
});

describe('rate limiter Durable Object', () => {
  it('allows 120 requests per window and then answers 429 with retry-after', async () => {
    const { RateLimiter } = await import('../src/ratelimiter');
    const rl = new RateLimiter(null, null);
    let last: Response | null = null;
    for (let i = 0; i < 121; i++) last = await rl.fetch();
    expect(last!.status).toBe(429);
    expect(Number(last!.headers.get('retry-after'))).toBeGreaterThan(0);
  });
});

describe('fail-closed burn safety', () => {
  it('wallet: a failed price lookup never marks balances as dust', async () => {
    cgFailMatch = '/simple/';
    const r = await call('GET', `/v1/wallet/${OWNER}?fresh=1`);
    expect(r.status).toBe(200);
    expect(r.body.tokens.map((t: any) => t.account)).toContain(DUST);
    expect(r.body.dustAccounts).toEqual([]);
    expect(r.body.reclaimableSol).toBe(r.body.reclaimableEmptySol);
  });
  it('wallet: "no price" from a successful lookup is still a dust candidate', async () => {
    const r = await call('GET', `/v1/wallet/${OWNER}?fresh=1`);
    expect(r.body.dustAccounts.map((a: any) => a.account)).toEqual([DUST]);
  });
  it('reclaim: burning is refused with 503 when prices are unavailable, closing still works', async () => {
    cgFailMatch = '/simple/';
    const burn = await call('POST', '/v1/reclaim/build', { owner: OWNER, close: [EMPTY], burnAndClose: [DUST] });
    expect(burn.status).toBe(503);
    expect(burn.body).toMatchObject({ error: 'prices_unavailable' });
    const close = await call('POST', '/v1/reclaim/build', { owner: OWNER, close: [EMPTY, T22_EMPTY] });
    expect(close.status).toBe(200);
    expect(close.body.count).toBe(2);
  });
});

describe('partial token data', () => {
  it('a failed /info call adds DATA_PARTIAL, never reads "Lower risk" and is not shared as the full verdict', async () => {
    cgFailMatch = `/tokens/${BONK}/info`;
    const r = await call('GET', `/v1/token/${BONK}`);
    expect(r.status).toBe(200);
    const v = r.body.verdict;
    expect(v.level).toBe('caution');
    expect(v.headline).toMatch(/^Caution/);
    expect(v.reasons.find((x: any) => x.code === 'DATA_PARTIAL')).toMatchObject({ severity: 'warn', title: 'Some checks unavailable' });
    expect(r.body.holders).toBeNull();
    // Not stored as the shared full verdict: watch still reports a lite level.
    const w = await call('GET', `/v1/watch?mints=${BONK}`);
    expect(w.body.tokens[BONK].levelSource).toBe('lite');
  });
  it('complete data has no DATA_PARTIAL; a partial verdict only raises "low"', async () => {
    const { withPartialData } = await import('../src/routes/token');
    const v = withPartialData({ level: 'high', riskScore: 70, headline: 'High risk: 2 red flags', reasons: [] });
    expect(v.level).toBe('high');
    const r = await call('GET', `/v1/token/${BONK}`);
    expect(r.body.verdict.reasons.some((x: any) => x.code === 'DATA_PARTIAL')).toBe(false);
  });
});

describe('levelSource on watch and radar', () => {
  it('watch always reports the full-check level, matching the token page', async () => {
    const before = await call('GET', `/v1/watch?mints=${BONK},${STRANGER}`);
    expect(before.body.tokens[BONK].levelSource).toBe('full');
    const full = await call('GET', `/v1/token/${BONK}`);
    expect((await call('GET', `/v1/watch?mints=${BONK}`)).body.tokens[BONK]).toMatchObject({ level: full.body.verdict.level, levelSource: 'full' });
    clearCache(); // drop every cache, then seed only the 6-hour level copy
    const { store } = await import('../src/cache');
    const { levelKey } = await import('../src/routes/token');
    store(levelKey(BONK), { level: 'caution', headline: 'Caution: test' }, 3600);
    const after = await call('GET', `/v1/watch?mints=${BONK}`);
    expect(after.body.tokens[BONK]).toMatchObject({ level: 'caution', levelSource: 'full' });
    expect(full.body.verdict.level).toBe('low');
  });
  it('radar rows carry levelSource', async () => {
    const r = await call('GET', '/v1/radar?kind=new');
    for (const p of r.body.pools) expect(['full', 'lite']).toContain(p.levelSource);
  });
  it('a full check made after the radar was cached wins, level and headline together', async () => {
    const r = await call('GET', '/v1/radar?kind=new');
    const mint = r.body.pools[0].mint;
    const { store } = await import('../src/cache');
    const { levelKey } = await import('../src/routes/token');
    store(levelKey(mint), { level: 'high', headline: 'High risk: test' }, 3600);
    const again = await call('GET', '/v1/radar?kind=new');
    expect(again.body.pools[0]).toMatchObject({ mint, level: 'high', headline: 'High risk: test', levelSource: 'full' });
    store(levelKey(mint), { level: 'caution' }, 3600); // a legacy entry without a headline is ignored
    const legacy = await call('GET', '/v1/radar?kind=new');
    expect(legacy.body.pools[0].headline).not.toBe('High risk: test');
  });
});

describe('reclaim partial success', () => {
  it('builds the valid accounts and lists the rest in skipped', async () => {
    const r = await call('POST', '/v1/reclaim/build', { owner: OWNER, close: [EMPTY, FOREIGN, DUST], burnAndClose: [BIG] });
    expect(r.status).toBe(200);
    expect(r.body.count).toBe(1);
    expect(r.body.closed).toBe(1);
    expect(r.body.transactions.length).toBe(1);
    expect(r.body.skipped.length).toBe(3);
    expect(r.body.skipped).toEqual(
      expect.arrayContaining([
        { account: FOREIGN, reason: 'not owned by this wallet' },
        { account: DUST, reason: /still holds tokens/ },
        { account: BIG, reason: /worth about/ },
      ]),
    );
  });
  it('a fully valid request returns an empty skipped list', async () => {
    const r = await call('POST', '/v1/reclaim/build', { owner: OWNER, close: [EMPTY], burnAndClose: [DUST] });
    expect(r.body.skipped).toEqual([]);
    expect(r.body.burned).toBe(1);
  });
});

describe('POST /v1/siws/verify', () => {
  const { publicKey, privateKey } = generateKeyPairSync('ed25519');
  const raw = publicKey.export({ format: 'der', type: 'spki' }).subarray(-32);
  const addr = getAddressDecoder().decode(new Uint8Array(raw));
  const msg = (domain = SIWS_DOMAIN, who = addr, issued: string | null = new Date().toISOString()) =>
    Buffer.from(`${domain} wants you to sign in with your Solana account:\n${who}\n\nSign in to Tailcheck${issued ? `\n\nIssued At: ${issued}` : ''}`);
  const signed = (m: Buffer) => ({ address: addr, signedMessage: m.toString('base64'), signature: edSign(null, m, privateKey).toString('base64') });

  it('verifies a valid signature and checks the SGT', async () => {
    const r = await call('POST', '/v1/siws/verify', signed(msg()));
    expect(r.status).toBe(200);
    expect(r.body).toMatchObject({ verified: true, seekerGenesis: false });
  });
  it('rejects a bad signature, a wrong domain, someone else’s address and an old or undated sign-in', async () => {
    const good = signed(msg());
    const bad = await call('POST', '/v1/siws/verify', { ...good, signature: Buffer.alloc(64, 7).toString('base64') });
    expect(bad.body).toMatchObject({ verified: false, seekerGenesis: false, reason: 'bad_signature' });
    const tampered = await call('POST', '/v1/siws/verify', { ...good, signedMessage: msg('evil.example').toString('base64') });
    expect(tampered.body).toMatchObject({ verified: false, reason: 'bad_signature' });
    const domain = await call('POST', '/v1/siws/verify', signed(msg('evil.example')));
    expect(domain.body).toMatchObject({ verified: false, reason: 'domain_not_in_message' });
    const other = await call('POST', '/v1/siws/verify', signed(msg(SIWS_DOMAIN, OWNER)));
    expect(other.body).toMatchObject({ verified: false, reason: 'address_not_in_message' });
    const wrongKey = await call('POST', '/v1/siws/verify', { ...good, address: OWNER });
    expect(wrongKey.body).toMatchObject({ verified: false });
    const replayed = await call('POST', '/v1/siws/verify', signed(msg(SIWS_DOMAIN, addr, new Date(Date.now() - 2 * 3600_000).toISOString())));
    expect(replayed.body).toMatchObject({ verified: false, reason: 'expired' });
    const future = await call('POST', '/v1/siws/verify', signed(msg(SIWS_DOMAIN, addr, new Date(Date.now() + 3600_000).toISOString())));
    expect(future.body).toMatchObject({ verified: false, reason: 'expired' });
    const undated = await call('POST', '/v1/siws/verify', signed(msg(SIWS_DOMAIN, addr, null)));
    expect(undated.body).toMatchObject({ verified: false, reason: 'issued_at_missing' });
    const javaInstant = await call('POST', '/v1/siws/verify', signed(msg(SIWS_DOMAIN, addr, new Date().toISOString().replace('Z', '123456Z'))));
    expect(javaInstant.body).toMatchObject({ verified: true });
  });
  it('validates the body', async () => {
    expect((await call('POST', '/v1/siws/verify', { address: 'nope', signedMessage: 'aGk=', signature: 'aGk=' })).body).toMatchObject({ error: 'invalid_address' });
    expect((await call('POST', '/v1/siws/verify', { address: addr })).body).toMatchObject({ error: 'invalid_body' });
    expect((await call('GET', '/v1/siws/verify')).status).toBe(405);
  });
});

describe('token check: Token-2022 traps, impostors, exit', () => {
  const codesOf = (b: any): string[] => b.verdict.reasons.map((r: any) => r.code);
  it('BONK: no new flags, exit quote attached, no impostor lookup for a listed coin', async () => {
    const r = await call('GET', `/v1/token/${BONK}`);
    expect(r.status).toBe(200);
    const codes = codesOf(r.body);
    for (const c of ['IMPOSTOR', 'NO_EXIT_ROUTE', 'EXIT_PRICE_IMPACT', 'PERMANENT_DELEGATE', 'TRANSFER_FEE']) expect(codes).not.toContain(c);
    expect(r.body.verdict.level).toBe('low');
    expect(r.body.tokenProgram).toBe('token');
    expect(r.body.token2022).toBeNull();
    expect(r.body.impostorOf).toBeNull();
    expect(r.body.exit).toMatchObject({ mint: BONK, routeFound: true, priceImpactPct: 0.34, routeLabel: 'Whirlpool', routeLabels: ['Whirlpool', 'Meteora DLMM'], slippageBps: 300 });
    expect(Math.round(r.body.exit.inUsd)).toBe(100);
    expect(cgCalls.some((u) => u.includes('/search'))).toBe(false);
  });
  it('flags a same-ticker copy and points at the real coin (searches cached)', async () => {
    const r = await call('GET', `/v1/token/${FAKE_BONK}`);
    expect(r.status).toBe(200);
    expect(r.body.impostorOf).toMatchObject({ mint: BONK, name: 'Bonk', symbol: 'BONK', coingeckoId: 'bonk' });
    expect(typeof r.body.impostorOf.marketCapUsd).toBe('number');
    expect(typeof r.body.impostorOf.liquidityUsd).toBe('number');
    const imp = r.body.verdict.reasons.find((x: any) => x.code === 'IMPOSTOR');
    expect(imp).toMatchObject({ severity: 'bad', points: 35, title: 'Not the real $BONK', detail: 'CoinGecko lists a different $BONK on Solana (Bonk). This one is a separate token that copies its ticker.' });
    expect(r.body.verdict.level).not.toBe('low');
    const searches = cgCalls.filter((u) => u.includes('/search')).length;
    expect(searches).toBe(1);
    const r2 = await call('GET', `/v1/token/${FAKE_BONK2}`);
    expect(r2.body.impostorOf.mint).toBe(BONK);
    expect(cgCalls.filter((u) => u.includes('/search')).length).toBe(1);
    expect(cgCalls.filter((u) => u.includes("/coins/")).length).toBe(3); // top 3 exact-symbol matches, looked up once
  });
  it('does not flag the real mint even when GeckoTerminal has no coin id for it', async () => {
    bonkUnlisted = true;
    const r = await call('GET', `/v1/token/${BONK}`);
    expect(r.body.coingeckoCoinId).toBeNull();
    expect(r.body.impostorOf).toBeNull();
    expect(codesOf(r.body)).not.toContain('IMPOSTOR');
    expect(cgCalls.some((u) => u.includes('/search'))).toBe(true);
  });
  it('does not flag a ticker no listed coin uses', async () => {
    const r = await call('GET', `/v1/token/${NOMATCH}`);
    expect(r.body.impostorOf).toBeNull();
    expect(codesOf(r.body)).not.toContain('IMPOSTOR');
  });
  it('Token-2022 permanent delegate + 10% fee: high risk, extensions exposed', async () => {
    const r = await call('GET', `/v1/token/${TRAP_MINT}`);
    expect(r.body.tokenProgram).toBe('token2022');
    expect(r.body.token2022).toMatchObject({ extensions: ['permanentDelegate', 'transferFeeConfig'], permanentDelegate: STRANGER, transferFeeBps: 1000, transferFeeMax: null });
    expect(r.body.verdict.level).toBe('high');
    expect(r.body.verdict.reasons).toEqual(
      expect.arrayContaining([
        { code: 'PERMANENT_DELEGATE', severity: 'bad', title: 'Creator can take your tokens', detail: /permanent delegate/, points: 60 },
        { code: 'TRANSFER_FEE', severity: 'bad', title: 'Every transfer costs 10%', detail: /10% fee/, points: 30 },
      ]),
    );
  });
  it('no Jupiter route is a red flag; a big $100 price impact is a warning', async () => {
    const a = await call('GET', `/v1/token/${NOROUTE}`);
    expect(a.body.exit).toMatchObject({ routeFound: false, outSol: null });
    expect(a.body.verdict.reasons.find((x: any) => x.code === 'NO_EXIT_ROUTE')).toMatchObject({ severity: 'bad', points: 40, title: 'No way to sell right now' });
    const b = await call('GET', `/v1/token/${THIN}`);
    expect(b.body.verdict.reasons.find((x: any) => x.code === 'EXIT_PRICE_IMPACT')).toMatchObject({ severity: 'warn', points: 10, title: 'Selling $100 moves the price 18%' });
  });
});

describe('GET /v1/exit/{mint}', () => {
  it('quotes selling an exact amount for SOL', async () => {
    const r = await call('GET', `/v1/exit/${BONK}?amount=1000000`);
    expect(r.status).toBe(200);
    expect(r.body).toMatchObject({ mint: BONK, inAmount: 1000000, inAmountRaw: '100000000000', outSol: 0.031240482, routeFound: true, routeLabel: 'Whirlpool', priceImpactPct: 0.34 });
    expect(jupCalls[0]).toMatch(/inputMint=DezX.*outputMint=So11111111111111111111111111111111111111112&amount=100000000000&slippageBps=300/);
    expect(r.body.outUsd).toBe(1.89005); // 0.031240482 SOL x $60.5
    expect(typeof r.body.inUsd).toBe('number');
    expect(typeof r.body.effectiveLossPct).toBe('number');
    expect(r.body.attribution.text).toBe('Powered by CoinGecko API');
  });
  it('sizes from usd (default $100) and caches for 30 s', async () => {
    const r = await call('GET', `/v1/exit/${BONK}`);
    expect(Math.round(r.body.inUsd)).toBe(100);
    const n = jupCalls.length;
    await call('GET', `/v1/exit/${BONK}`);
    expect(jupCalls.length).toBe(n);
    const s = await call('GET', `/v1/exit/${BONK}?usd=250`);
    expect(Math.round(s.body.inUsd)).toBe(250);
  });
  it('routeFound false when Jupiter has no route', async () => {
    const r = await call('GET', `/v1/exit/${NOROUTE}?amount=5`);
    expect(r.status).toBe(200);
    expect(r.body).toMatchObject({ routeFound: false, outSol: null, outUsd: null, routeLabel: null, routeLabels: [] });
  });
  it('validates the input', async () => {
    expect((await call('GET', '/v1/exit/nope')).body).toMatchObject({ error: 'invalid_mint' });
    expect((await call('GET', `/v1/exit/${BONK}?amount=-3`)).body).toMatchObject({ error: 'invalid_amount' });
    expect((await call('GET', `/v1/exit/${BONK}?amount=0.000001`)).body).toMatchObject({ error: 'invalid_amount' }); // BONK has 5 decimals
    expect((await call('GET', `/v1/exit/${BONK}?usd=abc`)).body).toMatchObject({ error: 'invalid_amount' });
    expect((await call('POST', `/v1/exit/${BONK}`, {})).status).toBe(405);
  });
});

// Extra accounts for the threat sweep and revoke tests.
const DELEGATED = addr(111);
const DELEGATED_T22 = addr(112);
const DELEGATED_EMPTY = addr(113);
const FROZEN_ACC = addr(114);
const TRAP_ACC = addr(115);
const SPAM_ACC = addr(116);
const FOREIGN_DELEGATED = addr(117);
function addThreatAccounts() {
  const dlg = (ui: number, dec: number) => ({ delegate: STRANGER, delegatedAmount: { amount: String(ui * 10 ** dec), decimals: dec, uiAmount: ui, uiAmountString: String(ui) } });
  CHAIN[DELEGATED] = tokenAccount(OWNER, BONK, '500000000', 5, TOKEN, dlg(1000, 5));
  CHAIN[DELEGATED_T22] = tokenAccount(OWNER, TRAP_MINT, '0', 6, TOKEN22, dlg(7, 6));
  CHAIN[DELEGATED_EMPTY] = tokenAccount(OWNER, BONK, '0', 5, TOKEN, dlg(3, 5));
  CHAIN[FROZEN_ACC] = tokenAccount(OWNER, DUST_MINT, '1000', 6, TOKEN, { state: 'frozen' });
  CHAIN[TRAP_ACC] = tokenAccount(OWNER, TRAP_MINT, '1000000', 6, TOKEN22);
  CHAIN[SPAM_ACC] = tokenAccount(OWNER, SPAM_MINT, '1000000', 6);
  CHAIN[FOREIGN_DELEGATED] = tokenAccount(STRANGER, BONK, '10', 5, TOKEN, dlg(1, 5));
}

describe('wallet threat sweep', () => {
  it('lists delegates, permanent-delegate traps, frozen balances and spam airdrops', async () => {
    addThreatAccounts();
    const r = await call('GET', `/v1/wallet/${OWNER}`);
    expect(r.status).toBe(200);
    const t = r.body.threats;
    const of = (kind: string) => t.filter((x: any) => x.kind === kind).map((x: any) => x.account).sort();
    expect(of('delegate')).toEqual([DELEGATED, DELEGATED_T22, DELEGATED_EMPTY].sort());
    expect(of('trap')).toEqual([TRAP_ACC]);
    expect(of('frozen')).toEqual([FROZEN_ACC]);
    expect(of('spam')).toEqual([SPAM_ACC]);
    expect(t.find((x: any) => x.account === DELEGATED)).toMatchObject({ mint: BONK, symbol: 'Bonk', delegate: STRANGER, delegatedAmount: 1000, detail: 'Someone can still spend up to 1k of your $Bonk. Revoke the approval unless you still use the app that asked for it.' });
    const trapRow = r.body.tokens.find((x: any) => x.account === TRAP_ACC);
    expect(trapRow).toMatchObject({ traps: ['PERMANENT_DELEGATE', 'TRANSFER_FEE'], level: 'high' });
    expect(r.body.tokens.find((x: any) => x.account === BIG).traps).toEqual([]);
    const spamRow = r.body.tokens.find((x: any) => x.account === SPAM_ACC);
    expect(spamRow).toMatchObject({ symbol: 'CLAIM', name: 'Visit claim-bonk.xyz' });
    // spam is unpriced: it is offered for burn-and-close like any dust
    expect(r.body.dustAccounts.map((a: any) => a.account)).toContain(SPAM_ACC);
  });
  it('a clean wallet has no threats', async () => {
    const r = await call('GET', `/v1/wallet/${OWNER}`);
    expect(r.body.threats).toEqual([]);
  });
});

describe('POST /v1/reclaim/build revoke', () => {
  it('builds SPL Revoke (Token and Token-2022) without closing anything', async () => {
    addThreatAccounts();
    const r = await call('POST', '/v1/reclaim/build', { owner: OWNER, revoke: [DELEGATED, DELEGATED_T22] });
    expect(r.status).toBe(200);
    expect(r.body).toMatchObject({ count: 2, revoked: 2, closed: 0, burned: 0, reclaimSol: 0, skipped: [] });
    const { msg } = decodeTx(r.body.transactions[0]);
    const ixs = msg.instructions.filter((ix) => msg.staticAccounts[ix.programAddressIndex] !== 'ComputeBudget111111111111111111111111111111');
    expect(ixs.map((ix) => ix.data![0])).toEqual([5, 5]); // Revoke
    expect(ixs.map((ix) => msg.staticAccounts[ix.programAddressIndex])).toEqual([TOKEN, TOKEN22]);
    for (const ix of ixs) {
      expect(ix.accountIndices!.length).toBe(2); // source, owner (signer)
      expect(msg.staticAccounts[ix.accountIndices![1]]).toBe(OWNER);
    }
  });
  it('skips accounts without a delegate, not owned, or already being closed', async () => {
    addThreatAccounts();
    const r = await call('POST', '/v1/reclaim/build', { owner: OWNER, close: [DELEGATED_EMPTY], revoke: [DELEGATED_EMPTY, EMPTY, FOREIGN_DELEGATED, DELEGATED] });
    expect(r.status).toBe(200);
    expect(r.body).toMatchObject({ closed: 1, revoked: 1, count: 2 });
    expect(r.body.skipped).toEqual(
      expect.arrayContaining([
        { account: DELEGATED_EMPTY, reason: /closed in this request/ },
        { account: EMPTY, reason: 'no delegate to revoke' },
        { account: FOREIGN_DELEGATED, reason: 'not owned by this wallet' },
      ]),
    );
    const only = await call('POST', '/v1/reclaim/build', { owner: OWNER, revoke: [EMPTY] });
    expect(only.status).toBe(400);
    expect(only.body).toMatchObject({ error: 'invalid_accounts', invalid: [{ account: EMPTY, reason: 'no delegate to revoke' }] });
    expect((await call('POST', '/v1/reclaim/build', { owner: OWNER, revoke: [DELEGATED, DELEGATED] })).body).toMatchObject({ error: 'duplicate_accounts' });
    expect((await call('POST', '/v1/reclaim/build', { owner: OWNER, revoke: ['bad'] })).body).toMatchObject({ error: 'invalid_account' });
  });
});

describe('GET /v1/search', () => {
  it('finds tokens by ticker: listed coins first, then on-chain matches, copycats marked', async () => {
    const r = await call('GET', '/v1/search?q=bonk');
    expect(r.status).toBe(200);
    const res = r.body.results;
    expect(res.length).toBeGreaterThan(3);
    expect(res.length).toBeLessThan(9);
    expect(res[0]).toMatchObject({ mint: BONK, symbol: 'BONK', name: 'Bonk', listed: true, marketCapRank: 159, copycat: false });
    expect(typeof res[0].liquidityUsd).toBe('number');
    expect(typeof res[0].priceUsd).toBe('number');
    // listed before unlisted; unlisted sorted by liquidity
    const firstUnlisted = res.findIndex((x: any) => !x.listed);
    expect(res.slice(firstUnlisted).every((x: any) => !x.listed)).toBe(true);
    // the unlisted "Bonk" with another mint copies the ticker
    const copy = res.find((x: any) => x.symbol === 'Bonk' && x.mint !== BONK);
    expect(copy).toMatchObject({ listed: false, copycat: true });
    expect(copy.mint.startsWith('BonkUg9t')).toBe(true);
    // SOL / USDC quote sides are never results, and each mint appears once
    expect(res.some((x: any) => x.mint === WSOL_MINT || x.mint === 'EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v')).toBe(false);
    expect(new Set(res.map((x: any) => x.mint)).size).toBe(res.length);
  });
  it('resolves only the top few CoinGecko coins and caches for 5 minutes', async () => {
    await call('GET', '/v1/search?q=bonk');
    const coinCalls = cgCalls.filter((u) => u.includes('/coins/')).length;
    expect(coinCalls).toBeLessThan(5); // bonk itself is mapped via the pool search, not /coins
    expect(cgCalls.some((u) => u.includes('/coins/bonk?'))).toBe(false);
    const n = cgCalls.length;
    await call('GET', '/v1/search?q=BONK');
    expect(cgCalls.length).toBe(n);
  });
  it('an address is returned as is; bad queries are 400', async () => {
    const a = await call('GET', `/v1/search?q=${BONK}`);
    expect(a.body.results).toEqual([{ mint: BONK, name: null, symbol: null, imageUrl: null, listed: false, marketCapRank: null, liquidityUsd: null, priceUsd: null, copycat: false }]);
    expect(cgCalls.length).toBe(0);
    expect((await call('GET', '/v1/search?q=b')).body).toMatchObject({ error: 'invalid_query' });
    expect((await call('GET', `/v1/search?q=${'x'.repeat(41)}`)).body).toMatchObject({ error: 'invalid_query' });
    expect((await call('GET', '/v1/search')).status).toBe(400);
    const none = await call('GET', '/v1/search?q=zzqx');
    expect(none.body.results).toEqual([]);
  });
  it('502 only when both CoinGecko lookups fail', async () => {
    cgFail = true;
    expect((await call('GET', '/v1/search?q=bonk')).body).toMatchObject({ error: 'upstream_error' });
  });
});
