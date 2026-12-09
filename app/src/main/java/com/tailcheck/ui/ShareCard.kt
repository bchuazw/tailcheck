package com.tailcheck.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import com.tailcheck.data.Extract
import com.tailcheck.data.TokenReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Renders a verdict as a shareable image card ("I checked $XYZ before buying"). */
object ShareCard {
    /** Renders and writes the card off the main thread, then opens the share sheet. */
    suspend fun share(ctx: Context, r: TokenReport) {
        val file = withContext(Dispatchers.Default) {
            val bmp = render(r)
            val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
            // Fixed name: symbols can contain '/' or other characters that are unsafe in file names.
            File(dir, "tailcheck-share.png").also { f ->
                f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bmp.recycle()
            }
        }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
        val text = buildString {
            append("${riskLabel(r.verdict.level)}: \$${r.symbol ?: "token"} — ${r.verdict.headline}\n")
            append("Checked with Tailcheck (data: CoinGecko) · ${r.mint}")
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Share verdict").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun render(r: TokenReport): Bitmap {
        val w = 1080; val h = 1350
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(11, 15, 20))
        val accent = riskColorDark(r.verdict.level).toArgb()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Accent band
        p.color = accent; p.alpha = 40
        c.drawRoundRect(RectF(60f, 300f, w - 60f, 1120f), 48f, 48f, p)
        p.alpha = 255

        val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 46f; typeface = Typeface.DEFAULT_BOLD }
        val big = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 92f; typeface = Typeface.DEFAULT_BOLD }
        val mid = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(154, 167, 184); textSize = 38f }
        val lvl = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; textSize = 64f; typeface = Typeface.DEFAULT_BOLD }
        val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(241, 245, 249); textSize = 40f }

        p.color = Color.rgb(61, 220, 151)
        c.drawCircle(96f, 110f, 22f, p)
        c.drawText("Tailcheck", 134f, 126f, title)
        c.drawText("\$" + (r.symbol ?: "TOKEN"), 60f, 240f, big)
        c.drawText(Fmt.usd(r.priceUsd) + "  ·  " + Fmt.pct(r.change24hPct) + " 24h", 60f + big.measureText("\$" + (r.symbol ?: "TOKEN")) + 30f, 232f, mid)

        c.drawText(riskLabel(r.verdict.level).uppercase(), 110f, 410f, lvl)
        if (r.verdict.level != "unknown") c.drawText("Risk ${r.verdict.riskScore}/100", 110f, 470f, mid)
        var y = 520f
        y = drawWrapped(c, r.verdict.headline, body.apply { typeface = Typeface.DEFAULT_BOLD }, 110f, y, w - 220) + 24f
        body.typeface = Typeface.DEFAULT
        val order = mapOf("bad" to 0, "warn" to 1, "good" to 2)
        r.verdict.reasons.sortedBy { order[it.severity] ?: 3 }.take(4).forEach { reason ->
            val mark = when (reason.severity) { "bad" -> "✕ "; "good" -> "✓ "; else -> "! " }
            body.color = when (reason.severity) { "bad" -> riskColorDark("high").toArgb(); "good" -> riskColorDark("low").toArgb(); else -> riskColorDark("caution").toArgb() }
            c.drawText(mark, 110f, y + 40f, body)
            body.color = Color.rgb(241, 245, 249)
            y = drawWrapped(c, reason.title, body, 160f, y, w - 280) + 18f
        }

        c.drawText("Liquidity ${Fmt.value(r.liquidityUsd)}   ·   Holders ${Fmt.count(r.holders?.count)}   ·   Pool ${Fmt.age(r.pool?.ageHours)}", 60f, 1200f, mid)
        c.drawText(Extract.short(r.mint) + "   ·   Powered by CoinGecko API   ·   Not advice", 60f, 1270f, mid)
        return bmp
    }

    private fun drawWrapped(c: Canvas, text: String, paint: TextPaint, x: Float, y: Float, width: Int): Float {
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setMaxLines(3).build()
        c.save(); c.translate(x, y); layout.draw(c); c.restore()
        return y + layout.height
    }
}
