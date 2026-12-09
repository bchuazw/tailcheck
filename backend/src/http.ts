// Shared HTTP helpers: JSON responses, errors, CoinGecko attribution.

export interface Env {
  COINGECKO_API_KEY: string;
  SOLANA_RPC_MAINNET?: string;
  SOLANA_RPC_DEVNET?: string;
  ATTRIBUTION_UTM?: string;
  /** Durable Object namespace for the per-IP rate limiter. */
  RL?: DurableObjectNamespace;
}

/**
 * Attribution per CoinGecko's attribution guide (brand.coingecko.com/resources/attribution-guide):
 * "Powered by CoinGecko API" linking to https://www.coingecko.com/en/api/ is an accepted line for both
 * CoinGecko market data and GeckoTerminal on-chain data served through the CoinGecko API.
 * The optional UTM suffix is allowed by the guide.
 */
export function attribution(env?: Pick<Env, 'ATTRIBUTION_UTM'>) {
  const utm = env?.ATTRIBUTION_UTM || 'tailcheck';
  return {
    text: 'Powered by CoinGecko API',
    url: `https://www.coingecko.com/en/api/?utm_source=${encodeURIComponent(utm)}&utm_medium=referral`,
  };
}

const BASE_HEADERS: Record<string, string> = {
  'content-type': 'application/json; charset=utf-8',
  'access-control-allow-origin': '*',
  'access-control-allow-methods': 'GET, POST, OPTIONS',
  'access-control-allow-headers': 'content-type',
  'x-content-type-options': 'nosniff',
};

export function json(body: unknown, status = 200, extra: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(body), { status, headers: { ...BASE_HEADERS, ...extra } });
}

export class HttpError extends Error {
  constructor(public status: number, public code: string, message: string) {
    super(message);
  }
}

export function errorResponse(status: number, code: string, message: string, extra: Record<string, string> = {}): Response {
  return json({ error: code, message }, status, extra);
}

export function corsPreflight(): Response {
  return new Response(null, { status: 204, headers: BASE_HEADERS });
}

/** Parse a numeric string/number from upstream into a finite number or null. */
export function num(v: unknown): number | null {
  if (v === null || v === undefined || v === '') return null;
  const n = typeof v === 'number' ? v : Number(v);
  return Number.isFinite(n) ? n : null;
}

/** Round to a sensible number of significant digits so JSON stays compact. */
export function round(n: number | null, sig = 6): number | null {
  if (n === null || !Number.isFinite(n)) return null;
  if (n === 0) return 0;
  return Number(n.toPrecision(sig));
}

const ENTITIES: Record<string, string> = { '&amp;': '&', '&lt;': '<', '&gt;': '>', '&quot;': '"', '&#39;': "'", '&#x27;': "'" };
/** GeckoTerminal returns some names HTML-escaped ("W&amp;K"); decode the common entities. */
export function decodeEntities(s: string | null | undefined): string | null {
  if (s === null || s === undefined) return null;
  return s.replace(/&(amp|lt|gt|quot|#39|#x27);/g, (m) => ENTITIES[m] ?? m);
}

export function withTimeout(ms: number): AbortSignal {
  return AbortSignal.timeout(ms);
}
