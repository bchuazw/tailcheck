package com.tailcheck.ui

/**
 * Plain-English explanations for people who have never used crypto. Each entry answers
 * "what is it?" and "why should I care?" in at most three short sentences, with no other jargon.
 */
data class Term(val key: String, val title: String, val body: String)

object Glossary {
    val terms = listOf(
        Term("token", "Token",
            "A digital coin that lives on a blockchain. Anyone can create a new token in seconds, for free, with any name and logo. That is why checking before you buy matters."),
        Term("memecoin", "Memecoin",
            "A token made around a joke, animal or trend, usually with no product behind it. Prices are driven by hype, so most lose almost all their value."),
        Term("solana", "Solana and SOL",
            "The blockchain network these tokens live on. SOL is its own currency; every send or trade costs a tiny SOL fee."),
        Term("wallet", "Wallet",
            "An app that holds your crypto, like Phantom, Solflare or Seed Vault on Seeker. Only the wallet can approve payments. Tailcheck never sees your keys or moves funds without your approval."),
        Term("seed", "Secret recovery phrase",
            "The 12 or 24 words that control your wallet. Anyone who has them owns everything in it. No real app, support agent or giveaway will ever ask for them."),
        Term("liquidity", "Liquidity",
            "The money available for buying your tokens back from you. Low liquidity means even a small sale drops the price a lot, so you may not get your money back out."),
        Term("pool", "Trading pool",
            "A pot of a token and SOL (or dollars) that people trade against. A token with no pool can't be bought or sold yet. The pool's size is the token's liquidity."),
        Term("marketcap", "Market cap",
            "Price times the number of tokens: what the whole token is \"worth\" on paper. For a new or small token, a big market cap sitting on a tiny pool is a warning sign. Big established coins can have a small pool compared to their market cap and still be easy to trade. \"Counting all tokens\" means tokens not released yet are included."),
        Term("holders", "Holders and top 10",
            "How many wallets own the token, and how much the biggest ten own. If a few wallets hold most of it, they can sell all at once and crash the price."),
        Term("creator", "Creator (dev) wallet",
            "The wallet that launched the token. If it still holds a big share, it can sell it all on buyers at any moment."),
        Term("mint", "Printing more tokens",
            "Some tokens let their creator create (\"mint\") more at any time. New tokens make yours worth less, possibly down to zero. Safer tokens have switched this off for good."),
        Term("freeze", "Freezing tokens",
            "Some tokens let their creator freeze tokens in people's wallets. A frozen token can't be sold or moved, so you could be stuck with it."),
        Term("honeypot", "Honeypot",
            "A trap token you can buy but can't sell. CoinGecko tests some tokens for this; Tailcheck shows the result when one exists."),
        Term("rug", "Rug pull",
            "When the people behind a token pull the money out of it or sell all their tokens, leaving buyers with something worthless. It often happens within hours of launch."),
        Term("pump", "Pump and dump",
            "A price that shoots up fast on hype, then collapses when early buyers sell. A huge one-day jump is often followed by a crash, and late buyers lose."),
        Term("launchpad", "Launchpad (pump.fun)",
            "Sites where anyone can launch a memecoin in one click. Thousands launch every day; most are abandoned within days."),
        Term("age", "Token age",
            "How long the token has been trading. Most scams and collapses happen in the first days, so a long history is a good sign, though not a promise."),
        Term("activity", "Trading activity",
            "How much money changed hands today, and how many people bought or sold. Very little trading, or far more sellers than buyers, can make it hard to sell at a fair price."),
        Term("copycat", "Copycat token",
            "A new token that copies the name and logo of a famous one, like a fake BONK. It's a different token: buying it doesn't get you the real thing."),
        Term("exit", "Exit check",
            "Tailcheck asks Jupiter, a popular trading app, what you'd get for selling \$100 of the token right now. \"No sell route\" means there's currently no way to sell it there."),
        Term("impact", "Price impact",
            "How much your own sale moves the price. 10% impact on a \$100 sale means you get back about \$90, even if nothing else changes."),
        Term("extensions", "Built-in token rules",
            "Newer Solana tokens can carry extra rules: a fee on every transfer, the creator's own code running on each trade, the creator taking tokens back from your wallet, or tokens that can't be sent at all. Some of these can trap or tax you."),
        Term("metadata", "Editable name and logo",
            "The creator can still change the token's name and picture. That's common, but it can be used to make a token look like a different one later."),
        Term("score", "Risk score",
            "Tailcheck adds points for each warning sign and subtracts for good signs, kept between 0 and 100: under 25 is low, 25 to 59 medium, 60 or more high. It's a summary of public data, not a guarantee."),
        Term("listed", "Listed on CoinGecko",
            "CoinGecko, a large crypto price site, tracks the project as a coin after a basic review. It's a good sign, not a promise of safety."),
        Term("trustscore", "CoinGecko rating",
            "CoinGecko's own 0 to 100 score from CoinGecko based on things like liquidity, holders, age and whether the project's details are filled in. Higher is better, but it's not a safety check."),
        Term("missing", "Some checks unavailable",
            "A data source didn't answer this time, so part of the check is missing. Tailcheck won't rate a token \"Lower risk\" without it. Refreshing usually fills the gaps."),
        Term("rent", "Token account deposit",
            "Solana keeps a small SOL deposit (about 0.002 SOL) for every token you've ever held. Closing empty token accounts gives that deposit back."),
        Term("delegate", "Spending approval",
            "Permission you once gave an app to spend some of your tokens. If you don't use that app any more, revoke it so it can't move them."),
        Term("airdrop", "Spam airdrop",
            "Tokens that appear in your wallet uninvited, often named like a website. Visiting the link and signing anything there can empty your wallet."),
        Term("signature", "Sign-in vs transaction",
            "Signing in only proves the wallet is yours and costs nothing. A transaction moves funds and costs a small fee. Your wallet shows which one you're approving; read it before you tap Approve."),
        Term("devnet", "Devnet (test network)",
            "Solana's practice network. Tokens there have no value, so it's safe for trying things out."),
    )

    private val byKey = terms.associateBy { it.key }
    fun get(key: String): Term? = byKey[key]

    /** Which glossary entry best explains a verdict reason code (for the "What does this mean?" link). */
    fun forReason(code: String): String? = when {
        code == "LIQUIDITY_THIN_VS_FDV" -> "marketcap"
        code.startsWith("LIQUIDITY") -> "liquidity"
        code.startsWith("MINT") -> "mint"
        code.startsWith("FREEZE") || code == "DEFAULT_FROZEN" -> "freeze"
        code.startsWith("HONEYPOT") -> "honeypot"
        code.startsWith("TOP10") || code.contains("HOLDERS") -> "holders"
        code.startsWith("DEV_") -> "creator"
        code == "NEW_MARKET" || code == "MATURE_MARKET" -> "age"
        code.startsWith("LAUNCHPAD") -> "launchpad"
        code == "IMPOSTOR" -> "copycat"
        code == "NO_EXIT_ROUTE" -> "exit"
        code.startsWith("EXIT") -> "impact"
        code == "PERMANENT_DELEGATE" || code.startsWith("TRANSFER_") || code == "NON_TRANSFERABLE" -> "extensions"
        code == "METADATA_MUTABLE" -> "metadata"
        code.startsWith("PUMPED") -> "pump"
        code.startsWith("PRICE_CRASH") -> "rug"
        code == "SELL_PRESSURE" || code == "LOW_ACTIVITY" -> "activity"
        code.startsWith("GT_SCORE") -> "trustscore"
        code == "LISTED" -> "listed"
        code == "NO_MARKET" -> "pool"
        code == "DATA_PARTIAL" -> "missing"
        else -> null
    }
}

/**
 * One plain sentence under the verdict: what the level means for a newcomer. Information, not advice.
 * [young]: a "low" verdict on a token with little history (TokenReport.isYoungLowRisk).
 */
fun whatThisMeans(level: String?, young: Boolean = false): String = when (level) {
    "high" -> "Most people should stay away. If you already hold it, it may be hard to sell later."
    "caution" -> "Be careful: read the warnings above and only risk money you can afford to lose."
    "low" -> if (young) "No red flags yet, but new tokens are still risky. Only use money you can afford to lose."
        else "No red flags found. Prices can still go down — this checks for traps, not future price."
    else -> "Not enough data to judge. If you can't check it, don't rush."
}
