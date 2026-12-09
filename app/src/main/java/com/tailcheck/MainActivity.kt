package com.tailcheck

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogs
import com.tailcheck.data.Extract
import com.tailcheck.ui.AboutScreen
import com.tailcheck.ui.Caption
import com.tailcheck.ui.CheckScreen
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // On recreation (rotation, process restore) the launch intent was already handled.
        if (savedInstanceState == null) handle(intent)
        val app = application as TailcheckApp
        setContent {
            TailcheckTheme {
                // null until DataStore answers, so neither screen flashes and no pending link is used up early.
                val onboarded by app.store.onboarded.collectAsState(initial = null)
                val scope = rememberCoroutineScope()
                when (onboarded) {
                    null -> Unit
                    false -> Onboarding { scope.launch { app.store.setOnboarded() } }
                    true -> AppRoot(pending.value) { pending.value = null }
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
        pending.value = Extract.mint(clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString())?.let { "token/$it" } ?: "check"
    }

    private fun handle(intent: Intent?) {
        intent ?: return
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
        else if (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_PROCESS_TEXT)
            android.widget.Toast.makeText(this, "No Solana token address found in what you shared.", android.widget.Toast.LENGTH_LONG).show()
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
private fun AppRoot(pending: String?, consumed: () -> Unit) {
    val nav = rememberNavController()
    LaunchedEffect(pending) {
        if (pending != null) {
            when {
                pending.startsWith("token/") || pending == "scan" -> nav.navigate(pending) { launchSingleTop = true }
                pending.startsWith("wallet/") -> {
                    WalletLookupRequest.address.value = pending.removePrefix("wallet/")
                    nav.navigate("wallet") { popUpTo("check"); launchSingleTop = true }
                }
                else -> nav.navigate(pending) { popUpTo("check"); launchSingleTop = true }
            }
            consumed()
        }
    }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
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
                composable("check") {
                    CheckScreen(onOpen = open, onScan = { nav.navigate("scan") }, onAbout = { nav.navigate("about") }, onWatchlist = { go(nav, "watch") })
                }
                composable("about") { AboutScreen(onBack = { nav.popBackStack() }) }
                composable("radar") { RadarScreen(onOpen = open) }
                composable("watch") { WatchScreen(onOpen = open) }
                composable("wallet") { WalletScreen(onOpen = open) }
                composable("scan") {
                    ScanScreen(onFound = { m -> nav.navigate("token/$m") { popUpTo("scan") { inclusive = true } } }, onBack = { nav.popBackStack() })
                }
                composable("token/{mint}") { e ->
                    TokenScreen(
                        e.arguments?.getString("mint").orEmpty(),
                        onBack = { if (!nav.popBackStack()) go(nav, "check") },
                        onAbout = { nav.navigate("about") },
                        onLookupWallet = { a -> WalletLookupRequest.address.value = a; go(nav, "wallet") },
                    )
                }
            }
        }
    }
}

private fun go(nav: NavHostController, route: String) = nav.navigate(route) {
    popUpTo("check") { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
private fun Onboarding(onDone: () -> Unit) {
    // Centered when it fits; scrolls with large font sizes or small screens.
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding(), contentAlignment = Alignment.Center) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Shield, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text("Tailcheck", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        Text("Know what you're buying on Solana.", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(28.dp))
        Feature(Icons.Filled.QrCodeScanner, "Check any token in seconds", "Scan a QR, paste a link or share from any app. Get a plain-language risk verdict.")
        Feature(Icons.Filled.NotificationsActive, "Alerts that reach your pocket", "Watch tokens and get notified when prices swing, liquidity is pulled or minting turns back on.")
        Feature(Icons.Filled.Radar, "A radar that filters the junk", "Trending and brand-new Solana pools, already risk-checked.")
        Feature(Icons.Filled.CleaningServices, "Clean up your wallet", "Spot risky holdings and reclaim SOL locked in empty or worthless token accounts.")
        Feature(Icons.Filled.Widgets, "Shortcuts outside the app", "Add the \"Check token\" Quick Settings tile to scan from anywhere, and a home-screen widget for your watchlist.")
        Spacer(Modifier.height(28.dp))
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(16.dp)) {
            Text("Get started", style = MaterialTheme.typography.titleMedium)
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
            Text(title, fontWeight = FontWeight.SemiBold)
            Caption(body)
        }
    }
}
