package com.tailcheck.ui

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tailcheck.data.Api
import com.tailcheck.data.Attribution
import com.tailcheck.data.RadarPool
import com.tailcheck.data.attempt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadarScreen(onOpen: (String) -> Unit) {
    var kind by rememberSaveable { mutableStateOf("trending") }
    var hideHigh by rememberSaveable { mutableStateOf(true) }
    var pools by remember { mutableStateOf<List<RadarPool>?>(null) }
    var attribution by remember { mutableStateOf<Attribution?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    var loadedKind by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current

    LaunchedEffect(kind, reload) {
        error = null
        // A pull-to-refresh keeps the current list on screen while it reloads.
        if (!refreshing) pools = null
        attempt { Api.radar(kind) }
            .onSuccess { pools = it.pools; attribution = it.attribution; loadedKind = kind }
            .onFailure {
                val msg = it.message ?: "Couldn't load the radar."
                if (refreshing && pools != null) toast(ctx, msg) else error = msg
            }
        refreshing = false
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Radar", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Caption("What's moving on Solana right now, already risk-checked.")
            }
            IconButton(onClick = { reload++ }) { Icon(Icons.Filled.Refresh, "Refresh") }
        }
        // Not a tips list: a clean check says nothing about where the price goes next.
        Caption("Lower risk means no traps were found — not that the price will go up.", Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(10.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val tabs = listOf("trending" to "Trending", "new" to "Just launched", "seeker" to "Seeker")
            tabs.forEachIndexed { i, (k, label) ->
                SegmentedButton(selected = kind == k, onClick = { kind = k }, shape = SegmentedButtonDefaults.itemShape(i, tabs.size)) {
                    Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (kind == "seeker") {
            Spacer(Modifier.height(8.dp))
        } else {
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = hideHigh, onClick = { hideHigh = !hideHigh }, label = { Text("Hide high risk") },
                    leadingIcon = if (hideHigh) {
                        { Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }
                    } else null,
                )
            }
            Caption(
                if (hideHigh) "New tokens launch every minute. Most are high risk — that's why they're hidden."
                else "New tokens launch every minute. Most are high risk, so read each verdict before you buy.",
                Modifier.padding(bottom = 6.dp),
            )
        }
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = { refreshing = true; reload++ }, modifier = Modifier.weight(1f)) {
            // Only show a list loaded for this tab (no one-frame flash of the previous tab's list).
            val list = pools.takeIf { loadedKind == kind }
            when {
                error != null -> ErrorBox(error!!, onRetry = { reload++ })
                list == null -> Loading(
                    when (kind) {
                        "seeker" -> "Checking SKR and the tokens copying it…"
                        "new" -> "Checking just-launched tokens…"
                        else -> "Checking trending tokens…"
                    },
                )
                kind == "seeker" -> SeekerList(list, attribution, onOpen)
                else -> {
                    val shown = if (hideHigh) list.filter { it.level != "high" } else list
                    val hidden = list.size - shown.size
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (hidden > 0) item {
                            val what = if (kind == "new") "just-launched tokens" else "trending tokens"
                            SectionCard {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Warning, null, tint = riskColor("high"), modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        "$hidden of ${list.size} $what ${if (hidden == 1) "is" else "are"} high risk",
                                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { hideHigh = false }) { Text("Show them") }
                                }
                            }
                        }
                        items(shown, key = { it.mint + kind }) { p -> RadarRow(p) { onOpen(p.mint) } }
                        // Everything was hidden (normal for brand-new launches): show a few, so the tab is never blank.
                        if (shown.isEmpty() && hidden > 0) {
                            item { Caption("Why they're hidden: a few of them, with their verdicts.", Modifier.padding(top = 4.dp)) }
                            items(list.filter { it.level == "high" }.take(3), key = { "preview" + it.mint + kind }) { p -> RadarRow(p) { onOpen(p.mint) } }
                        }
                        if (list.isEmpty()) item { Caption("Nothing to show right now. Pull down to refresh.") }
                        item { AttributionLine(attribution) }
                    }
                }
            }
        }
    }
}

/**
 * The Seeker tab: Solana Mobile's own token, then every token copying its ticker right now. SKR was
 * airdropped to Seeker owners, so fake SKR is aimed squarely at them.
 */
@Composable
private fun SeekerList(list: List<RadarPool>, attribution: Attribution?, onOpen: (String) -> Unit) {
    val real = list.firstOrNull { it.role == "real" }
    val copies = list.filter { it.role == "copycat" }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            SectionCard {
                Text("Seeker ecosystem", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "SKR is Solana Mobile's own token: airdropped to Seeker owners and staked with Guardians. " +
                        "Fakes copy its name and ticker to catch new owners, so Tailcheck finds every copy in CoinGecko's on-chain data.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (real != null) {
            item { Caption("The real \$${real.symbol ?: "SKR"}", Modifier.padding(top = 4.dp)) }
            item(key = "real" + real.mint) {
                RadarRow(real, subline = "✓ The real one, listed on CoinGecko", sublineColor = riskColor("low")) { onOpen(real.mint) }
            }
        }
        item {
            Caption(
                if (copies.isEmpty()) "No tokens are copying \$SKR right now." else "Copying \$SKR right now · ${copies.size}",
                Modifier.padding(top = 8.dp),
            )
        }
        items(copies, key = { "copy" + it.mint }) { p ->
            val named = p.name?.takeIf { it.isNotBlank() }?.let { " · named “$it”" } ?: ""
            RadarRow(p, subline = "Not the real \$SKR$named", sublineColor = riskColor("high")) { onOpen(p.mint) }
        }
        item { Caption("Tap any token for its full check.", Modifier.padding(top = 4.dp)) }
        item { AttributionLine(attribution) }
    }
}

@Composable
private fun RadarRow(p: RadarPool, subline: String? = null, sublineColor: Color? = null, onClick: () -> Unit) {
    // Radar rows have no listing info: a "low" pool under 90 days old is a young token.
    val young = p.level == "low" && (p.ageHours ?: 0.0) < 90 * 24 && p.role != "real"
    SectionCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TokenAvatar(p.imageUrl, p.symbol, 40.dp, mint = p.mint)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.symbol?.let { "$$it" } ?: "?", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(8.dp))
                    RiskDot(p.level, 8.dp, describe = false)
                    Spacer(Modifier.width(4.dp))
                    Text(riskLabel(p.level, young), style = MaterialTheme.typography.labelSmall, color = riskColor(p.level), maxLines = 1)
                }
                Text(
                    subline ?: if (young) YOUNG_SUBLINE else fixPlurals(headlineDetail(p.headline) ?: riskLabel(p.level)), style = MaterialTheme.typography.bodySmall,
                    color = sublineColor ?: MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Caption("Liquidity ${Fmt.value(p.liquidityUsd)} · ${Fmt.value(p.volume24hUsd)} traded · ${Fmt.age(p.ageHours)} old", maxLines = 2)
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(Fmt.usd(p.priceUsd), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                // Neutral: green gains next to "Lower risk" read like a buy signal.
                Text(Fmt.pct(p.change24hPct) + " 24h", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
