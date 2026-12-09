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

// Accounts "on chain" for the mocked RPC.
let CHAIN: Record<string, unknown> = {};
let cgCalls: string[] = [];
let cgFail = false;
/** Fail (HTTP 500) only CoinGecko calls whose URL contains this string. */
let cgFailMatch: string | null = null;

function resetChain() {
  CHAIN = {
    [EMPTY]: tokenAccount(OWNER, BONK, '0', 5),
    [DUST]: tokenAccount(OWNER, DUST_MINT, '42069000000', 6),
    [BIG]: tokenAccount(OWNER, BONK, '100000000000000', 5), // 1e9 BONK ~ $1,900
    [T22_EMPTY]: tokenAccount(OWNER, DUST_MINT, '0', 6, TOKEN22),
    [FOREIGN]: tokenAccount(STRANGER, BONK, '0', 5),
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
    if (p === `/onchain/networks/solana/tokens/${BONK}`) return okJson(fx('bonk_token'));
    if (p === `/onchain/networks/solana/tokens/${BONK}/info`) return okJson(fx('bonk_info'));
    if (p === `/onchain/networks/solana/tokens/${BONK}/holders_chart`) return okJson(fx('bonk_hc'));
    if (p.includes('/ohlcv/')) return okJson(fx('ohlcv'));
    if (p.startsWith('/onchain/simple/networks/solana/token_price/')) {
      const s = fx('simple');
      s.data.attributes.token_prices[DUST_MINT] = '0.000004';
      s.data.attributes.total_reserve_in_usd[DUST_MINT] = '1500';
      return okJson(s);
    }
    if (p.startsWith('/onchain/networks/solana/tokens/multi/')) {
      const t = fx('bonk_token');
      return okJson({ data: p.includes(BONK) ? [t.data] : [], included: t.included });
    }
    if (p === '/onchain/networks/solana/new_pools' || p === '/onchain/networks/solana/trending_pools') return okJson(fx('new'));
    if (p.endsWith('/info') && !p.includes(STRANGER)) return okJson({ data: { attributes: { mint_authority: 'no', freeze_authority: 'no', holders: { count: 50 } } } });
    return okJson({ errors: [{ status: '404' }] }, 404);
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
    expect(b).toMatchObject({ mint: BONK, symbol: 'Bonk', mintAuthority: false, freezeAuthority: false, honeypot: 'unknown', coingeckoCoinId: 'bonk', gtVerified: true });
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
  const msg = (domain = SIWS_DOMAIN, who = addr) =>
    Buffer.from(`${domain} wants you to sign in with your Solana account:\n${who}\n\nSign in to Tailcheck\n\nIssued At: 2026-12-09T00:00:00Z`);
  const signed = (m: Buffer) => ({ address: addr, signedMessage: m.toString('base64'), signature: edSign(null, m, privateKey).toString('base64') });

  it('verifies a valid signature and checks the SGT', async () => {
    const r = await call('POST', '/v1/siws/verify', signed(msg()));
    expect(r.status).toBe(200);
    expect(r.body).toMatchObject({ verified: true, seekerGenesis: false });
  });
  it('rejects a bad signature, a wrong domain and someone else’s address', async () => {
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
  });
  it('validates the body', async () => {
    expect((await call('POST', '/v1/siws/verify', { address: 'nope', signedMessage: 'aGk=', signature: 'aGk=' })).body).toMatchObject({ error: 'invalid_address' });
    expect((await call('POST', '/v1/siws/verify', { address: addr })).body).toMatchObject({ error: 'invalid_body' });
    expect((await call('GET', '/v1/siws/verify')).status).toBe(405);
  });
});
