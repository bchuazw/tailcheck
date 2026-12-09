package com.tailcheck.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tailcheck.TailcheckApp
import com.tailcheck.data.Api
import com.tailcheck.data.ApiException
import com.tailcheck.data.Extract
import com.tailcheck.data.Reason
import com.tailcheck.data.TokenReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Last report per mint, so rotation or coming back from another screen doesn't start from a blank page. */
private object TokenCache {
    data class Entry(val report: TokenReport, val at: Long)

    private val map = object : LinkedHashMap<String, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?) = size > 20
    }

    @Synchronized operator fun get(mint: String): Entry? = map[mint]
    @Synchronized fun put(mint: String, r: TokenReport, at: Long) { map[mint] = Entry(r, at) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TokenScreen(mint: String, onBack: () -> Unit, onAbout: () -> Unit = {}, onLookupWallet: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val store = TailcheckApp.instance.store
    val scope = rememberCoroutineScope()
    val cached = remember(mint) { TokenCache[mint] }
    var report by remember(mint) { mutableStateOf(cached?.report) }
    var fetchedAt by remember(mint) { mutableStateOf(cached?.at) }
    var error by remember { mutableStateOf<String?>(null) }
    var errorStatus by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var reloadKey by rememberSaveable { mutableIntStateOf(0) }
    // The reloadKey already loaded; survives rotation and navigation so those don't refetch.
    var loadedKey by rememberSaveable(mint) { mutableIntStateOf(-1) }
    val snackbar = remember { SnackbarHostState() }
    val watch by store.watchlist.collectAsState(initial = emptyList())
    val watching = watch.any { it.mint == (report?.mint ?: mint) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) toast(ctx, "Notifications are off, so alerts will only show in the Watchlist.")
    }

    LaunchedEffect(mint, reloadKey) {
        if (loadedKey == reloadKey && report != null) return@LaunchedEffect
        val firstLoad = report == null
        loading = true; error = null
        var failure: String? = null
        try {
            val r = Api.token(mint)
            val now = System.currentTimeMillis()
            report = r; fetchedAt = now
            TokenCache.put(mint, r, now)
            loadedKey = reloadKey
            store.addRecent(r)
            // Only buzz the first time this token is shown, not on every refresh.
            if (firstLoad && r.verdict.level == "high") buzz(ctx)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = (e as? ApiException)?.message ?: "Couldn't read this token. Try again."
            errorStatus = (e as? ApiException)?.status ?: 0
        }
        loading = false
        if (failure != null) {
            if (report == null) error = failure
            else snackbar.showSnackbar("Couldn't refresh: $failure")
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text(report?.symbol?.let { "$$it" } ?: "Token check") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { reloadKey++ }, enabled = !loading) { Icon(Icons.Filled.Refresh, "Refresh") }
                    report?.let { r ->
                        IconButton(onClick = { scope.launch { ShareCard.share(ctx, r) } }) { Icon(Icons.Filled.Share, "Share verdict") }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            val r = report
            when {
                r != null -> TokenBody(
                    r = r,
                    fetchedAt = fetchedAt,
                    onAbout = onAbout,
                    onRefresh = { if (!loading) reloadKey++ },
                    watching = watching,
                    onToggleWatch = {
                        scope.launch {
                            if (watching) { store.removeWatch(r.mint); toast(ctx, "Removed from watchlist") }
                            else {
                                store.addWatch(r)
                                toast(ctx, "Watching ${r.symbol ?: "token"}. You'll get alerts on big moves.")
                                if (Build.VERSION.SDK_INT >= 33 &&
                                    ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    },
                )
                error != null -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    ErrorBox(error!!, onRetry = { reloadKey++ })
                    // A 404 for a well-formed address usually means it's a wallet, not a token.
                    if (errorStatus == 404 && Extract.isAddress(mint)) {
                        OutlinedButton(onClick = { onLookupWallet(mint) }) { Text("This may be a wallet: look it up") }
                    }
                }
                else -> Loading("Checking ${Extract.short(mint)} with CoinGecko data…")
            }
            if (loading && r != null) {
                LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }
        }
    }
}

@Composable
private fun TokenBody(r: TokenReport, fetchedAt: Long?, watching: Boolean, onToggleWatch: () -> Unit, onAbout: () -> Unit, onRefresh: () -> Unit) {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    var confirmTrade by remember { mutableStateOf(false) }
    val openTrade = { runCatching { uri.openUri("https://jup.ag/swap/SOL-${r.mint}") } }
    if (confirmTrade) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmTrade = false },
            icon = { Icon(Icons.Filled.Warning, null, tint = riskColor("high")) },
            title = { Text("This token is high risk") },
            text = {
                Text(r.verdict.reasons.filter { it.severity == "bad" }.joinToString("\n") { "• " + it.title } +
                    "\n\nIf you trade it anyway, only use money you can afford to lose.")
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { confirmTrade = false; openTrade() }) { Text("Continue to Jupiter") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmTrade = false }) { Text("Don't trade") } },
        )
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header
        Row(verticalAlignment = Alignment.CenterVertically) {
            TokenAvatar(r.imageUrl, r.symbol, 52.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(r.name ?: "Unknown token", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                Row(
                    Modifier.clip(RoundedCornerShape(8.dp)).clickable { copy(ctx, r.mint) }.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(Extract.short(r.mint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Filled.ContentCopy, "Copy address", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(Fmt.usd(r.priceUsd), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(Fmt.pct(r.change24hPct) + " 24h", color = changeColor(r.change24hPct), style = MaterialTheme.typography.bodySmall)
                if (fetchedAt != null) {
                    // Re-read the clock every 30 s so "N min ago" keeps counting while the screen is open.
                    val now by produceState(System.currentTimeMillis()) {
                        while (true) { delay(30_000); value = System.currentTimeMillis() }
                    }
                    Text("Updated " + Fmt.ago(fetchedAt, now), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        VerdictCard(r, onAbout, onRefresh)

        val pts = r.chart?.points?.mapNotNull { it.getOrNull(1) }.orEmpty()
        if (pts.size >= 2) {
            SectionCard {
                Text("Price, last 24 hours", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Sparkline(pts, Modifier.fillMaxWidth().height(110.dp), color = changeColor(r.change24hPct))
            }
        }

        // Actions
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onToggleWatch,
                modifier = Modifier.weight(1f),
                colors = if (watching) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface) else ButtonDefaults.buttonColors(),
            ) {
                Icon(if (watching) Icons.Filled.NotificationsActive else Icons.Filled.Notifications, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (watching) "Watching" else "Watch & alert")
            }
            OutlinedButton(onClick = { if (r.verdict.level == "high") confirmTrade = true else openTrade() }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.SwapHoriz, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Trade")
            }
        }
        if (r.verdict.level == "high") {
            Caption("Tailcheck found serious red flags. If you trade anyway, only use money you can afford to lose.")
        }

        SectionCard {
            Text("Safety checks", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            CheckRow("Mint authority", r.mintAuthority?.let { !it }, "Revoked: no one can print more", "Active: the creator can print more tokens")
            CheckRow("Freeze authority", r.freezeAuthority?.let { !it }, "Revoked: your tokens can't be frozen", "Active: the creator can freeze holders' tokens")
            CheckRow(
                "Honeypot test", when (r.honeypot) { "no" -> true; "yes" -> false; else -> null },
                "Passed: selling looks possible", "Failed: you may not be able to sell",
            )
        }

        SectionCard {
            Text("Market", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Grid(
                listOf(
                    Triple("Liquidity", Fmt.usd(r.liquidityUsd), null),
                    Triple("Market cap", Fmt.usd(r.marketCapUsd ?: r.fdvUsd), if (r.marketCapUsd == null && r.fdvUsd != null) "fully diluted" else null),
                    Triple("Volume 24h", Fmt.usd(r.volume24hUsd), null),
                    Triple("Pool age", Fmt.age(r.pool?.ageHours), r.pool?.dex),
                    Triple("Buys / sells 24h", r.trades24h?.let { "${it.buys ?: "—"} / ${it.sells ?: "—"}" } ?: "—",
                        r.trades24h?.let { t -> if (t.buyers != null && t.sellers != null) "${t.buyers} buyers · ${t.sellers} sellers" else null }),
                    Triple("CoinGecko score", r.gtScore?.let { "${it.toInt()}/100" } ?: "—", if (r.gtVerified == true) "verified" else null),
                )
            )
        }

        SectionCard {
            Text("Holders", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Grid(
                listOf(
                    Triple("Holders", Fmt.count(r.holders?.count), r.holders?.change7dPct?.let { Fmt.pct(it) + " in 7 days" }),
                    Triple("Top 10 hold", Fmt.pct(r.holders?.top10Pct, signed = false), null),
                    Triple("Creator holds", Fmt.pct(r.devHoldingPct, signed = false), null),
                )
            )
            r.holders?.top10Pct?.let { top ->
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { (top / 100).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)),
                    color = riskColor(if (top >= 50) "high" else if (top >= 30) "caution" else "low"),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Caption("Share of supply held by the 10 largest wallets.")
            }
        }

        // CoinGecko/GeckoTerminal first so it always fits (it's the data source); Telegram only if there's room.
        val links = listOfNotNull(
            (r.coingeckoCoinId?.let { "CoinGecko" to "https://www.coingecko.com/en/coins/$it" }
                ?: ("GeckoTerminal" to "https://www.geckoterminal.com/solana/tokens/${r.mint}")),
            r.links?.website?.let { "Website" to it },
            r.links?.twitter?.let { "X" to (if (it.startsWith("http")) it else "https://x.com/$it") },
            "Solscan" to "https://solscan.io/token/${r.mint}",
            r.links?.telegram?.let { "Telegram" to (if (it.startsWith("http")) it else "https://t.me/$it") },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            links.take(4).forEach { (label, url) ->
                OutlinedButton(onClick = { runCatching { uri.openUri(url) } }, modifier = Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
        AttributionLine(r.attribution)
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
fun VerdictCard(r: TokenReport, onAbout: (() -> Unit)? = null, onRefresh: (() -> Unit)? = null) {
    val c = riskColor(r.verdict.level)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.copy(alpha = 0.12f)).padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RiskPill(r.verdict.level)
            Spacer(Modifier.weight(1f))
            if (r.verdict.level != "unknown") {
                Text("Risk ${r.verdict.riskScore}/100", style = MaterialTheme.typography.labelMedium, color = c, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(r.verdict.headline.ifBlank { riskLabel(r.verdict.level) }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (r.verdict.level != "unknown") {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { (r.verdict.riskScore / 100f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                color = c, trackColor = c.copy(alpha = 0.2f),
            )
        }
        val order = mapOf("bad" to 0, "warn" to 1, "good" to 2)
        val reasons = r.verdict.reasons.sortedBy { order[it.severity] ?: 3 }
        if (reasons.isNotEmpty()) Spacer(Modifier.height(12.dp))
        reasons.forEach { ReasonRow(it, onRefresh.takeIf { _ -> it.code == "DATA_PARTIAL" }) }
        if (onAbout != null) {
            androidx.compose.material3.TextButton(onClick = onAbout, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                Text("How is this decided?", color = c, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun ReasonRow(reason: Reason, onRefresh: (() -> Unit)? = null) {
    val icon = severityIcon(reason.severity)
    val tint = riskColor(when (reason.severity) { "bad" -> "high"; "good" -> "low"; else -> "caution" })
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp).padding(top = 1.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(reason.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            if (reason.detail.isNotBlank()) Caption(reason.detail)
        }
        // "Some checks unavailable": a retry often fills the gaps.
        if (onRefresh != null) {
            androidx.compose.material3.TextButton(onClick = onRefresh) { Text("Refresh") }
        }
    }
}

private fun severityIcon(s: String): ImageVector = when (s) {
    "bad" -> Icons.Filled.Cancel
    "good" -> Icons.Filled.CheckCircle
    else -> Icons.Filled.Warning
}

@Composable
private fun CheckRow(label: String, ok: Boolean?, okText: String, badText: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        val (icon, tint) = when (ok) {
            true -> Icons.Filled.CheckCircle to riskColor("low")
            false -> Icons.Filled.Cancel to riskColor("high")
            null -> Icons.Outlined.HelpOutline to riskColor(null)
        }
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Caption(when (ok) { true -> okText; false -> badText; null -> "Unknown: no data yet" })
        }
    }
}

@Composable
private fun Grid(items: List<Triple<String, String, String?>>) {
    items.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            row.forEach { (l, v, h) -> StatTile(l, v, Modifier.weight(1f), hint = h) }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

fun copy(ctx: Context, text: String) {
    val cm = ctx.getSystemService(ClipboardManager::class.java)
    cm.setPrimaryClip(ClipData.newPlainText("address", text))
    if (Build.VERSION.SDK_INT < 33) toast(ctx, "Address copied")
}

fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

private fun buzz(ctx: Context) {
    runCatching {
        val v = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(VibratorManager::class.java).defaultVibrator
        else @Suppress("DEPRECATION") ctx.getSystemService(Vibrator::class.java)
        v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 60, 80, 60), -1))
    }
}
