package com.tailcheck.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/**
 * Devnet wallet reads straight from the phone. Solana's public devnet RPC refuses requests from cloud
 * servers (including the Tailcheck proxy) but answers phones, so the devnet test mode lists token
 * accounts here and only asks the proxy to build the clean-up transactions.
 */
object DevnetRpc {
    private const val URL = "https://api.devnet.solana.com"
    private const val TOKEN = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"
    private const val TOKEN_2022 = "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb"
    private const val RENT_SOL = 0.00203928

    private val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

    private suspend fun call(method: String, params: JsonArray): JsonObject = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("jsonrpc", "2.0"); put("id", 1); put("method", method); put("params", params)
        }.toString()
        var attempt = 0
        while (true) {
            try {
                return@withContext client.newCall(Request.Builder().url(URL).post(body.toRequestBody("application/json".toMediaType())).build()).execute().use { r ->
                    val text = r.body?.string().orEmpty()
                    if (!r.isSuccessful) throw ApiException(r.code, "Devnet is busy right now. Try again in a moment.")
                    val o = Api.json.parseToJsonElement(text).jsonObject
                    o["error"]?.let { throw ApiException(502, "Devnet error: " + (it.jsonObject["message"]?.jsonPrimitive?.content ?: "unknown")) }
                    o
                }
            } catch (e: IOException) {
                // Same as Api.call: a screen that left cancels the call, which is not a connection problem.
                ensureActive()
                if (e is InterruptedIOException && e !is SocketTimeoutException && e.message != "timeout") throw CancellationException("Request cancelled")
                // Back from the wallet app the pooled connection is often stale: drop it and retry first.
                if (attempt++ < 2) {
                    client.connectionPool.evictAll()
                    delay(400L * attempt)
                    continue
                }
                throw ApiException(0, "No connection. Check your internet and try again.")
            }
        }
        @Suppress("UNREACHABLE_CODE") JsonObject(emptyMap())
    }

    /**
     * The finalized blockhash and the jsonParsed token accounts, read from devnet by the phone, so the
     * proxy can build the clean-up transaction without calling devnet itself (it is blocked there).
     */
    suspend fun snapshot(accounts: List<String>): JsonObject {
        val bh = call("getLatestBlockhash", buildJsonArray { add(buildJsonObject { put("commitment", "finalized") }) })["result"]!!
            .jsonObject["value"]!!.jsonObject
        val accs = call("getMultipleAccounts", buildJsonArray {
            add(buildJsonArray { accounts.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
            add(buildJsonObject { put("encoding", "jsonParsed"); put("commitment", "confirmed") })
        })["result"]!!.jsonObject["value"]!!.jsonArray
        return buildJsonObject {
            put("blockhash", bh["blockhash"]!!.jsonPrimitive.content)
            put("lastValidBlockHeight", bh["lastValidBlockHeight"]!!.jsonPrimitive.longOrNull ?: 0L)
            put("accounts", buildJsonObject { accounts.zip(accs).forEach { (a, v) -> put(a, v) } })
        }
    }

    suspend fun wallet(owner: String): WalletReport {
        val lamports = call("getBalance", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(owner)) })["result"]!!
            .jsonObject["value"]!!.jsonPrimitive.longOrNull ?: 0L
        val tokens = mutableListOf<WalletToken>()
        val empty = mutableListOf<EmptyAccount>()
        val dust = mutableListOf<DustAccount>()
        for ((program, label) in listOf(TOKEN to "token", TOKEN_2022 to "token2022")) {
            val params = buildJsonArray {
                add(kotlinx.serialization.json.JsonPrimitive(owner))
                add(buildJsonObject { put("programId", program) })
                add(buildJsonObject { put("encoding", "jsonParsed") })
            }
            val list = call("getTokenAccountsByOwner", params)["result"]!!.jsonObject["value"]!!.jsonArray
            for (item in list) {
                val o = item.jsonObject
                val account = o["pubkey"]!!.jsonPrimitive.content
                val lamportsHeld = o["account"]!!.jsonObject["lamports"]?.jsonPrimitive?.longOrNull
                val info = o["account"]!!.jsonObject["data"]!!.jsonObject["parsed"]!!.jsonObject["info"]!!.jsonObject
                val mint = info["mint"]!!.jsonPrimitive.content
                val amt = info["tokenAmount"]!!.jsonObject
                val raw = amt["amount"]!!.jsonPrimitive.content
                val ui = amt["uiAmount"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val decimals = amt["decimals"]?.jsonPrimitive?.intOrNull
                if (raw == "0") {
                    empty += EmptyAccount(account, mint, label, lamportsHeld)
                } else {
                    // Devnet tokens have no market, so every balance is a test "dust" balance.
                    tokens += WalletToken(mint, account, label, raw, ui, decimals, symbol = "TEST", name = "Devnet test token", level = "unknown")
                    dust += DustAccount(account, mint, label, ui, 0.0, lamportsHeld)
                }
            }
        }
        return WalletReport(
            owner = owner, cluster = "devnet", sol = lamports / 1e9, tokens = tokens, emptyAccounts = empty,
            dustAccounts = dust, totalUsd = null, reclaimableSol = (empty.sumOf { it.lamports ?: (RENT_SOL * 1e9).toLong() } + dust.sumOf { it.lamports ?: (RENT_SOL * 1e9).toLong() }) / 1e9,
            attribution = Attribution(text = "Devnet test mode: balances read from Solana devnet", url = "https://solana.com/docs/core/clusters"),
        )
    }
}
