package com.tailcheck.data

import java.net.URLDecoder

/**
 * Finds a Solana token address in whatever the user scanned, pasted or shared:
 * a bare address, a solana: pay URI (spl-token=...), or a link from pump.fun, DexScreener,
 * Birdeye, Solscan, Jupiter, CoinGecko/GeckoTerminal and similar sites.
 */
object Extract {
    private val base58 = Regex("[1-9A-HJ-NP-Za-km-z]{32,44}")
    private val paramKeys = listOf("spl-token", "outputMint", "inputMint", "token", "address", "mint", "buy", "sell")

    fun isAddress(s: String): Boolean = base58.matches(s.trim())

    fun mint(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val text = runCatching { URLDecoder.decode(raw.trim(), "UTF-8") }.getOrDefault(raw.trim())
        // Explicit token parameters win over any other address in the string (e.g. a pay URI's recipient).
        for (key in paramKeys) {
            Regex("[?&]$key=([1-9A-HJ-NP-Za-km-z]{32,44})").find(text)?.let { return it.groupValues[1] }
        }
        // Jupiter style "swap/SOL-<mint>".
        Regex("swap/[A-Za-z0-9]+-([1-9A-HJ-NP-Za-km-z]{32,44})").find(text)?.let { return it.groupValues[1] }
        val all = base58.findAll(text).map { it.value }.filter { it.length >= 32 }.toList()
        if (all.isEmpty()) return null
        // In URLs the token is usually the last path segment; pool links still resolve via the proxy.
        return if (text.contains("/")) all.last() else all.first()
    }

    fun short(address: String): String =
        if (address.length > 10) address.take(4) + "…" + address.takeLast(4) else address
}
