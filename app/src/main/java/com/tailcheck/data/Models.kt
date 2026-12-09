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
)

@Serializable
data class ResolvedFrom(val pool: String? = null)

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
)

@Serializable
data class Skipped(val account: String = "", val reason: String = "")

@Serializable
data class ReclaimBuild(
    val transactions: List<String> = emptyList(),
    val reclaimSol: Double? = null,
    val count: Int = 0,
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
