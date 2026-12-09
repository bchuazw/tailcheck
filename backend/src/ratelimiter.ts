// Durable Object that counts requests per client IP in a fixed 60-second window. One object per
// IP (idFromName), so the count is exact across all Worker isolates and locations. Old-style
// fetch() interface so the module has no runtime-specific imports (keeps Node tests simple).

export const RATE_LIMIT = 120;
export const RATE_WINDOW_MS = 60_000;

export class RateLimiter {
  private start = 0;
  private n = 0;

  constructor(_state: unknown, _env: unknown) {}

  async fetch(): Promise<Response> {
    const now = Date.now();
    if (now - this.start >= RATE_WINDOW_MS) {
      this.start = now;
      this.n = 0;
    }
    this.n++;
    const ok = this.n <= RATE_LIMIT;
    const retryAfter = Math.ceil((this.start + RATE_WINDOW_MS - now) / 1000);
    return new Response(ok ? 'ok' : 'limited', { status: ok ? 200 : 429, headers: { 'retry-after': String(retryAfter) } });
  }
}
