package com.tailcheck.ui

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
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import com.tailcheck.data.Extract
import com.tailcheck.data.ReclaimRequest
import com.tailcheck.data.TokenReport
import com.tailcheck.data.Verdict
import com.tailcheck.data.WalletReport
import com.tailcheck.ui.theme.Mint
import com.tailcheck.ui.theme.RiskCaution
import com.tailcheck.ui.theme.RiskHigh
import com.tailcheck.ui.theme.RiskLow
import com.tailcheck.wallet.WalletManager
import kotlinx.coroutines.launch

private const val RENT_PER_ACCOUNT = 0.00203928

@Composable
fun WalletScreen(onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val activity = ctx as ComponentActivity
    val app = TailcheckApp.instance
    val scope = rememberCoroutineScope()
    val address by app.wallet.address.collectAsState()
    val verified by app.wallet.verified.collectAsState()
    val cluster by app.store.cluster.collectAsState(initial = "mainnet")
    var report by remember { mutableStateOf<WalletReport?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var showCleanup by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<String, List<String>>?>(null) }
    var lookup by remember { mutableStateOf<String?>(null) }
    var lookupInput by remember { mutableStateOf("") }
    val shown = lookup ?: address
    val viewingOther = lookup != null && lookup != address

    LaunchedEffect(cluster) { app.wallet.useCluster(cluster); app.wallet.restore() }
    LaunchedEffect(shown, cluster, reload) {
        val a = shown ?: run { report = null; return@LaunchedEffect }
        report = null
        error = null
        runCatching { Api.wallet(a, cluster) }.onSuccess { report = it }.onFailure { error = it.message }
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Wallet", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Caption("See what's risky in your wallet and reclaim SOL locked in empty or worthless token accounts.")
                }
                if (shown != null) {
                    IconButton(onClick = { reload++ }) { Icon(Icons.Filled.Refresh, "Refresh") }
                    if (viewingOther) IconButton(onClick = { lookup = null; lookupInput = "" }) { Icon(Icons.Filled.Close, "Close this wallet") }
                    else IconButton(onClick = { scope.launch { app.wallet.disconnect() } }) { Icon(Icons.Filled.Logout, "Disconnect wallet") }
                }
            }
            Spacer(Modifier.height(10.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("mainnet" to "Mainnet", "devnet" to "Devnet (test)").forEachIndexed { i, (k, label) ->
                    SegmentedButton(selected = cluster == k, onClick = { scope.launch { app.store.setCluster(k) } },
                        shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(label) }
                }
            }
        }
        if (shown == null) {
            item {
                SectionCard {
                    Text("Connect your wallet", fontWeight = FontWeight.SemiBold)
                    Caption("Tailcheck only reads your public address. Nothing moves unless you approve it in your wallet.")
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
                    OutlinedTextField(
                        value = lookupInput, onValueChange = { lookupInput = it }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), placeholder = { Text("Wallet address") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            Extract.mint(lookupInput)?.let { lookup = it } ?: toast(ctx, "That isn't a Solana address.")
                        }),
                    )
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
                            Text(Fmt.usd(r?.totalUsd), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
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
                            StatTile("Lower risk", "${by["low"] ?: 0}", Modifier.weight(1f), valueColor = RiskLow)
                            StatTile("Caution", "${by["caution"] ?: 0}", Modifier.weight(1f), valueColor = RiskCaution)
                            StatTile("High risk", "${by["high"] ?: 0}", Modifier.weight(1f), valueColor = RiskHigh)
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
                                color = if (pct >= 50) RiskHigh else if (pct >= 10) RiskCaution else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            when {
                error != null && r == null -> item { ErrorBox(error!!, onRetry = { reload++ }) }
                r == null -> item { Loading(if (viewingOther) "Reading this wallet…" else "Reading your wallet…", Modifier.height(200.dp)) }
                else -> {
                    val reclaimable = r.emptyAccounts.size + r.dustAccounts.size
                    if (reclaimable > 0 && !viewingOther && address != null && address == r.owner) item {
                        SectionCard(Modifier.clickable { showCleanup = true }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.CleaningServices, null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("Reclaim up to ${Fmt.sol(r.reclaimableSol ?: reclaimable * RENT_PER_ACCOUNT)}", fontWeight = FontWeight.SemiBold)
                                    Caption("${r.emptyAccounts.size} empty and ${r.dustAccounts.size} worthless token accounts are holding your SOL as rent.")
                                }
                                Button(onClick = { showCleanup = true }) { Text("Clean up") }
                            }
                        }
                    }
                    val risky = r.tokens.filter { it.level == "high" }
                    if (risky.isNotEmpty()) item {
                        SectionCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.AutoAwesome, null, tint = RiskHigh)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("${risky.size} high-risk ${if (risky.size == 1) "token" else "tokens"} in ${if (address == null) "this" else "your"} wallet", fontWeight = FontWeight.SemiBold)
                                    Caption("Watch them to get alerts if liquidity is pulled or minting turns back on.")
                                }
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        risky.forEach { t ->
                                            app.store.addWatch(TokenReport(mint = t.mint, symbol = t.symbol, name = t.name, imageUrl = t.imageUrl,
                                                priceUsd = t.priceUsd, verdict = Verdict(level = t.level ?: "unknown")))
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
                        SectionCard(Modifier.clickable { if (cluster == "mainnet") onOpen(t.mint) }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TokenAvatar(t.imageUrl, t.symbol, 38.dp)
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
                            OutlinedTextField(
                                value = lookupInput, onValueChange = { lookupInput = it }, singleLine = true,
                                modifier = Modifier.fillMaxWidth(), placeholder = { Text("Wallet address") },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = {
                                    Extract.mint(lookupInput)?.let { lookup = it } ?: toast(ctx, "That isn't a Solana address.")
                                }),
                            )
                        }
                    }
                    item { AttributionLine(r.attribution) }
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
                    busy = true
                    try {
                        val build = Api.buildReclaim(ReclaimRequest(r.owner, cluster, close, burn))
                        if (build.transactions.isEmpty()) toast(ctx, "Nothing to clean up.")
                        else {
                            val sigs = app.wallet.signAndSend(activity, build.transactions)
                            result = Fmt.sol(build.reclaimSol) to sigs
                            reload++
                        }
                    } catch (e: Exception) {
                        toast(ctx, if (e is com.tailcheck.data.ApiException) e.message else WalletManager.describe(e))
                    }
                    busy = false
                }
            },
        )
    }
    result?.let { (sol, sigs) ->
        val uri = LocalUriHandler.current
        AlertDialog(
            onDismissRequest = { result = null },
            title = { Text("Done: $sol reclaimed") },
            text = { Text("${sigs.size} transaction${if (sigs.size == 1) "" else "s"} sent from your wallet. The SOL is back in your balance.") },
            confirmButton = { TextButton(onClick = { result = null }) { Text("OK") } },
            dismissButton = {
                TextButton(onClick = {
                    runCatching { uri.openUri("https://solscan.io/tx/${sigs.first()}" + if (cluster == "devnet") "?cluster=devnet" else "") }
                }) { Text("View on Solscan") }
            },
        )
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
