package com.tailcheck.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Token
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tailcheck.TailcheckApp
import kotlinx.coroutines.launch

/** Opens the plain-English explanation of a glossary term (see [ExplainHost]). No-op outside one. */
val LocalExplain = staticCompositionLocalOf<(String) -> Unit> { {} }

/**
 * Provides [LocalExplain] to [content] and shows the chosen term in a bottom sheet, with a link to
 * the full guide ([onSeeAll]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExplainHost(onSeeAll: () -> Unit, content: @Composable () -> Unit) {
    var key by rememberSaveable { mutableStateOf<String?>(null) }
    val open = remember { { k: String -> key = k } }
    CompositionLocalProvider(LocalExplain provides open) { content() }
    val term = key?.let { Glossary.get(it) } ?: return
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close = { then: () -> Unit ->
        scope.launch { state.hide() }.invokeOnCompletion { key = null; then() }
        Unit
    }
    ModalBottomSheet(
        onDismissRequest = { key = null },
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 16.dp)) {
            Text(term.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(10.dp))
            Text(term.body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { close(onSeeAll) }) { Text("See all terms") }
                Spacer(Modifier.weight(1f))
                Button(onClick = { close {} }) { Text("Got it") }
            }
        }
    }
}

/** A small "?" that explains a glossary term. Announced as "Explain <term>". */
@Composable
fun ExplainButton(termKey: String, modifier: Modifier = Modifier) {
    val term = Glossary.get(termKey) ?: return
    val explain = LocalExplain.current
    IconButton(onClick = { explain(termKey) }, modifier = modifier) {
        Icon(
            Icons.AutoMirrored.Outlined.HelpOutline, "Explain ${term.title}",
            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp),
        )
    }
}

private data class Lesson(val icon: ImageVector, val title: String, val body: String, val example: String)

private val LESSONS = listOf(
    Lesson(
        Icons.Filled.Token, "What a token is",
        "A token is a digital coin on a blockchain like Solana. Anyone can create one in seconds, for free, with any name and logo. Most new ones lose almost all their value.",
        "Thousands of new tokens launch every day. Only a handful are still being traded a week later.",
    ),
    Lesson(
        Icons.Filled.ContentCopy, "Copycats",
        "Scammers put a famous token's name and logo on a brand-new token. It looks the same in apps, but it's a different token: buying it doesn't get you the real one. Always check. Tailcheck flags copycats.",
        "There are many tokens called BONK. Only one is the real BONK; Tailcheck shows \"Not the real \$BONK\" on the others.",
    ),
    Lesson(
        Icons.AutoMirrored.Filled.Logout, "Can you get out?",
        "Buying is easy; selling is where people get stuck. If there's little money available to buy your tokens back (low liquidity), your own sale pushes the price down. Look at the Exit check card before you buy.",
        "With 10% price impact, selling \$100 of a token gets you back about \$90.",
    ),
    Lesson(
        Icons.Filled.Key, "Your recovery phrase",
        "The 12 or 24 secret words of your wallet control all your money. Never type them into a website, a chat or an app. No real app, support agent or giveaway will ever ask for them, and Tailcheck never will.",
        "\"Support\" messaging you on Telegram for your phrase to fix a problem is always a scam.",
    ),
    Lesson(
        Icons.Filled.VerifiedUser, "Sign-in vs paying",
        "Signing in only proves a wallet is yours: it's free and moves nothing. A transaction moves funds and costs a small fee. Your wallet app shows which one it is, so read it before you tap Approve.",
        "Connecting to Tailcheck is a free sign-in. Cleaning up your wallet is a transaction you approve yourself.",
    ),
    Lesson(
        Icons.Filled.Shield, "How Tailcheck helps",
        "Check a token before you buy and get a plain-language verdict from public data. Watch the ones you care about, and Tailcheck alerts you when the price swings, money is pulled out or new red flags appear. It's information, not advice.",
        "Scan or paste a token → read the verdict → tap \"Watch & alert\".",
    ),
)

/** "Crypto safety basics": six short cards, then every glossary term. [startAtTerms] jumps to the terms. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LearnScreen(onBack: () -> Unit, startAtTerms: Boolean = false) {
    val store = TailcheckApp.instance.store
    LaunchedEffect(Unit) { store.setLearnSeen() }
    val pager = rememberPagerState(pageCount = { LESSONS.size })
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState(initialFirstVisibleItemIndex = if (startAtTerms) TERMS_INDEX else 0)
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text("Crypto safety basics", fontWeight = FontWeight.SemiBold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize().padding(horizontal = 16.dp),
            state = list,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Caption("Six things to know before you buy any crypto token. About two minutes; swipe through.")
            }
            item {
                HorizontalPager(state = pager, pageSpacing = 12.dp, modifier = Modifier.fillMaxWidth()) { page ->
                    LessonCard(page, LESSONS[page])
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                        enabled = pager.currentPage > 0,
                    ) { Text("Back") }
                    Row(
                        Modifier.weight(1f).semantics { contentDescription = "Card ${pager.currentPage + 1} of ${LESSONS.size}" },
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        repeat(LESSONS.size) { i ->
                            val on = i == pager.currentPage
                            Box(
                                Modifier.padding(horizontal = 4.dp).size(if (on) 10.dp else 8.dp).clip(CircleShape)
                                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                            )
                        }
                    }
                    if (pager.currentPage < LESSONS.size - 1) {
                        TextButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }) { Text("Next") }
                    } else {
                        TextButton(onClick = onBack) { Text("Done") }
                    }
                }
            }
            item {
                SectionTitle("All terms")
                Caption("Tap a word to see what it means.")
            }
            items(Glossary.terms, key = { it.key }) { t ->
                val expanded = open == t.key
                SectionCard(onClick = { open = if (expanded) null else t.key }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Icon(
                            if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            if (expanded) "Hide" else "Show",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    AnimatedVisibility(expanded) {
                        Text(t.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
            item {
                OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) { Text("Start checking tokens") }
                Caption("Tailcheck gives information, not financial advice.", Modifier.fillMaxWidth().padding(vertical = 12.dp))
            }
        }
    }
}

/** LazyColumn index of the "All terms" header: intro, pager, dots, header. */
private const val TERMS_INDEX = 3

@Composable
private fun LessonCard(page: Int, l: Lesson) {
    SectionCard(Modifier.heightIn(min = 320.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) { Icon(l.icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp)) }
            Spacer(Modifier.width(12.dp))
            Text("${page + 1} / ${LESSONS.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(14.dp))
        Text(l.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(8.dp))
        Text(l.body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(14.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text("Example", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(2.dp))
            Text(l.example, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Compact "New to crypto? Start here" entry for the Check screen. */
@Composable
fun BeginnerCard(onOpen: () -> Unit) {
    SectionCard(onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Shield, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("New to crypto? Start here", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Caption("Six short cards on how to avoid the most common traps.")
            }
            TextButton(onClick = onOpen) { Text("2 min") }
        }
    }
}
