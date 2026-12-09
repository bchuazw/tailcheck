package com.tailcheck.ui

/**
 * Plain-English explanations for people who have never used crypto. Each entry answers
 * "what is it?" and "why should I care?" in at most three short sentences, with no other jargon.
 */
data class Term(val key: String, val title: String, val body: String)

object Glossary {
    val terms = listOf(
        Term("token", "Token",
            "A digital asset that lives on a blockchain. Anyone can create a new token in seconds, for free, with any name and logo. That is why checking before you buy matters."),
        Term("memecoin", "Memecoin",
            "A token made around a joke, animal or trend, usually with no product behind it. Prices are driven only by hype, so most lose almost all their value."),
        Term("solana", "Solana",
            "The blockchain network these tokens live on. SOL is its own currency; you pay small SOL fees to send or trade anything."),
        Term("wallet", "Wallet",
            "An app that holds your crypto, like Phantom, Solflare or Seed Vault on Seeker. Only the wallet can approve payments. Tailcheck never sees your keys or moves funds without your approval."),
        Term("seed", "Secret recovery phrase",
            "The 12 or 24 words that control your wallet. Anyone who has them owns everything in it. No real app, support agent or airdrop will ever ask for them."),
        Term("liquidity", "Liquidity",
            "The money sitting in a trading pool that you sell into. Low liquidity means even a small sale crashes the price, so you may not get your money back out."),
        Term("pool", "Trading pool",
            "A pot of a token and SOL (or USDC) that lets people swap between them. The pool's size is the token's liquidity."),
        Term("marketcap", "Market cap",
            "Price times number of tokens. A big market cap on a tiny pool is a warning sign: the price is easy to push around and hard to cash out at."),
        Term("holders", "Holders and top 10",
            "How many wallets own the token, and how much the biggest ten own. If a few wallets hold most of it, they can sell all at once and crash the price."),
        Term("creator", "Creator (dev) wallet",
            "The wallet that launched the token. If it still holds a big share, it can dump it on buyers."),
        Term("mint", "Mint authority",
            "Permission to create more tokens. If the creator still has it, they can print new tokens and make yours worth less, down to zero."),
        Term("freeze", "Freeze authority",
            "Permission to freeze tokens in people's wallets. A frozen token can't be sold or moved."),
        Term("honeypot", "Honeypot",
            "A trap token you can buy but can't sell. CoinGecko tests some tokens for this; Tailcheck shows the result when one exists."),
        Term("rug", "Rug pull",
            "When the people behind a token pull the money out of its pool or dump their tokens, leaving buyers with something worthless. It often happens within hours of launch."),
        Term("launchpad", "Launchpad (pump.fun)",
            "Sites where anyone can launch a memecoin in one click. Thousands launch every day; most are abandoned within days."),
        Term("copycat", "Copycat token",
            "A new token that copies the name and logo of a famous one, like a fake BONK. It's a different token: buying it doesn't get you the real thing."),
        Term("impact", "Price impact",
            "How much your own trade moves the price. 10% impact on a $100 sale means you get back about $90 even if nothing else changes."),
        Term("score", "Risk score",
            "Tailcheck adds points for each warning sign and subtracts for good signs, from 0 to 100. It's a summary of public data, not a guarantee."),
        Term("listed", "Listed on CoinGecko",
            "CoinGecko tracks the project as a coin after a basic review. It's a good sign, not a promise of safety."),
        Term("rent", "Token account rent",
            "Solana keeps a small SOL deposit (about 0.002 SOL) for every token you've ever held. Closing empty accounts gives that deposit back."),
        Term("delegate", "Token delegate",
            "Permission you once gave an app to spend some of your tokens. If you don't use that app any more, revoke it so it can't move them."),
        Term("airdrop", "Spam airdrop",
            "Tokens that appear in your wallet uninvited, often named like a website. Visiting the link and signing anything there can empty your wallet."),
        Term("signature", "Sign-in vs transaction",
            "Signing in only proves the wallet is yours and costs nothing. A transaction moves funds and costs a fee. Your wallet shows which one you're approving; read it before you tap Approve."),
        Term("devnet", "Devnet",
            "Solana's practice network. Tokens there have no value, so it's safe for trying things out."),
    )

    private val byKey = terms.associateBy { it.key }
    fun get(key: String): Term? = byKey[key]

    /** Which glossary entry best explains a verdict reason code (for the "What does this mean?" link). */
    fun forReason(code: String): String? = when {
        code.startsWith("LIQUIDITY") -> "liquidity"
        code.startsWith("MINT") -> "mint"
        code.startsWith("FREEZE") -> "freeze"
        code.startsWith("HONEYPOT") -> "honeypot"
        code.startsWith("TOP10") || code.contains("HOLDERS") -> "holders"
        code.startsWith("DEV_") -> "creator"
        code.startsWith("NEW_MARKET") || code.startsWith("LAUNCHPAD") -> "launchpad"
        code == "IMPOSTOR" -> "copycat"
        code.startsWith("EXIT") || code == "NO_EXIT_ROUTE" -> "impact"
        code == "PERMANENT_DELEGATE" -> "delegate"
        code.startsWith("PUMPED") || code.startsWith("PRICE_CRASH") || code == "SELL_PRESSURE" -> "rug"
        code == "LISTED" || code.startsWith("GT_SCORE") -> "listed"
        else -> null
    }
}
