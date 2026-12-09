# Tailcheck API

Base URL: `https://tailcheck-api.brian-aa8.workers.dev`

JSON everywhere, camelCase, numbers as numbers, `null` where unknown. CORS is open (`*`).

## Attribution (required in the app)

Every data response contains:

```json
"attribution": { "text": "Powered by CoinGecko API", "url": "https://www.coingecko.com/en/api/?utm_source=tailcheck&utm_medium=referral" }
```

This follows CoinGecko's attribution guide (brand.coingecko.com/resources/attribution-guide):
"Powered by CoinGecko API" linking to `coingecko.com/en/api` is an accepted line for both CoinGecko
market data and GeckoTerminal on-chain data served through the CoinGecko API, and the UTM suffix is
explicitly allowed. The guide also asks that you:

- show it in a visible spot close to the data (above or below the token card, radar list, widget);
- optionally use the official CoinGecko / GeckoTerminal logo from the brand kit, linked, with a
  manual "Data powered by" / "On-chain data provided by" label next to it; never modify the logo;
- never imply a partnership or endorsement, and never credit CoinGecko for non-CoinGecko data
  (SOL balances and token accounts come from Solana RPC, not CoinGecko).

## Errors, limits, caching

- Errors: `{ "error": "<code>", "message": "<user-safe sentence>" }` with the HTTP status.
  Codes: `invalid_mint`, `invalid_owner`, `invalid_cluster`, `invalid_kind`, `missing_mints`,
  `too_many_mints`, `invalid_json`, `invalid_body`, `invalid_account`, `duplicate_accounts`,
  `nothing_to_do`, `too_many_accounts`, `invalid_accounts` (+ `invalid: [{account, reason}]`),
  `invalid_tx`, `unsigned_tx`, `tx_rejected`, `invalid_signature`, `token_not_found` (404),
  `not_found` (404), `method_not_allowed` (405), `body_too_large` (413), `rate_limited` (429),
  `upstream_error` (502), `rpc_error` (502), `upstream_busy` / `rpc_unavailable` /
  `not_configured` (503), `upstream_timeout` (504), `internal_error` (500).
  Upstream payloads and the API key are never included.
- Rate limit: 120 requests / minute / client IP (exact, Durable Object). 429 carries `Retry-After`.
- Cache: responses are cached server-side (token 60 s, watch 45 s, radar 180 s, wallet 20 s), so
  polling faster than that only returns the same data.

---

## 1. `GET /v1/token/{mint}`

Full check of one Solana token. 400 for invalid base58, 404 when CoinGecko has no data.

Example (BONK, live, trimmed):

```json
{
  "mint": "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263",
  "name": "Bonk", "symbol": "Bonk",
  "imageUrl": "https://coin-images.coingecko.com/coins/images/28600/large/bonk.jpg?1696527587",
  "priceUsd": 0.000001881151303, "change24hPct": -2.347,
  "fdvUsd": 165531000, "marketCapUsd": 165531000, "liquidityUsd": 1308300, "volume24hUsd": 531835,
  "pool": { "address": "5zpyutJu9ee6jFymDGoK7F6S5Kczqtc9FomP3ueKuyA9", "dex": "orca", "createdAt": "2026-05-01T00:00:04Z", "ageHours": 5336.3 },
  "trades24h": { "buys": 4329, "sells": 4108, "buyers": 985, "sellers": 1044 },
  "holders": { "count": 1015320, "top10Pct": 40.97, "change7dPct": -0.6 },
  "mintAuthority": false, "freezeAuthority": false, "honeypot": "unknown",
  "devHoldingPct": 0, "gtScore": 56.6, "gtVerified": true, "coingeckoCoinId": "bonk",
  "links": { "website": "https://www.bonkcoin.com", "twitter": "https://x.com/bonk_inu", "telegram": null },
  "verdict": {
    "level": "low", "riskScore": 0, "headline": "Lower risk: no red flags found",
    "reasons": [
      { "code": "MINT_REVOKED", "severity": "good", "title": "Supply is fixed", "detail": "Nobody can create new tokens, so your share cannot be diluted by surprise minting." },
      { "code": "LIQUIDITY_DEEP", "severity": "good", "title": "Deep liquidity", "detail": "$1.3M is available to trade against, so normal-sized trades barely move the price." }
    ]
  },
  "chart": { "range": "1d", "points": [[1796717700, 0.0000019350769608], [1796718600, 0.0000019306715791]] },
  "updatedAt": "2026-12-09T08:16:27.719Z",
  "attribution": { "text": "Powered by CoinGecko API", "url": "https://www.coingecko.com/en/api/?utm_source=tailcheck&utm_medium=referral" }
}
```

Field notes:

- `liquidityUsd` = CoinGecko `total_reserve_in_usd` (the token's reserve across all its pools);
  falls back to the main pool's reserve when that is 0 (pump.fun bonding curves).
- `pool` = the most-traded pool (24h volume) where the token is the base side; `ageHours` is that
  pool's age. The verdict's "new token" check uses the *oldest* known pool instead.
- `trades24h` = that pool's 24h buys/sells/buyers/sellers (from the token's point of view).
- `holders.change7dPct` = first vs last point of CoinGecko's 7-day holders chart.
- `mintAuthority` / `freezeAuthority`: CoinGecko info, with an on-chain mint read as fallback.
- `chart.points` = `[unixSec, priceUsd]`, ascending, 15-minute closes over 24 h (up to 96). Young
  pools have fewer points; if the main pool has < 24 points the next most-traded pool is tried.
- `devHoldingPct`, `gtScore`, `gtVerified`, `coingeckoCoinId` may be `null`.
- `verdict.reasons` are ordered bad, warn, good.

## 2. `GET /v1/watch?mints=a,b,...` (max 30)

Cheap bulk view for the home-screen widget and the 15-minute alert job: 1 CoinGecko multi call,
1 simple-price call and 1 RPC read for authorities, cached 45 s. Unknown mints come back with nulls
and `level: "unknown"`. `level` is the full verdict when one was computed in the last 5 minutes
(someone opened the token), otherwise a lite verdict from the same engine using price, liquidity,
FDV, volume, 24h change, pool age, trades and on-chain mint/freeze authority (no holder data).

```json
{
  "tokens": {
    "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263": { "symbol": "Bonk", "name": "Bonk", "imageUrl": "https://coin-images.coingecko.com/coins/images/28600/large/bonk.jpg?1696527587", "priceUsd": 0.0000018811513034, "change24hPct": -2.347, "liquidityUsd": 1308300, "mintAuthority": false, "freezeAuthority": false, "level": "low" },
    "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v": { "symbol": "USDC", "name": "USD Coin", "imageUrl": "https://coin-images.coingecko.com/coins/images/6319/large/USDC.png?1769615602", "priceUsd": 0.9992559153, "change24hPct": -0.4018, "liquidityUsd": 298582000, "mintAuthority": true, "freezeAuthority": true, "level": "low" }
  },
  "updatedAt": "2026-12-09T08:16:28.893Z",
  "attribution": { "text": "Powered by CoinGecko API", "url": "..." }
}
```

## 3. `GET /v1/radar?kind=trending|new`

Top ~20 Solana pools (CoinGecko `trending_pools` / `new_pools`), one row per token, each run
through the verdict engine with that pool's data plus the token's CoinGecko info (holders, top-10,
authorities, honeypot, GT score). Cached 3 minutes. Additive fields: `poolAddress`, `dex`.
`ageHours` is the pool's age. The radar level can differ slightly from a later full
`/v1/token` check (different moment, and the full check also uses the 7-day holders trend).

```json
{
  "kind": "new",
  "pools": [
    { "mint": "UZdgaUHZ2iN5Cr8rkJkkquBSdxPeTyuxw9t6T6mpump", "name": "Doomed Rocket", "symbol": "DOOROC", "imageUrl": null,
      "poolAddress": "6MPb8nj3qf6xaaJfepZ1LK9ChVZ5UY7Mf8YCoSPqwzbP", "dex": "pump-fun",
      "priceUsd": 0.0000017231, "change1hPct": 0, "change24hPct": 0, "liquidityUsd": null, "volume24hUsd": 23.3097,
      "ageHours": 0, "level": "caution", "headline": "Caution: 1 red flag, 2 warnings" }
  ],
  "updatedAt": "2026-12-09T08:16:29.557Z",
  "attribution": { "text": "Powered by CoinGecko API", "url": "..." }
}
```

## 4. `GET /v1/wallet/{owner}?cluster=mainnet|devnet[&fresh=1]`

Holdings from Solana JSON-RPC `getTokenAccountsByOwner` for **both** SPL Token and Token-2022,
priced with CoinGecko (mainnet only). Cached 20 s; pass `fresh=1` right after a clean-up.

```json
{
  "owner": "9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM", "cluster": "mainnet",
  "sol": 9000003.432448644, "solPriceUsd": 60.364,
  "tokens": [
    { "mint": "jtojtomepa8beP8AuQc6eXt5FriJwfFMwQx2v2f9mCL", "account": "Es11aV9LTeSchn4dJoZxGsjjpFtxWnZ6L8UwDfwRCFc", "program": "token",
      "amount": "17000013898066094", "uiAmount": 17000013.898066092, "decimals": 9,
      "symbol": "JTO", "name": "JITO", "imageUrl": "https://coin-images.coingecko.com/coins/images/33228/large/jto.png?1701137022",
      "priceUsd": 0.15421944, "valueUsd": 2621730, "level": "low" }
  ],
  "emptyAccounts": [ { "account": "1YukAxo5AycHTrGApBbHyfzSysboifD4YBtGGwwTStU", "mint": "FQgtfugBdpFN7PZ6NdPrZpVLDBrPGxXesi4gVu3vErhY", "program": "token", "lamports": 2039280 } ],
  "dustAccounts": [ { "account": "ebJUXievtPC8zSSsEPgWUdBJj16gsp47WJHYcosU5o9", "mint": "DM3Y4R7n1HGhP9AkNT6Ex4w1qQTpgq1TyujrMDX11FMT", "program": "token", "uiAmount": 5, "valueUsd": 0.365728, "symbol": "BASC", "lamports": 2039280 } ],
  "totalUsd": 547227000,
  "reclaimableSol": 0.445992437,
  "reclaimableEmptySol": 0.081551317,
  "seekerGenesis": false,
  "updatedAt": "2026-12-09T08:16:35.893Z",
  "attribution": { "text": "Powered by CoinGecko API", "url": "..." }
}
```

Rules:

- `tokens` = every account with a non-zero balance, sorted by `valueUsd` (unpriced last).
  `amount` is the raw integer as a string (can exceed 2^53).
- `emptyAccounts` = zero-balance accounts the owner can close: owned by the owner, not frozen, no
  third-party close authority, no withheld Token-2022 transfer fees, not a confidential-transfer
  account.
- `dustAccounts` = non-zero balances worth < $1 **or** with no price / no liquidity, excluding
  decimals-0 tokens (NFTs, Seeker Genesis Token), wrapped SOL, frozen accounts and the same
  close-blockers. On devnet nothing has a price, so every fungible balance is dust.
- `reclaimableSol` = rent locked in empty **and** dust accounts (what "clean up everything" returns);
  `reclaimableEmptySol` = empty accounts only.
- `totalUsd` = tokens + SOL (SOL priced via wSOL on CoinGecko).
- Prices are fetched for the first 200 distinct held mints; beyond that tokens are unpriced and
  never marked as dust.
- `seekerGenesis` (mainnet only, always `false` on devnet): `true` when the wallet holds a Seeker
  Genesis Token. Verified the way Solana Mobile documents it, using their official decoder
  (`@solana-mobile/skr-genesis-token`): a held (non-zero) Token-2022 mint whose
  `TokenGroupMember` extension points at the SGT group `GT22s89nU4iWFkNXj1Bw6uYhJJWDRPpShHt4Bk8f99Te`
  and whose `MetadataPointer` points at the same address; the mint account is read on chain and must
  be owned by the Token-2022 program. Tested on real SGT holders (returns `true`, and the SGT row is
  labelled `symbol: "SGT"`, `name: "Seeker Genesis Token"`). This proves holding, not wallet
  control; for rewards, pair it with Sign-In-With-Solana as Solana Mobile recommends.

## 5. `POST /v1/reclaim/build`

```json
{ "owner": "<wallet>", "cluster": "mainnet", "close": ["<empty account>", "..."], "burnAndClose": ["<dust account>", "..."] }
```

Returns unsigned **legacy** transactions (fee payer = owner, fresh `confirmed` blockhash) for the
app to sign and send with Mobile Wallet Adapter (`signAndSendTransactions`):

```json
{
  "owner": "9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM", "cluster": "mainnet",
  "transactions": ["AQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA..."],
  "reclaimSol": 0.010515729, "count": 3, "closed": 2, "burned": 1,
  "blockhash": "DoZXZx3dbGbmosKa7YHfr89emfSrQXtXnnJPYUmZ68Za", "lastValidBlockHeight": 457334123
}
```

- Max 100 accounts per request, no duplicates. Every account is re-read on chain and must be a
  token account owned by `owner`, not frozen, with no foreign close authority and no Token-2022
  close blockers. `close` accounts must be empty (wrapped-SOL accounts may be closed with a balance:
  that just unwraps). `burnAndClose` accounts must hold a balance, not be wrapped SOL and not be
  decimals-0 (NFT/SGT); on mainnet a balance worth ≥ $2 is refused ("sell it instead of burning").
  Any failure → 400 `invalid_accounts` with `invalid: [{account, reason}]` and nothing is built.
- Each transaction: SetComputeUnitLimit + SetComputeUnitPrice (20,000 µlamports/CU), then per
  account `BurnChecked` (if burning) + `CloseAccount` (rent → owner), using the right program
  (SPL Token or Token-2022). Packed greedily up to the 1232-byte limit (≈ 25 closes or ≈ 12
  burn+close pairs per tx); an account's burn and close are always in the same transaction.
- Signatures are zero-filled placeholders; blockhashes expire after ~60-90 s, so build right
  before signing. Verified on mainnet with `simulateTransaction` (31 accounts → 2 txs, no errors).
- `reclaimSol` = lamports of all closed accounts / 1e9 (before the ~0.00001 SOL fee per tx).

## 6. `POST /v1/send?cluster=` and `GET /v1/tx/{signature}?cluster=`

Fallback when the wallet can only sign. Body `{ "tx": "<base64 signed tx>" }` (cluster may also be
in the body). Unsigned transactions are refused locally (`unsigned_tx`); node rejections map to a
short reason (`tx_rejected`: expired blockhash, not enough SOL, bad signature, simulation failed).

```json
{ "signature": "5VERv8...", "cluster": "mainnet" }
```

`GET /v1/tx/{signature}` → `{ "signature", "cluster", "status", "slot" }` where `status` is
`notFound | processed | confirmed | finalized | failed`.

## 7. `GET /v1/health`

`{ "ok": true, "service": "tailcheck-api", "version": "1.0.0", "coingecko": "configured", "time", "attribution" }`

---

## Verdict engine

Source: `src/verdict.ts` (pure, unit-tested in `test/verdict.test.ts`). Each data point that is
present can add one reason; missing data adds nothing. Points add up to `riskScore` (clamped
0-100; "good" evidence subtracts). Level:

| Level | Rule |
| --- | --- |
| `high` | honeypot, or ≥ 2 red flags, or riskScore ≥ 60 |
| `unknown` | no trading pool / price (checked after honeypot) |
| `caution` | 1 red flag, or riskScore ≥ 25 |
| `low` | otherwise. Headline says "Lower risk", never "safe" |

Headlines: `High risk: 3 red flags`, `Caution: 1 red flag, 2 warnings`, `Caution: 2 warning signs`,
`Lower risk: no red flags found`, `Lower risk: no red flags, 1 thing to note`,
`Unknown: not enough data to judge`.

"Established" = known issuer (USDC, USDT, PYUSD, USDG, EURC, mSOL, JitoSOL, bSOL, jupSOL, INF,
cbBTC) **or** liquidity ≥ $1M and (listed on CoinGecko or GT-verified). "Widely held" = known
issuer or ≥ 50,000 holders.

| Code | Severity | Condition | Points | Example detail |
| --- | --- | --- | --- | --- |
| HONEYPOT | bad | `is_honeypot = yes` | +60 | CoinGecko's honeypot check flags this token: buyers may be blocked from selling it. |
| HONEYPOT_NO | good | `is_honeypot = no` | 0 | CoinGecko's honeypot check did not find anything that blocks selling. |
| MINT_AUTHORITY | bad | mint authority live | +30 | The creator can still mint new tokens, which can dilute your holding to zero. |
| MINT_AUTHORITY | warn | … and established | +6 | The issuer keeps the power to create new tokens, which is normal for stablecoins and staking tokens but means supply is not fixed. |
| MINT_REVOKED | good | mint authority revoked | 0 | Nobody can create new tokens, so your share cannot be diluted by surprise minting. |
| FREEZE_AUTHORITY | bad | freeze authority live | +30 | The creator can freeze your tokens at any time so you can no longer sell or move them. |
| FREEZE_AUTHORITY | warn | … and established | +6 | The issuer can freeze any holder's tokens, which regulated stablecoins keep for legal reasons. |
| FREEZE_REVOKED | good | freeze authority revoked | 0 | Nobody has the power to freeze your tokens in your wallet. |
| NO_MARKET | warn | no pool / price | 0 (level → unknown) | CoinGecko found no active trading pool for this token, so there may be no way to sell it. |
| LIQUIDITY_VERY_LOW | bad | liquidity < $5k | +25 | Only $1.4k is available to trade against, so even a small sale can crash the price. |
| LIQUIDITY_LOW | warn | liquidity < $50k | +12 | Only $28.0k is available to trade against, so prices can swing hard when people buy or sell. |
| LIQUIDITY_DEEP | good | liquidity ≥ $1M | −5 | $1.3M is available to trade against, so normal-sized trades barely move the price. |
| LIQUIDITY_THIN_VS_FDV | warn | $5k ≤ liquidity < $500k and liquidity < 2% of FDV | +10 | The token is valued at $20.0M but only $60.0k can actually be traded, so the price is easy to push around. |
| NEW_MARKET | bad | oldest pool < 6 h (not widely held) | +20 | Trading started only 11 minutes ago; most rug pulls happen in the first hours. |
| NEW_MARKET | warn | oldest pool < 24 h | +15 | Trading started only 10 hours ago, so there is almost no track record to judge it by. |
| NEW_MARKET | warn | oldest pool < 72 h | +8 | Trading started 2 days ago, so there is little track record to judge it by. |
| MATURE_MARKET | good | oldest pool ≥ 180 days | −5 | This token has been trading for 995 days. |
| TOP10_CONCENTRATED | bad | top-10 holders ≥ 80% | +25 | The top 10 wallets hold 80% of the supply and could crash the price by selling. |
| TOP10_CONCENTRATED | warn | top-10 ≥ 50% | +10 (+4 if established) | The top 10 wallets hold 65% of the supply, so a few sellers could move the price a lot. |
| HOLDERS_SPREAD | good | top-10 < 30% | −3 | The top 10 wallets hold only 25% of the supply. |
| DEV_HOLDING | bad | developer holds ≥ 20% | +25 | The creator's wallet holds 25.0% of the supply and could dump it on buyers. |
| DEV_HOLDING | warn | developer holds ≥ 5% | +10 | The creator's wallet holds 8.0% of the supply, which they could sell at any time. |
| FEW_HOLDERS | warn | < 100 holders | +10 | Only 50 wallets hold this token, so there are few buyers if you want to sell. |
| MANY_HOLDERS | good | ≥ 10,000 holders | −3 | 1,015,315 wallets hold this token. |
| HOLDERS_FALLING | warn | holders −10% or worse over 7 days | +10 | The number of holders fell 25.0% over the last 7 days. |
| HOLDERS_GROWING | good | holders +10% or more over 7 days | −2 | The number of holders grew 12.0% over the last 7 days. |
| SELL_PRESSURE | warn | ≥ 30 trades/24h, sells ≥ 2× buys and sellers ≥ 1.5× buyers | +12 | In the last 24 hours 90 wallets sold versus 20 that bought, which can mean holders are heading for the exit. |
| PRICE_CRASH | bad | 24h change ≤ −50% | +20 | The price fell 70% in the last 24 hours. |
| PRICE_CRASH | warn | 24h change ≤ −30% | +8 | The price fell 35% in the last 24 hours. |
| LOW_ACTIVITY | warn | 24h volume < $1k or < 10 trades | +8 | Only $23 was traded in the last 24 hours, so it may be hard to sell at a fair price. |
| GT_SCORE_LOW | warn | GeckoTerminal score < 25 | +10 | GeckoTerminal's trust score is 20/100, based on its liquidity, trading, age, info and holders. |
| GT_SCORE_HIGH | good | GeckoTerminal score ≥ 70 | −5 | GeckoTerminal's trust score is 90/100. |
| LISTED | good | CoinGecko coin id or GT-verified | −5 | CoinGecko tracks this token as a listed coin, which requires a basic review of the project. |

Revoked authorities and "no honeypot" are shown as good news but score 0: the absence of a red
flag is not evidence of safety (every pump.fun token has revoked authorities).

Calibration on live data (2026-12-09): BONK low (0), JUP low (0, one note: top-10 65%), USDC low
(issuer authorities explained), WIF low (0), a minutes-old pump.fun token with $1.5k liquidity
high ("High risk: 2 red flags"), the brief's fixture (2-hour pool, live mint authority, 80% top-10)
high ("High risk: 3 red flags").

## Data sources and known limitations

- CoinGecko Pro (on-chain): token, info, holders chart, pool OHLCV, tokens/multi, simple price,
  trending/new pools.
- Solana RPC: public endpoints refuse Cloudflare Workers (403), so set `SOLANA_RPC_MAINNET` /
  `SOLANA_RPC_DEVNET` secrets (e.g. free Helius). Without them mainnet uses Pocket Network's public
  RPC (occasionally flaky; retried) plus Jupiter's public holdings list for SPL-Token account
  discovery, and **devnet returns 503 `rpc_unavailable`**.
- Wallets with more than 600 SPL-Token accounts (only when the Jupiter fallback is used) are
  truncated; more than 200 distinct held mints are not all priced.
- `holders`, `top10Pct` and `devHoldingPct` are often `null` for minutes-old tokens (CoinGecko has
  not indexed them yet); the verdict then simply has fewer reasons.
- Top-10 concentration includes pool, exchange and bonding-curve accounts, which inflates it for
  some tokens; established tokens get the softer wording.
