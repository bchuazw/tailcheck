// Tiny Jest/Vitest-style `expect` on top of node:assert (vitest's native bundler binaries are
// blocked by Windows Application Control on the dev machine, so tests run on node:test + tsx).
import assert from 'node:assert/strict';
export { describe, it, beforeEach } from 'node:test';

const ARRAY_CONTAINING = Symbol('arrayContaining');
type Containing = { [ARRAY_CONTAINING]: unknown[] };

function matchObject(actual: unknown, expected: unknown): boolean {
  if (expected && typeof expected === 'object' && ARRAY_CONTAINING in (expected as object)) {
    const want = (expected as Containing)[ARRAY_CONTAINING];
    return Array.isArray(actual) && want.every((w) => actual.some((a) => matchObject(a, w)));
  }
  if (expected instanceof RegExp) return typeof actual === 'string' && expected.test(actual);
  if (expected && typeof expected === 'object') {
    if (!actual || typeof actual !== 'object') return false;
    if (Array.isArray(expected)) {
      return Array.isArray(actual) && actual.length === expected.length && expected.every((e, i) => matchObject(actual[i], e));
    }
    return Object.entries(expected).every(([k, v]) => matchObject((actual as Record<string, unknown>)[k], v));
  }
  return Object.is(actual, expected);
}

function matchers(actual: unknown, negate: boolean) {
  const check = (ok: boolean, msg: string) => assert.ok(negate ? !ok : ok, (negate ? 'NOT ' : '') + msg);
  const fmt = (v: unknown) => JSON.stringify(v)?.slice(0, 400);
  return {
    toBe: (e: unknown) => check(Object.is(actual, e), `expected ${fmt(actual)} to be ${fmt(e)}`),
    toEqual: (e: unknown) => {
      let ok = true;
      try {
        assert.deepStrictEqual(actual, e);
      } catch {
        ok = e && typeof e === 'object' && ARRAY_CONTAINING in (e as object) ? matchObject(actual, e) : false;
      }
      check(ok, `expected ${fmt(actual)} to equal ${fmt(e)}`);
    },
    toMatch: (re: RegExp) => check(typeof actual === 'string' && re.test(actual), `expected ${fmt(actual)} to match ${re}`),
    toContain: (e: unknown) => check((actual as unknown[] | string).includes(e as never), `expected ${fmt(actual)} to contain ${fmt(e)}`),
    toMatchObject: (e: unknown) => check(matchObject(actual, e), `expected ${fmt(actual)} to match ${fmt(e)}`),
    toBeGreaterThan: (n: number) => check((actual as number) > n, `expected ${fmt(actual)} > ${n}`),
    toBeGreaterThanOrEqual: (n: number) => check((actual as number) >= n, `expected ${fmt(actual)} >= ${n}`),
    toBeLessThan: (n: number) => check((actual as number) < n, `expected ${fmt(actual)} < ${n}`),
    toBeTruthy: () => check(!!actual, `expected ${fmt(actual)} to be truthy`),
    toBeNull: () => check(actual === null, `expected ${fmt(actual)} to be null`),
  };
}

export function expect(actual: unknown) {
  return { ...matchers(actual, false), not: matchers(actual, true) };
}
expect.arrayContaining = (items: unknown[]): Containing => ({ [ARRAY_CONTAINING]: items });
