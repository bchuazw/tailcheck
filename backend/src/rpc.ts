// Minimal Solana JSON-RPC client with endpoint fallback, timeouts and rate-limit handling.

import { Env, HttpError } from './http';

export type Cluster = 'mainnet' | 'devnet';

export const TOKEN_PROGRAM = 'TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA';
export const TOKEN_2022_PROGRAM = 'TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb';

const PUBLIC: Record<Cluster, string[]> = {
  // Free public endpoints (checked 2026-12-09). api.mainnet-beta answers 403 to Cloudflare egress
  // IPs, so Pocket Network's public endpoint goes first. Pocket does not index SPL Token (Tokenkeg)
  // accounts by owner; wallet.ts falls back to an account list from Jupiter for that one call.
  // Set SOLANA_RPC_MAINNET (e.g. a free Helius key) for production reliability.
  mainnet: ['https://solana.api.pocket.network', 'https://api.mainnet-beta.solana.com'],
  // Every keyless devnet endpoint we found refuses Cloudflare egress (403) or rate-limits it (429),
  // so devnet needs SOLANA_RPC_DEVNET (e.g. a free Helius devnet URL). These are best-effort.
  devnet: ['https://solana-devnet.api.onfinality.io/public', 'https://api.devnet.solana.com'],
};

export function endpoints(env: Env, cluster: Cluster): string[] {
  const custom = cluster === 'mainnet' ? env.SOLANA_RPC_MAINNET : env.SOLANA_RPC_DEVNET;
  return [...(custom ? [custom] : []), ...PUBLIC[cluster]];
}

/** A JSON-RPC level error (the node answered, but rejected the request). */
export class RpcError extends Error {
  constructor(public code: number, message: string, public data?: unknown) {
    super(message);
  }
}

export function parseCluster(v: string | null | undefined): Cluster {
  if (v === null || v === undefined || v === '' || v === 'mainnet' || v === 'mainnet-beta') return 'mainnet';
  if (v === 'devnet') return 'devnet';
  throw new HttpError(400, 'invalid_cluster', 'cluster must be "mainnet" or "devnet".');
}

let reqId = 1;

// The keyless devnet endpoint that accepts Cloudflare egress (OnFinality's public node) rate-limits
// bursts, so devnet calls go out one at a time with a small gap, and rate-limit answers back off.
let devnetChain: Promise<void> = Promise.resolve();
const DEVNET_GAP_MS = 250;
function devnetSlot(): Promise<void> {
  const slot = devnetChain.then(() => new Promise<void>((r) => setTimeout(r, DEVNET_GAP_MS)));
  devnetChain = slot.catch(() => undefined);
  return slot;
}
const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms));

/* eslint-disable @typescript-eslint/no-explicit-any */
export async function rpc<T = any>(env: Env, cluster: Cluster, method: string, params: unknown[], timeoutMs = 10000, attempts?: number): Promise<T> {
  const urls = endpoints(env, cluster);
  let lastTransport = false;
  let lastRpcError: RpcError | null = null;
  // Rotate through the endpoints (load-balanced public nodes differ: some Pocket nodes do not index
  // token accounts, the next request often lands on one that does).
  const maxAttempts = attempts ?? (cluster === 'devnet' ? urls.length * 3 + 2 : urls.length * 2 + 1);
  for (let attempt = 0; attempt < maxAttempts; attempt++) {
    const url = urls[attempt % urls.length];
    if (cluster === 'devnet') {
      await devnetSlot();
      if (attempt > 0) await sleep(Math.min(3000, 400 * attempt));
    }
    let res: Response;
    try {
      res = await fetch(url, {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({ jsonrpc: '2.0', id: reqId++, method, params }),
        signal: AbortSignal.timeout(timeoutMs),
      });
    } catch {
      console.warn('rpc transport error', new URL(url).host, method);
      lastTransport = true;
      continue;
    }
    if (res.status === 429 || res.status >= 500 || res.status === 403 || res.status === 401) {
      console.warn('rpc http', res.status, new URL(url).host, method);
      lastTransport = true;
      if (attempt >= urls.length - 1) await new Promise((r) => setTimeout(r, 400));
      continue;
    }
    let body: any;
    try {
      body = await res.json();
    } catch {
      lastTransport = true;
      continue;
    }
    if (body?.error) {
      const code = Number(body.error.code);
      // "Request blocked" / method not allowed on a public node, or node rate limiting: try the next one.
      if ((code === -32602 && /blocked|token|secondary ind/i.test(String(body.error.message))) || /secondary ind/i.test(String(body.error.message)) || code === -32429 || code === -32029 || code === -32005 || code === 429 || code === 403 || code === -32401) {
        console.warn('rpc refused', code, new URL(url).host, method);
        lastTransport = true;
        continue;
      }
      const err = new RpcError(code, String(body.error.message ?? 'RPC error'), body.error.data);
      // Reads are idempotent: any node-side error -> try the next endpoint. sendTransaction errors
      // are semantic (simulation failure etc.) and are returned to the caller as-is.
      if (method !== 'sendTransaction' && attempt < maxAttempts - 1) {
        console.warn('rpc error, trying next endpoint', code, new URL(url).host, method, err.message.slice(0, 120));
        lastRpcError = err;
        continue;
      }
      throw err;
    }
    return body.result as T;
  }
  if (lastRpcError && !lastTransport) throw lastRpcError;
  if (lastTransport) throw new HttpError(503, 'rpc_unavailable', 'The Solana network is busy right now. Please try again shortly.');
  throw new HttpError(502, 'rpc_error', 'Could not reach the Solana network.');
}

/** getMultipleAccounts in chunks of 50 (Pocket's public endpoint caps inputs at 50), 4 in flight. */
export async function getMultipleAccounts(env: Env, cluster: Cluster, addrs: string[], encoding: 'jsonParsed' | 'base64'): Promise<any[]> {
  const chunks: string[][] = [];
  for (let i = 0; i < addrs.length; i += 50) chunks.push(addrs.slice(i, i + 50));
  const results: any[][] = new Array(chunks.length);
  let next = 0;
  const worker = async () => {
    while (next < chunks.length) {
      const idx = next++;
      const r = await rpc<{ value: any[] }>(env, cluster, 'getMultipleAccounts', [chunks[idx], { encoding, commitment: 'confirmed' }]);
      results[idx] = r.value;
    }
  };
  await Promise.all(Array.from({ length: Math.min(4, chunks.length) }, worker));
  return results.flat();
}
