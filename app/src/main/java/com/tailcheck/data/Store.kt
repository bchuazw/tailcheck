package com.tailcheck.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

private val Context.dataStore by preferencesDataStore(name = "tailcheck")

@Serializable
data class WatchItem(
    val mint: String,
    val symbol: String? = null,
    val name: String? = null,
    val imageUrl: String? = null,
    /** Price when the user started watching, to show "since you added". */
    val addedPrice: Double? = null,
    val addedAt: Long = System.currentTimeMillis(),
    /** Alert when the price moves this many percent from the last alert baseline (0 = off). */
    val pricePct: Int = 20,
    /** Alert when liquidity falls this many percent from the baseline (0 = off). */
    val liquidityPct: Int = 30,
    /** Alert when the creator regains mint or freeze authority, or the risk level gets worse. */
    val riskAlerts: Boolean = true,
    val basePrice: Double? = null,
    val baseLiquidity: Double? = null,
    val lastPrice: Double? = null,
    val lastChange24h: Double? = null,
    val lastLiquidity: Double? = null,
    val lastLevel: String? = null,
    /** "full" or "lite": how [lastLevel] was computed. Levels from different sources aren't compared. */
    val lastLevelSource: String? = null,
    val lastMintAuthority: Boolean? = null,
    val lastFreezeAuthority: Boolean? = null,
    val lastChecked: Long? = null,
    /** The check that added it was "Lower risk" on a young or unlisted token. */
    val young: Boolean = false,
)

@Serializable
data class RecentCheck(
    val mint: String,
    val symbol: String? = null,
    val name: String? = null,
    val imageUrl: String? = null,
    val level: String? = null,
    val headline: String? = null,
    val at: Long = System.currentTimeMillis(),
    /** "Lower risk" on a young or unlisted token (see TokenReport.isYoungLowRisk). */
    val young: Boolean = false,
)

@Serializable
data class AlertEvent(
    val mint: String,
    val symbol: String? = null,
    val title: String,
    val body: String,
    val at: Long = System.currentTimeMillis(),
)

class Store(private val context: Context) {
    private val ds get() = context.dataStore
    private val kWatch = stringPreferencesKey("watch")
    private val kRecent = stringPreferencesKey("recent")
    private val kAlerts = stringPreferencesKey("alerts")
    private val kCluster = stringPreferencesKey("cluster")
    private val kOnboarded = stringPreferencesKey("onboarded")
    private val kTileAdded = stringPreferencesKey("tile_added")
    private val kLearnSeen = stringPreferencesKey("learn_seen")
    private val kChecks = stringPreferencesKey("checks")
    private val kRulesOpen = stringPreferencesKey("rules_open")

    private val watchSer = ListSerializer(WatchItem.serializer())
    private val recentSer = ListSerializer(RecentCheck.serializer())
    private val alertSer = ListSerializer(AlertEvent.serializer())

    private fun <T> Preferences.list(key: Preferences.Key<String>, ser: kotlinx.serialization.KSerializer<List<T>>): List<T> =
        this[key]?.let { runCatching { Api.json.decodeFromString(ser, it) }.getOrNull() } ?: emptyList()

    val watchlist: Flow<List<WatchItem>> = ds.data.map { it.list(kWatch, watchSer) }
    val recents: Flow<List<RecentCheck>> = ds.data.map { it.list(kRecent, recentSer) }
    val alerts: Flow<List<AlertEvent>> = ds.data.map { it.list(kAlerts, alertSer) }
    val cluster: Flow<String> = ds.data.map { it[kCluster] ?: "mainnet" }
    val onboarded: Flow<Boolean> = ds.data.map { it[kOnboarded] == "1" }
    /** The Quick Settings tile was added (or reported as already added) through the in-app request. */
    val tileAdded: Flow<Boolean> = ds.data.map { it[kTileAdded] == "1" }
    /** Show the "New to crypto? Start here" card: hidden once the guide was opened or after 3 checks. */
    val showBeginnerCard: Flow<Boolean> = ds.data.map { it[kLearnSeen] != "1" && (it[kChecks]?.toIntOrNull() ?: 0) < 3 }
    /** The "3 rules to avoid scams" card: null until it was first shown, then whether it's expanded. */
    val rulesOpen: Flow<Boolean?> = ds.data.map { p -> p[kRulesOpen]?.let { it == "1" } }

    suspend fun watchNow(): List<WatchItem> = watchlist.first()

    suspend fun setWatch(items: List<WatchItem>) = ds.edit { it[kWatch] = Api.json.encodeToString(watchSer, items) }

    suspend fun updateWatch(transform: (List<WatchItem>) -> List<WatchItem>) = ds.edit {
        it[kWatch] = Api.json.encodeToString(watchSer, transform(it.list(kWatch, watchSer)))
    }

    /** [levelSource]: "full" for a full token check; null when the level's origin is unknown. */
    suspend fun addWatch(r: TokenReport, levelSource: String? = "full") = updateWatch { list ->
        if (list.any { it.mint == r.mint }) list
        else list + WatchItem(
            mint = r.mint, symbol = r.symbol, name = r.name, imageUrl = r.imageUrl,
            addedPrice = r.priceUsd, basePrice = r.priceUsd, baseLiquidity = r.liquidityUsd,
            lastPrice = r.priceUsd, lastChange24h = r.change24hPct, lastLiquidity = r.liquidityUsd,
            lastLevel = r.verdict.level, lastLevelSource = levelSource, lastMintAuthority = r.mintAuthority, lastFreezeAuthority = r.freezeAuthority,
            lastChecked = System.currentTimeMillis(),
            young = levelSource == "full" && r.isYoungLowRisk(),
        )
    }

    /** A fresh check renames a watched token as the API now spells it (listed coins use CoinGecko's casing). */
    suspend fun syncWatchNames(r: TokenReport) {
        val item = watchNow().firstOrNull { it.mint == r.mint } ?: return
        val symbol = r.symbol?.takeIf { it.isNotBlank() } ?: item.symbol
        val name = r.name?.takeIf { it.isNotBlank() } ?: item.name
        val image = r.imageUrl ?: item.imageUrl
        if (symbol == item.symbol && name == item.name && image == item.imageUrl) return
        updateWatch { list -> list.map { if (it.mint == r.mint) it.copy(symbol = symbol, name = name, imageUrl = image) else it } }
    }

    suspend fun removeWatch(mint: String) = updateWatch { list -> list.filterNot { it.mint == mint } }

    /** Puts back a removed item with its alert settings (undo). */
    suspend fun restoreWatch(item: WatchItem) = updateWatch { list -> if (list.any { it.mint == item.mint }) list else list + item }

    suspend fun addRecent(r: TokenReport) = ds.edit {
        val all = it.list(kRecent, recentSer)
        // Counts checks for the beginner card; a refresh of the latest check isn't a new one.
        if (all.firstOrNull()?.mint != r.mint) it[kChecks] = ((it[kChecks]?.toIntOrNull() ?: 0) + 1).toString()
        val list = all.filterNot { c -> c.mint == r.mint }
        val item = RecentCheck(r.mint, r.symbol, r.name, r.imageUrl, r.verdict.level, r.verdict.headline, young = r.isYoungLowRisk())
        it[kRecent] = Api.json.encodeToString(recentSer, (listOf(item) + list).take(20))
    }

    suspend fun clearRecents() = ds.edit { it.remove(kRecent) }

    suspend fun addAlert(e: AlertEvent) = ds.edit {
        it[kAlerts] = Api.json.encodeToString(alertSer, (listOf(e) + it.list(kAlerts, alertSer)).take(50))
    }

    suspend fun setCluster(c: String) = ds.edit { it[kCluster] = c }
    suspend fun setOnboarded() = ds.edit { it[kOnboarded] = "1" }
    suspend fun setTileAdded() = ds.edit { it[kTileAdded] = "1" }
    suspend fun setLearnSeen() = ds.edit { it[kLearnSeen] = "1" }
    suspend fun setRulesOpen(open: Boolean) = ds.edit { it[kRulesOpen] = if (open) "1" else "0" }
}
