// Dev helper: call the Worker handler in Node with the key from .dev.vars (never printed).
// Usage: npx tsx scripts/local-call.ts GET /v1/token/<mint> [jsonBody]
import { readFileSync } from 'node:fs';
import { handle } from '../src/index';

const vars = Object.fromEntries(
  readFileSync(new URL('../.dev.vars', import.meta.url), 'utf8')
    .split(/\r?\n/)
    .filter((l) => l.includes('='))
    .map((l) => [l.slice(0, l.indexOf('=')), l.slice(l.indexOf('=') + 1).trim()]),
);
const [method = 'GET', path = '/v1/health', body] = process.argv.slice(2);
const res = await handle(new Request('http://local' + path, { method, body, headers: body ? { 'content-type': 'application/json' } : {} }), vars as never);
console.log('HTTP', res.status);
console.log(await res.text());
