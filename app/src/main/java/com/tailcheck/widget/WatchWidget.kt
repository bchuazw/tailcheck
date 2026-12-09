package com.tailcheck.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.tailcheck.MainActivity
import com.tailcheck.TailcheckApp
import com.tailcheck.data.WatchItem
import com.tailcheck.ui.Fmt
import com.tailcheck.ui.riskColor

class WatchWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val items = runCatching { TailcheckApp.instance.store.watchNow() }.getOrDefault(emptyList())
        provideContent { GlanceTheme { Content(context, items) } }
    }

    @Composable
    private fun Content(context: Context, items: List<WatchItem>) {
        val bg = ColorProvider(Color(0xFF0B0F14))
        val white = ColorProvider(Color(0xFFF1F5F9))
        val mid = ColorProvider(Color(0xFF9AA7B8))
        Column(
            GlanceModifier.fillMaxSize().background(bg).cornerRadius(20.dp).padding(12.dp)
                .clickable(actionStartActivity(Intent(context, MainActivity::class.java).setData(Uri.parse("tailcheck://watch")))),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(GlanceModifier.size(8.dp).cornerRadius(4.dp).background(ColorProvider(Color(0xFF3DDC97)))) {}
                Spacer(GlanceModifier.width(6.dp))
                Text("Tailcheck watchlist", style = TextStyle(color = white, fontSize = 13.sp, fontWeight = FontWeight.Bold))
            }
            Spacer(GlanceModifier.height(8.dp))
            if (items.isEmpty()) {
                Text("Tap Watch on any token to see it here.", style = TextStyle(color = mid, fontSize = 12.sp))
            }
            items.take(4).forEach { w ->
                Row(
                    GlanceModifier.fillMaxWidth().padding(vertical = 4.dp)
                        .clickable(actionStartActivity(Intent(context, MainActivity::class.java).setData(Uri.parse("tailcheck://token/${w.mint}")))),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(GlanceModifier.size(8.dp).cornerRadius(4.dp).background(ColorProvider(riskColor(w.lastLevel)))) {}
                    Spacer(GlanceModifier.width(8.dp))
                    Text("$" + (w.symbol ?: "?"), modifier = GlanceModifier.defaultWeight(),
                        style = TextStyle(color = white, fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                    Text(Fmt.usd(w.lastPrice), style = TextStyle(color = white, fontSize = 13.sp))
                    Spacer(GlanceModifier.width(8.dp))
                    val ch = w.lastChange24h
                    Text(Fmt.pct(ch), style = TextStyle(color = ColorProvider(if ((ch ?: 0.0) >= 0) Color(0xFF34D399) else Color(0xFFF87171)), fontSize = 12.sp))
                }
            }
            Spacer(GlanceModifier.height(4.dp))
            Text("Powered by CoinGecko API", style = TextStyle(color = mid, fontSize = 10.sp))
        }
    }

    companion object {
        suspend fun refresh(ctx: Context) = runCatching { WatchWidget().updateAll(ctx) }
    }
}

class WatchWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WatchWidget()
}
