package com.tailcheck.ui

import android.content.ClipboardManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Report
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.text.style.TextOverflow
import com.tailcheck.data.Threat
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.solanamobile.seekerconnect.compose.SeekerConnectButton
import com.tailcheck.TailcheckApp
import com.tailcheck.data.Api
import com.tailcheck.data.ApiException
import com.tailcheck.data.Extract
import com.tailcheck.data.ReclaimRequest
import com.tailcheck.data.TokenReport
import com.tailcheck.data.Verdict
import com.tailcheck.data.WalletReport
import com.tailcheck.data.attempt
import com.tailcheck.ui.theme.Mint
import com.tailcheck.wallet.WalletManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

private const val RENT_PER_ACCOUNT = 0.00203928
private const val RENT_LAMPORTS = 2_039_280L

/** A wallet address that another screen or a tailcheck://wallet/<address> link asked the Wallet tab to look up. */
object WalletLookupRequest {
    val address = MutableStateFlow<String?>(null)
}

private data class ReclaimResult(
    val sol: String,
    val sigs: List<String>,
    val skipped: Int,
    val burnSkipped: Boolean = false,
    val revoked: Int = 0,
    val reclaimed: Double = 0.0,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletScreen(onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val activity = ctx as ComponentActivity
    val app = TailcheckApp.instance
    val scope = rememberCoroutineScope()
    val address by app.wallet.address.collectAsState()
    val verified by app.wallet.verified.collectAsState()
    // null until the saved setting loads, so a rebuild never flips the wallet session to mainnet and back.
    val savedCluster by app.store.cluster.collectAsState(initial = null as String?)
    val cluster = savedCluster ?: "mainnet"
    var report by remember { mutableStateOf<WalletReport?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    // Set before reload++ to bypass the proxy's cache (manual refresh, after a clean-up).
    var forceFresh by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var showCleanup by remember { mutableStateOf(false) }
    // Non-null while a clean-up is being built or signed: the step to show.
    var cleanupStep by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<ReclaimResult?>(null) }
    // The security fix waiting for confirmation.
    var fixPlan by remember { mutableStateOf<FixPlan?>(null) }
    var lookup by rememberSaveable { mutableStateOf<String?>(null) }
    var lookupInput by rememberSaveable { mutableStateOf("") }
    val shown = lookup ?: address
    val viewingOther = lookup != null && lookup != address
    val requested by WalletLookupRequest.address.collectAsState()
    // Errors show as a snackbar in the screen, not a toast that reads like a success message.
    val snackbar = remember { SnackbarHostState() }
    val showMessage = { msg: String -> scope.launch { snackbar.showSnackbar(msg) }; Unit }

    LaunchedEffect(requested) {
        val a = requested ?: return@LaunchedEffect
        lookup = a; lookupInput = a
        WalletLookupRequest.address.value = null
    }
    LaunchedEffect(savedCluster) { savedCluster?.let { app.wallet.useCluster(it); app.wallet.restore() } }
    LaunchedEffect(shown, savedCluster, reload) {
        if (savedCluster == null) return@LaunchedEffect
        val a = shown ?: run { report = null; refreshing = false; return@LaunchedEffect }
        // A pull-to-refresh keeps the current wallet on screen while it reloads.
        val keep = refreshing && report?.owner == a
        if (!keep) report = null
        error = null
        val fresh = forceFresh
        forceFresh = false
        attempt { Api.wallet(a, cluster, fresh) }
            .onSuccess { report = it }
            .onFailure { if (keep) showMessage("Couldn't refresh: " + (it.message ?: "try again.")) else error = it.message ?: "Couldn't read this wallet." }
        refreshing = false
    }
    val refreshNow = { forceFresh = true; reload++ }

    Box(Modifier.fillMaxSize()) {
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { if (shown != null) { refreshing = true; refreshNow() } },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Wallet", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        Caption("See what's risky in your wallet, and get back the few cents of your own SOL that empty token accounts hold as deposits.")
                    }
                    if (shown != null) {
                        IconButton(onClick = { refreshNow() }) { Icon(Icons.Filled.Refresh, "Refresh") }
                        if (viewingOther) IconButton(onClick = { lookup = null; lookupInput = "" }) { Icon(Icons.Filled.Close, "Close this wallet") }
                        else IconButton(onClick = { scope.launch { app.wallet.disconnect() } }) { Icon(Icons.Filled.Logout, "Disconnect wallet") }
                    }
                }
                if (cluster == "devnet") {
                    Spacer(Modifier.height(8.dp))
                    val amber = riskColor("caution")
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).background(amber.copy(alpha = 0.16f)).padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Science, null, tint = amber, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Test network (devnet)", color = amber, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(4.dp))
                    Caption(DEVNET_EXPLAINER)
                }
            }
            if (shown == null) {
                item {
                    SectionCard {
                        Text("Connect your wallet", fontWeight = FontWeight.SemiBold)
                        Caption("Tailcheck only reads your public address. Nothing moves unless you approve it in your wallet.")
                        Spacer(Modifier.height(4.dp))
                        Caption("Close empty token accounts and get back the few cents of your own SOL they hold as deposits.")
                        ConnectExplainer()
                        Spacer(Modifier.height(8.dp))
                        val onConnect = {
                            scope.launch {
                                busy = true
                                try {
                                    attempt { app.wallet.connect(activity) }.onFailure { showMessage(WalletManager.describe(it)) }
                                } finally {
                                    busy = false
                                }
                            }
                            Unit
                        }
                        // The Seeker-branded button only on a Seeker; elsewhere a plain wallet button.
                        if (isSeekerDevice()) SeekerConnectButton(onClick = onConnect, enabled = !busy)
                        else Button(onClick = onConnect, enabled = !busy) {
                            Icon(Icons.Filled.AccountBalanceWallet, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Connect wallet")
                        }
                        Spacer(Modifier.height(10.dp))
                        Caption("Don't have a wallet? You don't need one to check tokens: use the Check tab.")
                    }
                }
                item {
                    SectionCard {
                        Text("Or look up any wallet", fontWeight = FontWeight.SemiBold)
                        Caption("Read-only: see the risk breakdown of any Solana address. Cleaning up needs a connected wallet.")
                        Spacer(Modifier.height(8.dp))
                        WalletLookupField(lookupInput, { lookupInput = it }, onLookup = { lookup = it }, onError = showMessage)
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = {
                            Extract.mint(lookupInput)?.let { lookup = it } ?: showMessage("That isn't a Solana address.")
                        }) { Text("Look up") }
                    }
                }
            } else {
                val r = report
                item {
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text((if (viewingOther) "Viewing " else "Your wallet ") + Extract.short(shown!!) + (if (viewingOther) " · read-only" else ""), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(if (cluster == "devnet") Fmt.sol(r?.sol) else Fmt.value(r?.totalUsd), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                                Caption(if (r == null) "Loading…" else "${Fmt.sol(r.sol)} · ${r.tokens.size} ${if (r.tokens.size == 1) "token" else "tokens"}")
                                if (!viewingOther && verified) Text("✓ Ownership verified by signature", color = Mint, style = MaterialTheme.typography.labelMedium)
                            }
                            if (r?.seekerGenesis == true) {
                                Row(
                                    Modifier.clip(RoundedCornerShape(50)).background(Mint.copy(alpha = 0.15f)).padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Filled.Verified, null, tint = Mint, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (verified && address != null) "Seeker verified" else "Seeker", color = Mint, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        if (r != null) {
                            Spacer(Modifier.height(10.dp))
                            val by = r.tokens.groupingBy { it.level ?: "unknown" }.eachCount()
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatTile("Lower risk", "${by["low"] ?: 0}", Modifier.weight(1f), valueColor = riskColor("low"))
                                StatTile("Caution", "${by["caution"] ?: 0}", Modifier.weight(1f), valueColor = riskColor("caution"))
                                StatTile("High risk", "${by["high"] ?: 0}", Modifier.weight(1f), valueColor = riskColor("high"))
                            }
                            val tokenValue = r.tokens.sumOf { it.valueUsd ?: 0.0 }
                            val riskyValue = r.tokens.filter { it.level == "high" || it.level == "caution" }.sumOf { it.valueUsd ?: 0.0 }
                            if (tokenValue > 0) {
                                val pct = riskyValue / tokenValue * 100
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    if (pct < 1) "Almost none of the token value is in risky tokens."
                                    else "${"%.0f".format(pct)}% of the token value (${Fmt.value(riskyValue)}) is in caution or high-risk tokens.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (pct >= 50) riskColor("high") else if (pct >= 10) riskColor("caution") else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                when {
                    error != null && r == null -> item { ErrorBox(error!!, onRetry = { refreshNow() }) }
                    r == null -> item { Loading(if (viewingOther) "Reading this wallet…" else "Reading your wallet…", Modifier.height(200.dp)) }
                    else -> {
                        val reclaimable = r.emptyAccounts.size + r.dustAccounts.size
                        val step = cleanupStep
                        if (step != null) item {
                            SectionCard {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(step, fontWeight = FontWeight.SemiBold)
                                        Caption("Cleaning up your wallet. Keep Tailcheck open until it's done.")
                                    }
                                }
                            }
                        }
                        // Security sweep: old approvals, trap tokens, frozen balances and spam airdrops in the connected wallet.
                        if (r.threats.isNotEmpty() && !viewingOther && address != null && address == r.owner) item {
                            val dust = r.dustAccounts.map { it.account }.toSet()
                            // Spam is burned only when the proxy listed it as dust (the $2 burn guard applies to the rest).
                            val burn = r.threats.filter { it.kind == "spam" && it.account in dust }.map { it.account }.distinct()
                            // Closing an account also removes its approval, so don't revoke what is being burned.
                            val revoke = r.threats.filter { it.kind == "delegate" }.map { it.account }.distinct().filterNot { it in burn }
                            val n = revoke.size + burn.size
                            SectionCard {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Security, null, tint = riskColor("high"))
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text("Security sweep", fontWeight = FontWeight.SemiBold)
                                        Caption(plural(r.threats.size, "thing", "things") + " in your wallet need${if (r.threats.size == 1) "s" else ""} a look")
                                    }
                                    if (n > 0) Button(onClick = { fixPlan = FixPlan(revoke, burn) }, enabled = step == null) { Text("Fix $n") }
                                }
                                Spacer(Modifier.height(6.dp))
                                r.threats.forEach { t -> ThreatRow(t, burnable = t.account in dust) }
                            }
                        }
                        if (reclaimable > 0 && !viewingOther && address != null && address == r.owner) item {
                            val canClean = step == null
                            SectionCard(onClick = { showCleanup = true }, enabled = canClean) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.CleaningServices, null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text("Reclaim up to ${Fmt.sol(r.reclaimableSol ?: reclaimable * RENT_PER_ACCOUNT)}", fontWeight = FontWeight.SemiBold)
                                        val n = r.emptyAccounts.size + r.dustAccounts.size
                                        Caption("${r.emptyAccounts.size} empty and ${r.dustAccounts.size} worthless token ${if (n == 1) "account is" else "accounts are"} holding a small SOL deposit you can get back.")
                                    }
                                    Button(onClick = { showCleanup = true }, enabled = canClean) { Text("Clean up") }
                                }
                            }
                        }
                        // A connected wallet with nothing to reclaim still explains the clean-up, so it isn't a dead end.
                        if (reclaimable == 0 && step == null && !viewingOther && address != null && address == r.owner) item {
                            SectionCard {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.CleaningServices, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text("Wallet clean-up · Nothing to reclaim", fontWeight = FontWeight.SemiBold)
                                        Caption("No empty or worthless token accounts. Each empty token account normally locks about 0.002 SOL; Tailcheck finds them and returns the SOL in one approval.")
                                    }
                                }
                            }
                        }
                        val risky = r.tokens.filter { it.level == "high" }
                        if (risky.isNotEmpty()) item {
                            SectionCard {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.AutoAwesome, null, tint = riskColor("high"))
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text("${risky.size} high-risk ${if (risky.size == 1) "token" else "tokens"} in ${if (address == null) "this" else "your"} wallet", fontWeight = FontWeight.SemiBold)
                                        Caption("Watch them to get alerts if liquidity is pulled or printing new tokens turns back on.")
                                    }
                                    OutlinedButton(onClick = {
                                        scope.launch {
                                            risky.forEach { t ->
                                                app.store.addWatch(TokenReport(mint = t.mint, symbol = t.symbol, name = t.name, imageUrl = t.imageUrl,
                                                    priceUsd = t.priceUsd, verdict = Verdict(level = t.level ?: "unknown")), levelSource = null)
                                            }
                                            toast(ctx, "Watching " + plural(risky.size, "token", "tokens"))
                                        }
                                    }) { Text("Watch all") }
                                }
                            }
                        }
                        item { SectionTitle("Holdings") }
                        if (r.tokens.isEmpty()) item {
                            SectionCard {
                                Text("No tokens here yet", fontWeight = FontWeight.SemiBold)
                                if (cluster == "devnet") {
                                    Caption("This wallet holds no tokens on the test network.")
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedButton(onClick = { scope.launch { app.store.setCluster("mainnet") } }) {
                                        Text("Switch back to see real holdings")
                                    }
                                } else Caption("This wallet holds no tokens. Check a token from the Check tab, or look up another wallet below.")
                            }
                        }
                        items(r.tokens.sortedByDescending { it.valueUsd ?: 0.0 }, key = { it.account }) { t ->
                            // Token checks read mainnet data, so devnet holdings aren't tappable.
                            SectionCard(onClick = if (cluster == "mainnet") ({ onOpen(t.mint) }) else null) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TokenAvatar(t.imageUrl, t.symbol, 38.dp, mint = t.mint)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(t.symbol?.let { "$$it" } ?: Extract.short(t.mint), fontWeight = FontWeight.SemiBold, maxLines = 1,
                                                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                            // A Token-2022 trap (e.g. the creator can take the tokens back).
                                            if (t.traps.isNotEmpty()) { Spacer(Modifier.width(6.dp)); TagChip("Trap", riskColor("high")) }
                                        }
                                        Caption("${Fmt.amount(t.uiAmount)} · ${Fmt.usd(t.priceUsd)}")
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(Fmt.value(t.valueUsd), fontWeight = FontWeight.SemiBold)
                                        RiskPill(t.level)
                                    }
                                }
                            }
                        }
                        if (!viewingOther) item {
                            SectionCard {
                                Text("Look up another wallet", fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(8.dp))
                                WalletLookupField(lookupInput, { lookupInput = it }, onLookup = { lookup = it }, onError = showMessage)
                            }
                        }
                        item { AttributionLine(r.attribution) }
                    }
                }
            }
            item {
                // Devnet is for testing the clean-up flow, so the switch lives down here rather than up top.
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val devnet = cluster == "devnet"
                    Text(
                        if (devnet) "Back to real tokens" else "Developer: try with test tokens (devnet)",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (devnet) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp))
                            .clickable { scope.launch { app.store.setCluster(if (devnet) "mainnet" else "devnet") } }
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    val r = report
    /** Builds, signs and sends a clean-up / security fix: close empty accounts, burn+close junk, revoke approvals. */
    val runReclaim = { close: List<String>, burn: List<String>, revoke: List<String> ->
        val rep = r
        if (rep != null) scope.launch {
            cleanupStep = "Preparing transactions…"
            try {
                val snap = if (cluster == "devnet") com.tailcheck.data.DevnetRpc.snapshot(close + burn + revoke) else null
                val req = ReclaimRequest(rep.owner, cluster, close, burn, snap, revoke = revoke)
                var burnSkipped = false
                val build = try {
                    Api.buildReclaim(req)
                } catch (e: ApiException) {
                    // Burning needs prices; when they're unavailable, still close empty accounts and revoke approvals.
                    if (e.status == 503 && e.code == "prices_unavailable" && burn.isNotEmpty() && (close.isNotEmpty() || revoke.isNotEmpty())) {
                        burnSkipped = true
                        Api.buildReclaim(req.copy(burnAndClose = emptyList()))
                    } else if (e.status == 503 && e.code == "prices_unavailable") {
                        throw ApiException(e.status, "Prices are unavailable right now, so burning is paused. Try again later.", e.code)
                    } else throw e
                }
                if (build.transactions.isEmpty()) {
                    showMessage(if (build.skipped.isEmpty()) "Nothing to fix." else "Nothing to fix: ${skippedText(build.skipped.size)}")
                } else {
                    cleanupStep = "Approve in your wallet…"
                    val sigs = app.wallet.signAndSend(activity, build.transactions)
                    result = ReclaimResult(Fmt.sol(build.reclaimSol), sigs, build.skipped.size, burnSkipped, build.revoked, build.reclaimSol ?: 0.0)
                    refreshNow()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage(if (e is ApiException) e.message else WalletManager.describe(e))
            } finally {
                cleanupStep = null
            }
        }
        Unit
    }
    if (showCleanup && r != null) {
        CleanupDialog(
            report = r,
            onDismiss = { showCleanup = false },
            onConfirm = { close, burn ->
                showCleanup = false
                runReclaim(close, burn, emptyList())
            },
        )
    }
    val fix = fixPlan
    if (fix != null && r != null) {
        AlertDialog(
            onDismissRequest = { fixPlan = null },
            title = { Text("Fix ${plural(fix.revoke.size + fix.burn.size, "issue", "issues")}?") },
            text = {
                Text(
                    listOfNotNull(
                        fix.revoke.takeIf { it.isNotEmpty() }?.let {
                            "• Revoke ${plural(it.size, "old spending approval", "old spending approvals")} you once gave to apps, so nobody else can spend those tokens. Your tokens stay put."
                        },
                        fix.burn.takeIf { it.isNotEmpty() }?.let {
                            "• Destroy (burn) ${plural(it.size, "spam token", "spam tokens")} and get their SOL deposit back (about ${Fmt.sol(it.size * RENT_PER_ACCOUNT)}). Burning removes them for good."
                        },
                        "What happens: your wallet shows one transaction that does only this. Cost: a tiny network fee, under 0.001 SOL. Nothing changes until you approve it.",
                    ).joinToString("\n\n")
                )
            },
            confirmButton = {
                Button(onClick = { fixPlan = null; runReclaim(emptyList(), fix.burn, fix.revoke) }) { Text("Fix in wallet") }
            },
            dismissButton = { TextButton(onClick = { fixPlan = null }) { Text("Cancel") } },
        )
    }
    result?.let { res ->
        val (sol, sigs, skipped, burnSkipped) = res
        val uri = LocalUriHandler.current
        AlertDialog(
            onDismissRequest = { result = null },
            title = {
                Text(
                    when {
                        res.revoked > 0 && res.reclaimed <= 0.0 -> "Done: ${plural(res.revoked, "approval", "approvals")} revoked"
                        else -> "Done: $sol reclaimed"
                    }
                )
            },
            text = {
                Text(
                    "${sigs.size} transaction${if (sigs.size == 1) "" else "s"} sent from your wallet." +
                        (if (res.reclaimed > 0.0) " The SOL is back in your balance." else "") +
                        (if (res.revoked > 0 && res.reclaimed > 0.0) "\n\n" + plural(res.revoked, "approval was", "approvals were") + " revoked." else "") +
                        (if (burnSkipped) "\n\nPrices are unavailable, so burning was skipped; the rest was done." else "") +
                        (if (skipped > 0) "\n\n" + skippedText(skipped) else "")
                )
            },
            confirmButton = { TextButton(onClick = { result = null }) { Text("OK") } },
            dismissButton = {
                TextButton(onClick = {
                    runCatching { uri.openUri("https://solscan.io/tx/${sigs.first()}" + if (cluster == "devnet") "?cluster=devnet" else "") }
                }) { Text("View on Solscan") }
            },
        )
    }
}

/** Wallet address field styled like the Check screen's, with a paste button that looks the address up. */
@Composable
private fun WalletLookupField(value: String, onValueChange: (String) -> Unit, onLookup: (String) -> Unit, onError: (String) -> Unit) {
    val ctx = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun submit(text: String) {
        keyboard?.hide()
        Extract.mint(text)?.let(onLookup) ?: onError("That isn't a Solana address.")
    }
    OutlinedTextField(
        value = value, onValueChange = onValueChange, singleLine = true,
        modifier = Modifier.fillMaxWidth(), placeholder = { Text("Wallet address") },
        trailingIcon = {
            IconButton(onClick = {
                val clip = ctx.getSystemService(ClipboardManager::class.java)?.primaryClip
                val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty().trim()
                if (text.isBlank()) onError("Your clipboard is empty.")
                else { onValueChange(text); submit(text) }
            }) { Icon(Icons.Filled.ContentPaste, "Paste and look up") }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { submit(value) }),
        shape = RoundedCornerShape(16.dp),
    )
}

/** "What happens when I connect?": the sign-in, what Tailcheck can see, and that a wallet is optional. */
@Composable
private fun ConnectExplainer() {
    var open by rememberSaveable { mutableStateOf(false) }
    val explain = LocalExplain.current
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(10.dp)).clickable { open = !open }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("What happens when I connect?", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f))
        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open) "Hide" else "Show",
            tint = MaterialTheme.colorScheme.primary)
    }
    AnimatedVisibility(open) {
        Column(Modifier.padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Caption("1. Tailcheck asks your wallet app to sign in. Signing in is free and isn't a transaction: nothing is paid or moved.")
            Caption("2. Tailcheck can then only read your public address, the same thing anyone can look up. It never sees your recovery phrase or keys.")
            Caption("3. Nothing moves unless you start a clean-up or fix yourself and approve that transaction in your wallet.")
            TextButton(onClick = { explain("signature") }, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)) {
                Text("Sign-in vs transaction, explained")
            }
        }
    }
}

/** Solana Mobile's Seeker, where the Seeker-branded connect button belongs. */
private fun isSeekerDevice(): Boolean {
    val id = "${Build.MANUFACTURER} ${Build.MODEL}"
    return id.contains("Seeker", ignoreCase = true) || id.contains("Solana Mobile", ignoreCase = true)
}

private fun skippedText(n: Int) = if (n == 1) "1 account was skipped." else "$n accounts were skipped."

private const val DEVNET_EXPLAINER = "Devnet is Solana's test network: tokens there have no value."

private data class FixPlan(val revoke: List<String>, val burn: List<String>)

/** One security sweep finding in plain words. */
@Composable
private fun ThreatRow(t: Threat, burnable: Boolean) {
    val sym = t.symbol?.takeIf { it.isNotBlank() }?.let { "$$it" }
    val (icon, color, title) = when (t.kind) {
        "delegate" -> Triple(Icons.Filled.Key, riskColor("high"), "Someone can still spend your ${sym ?: "tokens"} — revoke it")
        "trap" -> Triple(Icons.Filled.Warning, riskColor("high"), "${sym?.let { "$it's" } ?: "This token's"} creator can take these tokens")
        "frozen" -> Triple(Icons.Filled.AcUnit, riskColor("caution"), "Your ${sym ?: "token"} balance is frozen: you can't move or sell it")
        "spam" -> Triple(Icons.Filled.Report, riskColor("caution"), "${sym?.let { "$it: s" } ?: "S"}pam airdrop — don't visit its link")
        else -> Triple(Icons.Filled.Warning, riskColor("caution"), t.detail ?: "Something to look at")
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Icon(icon, null, tint = color, modifier = Modifier.size(20.dp).padding(top = 1.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            val note = when {
                t.kind == "spam" && !burnable -> "It can't be burned here; just ignore it and never sign anything it asks for."
                t.kind == "trap" -> "Nothing to revoke: the token itself gives its creator this power. Consider selling it."
                else -> null
            }
            t.detail?.takeIf { it.isNotBlank() && t.kind != "trap" }?.let { Caption(it) }
            note?.let { Caption(it) }
        }
        when (t.kind) { "delegate" -> "delegate"; "trap" -> "extensions"; "frozen" -> "freeze"; "spam" -> "airdrop"; else -> null }
            ?.let { ExplainButton(it, Modifier.offset(y = (-12).dp)) }
    }
}

@Composable
private fun CleanupDialog(report: WalletReport, onDismiss: () -> Unit, onConfirm: (List<String>, List<String>) -> Unit) {
    val close = remember { mutableStateListOf<String>().apply { addAll(report.emptyAccounts.map { it.account }) } }
    val burn = remember { mutableStateListOf<String>() }
    val count = close.size + burn.size
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clean up your wallet") },
        text = {
            LazyColumn(Modifier.height(380.dp)) {
                item {
                    Text(
                        "What happens: your wallet shows a transaction that closes the ticked token accounts and sends their SOL deposits back to you. " +
                            "Cost: a tiny network fee, under 0.001 SOL.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                }
                if (report.emptyAccounts.isNotEmpty()) item {
                    Text("Empty accounts (safe to close)", fontWeight = FontWeight.SemiBold)
                    Caption("These hold 0 tokens. Closing them returns their SOL deposit to you.")
                }
                items(report.emptyAccounts, key = { "e" + it.account }) { a ->
                    val sym = report.tokens.firstOrNull { it.mint == a.mint }?.symbol
                    CheckLine(checked = a.account in close, label = sym?.let { "$$it" } ?: Extract.short(a.mint), sub = "empty") {
                        if (a.account in close) close.remove(a.account) else close.add(a.account)
                    }
                }
                if (report.dustAccounts.isNotEmpty()) item {
                    Spacer(Modifier.height(10.dp))
                    Text("Worthless tokens (destroy and close)", fontWeight = FontWeight.SemiBold)
                    Caption("Worth under \$1 or untradeable. Burning destroys these tokens for good, so only tick ones you don't want.")
                }
                items(report.dustAccounts, key = { "d" + it.account }) { d ->
                    val sym = report.tokens.firstOrNull { it.account == d.account }?.symbol
                    CheckLine(checked = d.account in burn, label = sym?.let { "$$it" } ?: Extract.short(d.mint),
                        sub = "${Fmt.amount(d.uiAmount)} · ${Fmt.value(d.valueUsd)}") {
                        if (d.account in burn) burn.remove(d.account) else burn.add(d.account)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(close.toList(), burn.toList()) }, enabled = count > 0) {
                // Rent per account differs by cluster (devnet is cheaper), so sum the real balances.
                val lamports = report.emptyAccounts.filter { it.account in close }.sumOf { it.lamports ?: RENT_LAMPORTS } +
                    report.dustAccounts.filter { it.account in burn }.sumOf { it.lamports ?: RENT_LAMPORTS }
                Text("Reclaim ~${Fmt.sol(lamports / 1e9)}")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun CheckLine(checked: Boolean, label: String, sub: String, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onToggle), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
        Column {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Caption(sub)
        }
    }
}
