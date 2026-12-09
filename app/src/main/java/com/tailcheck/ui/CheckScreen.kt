package com.tailcheck.ui

import android.content.ClipboardManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.tailcheck.TailcheckApp
import com.tailcheck.data.Extract
import com.tailcheck.data.RecentCheck
import kotlinx.coroutines.launch

@Composable
fun CheckScreen(onOpen: (String) -> Unit, onScan: () -> Unit, onAbout: () -> Unit = {}) {
    val ctx = LocalContext.current
    val store = TailcheckApp.instance.store
    val scope = rememberCoroutineScope()
    val recents by store.recents.collectAsState(initial = emptyList())
    var input by rememberSaveable { mutableStateOf("") }
    var hint by rememberSaveable { mutableStateOf<String?>(null) }

    fun submit(text: String) {
        val m = Extract.mint(text)
        if (m == null) hint = "Paste a Solana token address or a pump.fun / DexScreener / Birdeye link."
        else { hint = null; input = ""; onOpen(m) }
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Check before you buy", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = onAbout) { Icon(Icons.Filled.Info, "How Tailcheck decides") }
            }
            Spacer(Modifier.height(4.dp))
            Caption("Scan a token's QR code, paste its address or a link, or share a link to Tailcheck from any app. You get a plain-language risk verdict in seconds.")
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
                placeholder = { Text("Token address or link") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    IconButton(onClick = {
                        val clip = ctx.getSystemService(ClipboardManager::class.java).primaryClip
                        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                        if (text.isBlank()) hint = "Your clipboard is empty." else submit(text)
                    }) { Icon(Icons.Filled.ContentPaste, "Paste and check") }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit(input) }),
                shape = RoundedCornerShape(16.dp),
            )
            hint?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
            if (input.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(onClick = { submit(input) }, modifier = Modifier.fillMaxWidth()) { Text("Check token") }
            }
            Spacer(Modifier.height(10.dp))
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Share, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Tip: in Phantom, X, Telegram or your browser, tap Share and pick Tailcheck to check a token without copying anything.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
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
        item { Spacer(Modifier.height(16.dp)) }
    }
}

private val SAMPLES = listOf(
    "BONK · a well-known meme coin" to "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263",
    "JUP · Jupiter's token" to "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN",
    "SKR · Seeker's token" to "SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3",
)

@Composable
private fun SampleRow(label: String, onClick: () -> Unit) {
    SectionCard(Modifier.clickable(onClick = onClick)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun RecentRow(c: RecentCheck, onClick: () -> Unit) {
    SectionCard(Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TokenAvatar(c.imageUrl, c.symbol, 38.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(c.symbol?.let { "$$it" } ?: Extract.short(c.mint), fontWeight = FontWeight.SemiBold)
                Caption(c.headline?.takeIf { it.isNotBlank() } ?: (c.name ?: ""))
            }
            Column(horizontalAlignment = Alignment.End) {
                RiskPill(c.level)
                Spacer(Modifier.height(4.dp))
                Caption(Fmt.ago(c.at))
            }
        }
    }
}
