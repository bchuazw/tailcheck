# Tailcheck privacy policy

- Tailcheck has no accounts and no analytics. It does not collect personal data.
- When you check a token or look up a wallet, the token or wallet address is sent to the Tailcheck API
  (a Cloudflare Worker run by the developer), which asks CoinGecko and Solana RPC providers for public
  on-chain data. Addresses are public blockchain data; requests are cached briefly and not stored.
- Your watchlist, recent checks and alert settings stay on your phone.
- The camera is used only to read QR codes on your device; images are never stored or uploaded.
- Wallet connections use Mobile Wallet Adapter: Tailcheck never sees your private keys, and nothing is
  signed or sent without your approval in your wallet app.
