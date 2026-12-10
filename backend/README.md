# Tailcheck API (backend)

Cloudflare Worker that sits between the Tailcheck Android app and CoinGecko, so the CoinGecko
Pro API key never ships in the APK. It also reads Solana holdings, runs the verdict engine and
builds the wallet clean-up transactions.

- Live: https://tailcheck-api.brian-aa8.workers.dev (Worker `tailcheck-api`)
- Contract, examples and the verdict rules table: [API.md](API.md)
- Data: CoinGecko API on-chain (GeckoTerminal) endpoints. Every response carries an
  `attribution` object ("Powered by CoinGecko API"); the app must show it next to the data.

## Layout

```
src/index.ts          router, per-IP rate limit, JSON errors
src/ratelimiter.ts    Durable Object: exact 120 req/min per client IP
src/verdict.ts        verdict engine (pure, unit-tested); thresholds in `T`, weights in `POINTS`
src/market.ts         CoinGecko JSON -> typed market/info/holders/chart data
src/coingecko.ts      CoinGecko Pro client + per-endpoint cache TTLs
src/cache.ts          2-level cache (in-isolate Map + Workers Cache API) with request coalescing
src/rpc.ts            Solana JSON-RPC with endpoint fallback, timeouts, retries
src/token2022.ts      mint account parsing: SPL Token vs Token-2022, trap extensions
src/impostor.ts       same-ticker check against CoinGecko-listed Solana coins (cached 1 h)
src/routes/*.ts       token, exit, search, watch, radar, wallet, reclaim, send/tx, siws
test/*.test.ts        verdict engine + route tests (fetch mocked; fixtures are real CoinGecko responses)
scripts/devnet-demo-wallet.ts   seeds a devnet wallet with empty + dust token accounts
scripts/devnet-e2e.ts           wallet -> build -> sign -> send -> status, against the live API
scripts/local-call.ts           call the Worker handler in Node with .dev.vars (dev helper)
```

## Commands

```bash
npm install
npm test                 # node:test + tsx (103 tests)
npm run typecheck
npx wrangler deploy
```

`npm test` uses Node's built-in test runner because vitest's native bundler binaries (rolldown /
rollup) and `wrangler dev`'s `workerd` binary are blocked by Windows Application Control on the dev
machine. `scripts/local-call.ts` replaces `wrangler dev` for local calls:

```bash
MSYS_NO_PATHCONV=1 npx tsx scripts/local-call.ts GET /v1/token/DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263
```

## Secrets

Never commit keys. `.dev.vars`, `.wrangler/`, `node_modules/` and `scripts/.keys/` are gitignored.

```bash
# CoinGecko Pro key (required) - read from the local env file, never echoed
grep '^COINGECKO_API_KEY=' ~/.longtail/coingecko.env | cut -d= -f2- | tr -d '\r\n" ' | npx wrangler secret put COINGECKO_API_KEY

# Strongly recommended: a keyed Solana RPC (e.g. free Helius plan)
npx wrangler secret put SOLANA_RPC_MAINNET   # https://mainnet.helius-rpc.com/?api-key=...
npx wrangler secret put SOLANA_RPC_DEVNET    # https://devnet.helius-rpc.com/?api-key=...
```

Why the RPC secrets matter: the Solana Foundation public RPCs (`api.mainnet-beta`, `api.devnet`)
answer **403 to Cloudflare Worker egress IPs**. Without a keyed RPC, mainnet runs on Pocket
Network's public endpoint (which does not index SPL-Token accounts by owner, so the Worker gets
that account list from Jupiter's public holdings API and re-reads every account on chain), and
**devnet does not work at all** (every keyless devnet RPC we found returns 403/429 to Workers).

For local scripts generate `.dev.vars` from the env file:

```bash
grep '^COINGECKO_API_KEY=' ~/.longtail/coingecko.env | tr -d '\r' > .dev.vars
```

## Devnet demo of the clean-up flow

```bash
# 1. Seed the demo wallet (the phone's devnet address). Creates a throwaway payer in scripts/.keys/.
npx tsx scripts/devnet-demo-wallet.ts <OWNER> --empty 3 --dust 3 --t22 1 --fund 0.01
#    The devnet RPC faucet is closed ("Request test SOL at https://faucet.solana.com"): on first run
#    the script prints the payer address; fund it with ~0.5 devnet SOL at faucet.solana.com and re-run.
# 2. Set SOLANA_RPC_DEVNET (see above), then in the app: wallet (cluster=devnet) -> Clean up.
# 3. Or verify without the phone (uses a throwaway owner key in scripts/.keys/):
npx tsx scripts/devnet-e2e.ts --print-owner        # owner address to seed in step 1
npx tsx scripts/devnet-e2e.ts                      # wallet -> build -> sign -> send -> status
```

## Caching and CoinGecko budget (Analyst: 500 req/min, 500k/month)

| Data | TTL |
| --- | --- |
| token + top pools, holders chart, OHLCV, info | 60 s / 120 s / 120 s / 120 s |
| `/v1/token` response | 60 s, 15 s if `DATA_PARTIAL` (verdict shared with watch/wallet/radar for 300 s, its level for 6 h) |
| tokens/multi, simple price | 60 s |
| `/v1/watch` response | 45 s |
| trending / new pools, `/v1/radar` response | 120 s / 180 s |
| `/v1/wallet` response | 20 s (`?fresh=1` bypasses, e.g. after a clean-up) |
| `/v1/exit` response, Jupiter quotes | 30 s |
| mint account read (Token-2022 extensions) | 5 min |
| CoinGecko `/search`, `/coins/{id}` (impostor check, search) | 1 h |
| `/v1/search` response | 5 min |

An uncached token check costs 5-6 CoinGecko calls (plus, for unlisted tokens, up to 5 more for the
impostor check the first time a ticker is seen in an hour); a 30-mint watch costs 2; a radar refresh costs
2 + up to 20 (info per token, cached 120 s). Concurrent identical misses share one upstream call.
