// Tailcheck API: Cloudflare Worker entry point and router.

import { attribution, corsPreflight, Env, errorResponse, HttpError, json } from './http';
import { parseCluster, RpcError } from './rpc';
import { getExit } from './routes/exit';
import { getRadar } from './routes/radar';
import { getSearch } from './routes/search';
import { buildReclaim } from './routes/reclaim';
import { sendTx, txStatus } from './routes/send';
import { verifySiws } from './routes/siws';
import { getToken, isPartial } from './routes/token';
import { getWallet } from './routes/wallet';
import { getWatch } from './routes/watch';
import { isValidAddress, isValidSignature } from './validate';

import { RATE_LIMIT, RATE_WINDOW_MS } from './ratelimiter';

export { RateLimiter } from './ratelimiter';
export const VERSION = '1.0.0';

// Fallback in-isolate limiter (used when the Rate Limiting binding is absent, e.g. in tests).
const hits = new Map<string, { start: number; n: number }>();
function memoryLimit(key: string): boolean {
  const now = Date.now();
  const h = hits.get(key);
  if (!h || now - h.start > RATE_WINDOW_MS) {
    if (hits.size > 10_000) hits.clear();
    hits.set(key, { start: now, n: 1 });
    return true;
  }
  h.n++;
  return h.n <= RATE_LIMIT;
}

/**
 * Per-IP limit of 120 requests/minute. A cheap in-isolate counter rejects obvious bursts without a
 * round trip; the authoritative count lives in a per-IP Durable Object (exact across isolates and
 * locations). If the Durable Object is unreachable we fail open rather than break the app.
 */
async function allowed(env: Env, ip: string): Promise<{ ok: boolean; retryAfter: number }> {
  if (!memoryLimit(ip)) return { ok: false, retryAfter: 60 };
  if (!env.RL) return { ok: true, retryAfter: 0 };
  try {
    const stub = env.RL.get(env.RL.idFromName(ip));
    const r = await stub.fetch('https://rl/hit');
    return { ok: r.status !== 429, retryAfter: Number(r.headers.get('retry-after') ?? 60) };
  } catch {
    return { ok: true, retryAfter: 0 };
  }
}

async function readJson(req: Request): Promise<unknown> {
  const len = Number(req.headers.get('content-length') ?? 0);
  if (len > 64 * 1024) throw new HttpError(413, 'body_too_large', 'Request body is too large.');
  const text = await req.text();
  if (text.length > 64 * 1024) throw new HttpError(413, 'body_too_large', 'Request body is too large.');
  try {
    return JSON.parse(text);
  } catch {
    throw new HttpError(400, 'invalid_json', 'Request body must be valid JSON.');
  }
}

const ASSET_LINKS = [
  {
    relation: ['delegate_permission/common.handle_all_urls', 'delegate_permission/common.get_login_creds'],
    target: {
      namespace: 'android_app',
      package_name: 'com.tailcheck',
      sha256_cert_fingerprints: [
        '67:B4:06:1E:B0:68:D5:16:B9:71:44:11:0A:3E:5F:A5:B3:12:51:BE:EA:24:94:31:51:24:C3:CA:4C:99:45:B2',
        'F7:BC:16:A5:CA:3F:68:78:3E:61:94:E0:C6:F0:D7:FC:EB:47:36:83:47:18:80:28:9B:31:43:EC:3D:84:D9:5F',
      ],
    },
  },
];

const CACHE_HDR = (sec: number) => ({ 'cache-control': `public, max-age=${sec}` });

async function route(req: Request, env: Env, ctx?: ExecutionContext): Promise<Response> {
  const url = new URL(req.url);
  const path = url.pathname.replace(/\/+$/, '') || '/';
  const q = url.searchParams;
  const m = req.method;

  if (m === 'OPTIONS') return corsPreflight();

  // Digital Asset Links: lets Solana wallets verify that requests naming this domain really come
  // from the Tailcheck app (release and debug signing keys).
  if (path === '/.well-known/assetlinks.json') {
    return new Response(JSON.stringify(ASSET_LINKS), { headers: { 'content-type': 'application/json', ...CACHE_HDR(3600) } });
  }
  if (path === '/icon.png' || path === '/favicon.ico') {
    return Response.redirect('https://raw.githubusercontent.com/bchuazw/tailcheck/main/docs/icon.png', 302);
  }

  if (path === '/' || path === '/v1/health') {
    if (m !== 'GET') throw new HttpError(405, 'method_not_allowed', 'Use GET.');
    return json({
      ok: true,
      service: 'tailcheck-api',
      version: VERSION,
      coingecko: env.COINGECKO_API_KEY ? 'configured' : 'missing',
      time: new Date().toISOString(),
      attribution: attribution(env),
    });
  }

  let mm: RegExpMatchArray | null;

  if ((mm = path.match(/^\/v1\/token\/([^/]+)$/))) {
    if (m !== 'GET') throw new HttpError(405, 'method_not_allowed', 'Use GET.');
    const mint = decodeURIComponent(mm[1]);
    if (!isValidAddress(mint)) throw new HttpError(400, 'invalid_mint', 'Not a valid Solana token address (base58, 32 bytes).');
    const body = await getToken(env, mint, ctx);
    return json(body, 200, CACHE_HDR(isPartial(body) ? 10 : 30));
  }

  if ((mm = path.match(/^\/v1\/exit\/([^/]+)$/))) {
    if (m !== 'GET') throw new HttpError(405, 'method_not_allowed', 'Use GET.');
    const mint = decodeURIComponent(mm[1]);
    if (!isValidAddress(mint)) throw new HttpError(400, 'invalid_mint', 'Not a valid Solana token address (base58, 32 bytes).');
    return json(await getExit(env, mint, q.get('amount'), q.get('usd'), ctx), 200, CACHE_HDR(15));
  }

  if (path === '/v1/search') {
    if (m !== 'GET') throw new HttpError(405, 'method_not_allowed', 'Use GET.');
    return json(await getSearch(env, q.get('q'), ctx), 200, CACHE_HDR(60));
  }

  if (path === '/v1/watch') {
    if (m !== 'GET') throw new HttpError(405, 'method_not_allowed', 'Use GET.');
    return json(await getWatch(env, q.get('mints'), ctx), 200, CACHE_HDR(30));
  }

  if (path === '/v1/radar') {
    if (m !== 'GET') throw new HttpError(405, 'method_not_allowed', 'Use GET.');
    return json(await getRadar(env, q.get('kind'), ctx), 200, CACHE_HDR(60));
  }

  if ((mm = path.match(/^\/v1\/wallet\/([^/]+)$/))) {
    if (m !== 'GET') throw new HttpError(405, 'method_not_allowed', 'Use GET.');
    const owner = decodeURIComponent(mm[1]);
    if (!isValidAddress(owner)) throw new HttpError(400, 'invalid_owner', 'Not a valid Solana wallet address.');
    const cluster = parseCluster(q.get('cluster'));
    const fresh = q.get('fresh') === '1' || q.get('fresh') === 'true';
    return json(await getWallet(env, owner, cluster, fresh, ctx), 200, { 'cache-control': 'no-store' });
  }

  if (path === '/v1/reclaim/build') {
    if (m !== 'POST') throw new HttpError(405, 'method_not_allowed', 'Use POST.');
    return buildReclaim(env, (await readJson(req)) as object, q.get('cluster'));
  }

  if (path === '/v1/siws/verify') {
    if (m !== 'POST') throw new HttpError(405, 'method_not_allowed', 'Use POST.');
    return json(await verifySiws(env, await readJson(req)), 200, { 'cache-control': 'no-store' });
  }

  if (path === '/v1/send') {
    if (m !== 'POST') throw new HttpError(405, 'method_not_allowed', 'Use POST.');
    const body = await readJson(req);
    const cluster = parseCluster(q.get('cluster') ?? ((body as { cluster?: string })?.cluster || null));
    return json(await sendTx(env, cluster, body));
  }

  if ((mm = path.match(/^\/v1\/tx\/([^/]+)$/))) {
    if (m !== 'GET') throw new HttpError(405, 'method_not_allowed', 'Use GET.');
    const sig = decodeURIComponent(mm[1]);
    if (!isValidSignature(sig)) throw new HttpError(400, 'invalid_signature', 'Not a valid transaction signature.');
    return json(await txStatus(env, parseCluster(q.get('cluster')), sig), 200, { 'cache-control': 'no-store' });
  }

  throw new HttpError(404, 'not_found', 'Unknown route.');
}

export async function handle(req: Request, env: Env, ctx?: ExecutionContext): Promise<Response> {
  const ip = req.headers.get('cf-connecting-ip') ?? req.headers.get('x-forwarded-for')?.split(',')[0]?.trim() ?? 'unknown';
  if (req.method !== 'OPTIONS') {
    const a = await allowed(env, ip);
    if (!a.ok) {
      return errorResponse(429, 'rate_limited', `Too many requests: limit is ${RATE_LIMIT} per minute. Please slow down.`, { 'retry-after': String(a.retryAfter) });
    }
  }
  try {
    return await route(req, env, ctx);
  } catch (e) {
    if (e instanceof HttpError) return errorResponse(e.status, e.code, e.message);
    if (e instanceof RpcError) {
      console.warn('rpc error', e.code, e.message.slice(0, 200));
      return errorResponse(502, 'rpc_error', 'Could not read from the Solana network. Please try again.');
    }
    // Never leak internals or upstream payloads.
    console.error('unhandled', e instanceof Error ? e.message.slice(0, 200) : 'unknown');
    return errorResponse(500, 'internal_error', 'Something went wrong. Please try again.');
  }
}

export default {
  fetch: (req: Request, env: Env, ctx: ExecutionContext) => handle(req, env, ctx),
} satisfies ExportedHandler<Env>;
