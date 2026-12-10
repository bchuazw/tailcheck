# Tailcheck: check Solana tokens before you buy

**The safety check in your phone's share sheet.** From any app, in two taps, see in plain English whether a Solana token can hurt you: copycat, can't-sell, creator-can-take-your-tokens, rug-pull signals. Then keep watching it after you buy. A native Android app for the Solana Seeker, built on CoinGecko's long-tail on-chain data.

Built for **Long Tail: a CoinGecko API hackathon on Solana** (Superteam Earn), Seeker Mobile Apps track. All code in this repository was written from 1 December 2026 onwards, starting from the official `solana-mobile` Kotlin template.

| Check | Search flags copycats | Not the real coin | Beginner guide | Radar: Seeker tab | Watchlist |
|---|---|---|---|---|---|
| ![Check](docs/screens/01-check.png) | ![Search](docs/screens/08-search.png) | ![Copycat verdict](docs/screens/02-high-risk.png) | ![Crypto safety basics](docs/screens/07-guide.png) | ![Radar: Seeker tab](docs/screens/09-seeker.png) | ![Watchlist](docs/screens/05-watchlist.png) |

**Download the APK:** [tailcheck.apk (latest release)](https://github.com/bchuazw/tailcheck/releases/latest/download/tailcheck.apk) · **Demo video (2½ min):** [youtu.be/5vJSR8PxvE0](https://youtu.be/5vJSR8PxvE0) · **API:** `https://tailcheck-api.brian-aa8.workers.dev`

---

## The problem

Most Solana tokens live in the long tail: thousands of new launches a day, most of them gone within days. The people buying them are on their phones, tapping a link someone shared in a group chat. The information that would protect them (can the creator still mint? who holds the supply? is there any liquidity? did the price already go up 300% today?) is spread across five websites built for desktop traders.

## What Tailcheck does

**1. Check any token in seconds**
- **Scan a QR code** with the camera, **scan a QR from a screenshot**, **paste** an address or link, **share** a link to Tailcheck from any app (Phantom, X, Telegram, a browser), or **select text** anywhere and tap *Check with Tailcheck*.
- It understands bare addresses, Solana Pay requests (`spl-token=`), and pump.fun, DexScreener, Birdeye, Solscan, Jupiter and GeckoTerminal links.
- **Type a name** ("bonk") and pick from matching tokens: the one listed on CoinGecko is marked, and **copycats are flagged** before you even open them.
- You get a **verdict** (Lower risk / Lower risk · young token / Caution / High risk / Not enough data), a 0–100 risk score and every reason in one plain sentence with its points: mint and freeze authority, top-10 concentration, creator holdings, liquidity in dollars and against valuation, token age, fresh-launchpad status, 24h spikes and crashes, buy/sell pressure, holder trend, and CoinGecko's own trust score.
- **Copycat detection:** a token that reuses a CoinGecko-listed ticker with a different address gets "Not the real $BONK" and a *Check the real one* button.
- **"Can you sell it?" exit check:** a live Jupiter quote for selling $100 (or your own balance): what you'd get back, price impact, and a red flag when there is no route to sell.
- **Token-2022 trap detection:** permanent delegate (the creator can take tokens out of your wallet), transfer fees, transfer hooks, non-transferable and default-frozen tokens.
- Plus a 24h price chart, market and holder stats, links (website, X, Telegram, Solscan, CoinGecko), a **Trade** shortcut, and a **shareable verdict card** image.
- A **high-risk verdict makes the phone buzz.**

**2. Radar: what's moving, already risk-checked**
Trending and brand-new Solana pools from CoinGecko, each scored by the same rules (a quick check from the pool data; opening a token runs the full check), with high-risk tokens hidden by default.
- **Seeker tab:** SKR is the Solana Mobile ecosystem token, airdropped to Seeker owners, so fake SKR is aimed straight at them. The tab shows the real SKR (taken from CoinGecko's listing) next to every token copying its ticker right now (CoinGecko on-chain pool search), each flagged "Not the real $SKR" and one tap from its full check.

**3. Watchlist alerts that reach your pocket**
Watch any token and Tailcheck re-checks it in the background (about every 15 minutes, Android's shortest interval for background work). It sends a notification when:
- the price moves more than your threshold;
- liquidity is pulled;
- the creator regains mint or freeze authority;
- the verdict gets worse.

Thresholds are set per token, and a test alert confirms notifications work. A **home-screen widget** shows your watchlist with prices and risk dots.

**4. Wallet: risk check and SOL clean-up**
- **Connect** with Mobile Wallet Adapter through Seeker Connect, using **Sign In With Solana**: one free signature proves you own the wallet, and no transaction is sent.
- See your holdings with a verdict on each, a count of lower-risk / caution / high-risk tokens, and **Watch all** for the risky ones.
- **Reclaim SOL:** most Solana wallets have dozens of empty or worthless token accounts, each holding up to about 0.002 SOL of rent. Tailcheck finds them, builds the close (and optionally burn-and-close) transactions, and you approve them in your wallet. Nothing is burned without an explicit tick, and the backend refuses to burn NFTs, Seeker Genesis Tokens or anything worth $2 or more.
- **Seeker Genesis Token detection:** wallets holding a Seeker Genesis Token get a "Seeker verified" badge once they sign in.
- **Security sweep:** finds token approvals someone can still spend (delegates), trap tokens, frozen accounts and spam airdrops named like websites, and fixes them in one approval (revoke + destroy spam).
- **Look up any wallet** read-only, without connecting.
- A **devnet test mode** (bottom of the Wallet tab) runs the full clean-up with test tokens. The demo video shows a real devnet clean-up: 4 empty accounts closed in one approval and their rent returned to the wallet ([the transaction on Solscan](https://solscan.io/tx/4T6YFCHd8cc9ju7Cbt4RkjkKN1jYpJ681kmFRKXJokE1FVz8Zpv85XxVjY7eXAG4DhNt6c2DC3FkrXrubVT5b7wk?cluster=devnet)). Public devnet RPCs block cloud servers, so in this mode the phone reads devnet itself and sends a snapshot; the proxy only builds the transaction.

**5. Made for people new to crypto**
- A 2-minute **Crypto safety basics** guide (what a token is, copycats, can you get out, your recovery phrase, signing in vs paying, how Tailcheck helps) and a plain-English glossary of 30+ terms.
- A **"?" next to every reason and stat** explains the term in one or two sentences, and every verdict ends with **"What this means for you"** in plain words.
- No wallet needed to check tokens; a "What happens when I connect?" note before any wallet prompt.

**6. Built for the phone**
- Long-press shortcuts on the app icon: *Scan QR*, *Paste & check*, *Watchlist*.
- A **Quick Settings tile**: pull down the shade and tap *Check token*.
- Deep links (`tailcheck://token/<mint>`), dark and light themes, and haptic warnings.
- **Solana dApp Store ready:** the listing kit in [`dapp-store/`](dapp-store/config.yaml) (publisher and app details, icon, banner, feature graphic, screenshots, release notes, testing instructions) publishes with `npx @solana-mobile/dapp-store-cli`.

## How it compares

Researched against the tools people use today (December 2026):

| | Tailcheck | RugCheck (web) | Phantom / Solflare | Jupiter Mobile | DEX Screener / GeckoTerminal apps |
|---|---|---|---|---|---|
| Check from inside any app (share sheet, select text, QR, Quick Settings tile) | ✓ | ✗ | ✗ | ✗ | ✗ |
| Plain-English reasons with the points behind each | ✓ | partial (score + labels) | partial (labels) | partial (badges) | partial |
| Copycat / same-ticker detection | ✓ | ✗ | partial (spam hiding) | partial (verified badge) | ✗ |
| Live "can you sell it?" quote | ✓ | ✗ | swap simulation | swap warnings | ✗ |
| Alerts on **risk** changes (minting back on, liquidity pulled, verdict worse) | ✓ | ✗ | ✗ | ✗ (activity alerts) | price only |
| Wallet-wide risk + security sweep + rent clean-up | ✓ | ✗ | partial | clean-up only | ✗ |
| Beginner guide and glossary | ✓ | ✗ | partial | ✗ | ✗ |

## How CoinGecko data is used

CoinGecko data is the core of every screen, through the CoinGecko Pro API (Analyst plan) on-chain endpoints:

| Feature | CoinGecko endpoints |
|---|---|
| Verdict and token page | `/onchain/networks/solana/tokens/{addr}/info` (GT score, holders and distribution, mint/freeze authority, honeypot, developer holding), `/tokens/{addr}?include=top_pools`, `/tokens/{addr}/holders_chart`, pool `/ohlcv/hour` |
| Radar | `/onchain/networks/solana/trending_pools`, `/new_pools`; Seeker tab: `/search` + `/coins/seeker` (the real SKR), `/onchain/search/pools` (copies) |
| Watchlist, widget, alerts, wallet valuation | `/onchain/networks/solana/tokens/multi/{addrs}`, `/onchain/simple/networks/solana/token_price/{addrs}` |
| Name search and copycat detection | `/search`, `/coins/{id}` (listed Solana address), `/onchain/search/pools` |
| Shared pool links | `/onchain/networks/solana/pools/{addr}` |

Every screen that shows CoinGecko data carries **"Powered by CoinGecko API"**, linked, per CoinGecko's attribution guide.

## How Solana is used

- **Mobile Wallet Adapter via Seeker Connect** (`com.solanamobile:seeker-connect`) for connect, Sign In With Solana and `signAndSendTransactions`.
- **On-chain reads** (SPL Token and Token-2022 accounts, balances, Seeker Genesis Token group membership) through Solana JSON-RPC.
- **Transactions:** the backend builds the unsigned close/burn transactions with a fresh blockhash and re-checks ownership on chain; the wallet signs and sends.
- **App identity:** `/.well-known/assetlinks.json` (Digital Asset Links) is served from the API domain the app names as its identity, so wallets can verify the app.

## Architecture

```
Seeker / Android phone                         Cloudflare Worker (backend/)             Upstream
┌──────────────────────────────┐   HTTPS    ┌───────────────────────────────┐   ┌──────────────────────┐
│ Tailcheck (Kotlin, Compose)  │ ─────────▶ │ /v1/token  /v1/watch          │ ─▶│ CoinGecko Pro API    │
│ CameraX + ML Kit QR           │            │ /v1/radar  /v1/wallet         │   │ (key stored only as a │
│ WorkManager alerts, Glance    │            │ /v1/reclaim/build  /v1/send   │   │  Worker secret)       │
│ widget, DataStore             │            │ verdict engine (TypeScript)   │ ─▶│ Solana JSON-RPC      │
│ Seeker Connect (MWA) ◀── wallet signs ──── │ cache + per-IP rate limit     │   └──────────────────────┘
└──────────────────────────────┘            └───────────────────────────────┘
```

- **No API key in the APK.** The app only knows the proxy URL. The CoinGecko key is a Worker secret and never reaches the device or the repository.
- The proxy validates every input, caches responses (60 s token, 45 s watch, 180 s radar), rate-limits each client to 120 requests a minute, and never forwards upstream error bodies.
- The **verdict engine** (`backend/src/verdict.ts`) is deterministic, with every threshold in one table. Its rules and thresholds are documented in [`backend/API.md`](backend/API.md#verdict-engine). It is calibrated on real tokens: BONK, JUP, WIF, USDC and SKR come out lower risk (SKR's live mint authority is explained, not red-flagged), a long-dead coin with $6k liquidity is never called lower risk, and a fresh pump.fun token with $1k liquidity is high risk.

## Try it (judges)

1. Install [tailcheck.apk](https://github.com/bchuazw/tailcheck/releases/latest/download/tailcheck.apk) on a Seeker or any Android 8+ phone. You need a Solana wallet app for the wallet features (Seed Vault Wallet, Phantom, Solflare, …). On an emulator, Solana Mobile's *fakewallet* works.
2. **Check:** type *skr* or *bonk*: the real coin is listed first and copycats are flagged (open one: "Not the real $SKR", trading hidden). Or tap *Try one → A copycat BONK*, or paste any pump.fun link. Then scroll: chart, safety checks, market, holders, links. Tap **Share** for the verdict card.
3. **Radar:** switch between *Trending* and *Just launched*, and turn *Hide high risk* off to see what it filters. Open the *Seeker* tab: the real SKR next to the tokens copying it.
4. **Watch & alert** on any token. In *Watchlist*, tap *Send test alert*, then *Add widget*; the sliders icon sets each token's thresholds.
5. **Wallet:** tap *Connect wallet* (*Connect with Seeker* on a Seeker) and approve the Sign In With Solana request. Your holdings get verdicts. If you have empty token accounts, **Clean up** reclaims their SOL after you approve in your wallet. Without a wallet, paste any address under *Or look up any wallet*.
6. Long-press the app icon for shortcuts, and add the *Check token* tile in Quick Settings.

## Build from source

```bash
# App (Android Studio's JDK 21; Android SDK 36+)
./gradlew assembleDebug                 # API base URL comes from gradle.properties: tailcheck.apiBase
./gradlew testDebugUnitTest             # address extraction + alert rules

# Backend
cd backend && npm install && npm test   # 103 tests: verdict engine, routes, burn safety, SIWS verification
npx wrangler secret put COINGECKO_API_KEY
npx wrangler deploy
```

## Repository map

- `app/src/main/java/com/tailcheck/`
  - `ui/`: the screens: Check, Token, Scan, Radar, Watchlist, Wallet, plus the share card
  - `data/`: API client, models, local store, address extraction
  - `wallet/`: Seeker Connect (MWA) and Sign In With Solana
  - `work/`: background alert worker
  - `widget/`: home-screen widget
  - `ScanTileService.kt`: the Quick Settings tile
- `backend/src/`: the Worker: routes, verdict engine, CoinGecko client, Solana RPC and transaction building
- `docs/`: icon and screenshots

## Disclaimer

Tailcheck gives information, not financial advice. A "Lower risk" verdict means no red flags were found in the data; it is not a promise that a token is safe.

MIT License.
