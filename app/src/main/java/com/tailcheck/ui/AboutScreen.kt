package com.tailcheck.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tailcheck.BuildConfig

private data class Rule(val severity: String, val title: String, val detail: String)

// Titles match the reason titles the backend returns (backend/src/verdict.ts), so a verdict can be looked up here.
private val RULES = listOf(
    Rule("bad", "You may not be able to sell", "CoinGecko's honeypot check flags the token. Always high risk."),
    Rule("bad", "Creator can print more tokens", "The creator can still create new tokens (\"mint authority\"). For established projects (listed, verified, long history) it shows as the warning \"Issuer can create more tokens\" instead."),
    Rule("bad", "Creator can freeze your tokens", "The creator can still freeze holders' tokens (\"freeze authority\"). For established projects it shows as the warning \"Issuer can freeze accounts\" instead."),
    Rule("bad", "Almost no liquidity", "Under \$5,000 available to buy your tokens back. Under \$50,000 is the warning \"Low liquidity\"."),
    Rule("bad", "Brand-new token", "Trading started under 6 hours ago. Under a day is \"Very young token\" and under 3 days \"Young token\" (warnings)."),
    Rule("warn", "Fresh launchpad token", "A one-click launch (pump.fun-style) in its first week. Most lose most of their value within days."),
    Rule("bad", "A few wallets own almost everything", "Top 10 wallets hold 80% or more. 50% or more is the warning \"Supply is concentrated\"."),
    Rule("bad", "Creator holds a large stake", "The creator's wallet holds 20% or more. 5% or more is the warning \"Creator still holds tokens\"."),
    Rule("bad", "Price crashed today", "Down 50% or more in 24 hours. Down 30% is the warning \"Big price drop today\"."),
    Rule("bad", "Already up 200%+ today", "Up 1,000% or more in 24 hours is a red flag; up 200% or more is a warning. Big spikes often reverse fast."),
    Rule("warn", "More sellers than buyers, Very few holders, Holders are leaving, Hardly any trading", "Each is a warning sign with its own threshold, as are \"Valuation far above liquidity\" and \"Low CoinGecko trust score\"."),
    Rule("warn", "Some checks unavailable", "CoinGecko's token info request failed this time, so holder, creator and honeypot data are missing and the verdict can't be \"Lower risk\". Refreshing often fills the gaps. A honeypot test marked \"Not tested\" is different: that is normal for many tokens and doesn't block \"Lower risk\"."),
    Rule("good", "Good signs", "Deep liquidity, Long trading history, Ownership is spread out, Widely held, High CoinGecko trust score and Listed on CoinGecko lower the score."),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit, onLearn: () -> Unit = {}) {
    val uri = LocalUriHandler.current
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text("How Tailcheck decides", fontWeight = FontWeight.SemiBold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BeginnerCard(onLearn)
            SectionCard {
                Text("The verdict", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Caption("Every check reads live CoinGecko market data and runs the same transparent rules. Each red flag or warning adds points to a risk score from 0 to 100; good signs lower it. The token page shows each reason's points.")
                Spacer(Modifier.height(10.dp))
                LevelRow("high", "High risk", "Two or more red flags, a failed honeypot check, or a score of 60+.")
                LevelRow("caution", "Caution", "One red flag, three or more warnings, or a score of 25+.")
                LevelRow("low", "Lower risk", "No red flags found. Never \"safe\": data can't see everything.")
                LevelRow("unknown", "Not enough data", "Nobody can trade it yet, so there is nothing to judge.")
            }
            SectionCard {
                Text("What it checks", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                RULES.forEach { r ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        RiskDot(when (r.severity) { "bad" -> "high"; "warn" -> "caution"; else -> "low" }, 10.dp)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(r.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Caption(r.detail)
                        }
                    }
                }
                Caption("Revoked authorities show as good news but don't lower the score: every pump.fun token has them, so they aren't evidence of safety.")
            }
            SectionCard {
                Text("Data and privacy", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Caption("Market, pool, holder and security data: CoinGecko API (on-chain endpoints). Balances and token accounts: Solana RPC. Tailcheck calls them through its own server, so no API key lives on your phone.")
                Spacer(Modifier.height(6.dp))
                Caption("No accounts and no tracking. Your watchlist and settings stay on this phone. Wallet actions only happen after you approve them in your wallet app.")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { runCatching { uri.openUri(BuildConfig.SITE_URL) } }, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(4.dp)) { Text("Website", maxLines = 1) }
                OutlinedButton(onClick = { runCatching { uri.openUri("https://github.com/bchuazw/tailcheck") } }, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(4.dp)) { Text("Source code", maxLines = 1) }
                OutlinedButton(onClick = { runCatching { uri.openUri("https://github.com/bchuazw/tailcheck/blob/main/PRIVACY.md") } }, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(4.dp)) { Text("Privacy", maxLines = 1) }
            }
            Caption("Tailcheck ${BuildConfig.VERSION_NAME}. Information, not financial advice.", Modifier.fillMaxWidth())
            AttributionLine(null)
        }
    }
}

@Composable
private fun LevelRow(level: String, label: String, rule: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
        RiskPill(level, Modifier.width(140.dp))
        Spacer(Modifier.width(10.dp))
        Caption(rule, Modifier.weight(1f))
    }
}
