package com.tailcheck.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class Attribution(val text: String = "Powered by CoinGecko API", val url: String = "https://www.coingecko.com/en/api")

@Serializable
data class Reason(
    val code: String = "",
    val severity: String = "warn",
    val title: String = "",
    val detail: String = "",
    /** Points this reason added to the risk score (negative for good signs). */
    val points: Int? = null,
)

@Serializable
data class Verdict(
    val level: String = "unknown",
    val riskScore: Int = 0,
    val headline: String = "",
    val reasons: List<Reason> = emptyList(),
)

@Serializable
data class PoolInfo(
    val address: String? = null,
    val dex: String? = null,
    val createdAt: String? = null,
    val ageHours: Double? = null,
)

@Serializable
data class Trades(
    val buys: Int? = null,
    val sells: Int? = null,
    val buyers: Int? = null,
    val sellers: Int? = null,
)

@Serializable
data class Holders(
    val count: Long? = null,
    val top10Pct: Double? = null,
    val change7dPct: Double? = null,
)

@Serializable
data class Links(val website: String? = null, val twitter: String? = null, val telegram: String? = null)

@Serializable
data class Chart(val range: String = "1d", val points: List<List<Double>> = emptyList())

@Serializable
data class TokenReport(
    val mint: String,
    val name: String? = null,
    val symbol: String? = null,
    val imageUrl: String? = null,
    val priceUsd: Double? = null,
    val change24hPct: Double? = null,
    val fdvUsd: Double? = null,
    val marketCapUsd: Double? = null,
    val liquidityUsd: Double? = null,
    val volume24hUsd: Double? = null,
    val pool: PoolInfo? = null,
    val trades24h: Trades? = null,
    val holders: Holders? = null,
    val mintAuthority: Boolean? = null,
    val freezeAuthority: Boolean? = null,
    val honeypot: String? = null,
    val devHoldingPct: Double? = null,
    val gtScore: Double? = null,
    val gtVerified: Boolean? = null,
    val coingeckoCoinId: String? = null,
    val links: Links? = null,
    val verdict: Verdict = Verdict(),
    val chart: Chart? = null,
    val updatedAt: String? = null,
    val attribution: Attribution = Attribution(),
    /** Set when the checked address was a trading pool and the proxy resolved it to this token. */
    val resolvedFrom: ResolvedFrom? = null,
    /** "token" (SPL Token), "token2022", or null when the mint could not be read. */
    val tokenProgram: String? = null,
    /** Token-2022 extensions and their trap-relevant values; null for SPL Token mints. */
    val token2022: Token2022Info? = null,
    /** The CoinGecko-listed token this one copies the name (ticker) of, when it is a copycat. */
    val impostorOf: Impostor? = null,
    /** A Jupiter quote to sell $100 of the token for SOL; null when skipped or timed out. */
    val exit: ExitQuote? = null,
    /** This exact address is the CoinGecko-listed coin (not just a coin with the same name). */
    val listed: Boolean = false,
    /** How long the token has traded, from its oldest pool; null when unknown. */
    val marketAgeHours: Double? = null,
)

/** How long the token has traded: the oldest pool's age, else the main pool's (matches the "trading for N days" reason). */
fun TokenReport.tradingHours(): Double? = marketAgeHours ?: pool?.ageHours

/**
 * A "low" verdict on a token with little history: not listed on CoinGecko, or trading for under
 * 90 days. Shown as "Lower risk · young token" so it doesn't read like an established coin.
 */
fun TokenReport.isYoungLowRisk(): Boolean {
    if (verdict.level != "low") return false
    if (coingeckoCoinId == null) return true
    val codes = verdict.reasons.map { it.code }
    // MATURE_MARKET / NEW_MARKET use the oldest pool, which is better than the main pool's age.
    if ("MATURE_MARKET" in codes) return false
    if ("NEW_MARKET" in codes) return true
    val age = tradingHours() ?: return false
    return age < 90 * 24
}

@Serializable
data class ResolvedFrom(val pool: String? = null)

@Serializable
data class Token2022Info(
    val extensions: List<String> = emptyList(),
    val permanentDelegate: String? = null,
    /** Basis points; 0 = fee config present but no fee; null = no fee config. */
    val transferFeeBps: Int? = null,
    /** Per-transfer cap in token units; null = uncapped. */
    val transferFeeMax: Double? = null,
    val transferHookProgram: String? = null,
    val nonTransferable: Boolean? = null,
    val defaultFrozen: Boolean? = null,
    val metadataUpdateAuthority: String? = null,
)

@Serializable
data class Impostor(
    val mint: String,
    val name: String? = null,
    val symbol: String? = null,
    val coingeckoId: String? = null,
    val marketCapUsd: Double? = null,
    val liquidityUsd: Double? = null,
)

@Serializable
data class ExitQuote(
    val mint: String? = null,
    val inAmount: Double? = null,
    val inAmountRaw: String? = null,
    val inUsd: Double? = null,
    val outSol: Double? = null,
    val outUsd: Double? = null,
    val priceImpactPct: Double? = null,
    val effectiveLossPct: Double? = null,
    /** null when the proxy did not say (treated as unknown). */
    val routeFound: Boolean? = null,
    val routeLabel: String? = null,
    val routeLabels: List<String> = emptyList(),
    val slippageBps: Int? = null,
)

@Serializable
data class SearchResult(
    val mint: String,
    val name: String? = null,
    val symbol: String? = null,
    val imageUrl: String? = null,
    val listed: Boolean = false,
    val marketCapRank: Int? = null,
    val liquidityUsd: Double? = null,
    val priceUsd: Double? = null,
    /** Same ticker as a better-ranked listed result but a different mint. */
    val copycat: Boolean = false,
)

@Serializable
data class SearchResponse(val query: String? = null, val results: List<SearchResult> = emptyList(), val attribution: Attribution = Attribution())

/** One finding of the wallet's security sweep: "delegate", "trap", "frozen" or "spam". */
@Serializable
data class Threat(
    val kind: String = "",
    val account: String = "",
    val mint: String = "",
    val symbol: String? = null,
    val detail: String? = null,
    val delegate: String? = null,
    val delegatedAmount: Double? = null,
)

@Serializable
data class WatchToken(
    val symbol: String? = null,
    val name: String? = null,
    val imageUrl: String? = null,
    val priceUsd: Double? = null,
    val change24hPct: Double? = null,
    val liquidityUsd: Double? = null,
    val mintAuthority: Boolean? = null,
    val freezeAuthority: Boolean? = null,
    val level: String? = null,
    /** "full" (complete risk check) or "lite" (quick check from fewer sources). */
    val levelSource: String? = null,
)

@Serializable
data class WatchResponse(val tokens: Map<String, WatchToken> = emptyMap(), val attribution: Attribution = Attribution())

@Serializable
data class RadarPool(
    val mint: String,
    val name: String? = null,
    val symbol: String? = null,
    val imageUrl: String? = null,
    val priceUsd: Double? = null,
    val change1hPct: Double? = null,
    val change24hPct: Double? = null,
    val liquidityUsd: Double? = null,
    val volume24hUsd: Double? = null,
    val ageHours: Double? = null,
    val level: String? = null,
    /** "full" or "lite", as in [WatchToken.levelSource]. */
    val levelSource: String? = null,
    val headline: String? = null,
    /** Seeker tab only: "real" for Solana Mobile's SKR, "copycat" for a token copying its ticker. */
    val role: String? = null,
)

@Serializable
data class RadarResponse(val pools: List<RadarPool> = emptyList(), val attribution: Attribution = Attribution())

@Serializable
data class WalletToken(
    val mint: String,
    val account: String,
    val program: String = "token",
    val amount: String? = null,
    val uiAmount: Double? = null,
    val decimals: Int? = null,
    val symbol: String? = null,
    val name: String? = null,
    val imageUrl: String? = null,
    val priceUsd: Double? = null,
    val valueUsd: Double? = null,
    val level: String? = null,
    /** Token-2022 trap codes of the mint (PERMANENT_DELEGATE, TRANSFER_FEE, ...). */
    val traps: List<String> = emptyList(),
)

@Serializable
data class EmptyAccount(val account: String, val mint: String, val program: String = "token", val lamports: Long? = null)

@Serializable
data class DustAccount(
    val account: String,
    val mint: String,
    val program: String = "token",
    val uiAmount: Double? = null,
    val valueUsd: Double? = null,
    val lamports: Long? = null,
)

@Serializable
data class WalletReport(
    val owner: String,
    val cluster: String = "mainnet",
    val sol: Double? = null,
    val tokens: List<WalletToken> = emptyList(),
    val emptyAccounts: List<EmptyAccount> = emptyList(),
    val dustAccounts: List<DustAccount> = emptyList(),
    val totalUsd: Double? = null,
    val reclaimableSol: Double? = null,
    val seekerGenesis: Boolean = false,
    /** Security sweep findings (old approvals, trap tokens, frozen balances, spam airdrops). */
    val threats: List<Threat> = emptyList(),
    val attribution: Attribution = Attribution(),
)

@Serializable
data class ReclaimRequest(
    val owner: String,
    val cluster: String,
    val close: List<String>,
    val burnAndClose: List<String>,
    /** Devnet only: what the phone read from devnet itself (see DevnetRpc.snapshot). */
    val snapshot: JsonElement? = null,
    /** Token accounts whose spending approval (delegate) should be revoked. Not sent when empty. */
    val revoke: List<String> = emptyList(),
)

@Serializable
data class Skipped(val account: String = "", val reason: String = "")

@Serializable
data class ReclaimBuild(
    val transactions: List<String> = emptyList(),
    val reclaimSol: Double? = null,
    val count: Int = 0,
    val closed: Int = 0,
    val burned: Int = 0,
    val revoked: Int = 0,
    /** Accounts the proxy left out (e.g. no longer empty). */
    val skipped: List<Skipped> = emptyList(),
)

@Serializable
data class SiwsVerifyRequest(
    val address: String,
    /** Base64 of the exact message bytes the wallet signed. */
    val signedMessage: String,
    /** Base64 of the signature. */
    val signature: String,
)

@Serializable
data class SiwsVerifyResponse(
    val address: String? = null,
    val verified: Boolean = false,
    val seekerGenesis: Boolean = false,
    val reason: String? = null,
)

@Serializable
data class ApiError(val error: String? = null, val message: String? = null, val details: JsonElement? = null)
