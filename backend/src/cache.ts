// Two-level cache: an in-isolate Map (always works, incl. *.workers.dev and tests) plus the
// Workers Cache API (shared per colo when available). Concurrent misses for the same key share
// one upstream call, so a burst of widget/alert requests never fans out to CoinGecko.

type Entry = { exp: number; value: unknown };

const L1 = new Map<string, Entry>();
const INFLIGHT = new Map<string, Promise<unknown>>();
const L1_MAX = 2000;
const CACHE_ORIGIN = 'https://cache.tailcheck.internal/';

function l1Get(key: string): unknown | undefined {
  const e = L1.get(key);
  if (!e) return undefined;
  if (e.exp < Date.now()) {
    L1.delete(key);
    return undefined;
  }
  return e.value;
}

function l1Set(key: string, value: unknown, ttlSec: number) {
  if (L1.size >= L1_MAX) {
    // Drop the oldest ~10% (Map iterates in insertion order).
    let n = Math.ceil(L1_MAX / 10);
    for (const k of L1.keys()) {
      L1.delete(k);
      if (--n <= 0) break;
    }
  }
  L1.set(key, { exp: Date.now() + ttlSec * 1000, value });
}

function edgeCache(): Cache | null {
  try {
    const c = (globalThis as unknown as { caches?: { default?: Cache } }).caches;
    return c?.default ?? null;
  } catch {
    return null;
  }
}

/** Peek without fetching (used for "lite" verdicts that reuse a cached full verdict). */
export async function peek<T>(key: string): Promise<T | undefined> {
  const v = l1Get(key);
  if (v !== undefined) return v as T;
  const c = edgeCache();
  if (!c) return undefined;
  try {
    const r = await c.match(CACHE_ORIGIN + encodeURIComponent(key));
    if (!r) return undefined;
    return (await r.json()) as T;
  } catch {
    return undefined;
  }
}

/** `ttl` may be a function of the computed value (e.g. shorter TTL for partial data). */
export async function cached<T>(key: string, ttl: number | ((v: T) => number), fn: () => Promise<T>, ctx?: ExecutionContext): Promise<T> {
  const ttlOf = (v: T) => (typeof ttl === 'function' ? ttl(v) : ttl);
  const v = l1Get(key);
  if (v !== undefined) return v as T;

  const pending = INFLIGHT.get(key);
  if (pending) return pending as Promise<T>;

  const p = (async () => {
    const c = edgeCache();
    const url = CACHE_ORIGIN + encodeURIComponent(key);
    if (c) {
      try {
        const r = await c.match(url);
        if (r) {
          const val = (await r.json()) as T;
          l1Set(key, val, Math.min(ttlOf(val), 30));
          return val;
        }
      } catch {
        /* cache miss */
      }
    }
    const val = await fn();
    const ttlSec = ttlOf(val);
    l1Set(key, val, ttlSec);
    if (c) {
      const put = c
        .put(url, new Response(JSON.stringify(val), { headers: { 'content-type': 'application/json', 'cache-control': `public, max-age=${ttlSec}` } }))
        .catch(() => undefined);
      if (ctx) ctx.waitUntil(put);
    }
    return val;
  })();

  INFLIGHT.set(key, p);
  try {
    return await p;
  } finally {
    INFLIGHT.delete(key);
  }
}

/** Write a value into both cache levels. */
export function store(key: string, value: unknown, ttlSec: number, ctx?: ExecutionContext) {
  l1Set(key, value, ttlSec);
  const c = edgeCache();
  if (!c) return;
  const put = c
    .put(CACHE_ORIGIN + encodeURIComponent(key), new Response(JSON.stringify(value), { headers: { 'content-type': 'application/json', 'cache-control': `public, max-age=${ttlSec}` } }))
    .catch(() => undefined);
  if (ctx) ctx.waitUntil(put);
}

/** Test helper. */
export function clearCache() {
  L1.clear();
  INFLIGHT.clear();
}
