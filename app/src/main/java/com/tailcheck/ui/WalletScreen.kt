package com.tailcheck.ui

import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import com.tailcheck.ui.theme.Mint
import com.tailcheck.wallet.WalletManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

private const val RENT_PER_ACCOUNT = 0.00203928

/** A wallet address that another screen or a tailcheck://wallet/<address> link asked the Wallet tab to look up. */
object WalletLookupRequest {
    val address = MutableStateFlow<String?>(null)
}

private data class ReclaimResult(val sol: String, val sigs: List<String>, val skipped: Int, val burnSkipped: Boolean = false)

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
    var lookup by rememberSaveable { mutableStateOf<String?>(null) }
    var lookupInput by rememberSaveable { mutableStateOf("") }
    val shown = lookup ?: address
    val viewingOther = lookup != null && lookup != address
    val requested by WalletLookupRequest.address.collectAsState()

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
        runCatching { Api.wallet(a, cluster, fresh) }
            .onSuccess { report = it }
            .onFailure { if (keep) toast(ctx, it.message ?: "Couldn't refresh.") else error = it.message }
        refreshing = false
    }
    val refreshNow = { forceFresh = true; reload++ }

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
                        Caption("See what's risky in your wallet and reclaim SOL locked in empty or worthless token accounts.")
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
                        Text("Devnet test mode", color = amber, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            if (shown == null) {
                item {
                    SectionCard {
                        Text("Connect your wallet", fontWeight = FontWeight.SemiBold)
                        Caption("Tailcheck only reads your public address. Nothing moves unless you approve it in your wallet.")
                        Spacer(Modifier.height(4.dp))
                        Caption("Most wallets have empty token accounts that each hold about 0.002 SOL you can get back.")
                        Spacer(Modifier.height(12.dp))
                        SeekerConnectButton(onClick = {
                            scope.launch {
                                busy = true
                                runCatching { app.wallet.connect(activity) }.onFailure { toast(ctx, WalletManager.describe(it)) }
                                busy = false
                            }
                        }, enabled = !busy)
                    }
                }
                item {
                    SectionCard {
                        Text("Or look up any wallet", fontWeight = FontWeight.SemiBold)
                        Caption("Read-only: see the risk breakdown of any Solana address. Cleaning up needs a connected wallet.")
                        Spacer(Modifier.height(8.dp))
                        WalletLookupField(lookupInput, { lookupInput = it }, onLookup = { lookup = it })
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = {
                            Extract.mint(lookupInput)?.let { lookup = it } ?: toast(ctx, "That isn't a Solana address.")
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
                                Text(if (cluster == "devnet") Fmt.sol(r?.sol) else Fmt.usd(r?.totalUsd), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                                Caption("${Fmt.sol(r?.sol)} · ${r?.tokens?.size ?: 0} tokens")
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
                                    else "${"%.0f".format(pct)}% of the token value (${Fmt.usd(riskyValue)}) is in caution or high-risk tokens.",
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
                        if (reclaimable > 0 && !viewingOther && address != null && address == r.owner) item {
                            val canClean = step == null
                            SectionCard(onClick = { showCleanup = true }, enabled = canClean) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.CleaningServices, null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text("Reclaim up to ${Fmt.sol(r.reclaimableSol ?: reclaimable * RENT_PER_ACCOUNT)}", fontWeight = FontWeight.SemiBold)
                                        Caption("${r.emptyAccounts.size} empty and ${r.dustAccounts.size} worthless token accounts are holding your SOL as rent.")
                                    }
                                    Button(onClick = { showCleanup = true }, enabled = canClean) { Text("Clean up") }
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
                                        Caption("Watch them to get alerts if liquidity is pulled or minting turns back on.")
                                    }
                                    OutlinedButton(onClick = {
                                        scope.launch {
                                            risky.forEach { t ->
                                                app.store.addWatch(TokenReport(mint = t.mint, symbol = t.symbol, name = t.name, imageUrl = t.imageUrl,
                                                    priceUsd = t.priceUsd, verdict = Verdict(level = t.level ?: "unknown")), levelSource = null)
                                            }
                                            toast(ctx, "Watching ${risky.size} tokens")
                                        }
                                    }) { Text("Watch all") }
                                }
                            }
                        }
                        item { SectionTitle("Holdings") }
                        if (r.tokens.isEmpty()) item {
                            SectionCard {
                                Text("No tokens here yet", fontWeight = FontWeight.SemiBold)
                                Caption(if (cluster == "devnet") "This wallet holds no tokens on devnet. Switch to Mainnet to see real holdings."
                                    else "This wallet holds no tokens on mainnet. Check a token from the Check tab, or look up another wallet below.")
                            }
                        }
                        items(r.tokens.sortedByDescending { it.valueUsd ?: 0.0 }, key = { it.account }) { t ->
                            // Token checks read mainnet data, so devnet holdings aren't tappable.
                            SectionCard(onClick = if (cluster == "mainnet") ({ onOpen(t.mint) }) else null) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TokenAvatar(t.imageUrl, t.symbol, 38.dp, mint = t.mint)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(t.symbol?.let { "$$it" } ?: Extract.short(t.mint), fontWeight = FontWeight.SemiBold)
                                        Caption("${Fmt.amount(t.uiAmount)} · ${Fmt.usd(t.priceUsd)}")
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(Fmt.usd(t.valueUsd), fontWeight = FontWeight.SemiBold)
                                        RiskPill(t.level)
                                    }
                                }
                            }
                        }
                        if (!viewingOther) item {
                            SectionCard {
                                Text("Look up another wallet", fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(8.dp))
                                WalletLookupField(lookupInput, { lookupInput = it }, onLookup = { lookup = it })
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
                        "Network: ${if (devnet) "Devnet" else "Mainnet"} · ",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        if (devnet) "Switch to mainnet" else "Switch to devnet (testing)",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp))
                            .clickable { scope.launch { app.store.setCluster(if (devnet) "mainnet" else "devnet") } }
                            .padding(horizontal = 4.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }

    val r = report
    if (showCleanup && r != null) {
        CleanupDialog(
            report = r,
            onDismiss = { showCleanup = false },
            onConfirm = { close, burn ->
                showCleanup = false
                scope.launch {
                    cleanupStep = "Preparing transactions…"
                    try {
                        val req = ReclaimRequest(r.owner, cluster, close, burn)
                        var burnSkipped = false
                        val build = try {
                            Api.buildReclaim(req)
                        } catch (e: ApiException) {
                            // Burning needs prices; when they're unavailable, still close the empty accounts.
                            if (e.status == 503 && e.code == "prices_unavailable" && close.isNotEmpty() && burn.isNotEmpty()) {
                                burnSkipped = true
                                Api.buildReclaim(req.copy(burnAndClose = emptyList()))
                            } else if (e.status == 503 && e.code == "prices_unavailable") {
                                throw ApiException(e.status, "Prices are unavailable right now, so burning is paused. Try again later.", e.code)
                            } else throw e
                        }
                        if (build.transactions.isEmpty()) {
                            toast(ctx, if (build.skipped.isEmpty()) "Nothing to clean up." else "Nothing to clean up: ${skippedText(build.skipped.size)}")
                        } else {
                            cleanupStep = "Approve in your wallet…"
                            val sigs = app.wallet.signAndSend(activity, build.transactions)
                            result = ReclaimResult(Fmt.sol(build.reclaimSol), sigs, build.skipped.size, burnSkipped)
                            refreshNow()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        toast(ctx, if (e is ApiException) e.message else WalletManager.describe(e))
                    } finally {
                        cleanupStep = null
                    }
                }
            },
        )
    }
    result?.let { (sol, sigs, skipped, burnSkipped) ->
        val uri = LocalUriHandler.current
        AlertDialog(
            onDismissRequest = { result = null },
            title = { Text("Done: $sol reclaimed") },
            text = {
                Text(
                    "${sigs.size} transaction${if (sigs.size == 1) "" else "s"} sent from your wallet. The SOL is back in your balance." +
                        (if (burnSkipped) "\n\nPrices are unavailable, so burning was skipped; empty accounts were closed." else "") +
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
private fun WalletLookupField(value: String, onValueChange: (String) -> Unit, onLookup: (String) -> Unit) {
    val ctx = LocalContext.current
    fun submit(text: String) {
        Extract.mint(text)?.let(onLookup) ?: toast(ctx, "That isn't a Solana address.")
    }
    OutlinedTextField(
        value = value, onValueChange = onValueChange, singleLine = true,
        modifier = Modifier.fillMaxWidth(), placeholder = { Text("Wallet address") },
        trailingIcon = {
            IconButton(onClick = {
                val clip = ctx.getSystemService(ClipboardManager::class.java)?.primaryClip
                val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty().trim()
                if (text.isBlank()) toast(ctx, "Your clipboard is empty.")
                else { onValueChange(text); submit(text) }
            }) { Icon(Icons.Filled.ContentPaste, "Paste and look up") }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { submit(value) }),
        shape = RoundedCornerShape(16.dp),
    )
}

private fun skippedText(n: Int) = if (n == 1) "1 account was skipped." else "$n accounts were skipped."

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
                if (report.emptyAccounts.isNotEmpty()) item {
                    Text("Empty accounts (safe to close)", fontWeight = FontWeight.SemiBold)
                    Caption("These hold 0 tokens. Closing them returns the rent to you.")
                }
                items(report.emptyAccounts, key = { "e" + it.account }) { a ->
                    val sym = report.tokens.firstOrNull { it.mint == a.mint }?.symbol
                    CheckLine(checked = a.account in close, label = sym?.let { "$$it" } ?: Extract.short(a.mint), sub = "empty") {
                        if (a.account in close) close.remove(a.account) else close.add(a.account)
                    }
                }
                if (report.dustAccounts.isNotEmpty()) item {
                    Spacer(Modifier.height(10.dp))
                    Text("Worthless tokens (burn and close)", fontWeight = FontWeight.SemiBold)
                    Caption("Worth under \$1 or untradeable. Burning destroys these tokens for good, so only tick ones you don't want.")
                }
                items(report.dustAccounts, key = { "d" + it.account }) { d ->
                    val sym = report.tokens.firstOrNull { it.account == d.account }?.symbol
                    CheckLine(checked = d.account in burn, label = sym?.let { "$$it" } ?: Extract.short(d.mint),
                        sub = "${Fmt.amount(d.uiAmount)} · ${Fmt.usd(d.valueUsd)}") {
                        if (d.account in burn) burn.remove(d.account) else burn.add(d.account)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(close.toList(), burn.toList()) }, enabled = count > 0) {
                Text("Reclaim ~${Fmt.sol(count * RENT_PER_ACCOUNT)}")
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
