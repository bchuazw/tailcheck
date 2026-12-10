package com.tailcheck

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogs
import com.tailcheck.data.Extract
import com.tailcheck.ui.AboutScreen
import com.tailcheck.ui.Caption
import com.tailcheck.ui.CheckRequest
import com.tailcheck.ui.CheckScreen
import com.tailcheck.ui.ExplainHost
import com.tailcheck.ui.LearnScreen
import com.tailcheck.ui.NO_ADDRESS_IN_CLIPBOARD
import com.tailcheck.ui.RadarScreen
import com.tailcheck.ui.ScanScreen
import com.tailcheck.ui.TokenScreen
import com.tailcheck.ui.WalletLookupRequest
import com.tailcheck.ui.WalletScreen
import com.tailcheck.ui.WatchScreen
import com.tailcheck.ui.theme.TailcheckTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** A token or tab requested by a share, a notification, the widget or a deep link. */
    private val pending = mutableStateOf<String?>(null)

    /** A "paste" link or shortcut is waiting: Android 10+ only lets a focused app read the clipboard. */
    private var pendingPaste = false

    /** The pending target came from outside the app (see [handle]). */
    private var pendingExternal = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // On recreation (rotation, process restore) the launch intent was already handled.
        if (savedInstanceState == null) handle(intent, launch = true)
        val app = application as TailcheckApp
        setContent {
            TailcheckTheme {
                // null until DataStore answers, so neither screen flashes and no pending link is used up early.
                val onboarded by app.store.onboarded.collectAsState(initial = null)
                val scope = rememberCoroutineScope()
                when (onboarded) {
                    null -> Unit
                    false -> Onboarding(
                        onDone = { scope.launch { app.store.setOnboarded() } },
                        // The guide opens over the Check tab, so back from it lands there.
                        onLearn = { pending.value = "learn"; scope.launch { app.store.setOnboarded() } },
                    )
                    true -> AppRoot(pending.value, external = { pendingExternal }, onLeave = { finish() }) { pending.value = null }
                }
                SeekerConnectDialogs(app.wallet.dialogs)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && pendingPaste) resolvePaste()
    }

    private fun resolvePaste() {
        pendingPaste = false
        val clip = getSystemService(android.content.ClipboardManager::class.java)?.primaryClip
        val mint = Extract.mint(clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString())
        // No address: land on Check with a hint rather than a token screen that can only fail.
        if (mint == null) CheckRequest.hint.value = NO_ADDRESS_IN_CLIPBOARD
        pending.value = mint?.let { "token/$it" } ?: "check"
    }

    private fun handle(intent: Intent?, launch: Boolean = false) {
        intent ?: return
        // Shared or selected text always comes from another app; a link, notification or widget tap
        // only when it is what started Tailcheck. Back from that token screen then returns there.
        pendingExternal = intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_PROCESS_TEXT ||
            (launch && intent.action == Intent.ACTION_VIEW)
        val target = when (intent.action) {
            Intent.ACTION_SEND -> Extract.mint(intent.getStringExtra(Intent.EXTRA_TEXT))?.let { "token/$it" }
            Intent.ACTION_PROCESS_TEXT -> Extract.mint(intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString())?.let { "token/$it" }
            Intent.ACTION_VIEW -> intent.data?.let { uri ->
                when (uri.host) {
                    "token" -> uri.lastPathSegment?.takeIf { Extract.isAddress(it) }?.let { "token/$it" }
                    "watch" -> "watch"
                    "radar" -> "radar"
                    "check" -> "check"
                    "wallet" -> uri.lastPathSegment?.takeIf { Extract.isAddress(it) }?.let { "wallet/$it" } ?: "wallet"
                    "scan" -> "scan"
                    "paste" -> {
                        pendingPaste = true
                        if (hasWindowFocus()) resolvePaste()
                        return
                    }
                    else -> Extract.mint(uri.toString())?.let { "token/$it" }
                }
            }
            else -> null
        }
        if (target != null) pending.value = target
        else if (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_PROCESS_TEXT) {
            val shared = intent.getStringExtra(Intent.EXTRA_TEXT) ?: intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            val term = com.tailcheck.ui.searchTermIn(shared)
            if (term != null) {
                // No address, but a ticker or name ("$BONK"): search for it on the Check tab.
                com.tailcheck.ui.CheckRequest.query.value = term
                pending.value = "check"
            } else {
                android.widget.Toast.makeText(this, "No Solana token address found in what you shared.", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("check", "Check", Icons.Filled.Shield),
    Tab("radar", "Radar", Icons.Filled.Radar),
    Tab("watch", "Watchlist", Icons.Filled.Visibility),
    Tab("wallet", "Wallet", Icons.Filled.AccountBalanceWallet),
)

@Composable
private fun AppRoot(pending: String?, external: () -> Boolean, onLeave: () -> Unit, consumed: () -> Unit) {
    val nav = rememberNavController()
    // Back-stack id of a token screen opened from another app: back from it returns to that app.
    var externalEntry by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(pending) {
        if (pending != null) {
            when {
                pending.startsWith("token/") || pending == "scan" -> {
                    // Opened over a clean Check tab, never on top of another tab's screens.
                    nav.navigate(pending) { popUpTo(nav.graph.findStartDestination().id); launchSingleTop = true }
                    externalEntry = if (pending.startsWith("token/") && external()) nav.currentBackStackEntry?.id else null
                }
                pending.startsWith("wallet/") -> {
                    WalletLookupRequest.address.value = pending.removePrefix("wallet/")
                    go(nav, "wallet")
                }
                pending == "learn" -> nav.navigate("learn") { popUpTo(nav.graph.findStartDestination().id); launchSingleTop = true }
                else -> go(nav, pending)
            }
            consumed()
        }
    }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val leaveApp = externalEntry != null && entry?.id == externalEntry
    ExplainHost(onSeeAll = { nav.navigate("learn/terms") { launchSingleTop = true } }) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (tabs.any { it.route == route }) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    tabs.forEach { t ->
                        NavigationBarItem(
                            selected = route == t.route, onClick = { go(nav, t.route) },
                            icon = { Icon(t.icon, null) }, label = { Text(t.label) },
                        )
                    }
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad)) {
            val open: (String) -> Unit = { m -> nav.navigate("token/$m") }
            NavHost(nav, startDestination = "check") {
                val learn = { nav.navigate("learn") { launchSingleTop = true } }
                composable("check") {
                    CheckScreen(onOpen = open, onScan = { nav.navigate("scan") }, onAbout = { nav.navigate("about") }, onWatchlist = { go(nav, "watch") },
                        onLearn = learn)
                }
                composable("about") { AboutScreen(onBack = { nav.popBackStack() }, onLearn = learn) }
                composable("learn") { LearnScreen(onBack = { if (!nav.popBackStack()) go(nav, "check") }) }
                composable("learn/terms") { LearnScreen(onBack = { if (!nav.popBackStack()) go(nav, "check") }, startAtTerms = true) }
                composable("radar") { RadarScreen(onOpen = open) }
                composable("watch") { WatchScreen(onOpen = open) }
                composable("wallet") { WalletScreen(onOpen = open) }
                composable("scan") {
                    ScanScreen(onFound = { m -> nav.navigate("token/$m") { popUpTo("scan") { inclusive = true } } }, onBack = { nav.popBackStack() })
                }
                composable("token/{mint}") { e ->
                    TokenScreen(
                        e.arguments?.getString("mint").orEmpty(),
                        onBack = {
                            if (e.id == externalEntry) { externalEntry = null; onLeave() }
                            else if (!nav.popBackStack()) go(nav, "check")
                        },
                        onAbout = { nav.navigate("about") },
                        onLookupWallet = { a -> WalletLookupRequest.address.value = a; go(nav, "wallet") },
                        onOpenToken = open,
                    )
                }
            }
            // After NavHost, so it takes precedence over the NavHost's own back handling.
            BackHandler(enabled = leaveApp) { externalEntry = null; onLeave() }
        }
    }
    }
}

/**
 * Shows a tab's root screen. No saved per-tab stacks: those brought back stale screens (a token
 * error or another tab) when a link had pushed screens onto the Check tab.
 */
private fun go(nav: NavHostController, route: String) {
    if (nav.currentDestination?.route == route) {
        nav.popBackStack(route, inclusive = false)
        return
    }
    nav.navigate(route) {
        popUpTo(nav.graph.findStartDestination().id) { inclusive = false }
        launchSingleTop = true
    }
}

@Composable
private fun Onboarding(onDone: () -> Unit, onLearn: () -> Unit) {
    // Centered when it fits; scrolls with large font sizes or small screens.
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding(), contentAlignment = Alignment.Center) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Shield, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text("Tailcheck", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        Text("Know what you're buying on Solana.", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(28.dp))
        Feature(Icons.Filled.QrCodeScanner, "Check any coin before you buy", "Paste it, scan it or share it from any app. You get a plain-language answer in seconds.")
        Feature(Icons.Filled.NotificationsActive, "Alerts for coins you own", "Get warned if something bad happens to a coin you own.")
        Feature(Icons.Filled.Radar, "What's new, minus the junk", "See what's new without the scams: risky coins are hidden for you.")
        Feature(Icons.Filled.CleaningServices, "Clean up your wallet", "Make your wallet safer and get back small leftover fees.")
        Feature(Icons.Filled.Widgets, "Shortcuts", "A home-screen widget and a quick button in your phone's settings panel.")
        Spacer(Modifier.height(28.dp))
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(16.dp)) {
            Text("Get started", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onLearn, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp)) {
            Text("New to crypto? 2-minute basics")
        }
        Spacer(Modifier.height(10.dp))
        Caption("Market data by CoinGecko. Tailcheck gives information, not financial advice.", Modifier.fillMaxWidth())
    }
    }
}

@Composable
private fun Feature(icon: ImageVector, title: String, body: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
            Caption(body)
        }
    }
}
