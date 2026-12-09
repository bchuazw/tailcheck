package com.tailcheck.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.tailcheck.TailcheckApp
import com.tailcheck.data.AlertEvent
import com.tailcheck.data.Api
import com.tailcheck.data.ApiException
import com.tailcheck.data.WatchItem
import com.tailcheck.data.attempt
import com.tailcheck.widget.WatchWidget
import com.tailcheck.widget.WatchWidgetReceiver
import com.tailcheck.work.AlertWorker
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchScreen(onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val store = TailcheckApp.instance.store
    val scope = rememberCoroutineScope()
    val items by store.watchlist.collectAsState(initial = emptyList())
    val alerts by store.alerts.collectAsState(initial = emptyList())
    var refreshing by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<WatchItem?>(null) }
    var addingExample by remember { mutableStateOf(false) }
    var notifOk by remember {
        mutableStateOf(Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifOk = it }

    suspend fun refresh(manual: Boolean = false) {
        if (items.isEmpty() || refreshing) return
        refreshing = true
        // Same rules as the background check, so a manual refresh never swallows a real alert.
        try {
            attempt { AlertWorker.checkWatchlist(ctx) }
                .onFailure { if (manual) toast(ctx, (it as? ApiException)?.message ?: "Couldn't refresh. Try again.") }
        } finally {
            refreshing = false
        }
    }
    LaunchedEffect(items.size) { refresh() }

    PullToRefreshBox(isRefreshing = refreshing, onRefresh = { scope.launch { refresh(manual = true) } }, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Watchlist", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        Caption("Tailcheck checks these every 15 minutes and alerts you on big price moves, liquidity pulls and new red flags.")
                    }
                    IconButton(onClick = { scope.launch { refresh(manual = true) } }, enabled = !refreshing) { Icon(Icons.Filled.Refresh, "Refresh") }
                }
                if (!notifOk && items.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    SectionCard {
                        Text("Turn on notifications so alerts can reach you.", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                            Icon(Icons.Filled.NotificationsActive, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Allow notifications")
                        }
                    }
                }
                if (items.isEmpty()) {
                    Spacer(Modifier.height(24.dp))
                    SectionCard {
                        Text("Nothing watched yet", fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Caption("Watching a token means Tailcheck re-checks it for you every 15 minutes and sends a notification if its price swings, the money behind it is pulled out, or new red flags appear. You don't need to own it.")
                        Spacer(Modifier.height(4.dp))
                        Caption("To watch a token, check it and tap \"Watch & alert\". Tokens you hold can be added from the Wallet tab.")
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = {
                            scope.launch {
                                addingExample = true
                                attempt { Api.token(EXAMPLE_MINT) }
                                    .onSuccess { store.addWatch(it) }
                                    .onFailure { toast(ctx, (it as? ApiException)?.message ?: "Couldn't add the example. Try again.") }
                                addingExample = false
                            }
                        }, enabled = !addingExample) {
                            if (addingExample) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text("Watch BONK as an example")
                        }
                        Caption("You can stop watching it any time.", Modifier.padding(top = 6.dp))
                    }
                }
            }
            items(items, key = { it.mint }) { w ->
                SectionCard(onClick = { onOpen(w.mint) }, onLongClick = { editing = w }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TokenAvatar(w.imageUrl, w.symbol, 40.dp, mint = w.mint)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("$" + (w.symbol ?: "?"), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false))
                                Spacer(Modifier.width(8.dp))
                                RiskDot(w.lastLevel, 8.dp, describe = false)
                                Spacer(Modifier.width(4.dp))
                                Text(riskLabel(w.lastLevel, w.young), style = MaterialTheme.typography.labelSmall, color = riskColor(w.lastLevel), maxLines = 1)
                            }
                            val since = if (w.addedPrice != null && w.lastPrice != null && w.addedPrice > 0) (w.lastPrice / w.addedPrice - 1) * 100 else null
                            Caption(
                                "Liquidity ${Fmt.value(w.lastLiquidity)}" + (since?.let { " · ${Fmt.pct(it)} since added" } ?: ""),
                                maxLines = 1,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Text(Fmt.usd(w.lastPrice), fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text(
                                if (w.lastChange24h == null) "—" else Fmt.pct(w.lastChange24h) + " 24h",
                                color = changeColor(w.lastChange24h), style = MaterialTheme.typography.bodySmall, maxLines = 1,
                            )
                        }
                        IconButton(onClick = { editing = w }) { Icon(Icons.Filled.Tune, "Alert settings") }
                    }
                }
            }
            if (items.isNotEmpty()) item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    OutlinedButton(onClick = { pinWidget(ctx) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Widgets, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Add widget", maxLines = 1)
                    }
                    OutlinedButton(onClick = { items.firstOrNull()?.let { sendTestAlert(ctx, it) } }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.NotificationsActive, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Send test alert", maxLines = 1)
                    }
                }
            }
            if (alerts.isNotEmpty()) {
                item { SectionTitle("Recent alerts") }
                items(alerts.take(15), key = { "${it.mint}${it.at}${it.title}" }) { a ->
                    SectionCard(onClick = { onOpen(a.mint) }) {
                        Text(a.title, fontWeight = FontWeight.SemiBold)
                        Caption(a.body)
                        Caption(Fmt.ago(a.at))
                    }
                }
            }
            item { AttributionLine(null) }
        }
    }

    editing?.let { w ->
        AlertSettingsDialog(
            item = w,
            onDismiss = { editing = null },
            onSave = { pricePct, liquidityPct, riskAlerts ->
                scope.launch {
                    // Apply only the settings to the latest stored item, so newer prices from a refresh aren't overwritten.
                    store.updateWatch { l ->
                        l.map { cur ->
                            if (cur.mint != w.mint) cur
                            else {
                                val changed = cur.pricePct != pricePct || cur.liquidityPct != liquidityPct
                                val u = cur.copy(pricePct = pricePct, liquidityPct = liquidityPct, riskAlerts = riskAlerts)
                                if (!changed) u
                                else u.copy(basePrice = cur.lastPrice ?: cur.basePrice, baseLiquidity = cur.lastLiquidity ?: cur.baseLiquidity)
                            }
                        }
                    }
                }
                editing = null
            },
            onRemove = { scope.launch { store.removeWatch(w.mint); WatchWidget.refresh(ctx) }; editing = null },
        )
    }
}

/** Posts a sample alert for [item], or sends the user to Settings when Tailcheck's notifications are off. */
private fun sendTestAlert(ctx: Context, item: WatchItem) {
    if (!AlertWorker.notificationsEnabled(ctx)) {
        Toast.makeText(ctx, "Notifications are off for Tailcheck. Allow them in Settings.", Toast.LENGTH_LONG).show()
        AlertWorker.openNotificationSettings(ctx)
    } else AlertWorker.notify(ctx, AlertEvent(item.mint, item.symbol,
        "Test alert: $" + (item.symbol ?: "token") + " at " + Fmt.usd(item.lastPrice),
        "Alerts for this token are working. Tap to open the latest risk check."))
}

/** BONK, a long-established Solana memecoin: a safe example to watch. */
private const val EXAMPLE_MINT = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263"

private val PRICE_STEPS = listOf(0, 10, 20, 50)
private val LIQUIDITY_STEPS = listOf(0, 20, 30, 50)

@Composable
private fun AlertSettingsDialog(item: WatchItem, onDismiss: () -> Unit, onSave: (Int, Int, Boolean) -> Unit, onRemove: () -> Unit) {
    val ctx = LocalContext.current
    var price by remember { mutableIntStateOf(item.pricePct) }
    var liq by remember { mutableIntStateOf(item.liquidityPct) }
    var risk by remember { mutableStateOf(item.riskAlerts) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Alerts for $" + (item.symbol ?: "token")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Price moves up or down", style = MaterialTheme.typography.labelLarge)
                StepChips(PRICE_STEPS, price) { price = it }
                Spacer(Modifier.height(6.dp))
                Text("Liquidity drops", style = MaterialTheme.typography.labelLarge)
                StepChips(LIQUIDITY_STEPS, liq) { liq = it }
                Caption("Measured from today's price, then from your last alert.")
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("New red flags (printing new tokens, freezing, risk up)", Modifier.weight(1f))
                    Switch(checked = risk, onCheckedChange = { risk = it })
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { sendTestAlert(ctx, item) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.NotificationsActive, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Send a test alert")
                }
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                TextButton(
                    onClick = onRemove,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp),
                ) { Text("Stop watching") }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(price, liq, risk) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun StepChips(steps: List<Int>, value: Int, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        steps.forEach { s ->
            FilterChip(selected = value == s, onClick = { onSelect(s) }, label = { Text(if (s == 0) "Off" else "$s%") })
        }
    }
}

private fun pinWidget(ctx: Context) {
    val mgr = ctx.getSystemService(AppWidgetManager::class.java)
    if (mgr != null && mgr.isRequestPinAppWidgetSupported) {
        mgr.requestPinAppWidget(ComponentName(ctx, WatchWidgetReceiver::class.java), null, null)
    } else toast(ctx, "Long-press your home screen, tap Widgets and pick Tailcheck.")
}
