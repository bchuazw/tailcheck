package com.tailcheck.work

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.tailcheck.MainActivity
import com.tailcheck.R
import com.tailcheck.TailcheckApp
import com.tailcheck.data.AlertEvent
import com.tailcheck.data.Api
import com.tailcheck.data.WatchItem
import com.tailcheck.data.WatchToken
import com.tailcheck.widget.WatchWidget
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** Every ~15 minutes: refresh watched tokens, raise alerts, refresh the home-screen widget. */
class AlertWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result =
        if (runCatching { checkWatchlist(applicationContext) }.isSuccess) Result.success() else Result.retry()

    companion object {
        /**
         * Fetches fresh data for every watched token, applies the alert rules, stores and posts the
         * resulting alerts and redraws the widget. Used by the worker and the Watchlist's refresh.
         * Throws if the data can't be fetched.
         */
        suspend fun checkWatchlist(ctx: Context) {
            val store = TailcheckApp.instance.store
            val items = store.watchNow()
            if (items.isNotEmpty()) {
                val fresh = Api.watch(items.map { it.mint }).tokens
                val events = mutableListOf<AlertEvent>()
                store.updateWatch { list ->
                    events.clear()
                    list.map { item -> fresh[item.mint]?.let { evaluate(item, it, events) } ?: item }
                }
                events.forEach { e ->
                    store.addAlert(e)
                    notify(ctx, e)
                }
            }
            WatchWidget.refresh(ctx)
        }

        private const val PERIODIC = "watch-alerts"
        private const val NOW = "watch-alerts-now"
        private val rank = mapOf("low" to 0, "caution" to 1, "high" to 2)

        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<AlertWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun runNow(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<AlertWorker>().build())
        }

        /** Pure rule: compares fresh data with the item's baselines, appends events, returns the updated item. */
        fun evaluate(item: WatchItem, t: WatchToken, events: MutableList<AlertEvent>): WatchItem {
            val sym = "$" + (item.symbol ?: t.symbol ?: "token")
            var basePrice = item.basePrice ?: t.priceUsd
            var baseLiq = item.baseLiquidity ?: t.liquidityUsd
            val price = t.priceUsd
            if (item.pricePct > 0 && price != null && basePrice != null && basePrice > 0) {
                val move = (price / basePrice - 1) * 100
                if (abs(move) >= item.pricePct) {
                    val up = move > 0
                    events += AlertEvent(item.mint, item.symbol, "$sym ${if (up) "up" else "down"} ${"%.0f".format(abs(move))}%",
                        "Now ${fmtPrice(price)} (was ${fmtPrice(basePrice)}). Tap to re-check the risk before you act.")
                    basePrice = price
                }
            }
            val liq = t.liquidityUsd
            if (item.liquidityPct > 0 && liq != null && baseLiq != null && baseLiq > 0) {
                val drop = (1 - liq / baseLiq) * 100
                if (drop >= item.liquidityPct) {
                    events += AlertEvent(item.mint, item.symbol, "$sym liquidity fell ${"%.0f".format(drop)}%",
                        "Liquidity is now \$${"%,.0f".format(liq)}. A fast drop can mean the money behind it is being pulled out. Selling may get harder.")
                    baseLiq = liq
                } else if (liq > baseLiq) baseLiq = liq
            }
            if (item.riskAlerts) {
                if (t.mintAuthority == true && item.lastMintAuthority == false)
                    events += AlertEvent(item.mint, item.symbol, "$sym: printing new tokens turned back on", "Someone can now create new $sym tokens. That can dilute your holding.")
                if (t.freezeAuthority == true && item.lastFreezeAuthority == false)
                    events += AlertEvent(item.mint, item.symbol, "$sym: tokens can now be frozen", "The creator can freeze holders' tokens so they can't be sold.")
                val was = rank[item.lastLevel]; val now = rank[t.level]
                // A "lite" level and a "full" level aren't comparable, so only alert within the same source.
                if (was != null && now != null && now > was && item.lastLevelSource == t.levelSource)
                    events += AlertEvent(item.mint, item.symbol, "$sym risk went up to ${t.level}", "Tailcheck's verdict got worse. Tap to see what changed.")
            }
            return item.copy(
                symbol = item.symbol ?: t.symbol, name = item.name ?: t.name, imageUrl = item.imageUrl ?: t.imageUrl,
                basePrice = basePrice, baseLiquidity = baseLiq,
                lastPrice = price ?: item.lastPrice, lastChange24h = t.change24hPct ?: item.lastChange24h,
                lastLiquidity = liq ?: item.lastLiquidity, lastLevel = t.level ?: item.lastLevel,
                lastLevelSource = if (t.level != null) t.levelSource else item.lastLevelSource,
                lastMintAuthority = t.mintAuthority ?: item.lastMintAuthority,
                lastFreezeAuthority = t.freezeAuthority ?: item.lastFreezeAuthority,
                lastChecked = System.currentTimeMillis(),
            )
        }

        private fun fmtPrice(v: Double) = if (v >= 0.01) "\$${"%,.4f".format(v)}" else "\$${"%.10f".format(v).trimEnd('0')}"

        /** False when the runtime permission is missing or the user blocked Tailcheck's notifications in Settings. */
        fun notificationsEnabled(ctx: Context): Boolean = NotificationManagerCompat.from(ctx).areNotificationsEnabled()

        fun openNotificationSettings(ctx: Context) {
            val i = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { ctx.startActivity(i) }
        }

        fun notify(ctx: Context, e: AlertEvent) {
            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                android.os.Build.VERSION.SDK_INT >= 33) return
            val open = Intent(ctx, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse("tailcheck://token/${e.mint}")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(ctx, e.mint.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = NotificationCompat.Builder(ctx, TailcheckApp.ALERTS_CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_tailcheck)
                .setContentTitle(e.title)
                .setContentText(e.body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(e.body))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            runCatching { NotificationManagerCompat.from(ctx).notify((e.mint + e.title).hashCode(), n) }
        }
    }
}
