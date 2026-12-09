package com.tailcheck.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.tailcheck.TailcheckApp
import com.tailcheck.data.Api
import com.tailcheck.data.WatchItem
import com.tailcheck.widget.WatchWidget
import com.tailcheck.widget.WatchWidgetReceiver
import com.tailcheck.work.AlertWorker
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WatchScreen(onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val store = TailcheckApp.instance.store
    val scope = rememberCoroutineScope()
    val items by store.watchlist.collectAsState(initial = emptyList())
    val alerts by store.alerts.collectAsState(initial = emptyList())
    var refreshing by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<WatchItem?>(null) }
    var notifOk by remember {
        mutableStateOf(Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifOk = it }

    suspend fun refresh() {
        if (items.isEmpty()) return
        refreshing = true
        runCatching { Api.watch(items.map { it.mint }).tokens }.onSuccess { fresh ->
            store.updateWatch { list ->
                list.map { w ->
                    fresh[w.mint]?.let { t ->
                        w.copy(lastPrice = t.priceUsd ?: w.lastPrice, lastChange24h = t.change24hPct ?: w.lastChange24h,
                            lastLiquidity = t.liquidityUsd ?: w.lastLiquidity, lastLevel = t.level ?: w.lastLevel,
                            lastChecked = System.currentTimeMillis())
                    } ?: w
                }
            }
            WatchWidget.refresh(ctx)
        }
        refreshing = false
    }
    LaunchedEffect(items.size) { refresh() }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Watchlist", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Caption("Tailcheck checks these every 15 minutes and alerts you on big price moves, liquidity pulls and new red flags.")
                }
                IconButton(onClick = { scope.launch { refresh() } }, enabled = !refreshing) { Icon(Icons.Filled.Refresh, "Refresh") }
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
                    Caption("Check any token and tap \"Watch & alert\". Tokens you hold can be added from the Wallet tab.")
                }
            }
        }
        items(items, key = { it.mint }) { w ->
            SectionCard(Modifier.combinedClickable(onClick = { onOpen(w.mint) }, onLongClick = { editing = w })) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TokenAvatar(w.imageUrl, w.symbol, 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("$" + (w.symbol ?: "?"), fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(8.dp))
                            RiskDot(w.lastLevel, 8.dp)
                        }
                        val since = if (w.addedPrice != null && w.lastPrice != null && w.addedPrice > 0) (w.lastPrice / w.addedPrice - 1) * 100 else null
                        Caption("Liq ${Fmt.usd(w.lastLiquidity)} · since added ${Fmt.pct(since)}")
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Fmt.usd(w.lastPrice), fontWeight = FontWeight.SemiBold)
                        Text(Fmt.pct(w.lastChange24h), color = changeColor(w.lastChange24h), style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { editing = w }) { Icon(Icons.Filled.Tune, "Alert settings") }
                }
            }
        }
        if (items.isNotEmpty()) item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                OutlinedButton(onClick = { pinWidget(ctx) }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Widgets, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Add widget")
                }
                OutlinedButton(onClick = { AlertWorker.runNow(ctx); toast(ctx, "Checking your watchlist now") }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.NotificationsActive, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Check now")
                }
            }
        }
        if (alerts.isNotEmpty()) {
            item { SectionTitle("Recent alerts") }
            items(alerts.take(15), key = { it.at.toString() + it.title }) { a ->
                SectionCard(Modifier.combinedClickable(onClick = { onOpen(a.mint) })) {
                    Text(a.title, fontWeight = FontWeight.SemiBold)
                    Caption(a.body)
                    Caption(Fmt.ago(a.at))
                }
            }
        }
        item { AttributionLine(null) }
    }

    editing?.let { w ->
        AlertSettingsDialog(
            item = w,
            onDismiss = { editing = null },
            onSave = { updated -> scope.launch { store.updateWatch { l -> l.map { if (it.mint == updated.mint) updated else it } } }; editing = null },
            onRemove = { scope.launch { store.removeWatch(w.mint); WatchWidget.refresh(ctx) }; editing = null },
        )
    }
}

@Composable
private fun AlertSettingsDialog(item: WatchItem, onDismiss: () -> Unit, onSave: (WatchItem) -> Unit, onRemove: () -> Unit) {
    var price by remember { mutableFloatStateOf(item.pricePct.toFloat()) }
    var liq by remember { mutableFloatStateOf(item.liquidityPct.toFloat()) }
    var risk by remember { mutableStateOf(item.riskAlerts) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Alerts for $" + (item.symbol ?: "token")) },
        text = {
            Column {
                Text(if (price.toInt() == 0) "Price move: off" else "Price moves ${price.toInt()}% up or down")
                Slider(value = price, onValueChange = { price = it }, valueRange = 0f..100f, steps = 19)
                Text(if (liq.toInt() == 0) "Liquidity drop: off" else "Liquidity falls ${liq.toInt()}%")
                Slider(value = liq, onValueChange = { liq = it }, valueRange = 0f..90f, steps = 17)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("New red flags (minting, freezing, risk up)", Modifier.weight(1f))
                    Switch(checked = risk, onCheckedChange = { risk = it })
                }
                val ctx = LocalContext.current
                TextButton(onClick = {
                    AlertWorker.notify(ctx, com.tailcheck.data.AlertEvent(item.mint, item.symbol,
                        "Test alert: $" + (item.symbol ?: "token") + " at " + Fmt.usd(item.lastPrice),
                        "Alerts for this token are working. Tap to open the latest risk check."))
                }) { Text("Send a test alert") }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(item.copy(pricePct = price.toInt(), liquidityPct = liq.toInt(), riskAlerts = risk,
                    basePrice = item.lastPrice ?: item.basePrice, baseLiquidity = item.lastLiquidity ?: item.baseLiquidity))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onRemove) { Text("Stop watching", color = MaterialTheme.colorScheme.error) } },
    )
}

private fun pinWidget(ctx: android.content.Context) {
    val mgr = ctx.getSystemService(AppWidgetManager::class.java)
    if (mgr != null && mgr.isRequestPinAppWidgetSupported) {
        mgr.requestPinAppWidget(ComponentName(ctx, WatchWidgetReceiver::class.java), null, null)
    } else toast(ctx, "Long-press your home screen, tap Widgets and pick Tailcheck.")
}
