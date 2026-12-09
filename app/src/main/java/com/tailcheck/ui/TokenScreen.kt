package com.tailcheck.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tailcheck.TailcheckApp
import com.tailcheck.data.Api
import com.tailcheck.data.ApiException
import com.tailcheck.data.ExitQuote
import com.tailcheck.data.Extract
import com.tailcheck.data.Impostor
import com.tailcheck.data.Reason
import com.tailcheck.data.TokenReport
import com.tailcheck.data.Verdict
import com.tailcheck.data.attempt
import com.tailcheck.data.isYoungLowRisk
import com.tailcheck.data.tradingHours
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.util.Locale
import kotlin.math.abs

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
fun TokenScreen(
    mint: String,
    onBack: () -> Unit,
    onAbout: () -> Unit = {},
    onLookupWallet: (String) -> Unit = {},
    onOpenToken: (String) -> Unit = {},
) {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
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
    var confirmTrade by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val watch by store.watchlist.collectAsState(initial = emptyList())
    val watching = watch.any { it.mint == (report?.mint ?: mint) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) scope.launch { snackbar.showSnackbar("Notifications are off, so alerts will only show in the Watchlist.") }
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
            store.syncWatchNames(r)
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

    val current = report
    val openTrade = { r: TokenReport -> runCatching { uri.openUri("https://jup.ag/swap/SOL-${r.mint}") } }
    if (confirmTrade && current != null) {
        AlertDialog(
            onDismissRequest = { confirmTrade = false },
            icon = { Icon(Icons.Filled.Warning, null, tint = riskColor("high")) },
            title = { Text("This token is high risk") },
            text = {
                Text(current.verdict.reasons.filter { it.severity == "bad" }.joinToString("\n") { "• " + it.title } +
                    "\n\nIf you trade it anyway, only use money you can afford to lose.")
            },
            // The safe choice is the prominent one.
            confirmButton = { Button(onClick = { confirmTrade = false }) { Text("Don't trade") } },
            dismissButton = { TextButton(onClick = { confirmTrade = false; openTrade(current) }) { Text("Continue to Jupiter") } },
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = {
                    // Name first (it's what people recognise), the ticker smaller beside it.
                    val r0 = report
                    val name = r0?.name?.takeIf { it.isNotBlank() }
                    val sym = r0?.symbol?.takeIf { it.isNotBlank() }?.let { "$$it" }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(name ?: sym ?: "Token check", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false))
                        if (name != null && sym != null) {
                            Spacer(Modifier.width(8.dp))
                            Text(sym, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        }
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { reloadKey++ }, enabled = !loading) { Icon(Icons.Filled.Refresh, "Refresh") }
                    report?.let { r ->
                        IconButton(onClick = { scope.launch { ShareCard.share(ctx, r) } }) { Icon(Icons.Filled.Share, "Share verdict") }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            current?.let { r ->
                TokenActionBar(
                    r = r,
                    watching = watching,
                    onToggleWatch = {
                        scope.launch {
                            val sym = r.symbol?.let { "$$it" } ?: "this token"
                            val removed = watch.firstOrNull { it.mint == r.mint }
                            if (watching && removed != null) {
                                store.removeWatch(r.mint)
                                snackbar.currentSnackbarData?.dismiss()
                                val res = snackbar.showSnackbar("Removed $sym from your watchlist", actionLabel = "Undo", duration = SnackbarDuration.Short)
                                if (res == SnackbarResult.ActionPerformed) store.restoreWatch(removed)
                            } else {
                                store.addWatch(r)
                                snackbar.currentSnackbarData?.dismiss()
                                launch { snackbar.showSnackbar("Watching $sym. You'll get alerts on big moves.") }
                                if (Build.VERSION.SDK_INT >= 33 &&
                                    ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    },
                    onTrade = { if (r.verdict.level == "high") confirmTrade = true else openTrade(r) },
                )
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            val r = report
            when {
                r != null -> TokenBody(
                    r = r,
                    fetchedAt = fetchedAt,
                    onAbout = onAbout,
                    onRefresh = { if (!loading) reloadKey++ },
                    onOpenToken = onOpenToken,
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

/**
 * Why the Trade button is hidden, or null to show it: a copycat, or no way to sell once Jupiter has
 * had an hour to pick the token up. Other high-risk tokens keep the button behind a warning dialog.
 */
fun tradeBlockReason(r: TokenReport): String? = when {
    r.impostorOf != null -> "Trading hidden: this is a copycat"
    r.exit?.routeFound == false && (r.tradingHours() ?: Double.MAX_VALUE) >= 1.0 -> "Trading hidden: there's no way to sell"
    else -> null
}

/** Sticky actions, so Watch and Trade are always one tap away however long the report is. */
@Composable
private fun TokenActionBar(r: TokenReport, watching: Boolean, onToggleWatch: () -> Unit, onTrade: () -> Unit) {
    val high = r.verdict.level == "high"
    val blocked = tradeBlockReason(r)
    // Landscape has little height: a slimmer bar without the caption (the verdict card says it already).
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    Surface(color = MaterialTheme.colorScheme.background) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            if (high && blocked == null && !landscape) {
                Text(
                    "Serious red flags. If you trade anyway, only use money you can afford to lose.",
                    style = MaterialTheme.typography.labelSmall, color = riskColor("high"),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (landscape) 4.dp else 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val watchLabel: @Composable RowScope.() -> Unit = {
                    Icon(if (watching) Icons.Filled.NotificationsActive else Icons.Filled.Notifications, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (watching) "Watching" else "Watch & alert", maxLines = 1)
                }
                when {
                    watching -> Button(
                        onClick = onToggleWatch, modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        content = watchLabel,
                    )
                    // A high-risk token shouldn't get the loudest, brand-colored button.
                    high -> FilledTonalButton(onClick = onToggleWatch, modifier = Modifier.weight(1f), content = watchLabel)
                    else -> Button(onClick = onToggleWatch, modifier = Modifier.weight(1f), content = watchLabel)
                }
                if (blocked != null) {
                    // In place of the button, so it's clear why there's no way to trade from here.
                    OutlinedButton(onClick = {}, enabled = false, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text(blocked, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center)
                    }
                } else OutlinedButton(onClick = onTrade, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.SwapHoriz, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Trade", maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun TokenBody(r: TokenReport, fetchedAt: Long?, onAbout: () -> Unit, onRefresh: () -> Unit, onOpenToken: (String) -> Unit) {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    // Green means "safe" elsewhere in the app: don't paint a high-risk token or a huge spike green.
    val loudMove = r.verdict.level == "high" || abs(r.change24hPct ?: 0.0) > 200
    val moveColor = if (loudMove) MaterialTheme.colorScheme.onSurfaceVariant else changeColor(r.change24hPct)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        r.impostorOf?.let { real -> ImpostorBanner(r, real, onOpenToken) }

        // Header
        Row(verticalAlignment = Alignment.CenterVertically) {
            TokenAvatar(r.imageUrl, r.symbol, 52.dp, mint = r.mint)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(r.name ?: "Unknown token", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                Row(
                    Modifier.clip(RoundedCornerShape(8.dp)).clickable { copy(ctx, r.mint) }.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    r.symbol?.takeIf { it.isNotBlank() }?.let {
                        Text("$$it", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        Text(" · ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(Extract.short(r.mint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Filled.ContentCopy, "Copy address", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(Fmt.usd(r.priceUsd), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(Fmt.pct(r.change24hPct) + " 24h", color = moveColor, style = MaterialTheme.typography.bodySmall)
                if (fetchedAt != null) {
                    // Re-read the clock every 30 s so "N min ago" keeps counting while the screen is open.
                    val now by produceState(System.currentTimeMillis()) {
                        while (true) { delay(30_000); value = System.currentTimeMillis() }
                    }
                    Text("Updated " + Fmt.ago(fetchedAt, now), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        // This exact address is the CoinGecko-listed coin: the answer to "is this the real one?".
        if (r.listed) TagChip(listedChipText(r.symbol), riskColor("low"))

        // The shared address was a trading pool; the check is for its token.
        r.resolvedFrom?.pool?.let { pool ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Info, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    "You shared a trading pool. This check covers its token, ${r.symbol?.let { "$$it" } ?: "this token"}, across all its pools.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(vertical = 6.dp),
                )
                TextButton(onClick = { runCatching { uri.openUri("https://www.geckoterminal.com/solana/pools/$pool") } }) { Text("View market") }
            }
        }

        VerdictCard(r, onAbout, onRefresh)

        val pts = r.chart?.points?.mapNotNull { it.getOrNull(1) }.orEmpty()
        if (pts.size >= 2) {
            SectionCard {
                Text("Price, last 24 hours", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Sparkline(pts, Modifier.fillMaxWidth().height(110.dp), color = moveColor)
            }
        }

        ExitCard(r)

        // Mint and freeze rows repeat what the verdict already says when it has a reason for them.
        val codes = r.verdict.reasons.map { it.code }
        val showMint = codes.none { it.startsWith("MINT_") }
        val showFreeze = codes.none { it.startsWith("FREEZE_") }
        // Only a real test result is worth a row: "not tested" is normal for many tokens.
        val honeypot = when (r.honeypot) { "no" -> true; "yes" -> false; else -> null }
        val traps = trapRows(r)
        if (showMint || showFreeze || honeypot != null || r.token2022 != null) SectionCard {
            Text("Safety checks", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            if (showMint) CheckRow("Can more be printed?", r.mintAuthority?.let { !it }, "No: no one can create more of this token",
                "Yes: the creator can create more tokens, making yours worth less", term = "mint")
            if (showFreeze) CheckRow("Can your tokens be frozen?", r.freezeAuthority?.let { !it }, "No: your tokens can't be frozen",
                "Yes: the creator can freeze holders' tokens so they can't sell", term = "freeze")
            if (honeypot != null) CheckRow(
                "Can buyers sell?", honeypot,
                "Selling isn't blocked (honeypot check passed)",
                "Selling may be blocked: CoinGecko's honeypot check (a test for tokens you can buy but not sell) failed",
                term = "honeypot",
            )
            // Token-2022 tokens can carry extensions that trap holders; plain SPL tokens can't, so no rows for them.
            if (r.token2022 != null) {
                if (traps.isEmpty()) CheckRow("Built-in token rules", true, "None that can take, freeze or tax your tokens", "", term = "extensions")
                traps.forEach { TrapRow(it) }
            }
        }

        SectionCard {
            Text("Market", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Grid(
                listOf(
                    Stat("Liquidity", Fmt.value(r.liquidityUsd), null, "liquidity", liquidityAssessment(r.liquidityUsd)),
                    Stat("Market cap", Fmt.usd(r.marketCapUsd ?: r.fdvUsd), if (r.marketCapUsd == null && r.fdvUsd != null) "counting all tokens" else null, "marketcap"),
                    Stat("Traded in 24h", Fmt.value(r.volume24hUsd), null, "activity"),
                    // The oldest pool's age, like the "trading for N days" reason (no DEX name: it means nothing to newcomers).
                    Stat("Trading for", Fmt.age(r.tradingHours()), null, "age", ageAssessment(r.tradingHours())),
                    Stat("Buys / sells 24h", r.trades24h?.let { "${it.buys ?: "—"} / ${it.sells ?: "—"}" } ?: "—",
                        r.trades24h?.let { t ->
                            if (t.buyers != null && t.sellers != null) plural(t.buyers, "buyer", "buyers") + " · " + plural(t.sellers, "seller", "sellers") else null
                        }, "activity"),
                    Stat(
                        "CoinGecko rating", r.gtScore?.let { "${it.toInt()}/100" } ?: "—",
                        if (r.gtScore == null) null else if (r.gtVerified == true) "verified · CoinGecko's own score" else "higher is better · CoinGecko's own score",
                        "trustscore",
                    ),
                )
            )
        }

        SectionCard {
            Text("Holders", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                val holders = holdersAssessment(r.holders?.count)
                StatTile("Holders", Fmt.count(r.holders?.count), Modifier.weight(1f).fillMaxHeight(),
                    hint = r.holders?.change7dPct?.let { Fmt.pct(it) + " in 7 days" }, term = "holders",
                    extra = holders?.let { a -> { AssessmentLine(a) } })
                StatTile("Creator holds", Fmt.pct(r.devHoldingPct, signed = false), Modifier.weight(1f).fillMaxHeight(), term = "creator")
            }
            Spacer(Modifier.height(8.dp))
            val top = r.holders?.top10Pct
            val topA = top10Assessment(top, r.listed)
            StatTile(
                "Top 10 hold", Fmt.pct(top, signed = false), Modifier.fillMaxWidth(), term = "holders",
                extra = top?.let { t ->
                    {
                        topA?.let { AssessmentLine(it) }
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { (t / 100).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)),
                            color = riskColor(topA?.level ?: "low"),
                            trackColor = MaterialTheme.colorScheme.background,
                            gapSize = 0.dp,
                            drawStopIndicator = {},
                        )
                        Spacer(Modifier.height(6.dp))
                        Text("Share of supply held by the 10 largest wallets.", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
            )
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
                OutlinedButton(onClick = { runCatching { uri.openUri(url) } }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
        AttributionLine(r.attribution)
        Spacer(Modifier.height(12.dp))
    }
}

/**
 * "Risk: high (score 73/100) · 3 red flags · 2 warnings", built from the reasons rather than the API
 * headline: the plain scale first, the number after.
 * [young]: the card already says "No red flags yet, but it has little history", so don't repeat it.
 */
fun verdictSubline(v: Verdict, young: Boolean = false): String {
    val bad = v.reasons.count { it.severity == "bad" }
    val warn = v.reasons.count { it.severity == "warn" }
    val parts = mutableListOf<String>()
    if (v.level != "unknown") parts += riskScaleLine(v.riskScore, v.level)
    if (bad > 0) parts += plural(bad, "red flag", "red flags")
    if (warn > 0) parts += plural(warn, "warning", "warnings")
    if (bad == 0 && warn == 0 && !young) parts += if (v.level == "unknown") "no trading data yet" else "no red flags found"
    return parts.joinToString(" · ").replaceFirstChar { it.uppercaseChar() }
}

/** The risk score as a plain word: 0–24 low, 25–59 medium, 60 and up high. */
fun riskScale(score: Int): String = when {
    score >= 60 -> "high"
    score >= 25 -> "medium"
    else -> "low"
}

/**
 * "Risk: medium (score 40/100)". The word follows the verdict level when there is one, so the line can
 * never say "low" next to a Caution verdict (red flags decide the level even when the score is small).
 */
fun riskScaleLine(score: Int, level: String? = null): String {
    val word = when (level) {
        "high" -> "high"
        "caution" -> "medium"
        "low" -> "low"
        else -> riskScale(score)
    }
    return "Risk: $word (score $score/100)"
}

/** The line under the reasons that explains how the score is made. */
const val SCORE_EXPLAINER = "Points add up to the risk score, kept between 0 and 100."

/** "✓ The real $BONK · listed on CoinGecko", for the token whose exact address CoinGecko lists. */
fun listedChipText(symbol: String?): String =
    "✓ The real ${symbol?.takeIf { it.isNotBlank() }?.let { "$$it" } ?: "coin"} · listed on CoinGecko"

/** A one-line plain reading of a stat. [level] tints it: "low" green, "caution" amber, "high" red. */
data class Assessment(val text: String, val level: String)

/** Top 10 wallets' share. Big listed coins are often held by exchanges and treasuries, so that's only amber. */
fun top10Assessment(pct: Double?, listed: Boolean = false): Assessment? = when {
    pct == null -> null
    pct > 50 -> if (listed) Assessment("A few wallets hold most of it — common for big coins: exchanges and treasuries", "caution")
        else Assessment("A few wallets hold most of it", "high")
    pct >= 30 -> Assessment("Fairly concentrated", "caution")
    else -> Assessment("Spread out — good", "low")
}

fun liquidityAssessment(usd: Double?): Assessment? = when {
    usd == null -> null
    usd < 5_000 -> Assessment("Almost nothing to sell into", "high")
    usd < 50_000 -> Assessment("Thin — selling can move the price", "caution")
    usd >= 1_000_000 -> Assessment("Deep — easy to trade", "low")
    else -> null
}

fun holdersAssessment(count: Long?): Assessment? = when {
    count == null -> null
    count < 100 -> Assessment("Very few holders", "caution")
    count >= 10_000 -> Assessment("Widely held", "low")
    else -> null
}

fun ageAssessment(hours: Double?): Assessment? = when {
    hours == null -> null
    hours < 24 -> Assessment("Brand new", "high")
    hours < 24 * 30 -> Assessment("Young", "caution")
    hours >= 24 * 180 -> Assessment("Long history", "low")
    else -> null
}

@Composable
private fun AssessmentLine(a: Assessment) {
    Text(a.text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = riskColor(a.level),
        maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
}

/** What a sale loses: the larger of the effective loss and the price impact, else what [outUsd] implies. Null if unknown. */
fun exitLossPct(q: ExitQuote, soldUsd: Double?): Double? {
    val worst = listOfNotNull(q.effectiveLossPct, q.priceImpactPct).maxOrNull()
    val implied = if (soldUsd != null && soldUsd > 0 && q.outUsd != null) (1 - q.outUsd / soldUsd) * 100 else null
    return (worst ?: implied)?.coerceIn(0.0, 100.0)
}

/**
 * The one plain figure of the exit check: "Sell $100 → get back about $99.30 (about 0.7% less)".
 * The dollar amount follows from the loss, so the two always agree. [what] is what's sold ("$100",
 * "your 1,200 $BONK"); [defaultUsd] stands in when the quote doesn't say what the sale is worth.
 */
fun exitFigure(what: String, q: ExitQuote, defaultUsd: Double? = null): String? {
    val sold = q.inUsd?.takeIf { it > 0 } ?: defaultUsd ?: return null
    val loss = exitLossPct(q, sold) ?: return null
    val back = sold * (1 - loss / 100)
    val lossText = if (loss < 0.05) "almost nothing lost" else "about ${lossPct(loss)} less"
    return "Sell $what → get back about ${Fmt.value(back)} ($lossText)"
}

private fun lossPct(v: Double): String = String.format(Locale.US, if (v < 10) "%.1f%%" else "%.0f%%", v)

/** "via a Solana trading pool (Scorch)": the route without assuming anyone knows DEX names. */
fun exitRouteText(q: ExitQuote): String? {
    val labels = (listOfNotNull(q.routeLabel) + q.routeLabels).filter { it.isNotBlank() }.distinct()
    return when (labels.size) {
        0 -> null
        1 -> "via a Solana trading pool (${labels[0]})"
        else -> "via Solana trading pools (${labels.joinToString(", ")})"
    }
}

@Composable
fun VerdictCard(r: TokenReport, onAbout: (() -> Unit)? = null, onRefresh: (() -> Unit)? = null) {
    val v = r.verdict
    val c = riskColor(v.level)
    val young = r.isYoungLowRisk()
    var showGood by rememberSaveable(r.mint) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.copy(alpha = 0.12f)).padding(16.dp)
    ) {
        Text(riskLabel(v.level, young), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = c)
        Spacer(Modifier.height(2.dp))
        if (young) Text(YOUNG_SUBLINE, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface)
        Text(verdictSubline(v, young), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (v.level != "unknown") {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { (v.riskScore / 100f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)),
                color = c, trackColor = c.copy(alpha = 0.2f),
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
        val flagged = v.reasons.filter { it.severity == "bad" } + v.reasons.filter { it.severity == "warn" }
        val good = v.reasons.filter { it.severity == "good" }
        if (flagged.isNotEmpty() || good.isNotEmpty()) Spacer(Modifier.height(10.dp))
        flagged.forEach { ReasonRow(it, onRefresh.takeIf { _ -> it.code == "DATA_PARTIAL" }) }
        if (good.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { showGood = !showGood }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.CheckCircle, null, tint = riskColor("low"), modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(plural(good.size, "good sign", "good signs"), style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                // Collapsed, the group's total stands in for its rows, so the shown points still add up.
                val goodPoints = good.mapNotNull { it.points }
                if (!showGood && goodPoints.isNotEmpty()) { PointsText(goodPoints.sum()); Spacer(Modifier.width(8.dp)) }
                Icon(
                    if (showGood) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    if (showGood) "Hide good signs" else "Show good signs",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AnimatedVisibility(showGood) {
                Column { good.forEach { ReasonRow(it) } }
            }
        }
        if (v.level != "unknown" && v.reasons.any { it.points != null }) {
            Spacer(Modifier.height(4.dp))
            Caption(SCORE_EXPLAINER)
        }
        Spacer(Modifier.height(10.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text("What this means for you", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = c)
            Spacer(Modifier.height(2.dp))
            Text(whatThisMeans(v.level, young), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        }
        if (onAbout != null) {
            TextButton(onClick = onAbout, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)) {
                Icon(Icons.Outlined.Info, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("How is this decided?", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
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
            Text(plainWords(fixPlurals(reason.title)), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            if (reason.detail.isNotBlank()) Caption(plainWords(fixPlurals(reason.detail)))
        }
        // "Some checks unavailable": a retry often fills the gaps.
        if (onRefresh != null) {
            TextButton(onClick = onRefresh) { Text("Refresh") }
        }
        reason.points?.let { Spacer(Modifier.width(8.dp)); PointsText(it) }
        Glossary.forReason(reason.code)?.let { ExplainButton(it, Modifier.offset(y = (-12).dp)) }
    }
}

/** A reason's share of the risk score, kept quiet: "+25", "−5", "0". */
@Composable
private fun PointsText(points: Int) {
    Text(
        when {
            points > 0 -> "+$points"
            points < 0 -> "−${-points}"
            else -> "0"
        },
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics { contentDescription = "$points risk points" },
    )
}

private fun severityIcon(s: String): ImageVector = when (s) {
    "bad" -> Icons.Filled.Cancel
    "good" -> Icons.Filled.CheckCircle
    else -> Icons.Filled.Warning
}

/** This token copies the name of a CoinGecko-listed one: say so first, and offer the real one. */
@Composable
private fun ImpostorBanner(r: TokenReport, real: Impostor, onOpenToken: (String) -> Unit) {
    val red = riskColor("high")
    // The real coin's symbol as CoinGecko spells it.
    val sym = "$" + (real.symbol?.takeIf { it.isNotBlank() } ?: r.symbol ?: "token")
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(red.copy(alpha = 0.16f))
            .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Warning, null, tint = red, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Not the real $sym", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = red)
                Text(
                    "CoinGecko lists $sym at ${Extract.short(real.mint)}" + (real.name?.let { " ($it)" } ?: "") +
                        ". This is a different token that copies its name.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        TextButton(onClick = { onOpenToken(real.mint) }, modifier = Modifier.align(Alignment.End)) {
            Text("Check the real one", color = red, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** A Token-2022 extension that can trap holders, in plain words. [severity] is "bad" or "warn". */
private data class Trap(val label: String, val text: String, val severity: String)

private fun trapRows(r: TokenReport): List<Trap> {
    val t = r.token2022 ?: return emptyList()
    // The verdict knows when a delegate belongs to an established issuer (e.g. PYUSD): use its severity.
    fun sev(code: String, fallback: String) = r.verdict.reasons.firstOrNull { it.code == code }?.severity?.takeIf { it != "good" } ?: fallback
    val out = mutableListOf<Trap>()
    if (t.permanentDelegate != null) out += Trap(
        "Creator can take your tokens", "The creator can move or destroy tokens straight out of your wallet, at any time.", sev("PERMANENT_DELEGATE", "bad"),
    )
    val bps = t.transferFeeBps
    if (bps != null && bps > 0) {
        val pct = String.format(Locale.US, if (bps % 100 == 0) "%.0f%%" else "%.2f%%", bps / 100.0)
        out += Trap("Transfer fee: $pct", "Every transfer, including buying and selling, loses $pct to a fee the creator can change.",
            sev("TRANSFER_FEE", if (bps > 500) "bad" else "warn"))
    }
    if (t.transferHookProgram != null) out += Trap(
        "Transfer hook", "Every transfer runs the creator's own program, which can block or tax sells.", sev("TRANSFER_HOOK", "warn"),
    )
    if (t.nonTransferable == true) out += Trap(
        "Can't be sent or sold", "The token is locked to whoever holds it: you can't send or sell it.", "bad",
    )
    if (t.defaultFrozen == true) out += Trap(
        "Starts frozen", "New holders' tokens start frozen until the creator unfreezes them, so you may not be able to sell.", "bad",
    )
    return out
}

@Composable
private fun TrapRow(t: Trap) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        val bad = t.severity == "bad"
        Icon(if (bad) Icons.Filled.Cancel else Icons.Filled.Warning, null, tint = riskColor(if (bad) "high" else "caution"), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(t.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Caption(t.text)
        }
        ExplainButton("extensions")
    }
}

/** "Can you sell it?": a Jupiter quote for selling $100 (from the check, or fetched here if it was skipped). */
@Composable
private fun ExitCard(r: TokenReport) {
    val app = TailcheckApp.instance
    val scope = rememberCoroutineScope()
    var fetched by remember(r.mint) { mutableStateOf<ExitQuote?>(null) }
    var failed by remember(r.mint) { mutableStateOf<String?>(null) }
    var retry by remember(r.mint) { mutableIntStateOf(0) }
    // Without a market price the proxy can't size a $100 sale, and the verdict already says there's no market.
    if (r.exit == null && r.priceUsd == null) return
    LaunchedEffect(r.mint, r.exit, retry) {
        if (r.exit != null || fetched != null) return@LaunchedEffect
        failed = null
        attempt { Api.exit(r.mint) }
            .onSuccess { fetched = it }
            .onFailure { failed = it.message ?: "Couldn't get a sell quote right now." }
    }
    val q = r.exit ?: fetched
    val address by app.wallet.address.collectAsState()
    val cluster by app.store.cluster.collectAsState(initial = "mainnet")
    var mine by remember(r.mint, address) { mutableStateOf<Pair<String, ExitQuote>?>(null) }
    var mineMsg by remember(r.mint, address) { mutableStateOf<String?>(null) }
    var mineBusy by remember(r.mint, address) { mutableStateOf(false) }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Exit check", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Caption("Can you get your money back out? A live sell quote from Jupiter, a popular trading app.")
            }
            ExplainButton("exit")
        }
        Spacer(Modifier.height(8.dp))
        when {
            q != null -> ExitQuoteLine("$100", q, r, defaultUsd = 100.0)
            failed != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                Caption(failed!!, Modifier.weight(1f))
                TextButton(onClick = { retry++ }) { Text("Retry") }
            }
            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Caption("Asking Jupiter for a sell quote…")
            }
        }
        mine?.let { (amount, mq) ->
            Spacer(Modifier.height(8.dp))
            ExitQuoteLine("your $amount ${r.symbol?.let { "$$it" } ?: "tokens"}", mq, r)
        }
        mineMsg?.let { Spacer(Modifier.height(6.dp)); Caption(it) }
        // A connected mainnet wallet can quote its own balance (fetched only when asked).
        val owner = address
        if (owner != null && cluster == "mainnet" && mine == null && q?.routeFound != false) {
            TextButton(
                onClick = {
                    scope.launch {
                        mineBusy = true; mineMsg = null
                        attempt {
                            val held = Api.wallet(owner, "mainnet").tokens.filter { it.mint == r.mint }
                            if (held.isEmpty()) null
                            else {
                                val dec = held.first().decimals
                                val raw = held.fold(BigInteger.ZERO) { acc, t -> acc + (t.amount?.toBigIntegerOrNull() ?: BigInteger.ZERO) }
                                val units = if (dec != null && raw.signum() > 0) BigDecimal(raw, dec)
                                else BigDecimal.valueOf(held.sumOf { it.uiAmount ?: 0.0 })
                                val amount = units.stripTrailingZeros().toPlainString()
                                Fmt.amount(units.toDouble()) to Api.exit(r.mint, amount = amount)
                            }
                        }.onSuccess { if (it == null) mineMsg = "Your connected wallet doesn't hold this token." else mine = it }
                            .onFailure { mineMsg = it.message ?: "Couldn't quote your balance. Try again." }
                        mineBusy = false
                    }
                },
                enabled = !mineBusy,
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
            ) {
                Text(if (mineBusy) "Checking your balance…" else "Check selling my balance")
            }
        }
    }
}

/** [what]: what's being sold, "$100" or "your 1,200 $BONK". */
@Composable
private fun ExitQuoteLine(what: String, q: ExitQuote, r: TokenReport, defaultUsd: Double? = null) {
    when (q.routeFound) {
        false -> {
            // Jupiter indexes brand-new launchpad tokens with a few minutes' lag, so a missing route then isn't alarming.
            val tooNew = (r.tradingHours() ?: Double.MAX_VALUE) < 1.0
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (tooNew) Icons.Outlined.HelpOutline else Icons.Filled.Cancel, null,
                    tint = if (tooNew) riskColor(null) else riskColor("high"), modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(if (tooNew) "Too new for Jupiter yet" else "No sell route found on Jupiter right now",
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                        color = if (tooNew) MaterialTheme.colorScheme.onSurface else riskColor("high"))
                    Caption(if (tooNew) "Trading started under an hour ago; Jupiter usually picks new tokens up within minutes."
                        else "Selling $what for SOL has no route, so you may not be able to sell this token.")
                }
            }
        }
        else -> {
            val sold = q.inUsd?.takeIf { it > 0 } ?: defaultUsd
            val loss = exitLossPct(q, sold)
            val c = when {
                loss == null -> MaterialTheme.colorScheme.onSurface
                loss > 10 -> riskColor("high")
                loss > 3 -> riskColor("caution")
                else -> MaterialTheme.colorScheme.onSurface
            }
            // One plain figure first; the SOL amount, impact and route are in Details.
            Text(
                exitFigure(what, q, defaultUsd) ?: "Selling $what gets you ${solAmount(q.outSol)} SOL",
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = c,
            )
            ExitDetails(q)
        }
    }
}

/** A small expandable row with the numbers behind the exit figure. */
@Composable
private fun ExitDetails(q: ExitQuote) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = if (open) "Hide details" else "Show details") { open = !open }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Details", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
    }
    AnimatedVisibility(open) {
        Column {
            Caption("You'd get ${solAmount(q.outSol)} SOL" + (q.outUsd?.let { " (${Fmt.value(it)})" } ?: ""))
            q.priceImpactPct?.let { Caption("Price impact: ${impactPct(it)}") }
            q.effectiveLossPct?.let { Caption("Loss vs the market price: ${impactPct(it)}") }
            Caption(listOfNotNull("Quote from Jupiter", exitRouteText(q)).joinToString(" "))
            if (q.priceImpactPct != null) {
                val explain = LocalExplain.current
                TextButton(
                    onClick = { explain("impact") },
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                ) { Text("What's price impact?") }
            }
        }
    }
}

private fun solAmount(v: Double?): String = when {
    v == null -> "—"
    v >= 100 -> String.format(Locale.US, "%,.1f", v)
    v >= 1 -> String.format(Locale.US, "%.3f", v)
    v == 0.0 -> "0"
    else -> BigDecimal(v).round(MathContext(3)).stripTrailingZeros().toPlainString()
}

private fun impactPct(v: Double): String = when {
    abs(v) < 0.01 -> "0%"
    abs(v) < 1 -> String.format(Locale.US, "%.2f%%", v)
    else -> String.format(Locale.US, "%.1f%%", v)
}

@Composable
private fun CheckRow(
    label: String, ok: Boolean?, okText: String, badText: String, unknownText: String = "Unknown: no data yet", term: String? = null,
) {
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
            Caption(when (ok) { true -> okText; false -> badText; null -> unknownText })
        }
        term?.let { ExplainButton(it) }
    }
}

/** A market stat tile: label, value, optional hint, the glossary term that explains it and a plain reading. */
private data class Stat(val label: String, val value: String, val hint: String?, val term: String?, val assessment: Assessment? = null)

@Composable
private fun Grid(items: List<Stat>) {
    items.chunked(2).forEach { row ->
        // Same height for both tiles of a row, whether or not one has a plain-reading line.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(bottom = 8.dp)) {
            row.forEach { s ->
                StatTile(s.label, s.value, Modifier.weight(1f).fillMaxHeight(), hint = s.hint, term = s.term,
                    extra = s.assessment?.let { a -> { AssessmentLine(a) } })
            }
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
