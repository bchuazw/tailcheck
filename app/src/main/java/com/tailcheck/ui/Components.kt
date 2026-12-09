package com.tailcheck.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.outlined.Info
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
import java.math.BigDecimal
import java.math.MathContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object Fmt {
    fun usd(v: Double?): String = when {
        v == null -> "—"
        v == 0.0 -> "$0"
        // Thresholds use the rounded value, so 999,960 reads "$1.0M" rather than "$1000.0K".
        abs(v) >= 999_950_000 -> "$" + String.format(Locale.US, "%.1fB", v / 1e9)
        abs(v) >= 999_950 -> "$" + String.format(Locale.US, "%.1fM", v / 1e6)
        abs(v) >= 999.5 -> "$" + String.format(Locale.US, "%.1fK", v / 1e3)
        abs(v) >= 100 -> "$" + String.format(Locale.US, "%.0f", v)
        abs(v) >= 1 -> "$" + String.format(Locale.US, "%.2f", v)
        abs(v) >= 0.01 -> "$" + String.format(Locale.US, "%.4f", v)
        else -> "$" + tiny(v)
    }

    /** Dollar amounts that are not prices (volume, liquidity, holding value): "<$0.01", "$0.42", then [usd]. */
    fun value(v: Double?): String = when {
        v == null -> "—"
        v == 0.0 -> "$0"
        v > 0 && v < 0.01 -> "<$0.01"
        abs(v) < 1 -> "$" + String.format(Locale.US, "%.2f", v)
        else -> usd(v)
    }

    /** Plain decimals with 4 significant digits for meme-coin prices: 0.00001695 (no subscript notation). */
    private fun tiny(v: Double): String =
        BigDecimal(v).round(MathContext(4)).stripTrailingZeros().toPlainString()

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

    /** Rounds like the backend's fmtAge (Math.round), so the verdict text and the stats agree. */
    fun age(hours: Double?): String = when {
        hours == null -> "—"
        hours < 59.5 / 60 -> "${(hours * 60).roundToInt().coerceAtLeast(1)} min"
        hours < 47.5 -> "${hours.roundToInt().coerceAtLeast(1)} h"
        hours < 24 * 60 -> "${(hours / 24).roundToInt()} days"
        hours < 24 * 730 -> "${(hours / 24 / 30).roundToInt()} months"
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

/** [young]: a "low" verdict on a token with little history (see TokenReport.isYoungLowRisk). */
fun riskLabel(level: String?, young: Boolean = false): String = when (level) {
    "low" -> if (young) "Lower risk · young token" else "Lower risk"
    "caution" -> "Caution"
    "high" -> "High risk"
    else -> "Not enough data"
}

const val YOUNG_SUBLINE = "No red flags yet, but it has little history"

private val LEVEL_PREFIXES = listOf("High risk:", "Caution:", "Lower risk:", "Unknown:")

/** "Lower risk: no red flags found" -> "No red flags found", for rows that already show the level. */
fun headlineDetail(headline: String?): String? {
    val h = headline?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val prefix = LEVEL_PREFIXES.firstOrNull { h.startsWith(it, ignoreCase = true) } ?: return h
    return h.substring(prefix.length).trim().replaceFirstChar { it.uppercaseChar() }.takeIf { it.isNotEmpty() }
}

/** null for a missing or flat change (shown as "0.0%"), which gets a neutral color. */
private fun changeLevel(v: Double?): String? = when {
    v == null || abs(v) < 0.05 -> null
    v > 0 -> "low"
    else -> "high"
}

fun changeColorDark(v: Double?): Color = riskColorDark(changeLevel(v))

@Composable
fun changeColor(v: Double?): Color = changeLevel(v)?.let { riskColor(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant

@Composable
fun RiskDot(level: String?, size: Dp = 10.dp, describe: Boolean = true) {
    val label = riskLabel(level)
    Box(
        Modifier.size(size).clip(CircleShape).background(riskColor(level))
            .then(if (describe) Modifier.semantics { contentDescription = label } else Modifier)
    )
}

@Composable
fun RiskPill(level: String?, modifier: Modifier = Modifier, young: Boolean = false) {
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
        Text(riskLabel(level, young), color = c, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** A small colored label, e.g. "Listed on CoinGecko" or a red "Trap". */
@Composable
fun TagChip(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 2.dp),
        color = color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

fun plural(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

private val ONE_PLURAL = Regex("(?<![\\d.,])1 (wallet|buyer|seller|holder|red flag|warning|warning sign|token|account|trade|day|hour|minute|month|year)s\\b")

/** "Only 1 wallets hold this token" -> "Only 1 wallet holds this token", for server-written sentences. */
fun fixPlurals(text: String): String =
    ONE_PLURAL.replace(text) { "1 " + it.groupValues[1] }.replace("1 wallet hold ", "1 wallet holds ")

private val TICKER = Regex("\\b([Tt])icker(s?)\\b")

/** Server-written sentences without trading jargon: "copies its ticker" -> "copies its name". */
fun plainWords(text: String): String =
    TICKER.replace(text) { (if (it.groupValues[1] == "T") "Name" else "name") + it.groupValues[2] }

/** Muted avatar backgrounds: distinct from each other but never read as a risk color. */
private val AVATAR_COLORS = listOf(
    Color(0xFF4B5D7A), Color(0xFF6B5683), Color(0xFF3F6E78), Color(0xFF7A5E48),
    Color(0xFF5C6B45), Color(0xFF80505E), Color(0xFF4F5B8C), Color(0xFF5E6470),
)

@Composable
fun TokenAvatar(url: String?, symbol: String?, size: Dp = 40.dp, mint: String? = null) {
    val fallback: @Composable () -> Unit = {
        val key = symbol?.takeIf { it.isNotBlank() } ?: mint ?: "?"
        val bg = AVATAR_COLORS[Math.floorMod(key.hashCode(), AVATAR_COLORS.size)]
        val letter = key.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
        Box(
            Modifier.size(size).clip(CircleShape).background(bg),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                letter,
                style = if (size >= 48.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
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

/**
 * A bordered card. Pass [onClick] (and optionally [onLongClick]) instead of a clickable modifier,
 * so the ripple follows the rounded shape.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    val color = MaterialTheme.colorScheme.surface
    val body: @Composable () -> Unit = { Column(Modifier.padding(16.dp)) { content() } }
    when {
        onLongClick != null -> Surface(
            modifier.fillMaxWidth().clip(shape)
                .combinedClickable(enabled = enabled, onClick = onClick ?: {}, onLongClick = onLongClick),
            shape = shape, color = color, border = border, content = body,
        )
        onClick != null -> Surface(
            onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth(),
            shape = shape, color = color, border = border, content = body,
        )
        else -> Surface(modifier.fillMaxWidth(), shape = shape, color = color, border = border, content = body)
    }
}

/**
 * A small stat. A missing value ("—") reads as "Not available" instead of a lone dash.
 * [term]: a glossary key; the whole tile then opens its plain-English explanation.
 */
@Composable
fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = Color.Unspecified,
    hint: String? = null,
    term: String? = null,
    extra: (@Composable () -> Unit)? = null,
) {
    val explained = term?.let { Glossary.get(it) }
    val explain = LocalExplain.current
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (explained != null) Modifier.clickable(onClickLabel = "Explain ${explained.title}") { explain(explained.key) } else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (explained != null) {
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Outlined.Info, "Explain ${explained.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(13.dp))
            }
        }
        Spacer(Modifier.height(2.dp))
        if (value == "—") {
            Text("Not available", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 2.dp))
        } else {
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = valueColor,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (hint != null) Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        extra?.invoke()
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
fun Caption(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 18.sp,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}
