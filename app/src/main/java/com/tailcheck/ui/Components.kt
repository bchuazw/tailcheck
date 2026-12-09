package com.tailcheck.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import com.tailcheck.data.Attribution
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.tailcheck.ui.theme.RiskCaution
import com.tailcheck.ui.theme.RiskCautionLight
import com.tailcheck.ui.theme.RiskHigh
import com.tailcheck.ui.theme.RiskHighLight
import com.tailcheck.ui.theme.RiskLow
import com.tailcheck.ui.theme.RiskLowLight
import com.tailcheck.ui.theme.RiskUnknown
import com.tailcheck.ui.theme.RiskUnknownLight
import java.util.Locale
import kotlin.math.abs

object Fmt {
    fun usd(v: Double?): String = when {
        v == null -> "—"
        v == 0.0 -> "$0"
        abs(v) >= 1_000_000_000 -> "$" + String.format(Locale.US, "%.2fB", v / 1e9)
        abs(v) >= 1_000_000 -> "$" + String.format(Locale.US, "%.2fM", v / 1e6)
        abs(v) >= 10_000 -> "$" + String.format(Locale.US, "%.1fK", v / 1e3)
        abs(v) >= 1 -> "$" + String.format(Locale.US, "%,.2f", v)
        abs(v) >= 0.01 -> "$" + String.format(Locale.US, "%.4f", v)
        else -> "$" + tiny(v)
    }

    /** 0.00000123 -> 0.0₅123 style, readable for meme-coin prices. */
    private fun tiny(v: Double): String {
        val s = String.format(Locale.US, "%.12f", v).trimEnd('0')
        val frac = s.substringAfter('.', "")
        val zeros = frac.takeWhile { it == '0' }.length
        if (zeros < 4) return String.format(Locale.US, "%.6f", v)
        val sub = zeros.toString().map { "₀₁₂₃₄₅₆₇₈₉"[it - '0'] }.joinToString("")
        return "0.0$sub" + frac.drop(zeros).take(4)
    }

    fun pct(v: Double?, signed: Boolean = true): String = when {
        v == null -> "—"
        abs(v) < 0.05 -> "0.0%"
        else -> (if (signed && v > 0) "+" else "") + String.format(Locale.US, if (abs(v) >= 100) "%.0f%%" else "%.1f%%", v)
    }

    fun count(v: Long?): String = when {
        v == null -> "—"
        v >= 1_000_000 -> String.format(Locale.US, "%.1fM", v / 1e6)
        v >= 10_000 -> String.format(Locale.US, "%.1fK", v / 1e3)
        else -> String.format(Locale.US, "%,d", v)
    }

    fun age(hours: Double?): String = when {
        hours == null -> "—"
        hours < 1 -> "${(hours * 60).toInt().coerceAtLeast(1)} min"
        hours < 48 -> "${hours.toInt()} h"
        hours < 24 * 60 -> "${(hours / 24).toInt()} days"
        hours < 24 * 730 -> "${(hours / 24 / 30).toInt()} months"
        else -> String.format(Locale.US, "%.1f years", hours / 24 / 365)
    }

    fun amount(v: Double?): String = when {
        v == null -> "—"
        v >= 1_000_000 -> String.format(Locale.US, "%.2fM", v / 1e6)
        v >= 1_000 -> String.format(Locale.US, "%,.0f", v)
        v >= 1 -> String.format(Locale.US, "%,.2f", v)
        else -> String.format(Locale.US, "%.4f", v)
    }

    fun sol(v: Double?): String = if (v == null) "—" else String.format(Locale.US, "%.4f SOL", v)

    fun ago(ms: Long, now: Long = System.currentTimeMillis()): String {
        val m = (now - ms) / 60000
        return when {
            m < 1 -> "just now"
            m < 60 -> "$m min ago"
            m < 60 * 24 -> "${m / 60} h ago"
            else -> "${m / 60 / 24} d ago"
        }
    }
}

/** Risk color for dark backgrounds (the share card and the widget are always dark). */
fun riskColorDark(level: String?): Color = when (level) {
    "low" -> RiskLow
    "caution" -> RiskCaution
    "high" -> RiskHigh
    else -> RiskUnknown
}

private fun riskColorLight(level: String?): Color = when (level) {
    "low" -> RiskLowLight
    "caution" -> RiskCautionLight
    "high" -> RiskHighLight
    else -> RiskUnknownLight
}

@Composable
private fun isLightTheme(): Boolean = MaterialTheme.colorScheme.background.luminance() > 0.5f

/** Risk color that keeps enough contrast in both the dark and the light theme. */
@Composable
fun riskColor(level: String?): Color = if (isLightTheme()) riskColorLight(level) else riskColorDark(level)

fun riskLabel(level: String?): String = when (level) {
    "low" -> "Lower risk"
    "caution" -> "Caution"
    "high" -> "High risk"
    else -> "Not enough data"
}

private fun changeLevel(v: Double?): String? = when {
    v == null -> null
    v >= 0 -> "low"
    else -> "high"
}

fun changeColorDark(v: Double?): Color = riskColorDark(changeLevel(v))

@Composable
fun changeColor(v: Double?): Color = riskColor(changeLevel(v))

@Composable
fun RiskDot(level: String?, size: Dp = 10.dp, describe: Boolean = true) {
    val label = riskLabel(level)
    Box(
        Modifier.size(size).clip(CircleShape).background(riskColor(level))
            .then(if (describe) Modifier.semantics { contentDescription = label } else Modifier)
    )
}

@Composable
fun RiskPill(level: String?, modifier: Modifier = Modifier) {
    val c = riskColor(level)
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(c.copy(alpha = 0.16f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RiskDot(level, 8.dp, describe = false)
        Spacer(Modifier.width(6.dp))
        Text(riskLabel(level), color = c, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun TokenAvatar(url: String?, symbol: String?, size: Dp = 40.dp) {
    val fallback: @Composable () -> Unit = {
        Box(
            Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                (symbol ?: "?").take(2).uppercase(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (url.isNullOrBlank() || url == "missing.png") fallback()
    else SubcomposeAsyncImage(
        model = url, contentDescription = null,
        modifier = Modifier.size(size).clip(CircleShape),
        loading = { fallback() }, error = { fallback() },
    )
}

@Composable
fun Sparkline(points: List<Double>, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    if (points.size < 2) return
    Canvas(modifier) {
        val min = points.min()
        val max = points.max()
        val span = (max - min).takeIf { it > 0 } ?: 1.0
        val stepX = size.width / (points.size - 1)
        fun y(v: Double) = (size.height - ((v - min) / span * size.height * 0.9 + size.height * 0.05)).toFloat()
        val path = Path().apply {
            moveTo(0f, y(points[0]))
            points.forEachIndexed { i, v -> if (i > 0) lineTo(i * stepX, y(v)) }
        }
        val fill = Path().apply {
            addPath(path)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), Color.Transparent)))
        drawPath(path, color, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
        drawCircle(color, radius = 3.5.dp.toPx(), center = Offset(size.width, y(points.last())))
    }
}

@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp)),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
    ) { Column(Modifier.padding(16.dp)) { content() } }
}

@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier, valueColor: Color = Color.Unspecified, hint: String? = null) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(2.dp))
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = valueColor,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (hint != null) Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
fun AttributionLine(a: Attribution?, modifier: Modifier = Modifier) {
    val uri = LocalUriHandler.current
    val attr = a ?: Attribution()
    Text(
        attr.text.ifBlank { "Powered by CoinGecko API" },
        modifier = modifier
            .fillMaxWidth()
            .clickable { runCatching { uri.openUri(attr.url) } }
            .padding(vertical = 12.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

@Composable
fun Loading(text: String = "Loading…", modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
fun ErrorBox(message: String, onRetry: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Outlined.ErrorOutline, null, tint = riskColor("high"), modifier = Modifier.size(36.dp))
        Spacer(Modifier.height(10.dp))
        Text(message, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface)
        if (onRetry != null) {
            Spacer(Modifier.height(12.dp))
            Button(onClick = onRetry) { Text("Try again") }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
fun Caption(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 18.sp)
}
