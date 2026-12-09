// GET /v1/exit/{mint}?amount=<ui amount>&usd=<usd size>: "Can I actually sell?" A Jupiter quote to
// sell the token for SOL, compared with the CoinGecko price. Also used (time-boxed) by /v1/token.

import { cached } from '../cache';
import { cg, Json } from '../coingecko';
import { attribution, Env, HttpError, num, round } from '../http';
import { readMint } from '../token2022';

const WSOL = 'So11111111111111111111111111111111111111112';
const JUP_QUOTE = 'https://lite-api.jup.ag/swap/v1/quote';
export const EXIT_SLIPPAGE_BPS = 300;
export const EXIT_DEFAULT_USD = 100;
export const EXIT_CACHE_SEC = 30;
/** Jupiter answers these (HTTP 400) when there is no way to swap the token. */
const NO_ROUTE_CODES = new Set(['COULD_NOT_FIND_ANY_ROUTE', 'NO_ROUTES_FOUND', 'TOKEN_NOT_TRADABLE', 'ROUTE_NOT_FOUND']);

export interface JupQuote {
  routeFound: boolean;
  outLamports: number | null;
  /** Percent (Jupiter reports a fraction). */
  priceImpactPct: number | null;
  routeLabels: string[];
}

/** UI amount string ("1000000", "12.5") -> raw integer units, or null if malformed / too precise. */
export function toRaw(ui: string, decimals: number): bigint | null {
  const m = /^(\d+)(?:\.(\d+))?$/.exec(ui.trim());
  if (!m) return null;
  const frac = (m[2] ?? '').replace(/0+$/, '');
  if (frac.length > decimals) return null;
  return BigInt(m[1]) * 10n ** BigInt(decimals) + BigInt((frac + '0'.repeat(decimals)).slice(0, decimals) || '0');
}

/** A float token amount -> raw units (rounded down), via a fixed-point string. */
export function floatToRaw(ui: number, decimals: number): bigint | null {
  if (!Number.isFinite(ui) || ui <= 0) return null;
  const s = ui.toFixed(Math.min(decimals, 20));
  if (/e/i.test(s)) return null;
  return toRaw(s, decimals);
}

/** Jupiter sell quote (token -> SOL), cached 30 s. Throws on transport / server errors (never cached). */
export function jupQuote(mint: string, raw: bigint, timeoutMs = 8000): Promise<JupQuote> {
  return cached(`jup:${mint}:${raw}`, EXIT_CACHE_SEC, async () => {
    const url = `${JUP_QUOTE}?inputMint=${mint}&outputMint=${WSOL}&amount=${raw}&slippageBps=${EXIT_SLIPPAGE_BPS}`;
    let res: Response;
    try {
      res = await fetch(url, { signal: AbortSignal.timeout(timeoutMs) });
    } catch {
      throw new HttpError(504, 'upstream_timeout', 'The swap quote took too long. Please try again.');
    }
    const body = (await res.json().catch(() => null)) as Json;
    if (res.ok && body?.outAmount !== undefined) {
      const labels: string[] = [];
      for (const r of Array.isArray(body.routePlan) ? body.routePlan : []) {
        const l = r?.swapInfo?.label;
        if (typeof l === 'string' && l && !labels.includes(l)) labels.push(l);
      }
      const impact = num(body.priceImpactPct);
      return { routeFound: true, outLamports: num(body.outAmount), priceImpactPct: impact === null ? null : Math.round(impact * 100 * 100) / 100, routeLabels: labels };
    }
    if (res.status === 400 && NO_ROUTE_CODES.has(String(body?.errorCode))) {
      return { routeFound: false, outLamports: null, priceImpactPct: null, routeLabels: [] };
    }
    if (res.status === 429) throw new HttpError(503, 'upstream_busy', 'Swap quotes are busy right now. Please try again in a minute.');
    throw new HttpError(502, 'upstream_error', 'Swap quotes are temporarily unavailable.');
  });
}

export interface ExitResult {
  mint: string;
  inAmount: number;
  inAmountRaw: string;
  inUsd: number | null;
  outSol: number | null;
  outUsd: number | null;
  priceImpactPct: number | null;
  effectiveLossPct: number | null;
  routeFound: boolean;
  routeLabel: string | null;
  routeLabels: string[];
  slippageBps: number;
}

export function exitResult(mint: string, raw: bigint, decimals: number, q: JupQuote, priceUsd: number | null, solPriceUsd: number | null): ExitResult {
  const inAmount = Number(raw) / 10 ** decimals;
  const inUsd = priceUsd !== null ? inAmount * priceUsd : null;
  const outSol = q.outLamports !== null ? q.outLamports / 1e9 : null;
  const outUsd = outSol !== null && solPriceUsd !== null ? outSol * solPriceUsd : null;
  const loss = inUsd !== null && inUsd > 0 && outUsd !== null ? ((inUsd - outUsd) / inUsd) * 100 : null;
  return {
    mint,
    inAmount: round(inAmount, 12)!,
    inAmountRaw: raw.toString(),
    inUsd: round(inUsd),
    outSol: round(outSol, 9),
    outUsd: round(outUsd),
    priceImpactPct: q.priceImpactPct,
    effectiveLossPct: loss === null ? null : Math.round(loss * 100) / 100,
    routeFound: q.routeFound,
    routeLabel: q.routeLabels[0] ?? null,
    routeLabels: q.routeLabels,
    slippageBps: EXIT_SLIPPAGE_BPS,
  };
}

/**
 * Time-boxed exit check for the token page: quote selling `usd` worth. null when it cannot be sized
 * (no price / decimals) or Jupiter does not answer in time.
 */
export async function exitForUsd(
  mint: string,
  decimals: number | null,
  priceUsd: number | null,
  solPriceUsd: number | null,
  usd = EXIT_DEFAULT_USD,
  timeoutMs = 2500,
): Promise<ExitResult | null> {
  if (mint === WSOL || decimals === null || !priceUsd || priceUsd <= 0) return null;
  const raw = floatToRaw(usd / priceUsd, decimals);
  if (!raw || raw <= 0n) return null;
  try {
    const q = await jupQuote(mint, raw, timeoutMs);
    return exitResult(mint, raw, decimals, q, priceUsd, solPriceUsd);
  } catch {
    return null;
  }
}

/** Prices of the token and SOL from one CoinGecko simple-price call. */
async function prices(env: Env, mint: string, ctx?: ExecutionContext): Promise<{ priceUsd: number | null; solPriceUsd: number | null }> {
  const r = await cg.simplePrice(env, [mint, WSOL], ctx).catch(() => null);
  const p = r?.data?.attributes?.token_prices ?? {};
  return { priceUsd: num(p[mint]), solPriceUsd: num(p[WSOL]) };
}

export async function getExit(env: Env, mint: string, amountParam: string | null, usdParam: string | null, ctx?: ExecutionContext) {
  if (mint === WSOL) throw new HttpError(400, 'invalid_mint', 'This is wrapped SOL; there is nothing to sell it for.');
  let usd: number | null = null;
  if (amountParam === null || amountParam === '') {
    usd = usdParam === null || usdParam === '' ? EXIT_DEFAULT_USD : num(usdParam);
    if (usd === null || usd <= 0 || usd > 10_000_000) throw new HttpError(400, 'invalid_amount', 'usd must be a positive number (at most 10,000,000).');
  } else if (!/^\d+(\.\d+)?$/.test(amountParam.trim()) || Number(amountParam) <= 0) {
    throw new HttpError(400, 'invalid_amount', 'amount must be a positive token amount, e.g. 1000000 or 12.5.');
  }
  return cached(
    `resp:exit:${mint}:${amountParam ?? ''}:${usd ?? ''}`,
    EXIT_CACHE_SEC,
    async () => {
      const [mintAcc, px] = await Promise.all([readMint(env, mint, ctx).catch(() => undefined), prices(env, mint, ctx)]);
      let decimals = mintAcc?.decimals ?? null;
      if (decimals === null) {
        // RPC unavailable (or not a mint): CoinGecko also knows the decimals.
        const tok = await cg.tokenWithPools(env, mint, ctx).catch(() => null);
        decimals = num(tok?.data?.attributes?.decimals);
      }
      if (decimals === null) {
        if (mintAcc === null) throw new HttpError(404, 'token_not_found', 'This address is not a token mint.');
        throw new HttpError(503, 'rpc_unavailable', 'The Solana network is busy right now. Please try again shortly.');
      }
      let raw: bigint | null;
      if (usd !== null) {
        if (px.priceUsd === null) throw new HttpError(400, 'amount_required', 'CoinGecko has no price for this token, so pass amount (in tokens) instead of usd.');
        raw = floatToRaw(usd / px.priceUsd, decimals);
      } else {
        raw = toRaw(amountParam!, decimals);
        if (raw === null) throw new HttpError(400, 'invalid_amount', `amount has more than ${decimals} decimal places.`);
      }
      if (!raw || raw <= 0n) throw new HttpError(400, 'invalid_amount', 'The amount is too small to quote.');
      const q = await jupQuote(mint, raw);
      return { ...exitResult(mint, raw, decimals, q, px.priceUsd, px.solPriceUsd), updatedAt: new Date().toISOString(), attribution: attribution(env) };
    },
    ctx,
  );
}
