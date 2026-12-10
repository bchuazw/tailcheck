package com.tailcheck.ui

import android.app.StatusBarManager
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon as TileIcon
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.tailcheck.R
import com.tailcheck.ScanTileService
import com.tailcheck.TailcheckApp
import com.tailcheck.data.Api
import com.tailcheck.data.Extract
import com.tailcheck.data.RecentCheck
import com.tailcheck.data.SearchResult
import com.tailcheck.data.attempt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun CheckScreen(
    onOpen: (String) -> Unit,
    onScan: () -> Unit,
    onAbout: () -> Unit = {},
    onWatchlist: () -> Unit = {},
    onLearn: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val store = TailcheckApp.instance.store
    val scope = rememberCoroutineScope()
    val recents by store.recents.collectAsState(initial = emptyList())
    // false until DataStore answers, so returning users never see the card flash.
    val showBeginner by store.showBeginnerCard.collectAsState(initial = false)
    var menu by remember { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf("") }
    var hint by rememberSaveable { mutableStateOf<String?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    // "3 rules to avoid scams": open the first time it's shown, then as the user last left it.
    var rulesOpen by rememberSaveable { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) {
        if (rulesOpen != null) return@LaunchedEffect
        val saved = store.rulesOpen.first()
        rulesOpen = saved ?: true
        if (saved == null) store.setRulesOpen(false)
    }
    // A "paste" shortcut or link found no address in the clipboard: say so here.
    val requested = CheckRequest.hint.value
    LaunchedEffect(requested) {
        if (requested != null) { hint = requested; CheckRequest.hint.value = null }
    }
    // A ticker or name shared from another app ("$BONK"): search for it here.
    val requestedQuery = CheckRequest.query.value
    LaunchedEffect(requestedQuery) {
        if (requestedQuery != null) { input = requestedQuery; hint = null; CheckRequest.query.value = null }
    }

    // Name / ticker search: what the field holds when it isn't an address or a link.
    val query = input.trim().removePrefix("$").trim()
    // A link without an address isn't a name to search for.
    val isQuery = Extract.mint(input) == null && query.length in 2..40 && !query.contains('/')
    var results by remember { mutableStateOf<List<SearchResult>?>(null) }
    var resultsFor by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query, isQuery) {
        searching = false
        if (!isQuery) { results = null; resultsFor = null; searchError = null; return@LaunchedEffect }
        if (resultsFor == query) return@LaunchedEffect
        delay(400)
        searching = true; searchError = null
        attempt { Api.search(query) }
            .onSuccess { results = it.results; resultsFor = query }
            .onFailure { results = null; resultsFor = null; searchError = it.message ?: "Search isn't available right now." }
        searching = false
    }

    fun submit(text: String, fromClipboard: Boolean = false) {
        keyboard?.hide()
        val m = Extract.mint(text)
        val q = text.trim().removePrefix("$").trim()
        when {
            m != null -> { hint = null; input = ""; onOpen(m) }
            fromClipboard -> hint = NO_ADDRESS_IN_CLIPBOARD
            q.length < 2 -> hint = "Paste a Solana token address or link, or type a token name like BONK."
            // A name: open the top search result.
            else -> scope.launch {
                val list = if (resultsFor == q && results != null) results!! else {
                    searching = true
                    val res = attempt { Api.search(q) }
                    searching = false
                    res.onFailure { hint = it.message ?: "Search isn't available right now." }
                    res.getOrNull()?.results?.also { results = it; resultsFor = q } ?: return@launch
                }
                val top = list.firstOrNull()
                if (top == null) hint = "No Solana token found for \"$q\"."
                else { hint = null; input = ""; onOpen(top.mint) }
            }
        }
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Check before you buy", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.Info, "Help and info") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Crypto safety basics") },
                            leadingIcon = { Icon(Icons.Filled.School, null) },
                            onClick = { menu = false; onLearn() },
                        )
                        DropdownMenuItem(
                            text = { Text("How Tailcheck decides") },
                            leadingIcon = { Icon(Icons.Filled.Info, null) },
                            onClick = { menu = false; onAbout() },
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Caption("Scan a token's QR code, paste its address (its unique ID) or a link, or share a link to Tailcheck from any app. You get a plain-language risk verdict in seconds.")
            if (showBeginner) {
                Spacer(Modifier.height(10.dp))
                BeginnerCard(onLearn)
            }
            Spacer(Modifier.height(14.dp))
            Button(onClick = onScan, modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(16.dp)) {
                Icon(Icons.Filled.QrCodeScanner, null)
                Spacer(Modifier.width(10.dp))
                Text("Scan a QR code", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = input,
                onValueChange = { input = it; hint = null },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("Address, link, or a name like BONK", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    IconButton(onClick = {
                        val clip = ctx.getSystemService(ClipboardManager::class.java).primaryClip
                        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                        if (text.isBlank()) hint = "Your clipboard is empty." else submit(text, fromClipboard = true)
                    }) { Icon(Icons.Filled.ContentPaste, "Paste and check") }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit(input) }),
                shape = RoundedCornerShape(16.dp),
            )
            hint?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
            if (isQuery) {
                Spacer(Modifier.height(8.dp))
                val shown = results.takeIf { resultsFor == query }
                when {
                    searching && shown == null -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Caption("Searching Solana tokens for \"$query\"…")
                    }
                    searchError != null -> Caption(searchError!!)
                    shown != null && shown.isEmpty() -> Caption("No Solana token found for \"$query\". Try its short name (like BONK), or paste its address.")
                    shown != null -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        shown.forEach { res -> SearchRow(res, shown) { keyboard?.hide(); input = ""; onOpen(res.mint) } }
                        Caption("Search results: CoinGecko. Tap one to run the full check.", Modifier.padding(top = 2.dp))
                    }
                }
            }
            if (input.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(onClick = { submit(input) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (isQuery) "Check the top result" else "Check token")
                }
            }
            rulesOpen?.let { open ->
                Spacer(Modifier.height(10.dp))
                ScamRulesCard(open) {
                    rulesOpen = !open
                    scope.launch { store.setRulesOpen(!open) }
                }
            }
            Spacer(Modifier.height(10.dp))
            MoreWaysCard(onWatchlist)
            Spacer(Modifier.height(4.dp))
            if (recents.isEmpty()) {
                SectionTitle("Try one")
                SAMPLES.forEach { (label, mint) -> SampleRow(label) { onOpen(mint) } }
            } else {
                SectionTitle("Recent checks") {
                    TextButton(onClick = { scope.launch { store.clearRecents() } }) { Text("Clear") }
                }
            }
        }
        items(recents, key = { it.mint }) { RecentRow(it) { onOpen(it.mint) } }
        // The examples stay reachable once there are recent checks, as a compact row.
        if (recents.isNotEmpty()) item {
            Text("Try one", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SAMPLES.forEach { (label, mint) ->
                    SuggestionChip(onClick = { onOpen(mint) }, label = { Text(label.substringBefore(" · "), maxLines = 1) })
                }
            }
        }
        item { AttributionLine(null) }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun SearchRow(r: SearchResult, all: List<SearchResult>, onClick: () -> Unit) {
    SectionCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TokenAvatar(r.imageUrl, r.symbol, 36.dp, mint = r.mint)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(r.symbol?.let { "$" + it } ?: Extract.short(r.mint), fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(6.dp))
                    Text(r.name.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                }
                Spacer(Modifier.height(4.dp))
                val other = differentFrom(r, all)
                when {
                    r.copycat -> {
                        // Name the real one as CoinGecko spells it.
                        val real = all.firstOrNull { it.listed && !it.copycat && it.symbol.equals(r.symbol, ignoreCase = true) }?.symbol ?: r.symbol
                        TagChip("Copycat — not the listed $" + (real ?: "token"), riskColor("high"))
                    }
                    // A separate listed coin with a similar name (BONK2.0 next to BONK): neutral, not a copycat.
                    other != null -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TagChip("Different token from $$other", riskColor(null), Modifier.weight(1f, fill = false))
                        TagChip("Listed on CoinGecko", riskColor("low"), Modifier.weight(1f, fill = false))
                    }
                    r.listed -> TagChip("Listed on CoinGecko", riskColor("low"))
                    else -> TagChip("Not listed on CoinGecko", riskColor(null))
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Caption("Liquidity")
                Text(Fmt.value(r.liquidityUsd), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * The top listed result's symbol when [r] is a different listed coin whose symbol contains it
 * (BONK2.0 next to BONK) or whose name does; null otherwise. Copycats get their own red chip.
 */
fun differentFrom(r: SearchResult, all: List<SearchResult>): String? {
    if (!r.listed || r.copycat) return null
    val top = all.firstOrNull { it.listed && !it.copycat } ?: return null
    val sym = top.symbol?.takeIf { it.isNotBlank() } ?: return null
    if (top.mint == r.mint) return null
    val own = r.symbol.orEmpty()
    if (own.equals(sym, ignoreCase = true)) return null
    return sym.takeIf { own.contains(sym, ignoreCase = true) || r.name.orEmpty().contains(sym, ignoreCase = true) }
}

/** The three habits that avoid most scams, each with the glossary term that explains it. */
val SCAM_RULES = listOf(
    "Check the exact address — copycats copy names and logos." to "copycat",
    "Make sure you can sell before you buy." to "exit",
    "Never share your recovery phrase or sign something you don't understand." to "seed",
)

/** "3 rules to avoid scams": a compact card that stays on the Check tab; [open] is remembered. */
@Composable
private fun ScamRulesCard(open: Boolean, onToggle: () -> Unit) {
    SectionCard {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .clickable(onClickLabel = if (open) "Hide the rules" else "Show the rules", onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Shield, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text("3 rules to avoid scams", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f))
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(top = 4.dp)) {
                SCAM_RULES.forEachIndexed { i, (rule, term) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(20.dp))
                        Text(rule, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        ExplainButton(term)
                    }
                }
            }
        }
    }
}

const val NO_ADDRESS_IN_CLIPBOARD ="Your clipboard doesn't contain a Solana token address."

/** A hint for the Check tab from outside it (the "paste" shortcut or link). */
object CheckRequest {
    val hint = mutableStateOf<String?>(null)
    /** A name or ticker to search for (shared text with no address in it). */
    val query = mutableStateOf<String?>(null)
}

private val TICKER = Regex("""\$([A-Za-z][A-Za-z0-9]{1,14})\b""")
private val SPACES = Regex("""\s+""")

/** "$BONK", "bonk" or "Seeker token" from shared text with no address: a name to search for, or null. */
fun searchTermIn(text: String?): String? {
    val t = text?.trim().orEmpty()
    if (t.isEmpty()) return null
    TICKER.find(t)?.let { return it.groupValues[1] }
    if (t.contains('/') || t.length !in 2..30 || t.split(SPACES).size > 3) return null
    return t
}

private val SAMPLES = listOf(
    "BONK · a well-known meme coin" to "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263",
    "JUP · Jupiter's token" to "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN",
    "SKR · Seeker's token" to "SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3",
    "A copycat SKR · same ticker, not Seeker's token" to "2Q1vCwW9hN2bcC8a8d4qhZgMyegMgZHPm2E6ivQpeyo2",
    "A copycat BONK · same name, different token" to "BonkUg9t46HnxF4erZzmnB4Ae6oEcDS4V66zqUoUhwWY",
)

/** Share, text selection, the Quick Settings tile and the widget: the ways to check without opening the app. */
@Composable
private fun MoreWaysCard(onWatchlist: () -> Unit) {
    val ctx = LocalContext.current
    val store = TailcheckApp.instance.store
    val scope = rememberCoroutineScope()
    val tileAdded by store.tileAdded.collectAsState(initial = false)
    SectionCard {
        Text("More ways to check", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        WayRow(Icons.Filled.Share, "Share from any app", "In X, Telegram, Phantom or your browser, tap Share and pick Tailcheck.")
        WayRow(Icons.Filled.TextFields, "Select any text", "Long-press any address, tap ⋮ in the menu that appears, then Check with Tailcheck.")
        if (Build.VERSION.SDK_INT >= 33) {
            WayRow(Icons.Filled.QrCodeScanner, "Quick button in your settings panel", "Swipe down from the top of the screen to open the scanner.") {
                if (tileAdded) TextButton(onClick = {}, enabled = false) { Text("Added ✓") }
                else TextButton(onClick = { requestAddTile(ctx) { scope.launch { store.setTileAdded() } } }) { Text("Add") }
            }
        } else {
            WayRow(Icons.Filled.QrCodeScanner, "Quick button in your settings panel", "Swipe down from the top of the screen, tap the pencil (edit) and add 'Check token'.")
        }
        // The "Add widget" button lives on the Watchlist tab, next to the tokens it shows.
        WayRow(Icons.Filled.Widgets, "Home-screen widget", "See your watched tokens at a glance.") {
            TextButton(onClick = onWatchlist) { Text("Set up") }
        }
    }
}

@Composable
private fun WayRow(icon: ImageVector, title: String, body: String, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Caption(body)
        }
        action?.invoke()
    }
}

private fun requestAddTile(ctx: Context, onAdded: () -> Unit) {
    if (Build.VERSION.SDK_INT < 33) return
    val sbm = ctx.getSystemService(StatusBarManager::class.java) ?: return
    runCatching {
        sbm.requestAddTileService(
            ComponentName(ctx, ScanTileService::class.java),
            "Check token",
            TileIcon.createWithResource(ctx, R.drawable.ic_stat_tailcheck),
            ContextCompat.getMainExecutor(ctx),
        ) { result ->
            when (result) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> {
                    onAdded(); toast(ctx, "Added. Swipe down from the top of the screen and tap \"Check token\".")
                }
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> {
                    onAdded(); toast(ctx, "The \"Check token\" button is already in your settings panel.")
                }
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> Unit
                else -> toast(ctx, "Couldn't add the button. Edit your settings panel to add 'Check token'.")
            }
        }
    }.onFailure { toast(ctx, "Couldn't add the button. Edit your settings panel to add 'Check token'.") }
}

@Composable
private fun SampleRow(label: String, onClick: () -> Unit) {
    SectionCard(onClick = onClick) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun RecentRow(c: RecentCheck, onClick: () -> Unit) {
    SectionCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TokenAvatar(c.imageUrl, c.symbol, 38.dp, mint = c.mint)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(c.symbol?.let { "$$it" } ?: Extract.short(c.mint), fontWeight = FontWeight.SemiBold)
                val young = c.young && c.level == "low"
                Caption((if (young) YOUNG_SUBLINE else headlineDetail(c.headline) ?: (c.name ?: "")), maxLines = 2)
            }
            Column(horizontalAlignment = Alignment.End) {
                RiskPill(c.level, young = c.young)
                Spacer(Modifier.height(4.dp))
                Caption(Fmt.ago(c.at))
            }
        }
    }
}
