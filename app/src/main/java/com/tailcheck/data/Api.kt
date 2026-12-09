package com.tailcheck.data

import com.tailcheck.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** [code] is the proxy's machine-readable `error` field (e.g. "prices_unavailable"), when it sent one. */
class ApiException(val status: Int, override val message: String, val code: String? = null) : Exception(message)

/**
 * Like runCatching, but a cancelled coroutine (the screen left or restarted its load) stays
 * cancelled instead of turning into an error message on screen.
 */
suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

/** Talks to the Tailcheck proxy. The CoinGecko key lives only on the proxy, never in this app. */
object Api {
    val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true; isLenient = true }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .build()

    private val base = BuildConfig.API_BASE.trimEnd('/')

    private suspend fun get(path: String): String = call(Request.Builder().url(base + path).get().build())

    private suspend fun post(path: String, body: String): String = call(
        Request.Builder().url(base + path).post(body.toRequestBody("application/json".toMediaType())).build()
    )

    private suspend fun call(request: Request): String = withContext(Dispatchers.IO) {
        var attempt = 0
        while (true) {
            try {
                return@withContext client.newCall(request.newBuilder().header("Accept", "application/json").build()).execute().use { r ->
                    val text = r.body?.string().orEmpty()
                    if (!r.isSuccessful) {
                        val err = runCatching { json.decodeFromString<ApiError>(text) }.getOrNull()
                        throw ApiException(r.code, friendly(r.code, err?.message ?: err?.error), err?.error)
                    }
                    text
                }
            } catch (e: IOException) {
                // A screen that left (or restarted its load) cancels the call: that is not a connection problem.
                ensureActive()
                if (e is InterruptedIOException && e !is SocketTimeoutException && e.message != "timeout") throw CancellationException("Request cancelled")
                // Coming back from the wallet app, Android has often closed the pooled connection we try first:
                // drop stale connections and retry before telling the user anything is wrong.
                if (attempt++ < 2) {
                    client.connectionPool.evictAll()
                    delay(400L * attempt)
                    continue
                }
                throw ApiException(0, "No connection. Check your internet and try again.")
            }
        }
        @Suppress("UNREACHABLE_CODE") ""
    }

    private fun friendly(code: Int, msg: String?): String = when (code) {
        400 -> msg ?: "That doesn't look like a Solana token address."
        404 -> msg ?: "We couldn't find this token on Solana."
        429 -> "Too many checks in a short time. Try again in a minute."
        else -> msg ?: "Something went wrong (error $code). Try again."
    }

    suspend fun token(mint: String): TokenReport = json.decodeFromString(get("/v1/token/$mint"))

    /** The proxy takes at most 30 mints per call, so larger watchlists are fetched in chunks and merged. */
    suspend fun watch(mints: Collection<String>): WatchResponse {
        if (mints.isEmpty()) return WatchResponse()
        val parts = mints.distinct().chunked(30).map { chunk ->
            json.decodeFromString<WatchResponse>(get("/v1/watch?mints=" + chunk.joinToString(",")))
        }
        return WatchResponse(tokens = parts.fold(emptyMap()) { acc, p -> acc + p.tokens }, attribution = parts.first().attribution)
    }

    suspend fun radar(kind: String): RadarResponse = json.decodeFromString(get("/v1/radar?kind=$kind"))

    /** "Can I sell?": a Jupiter quote to sell [usd] worth of the token (or [amount] token units) for SOL. */
    suspend fun exit(mint: String, usd: Int = 100, amount: String? = null): ExitQuote =
        json.decodeFromString(get("/v1/exit/$mint?" + if (amount != null) "amount=" + URLEncoder.encode(amount, "UTF-8") else "usd=$usd"))

    /** Finds Solana tokens by name or ticker (2-40 characters). */
    suspend fun search(q: String): SearchResponse =
        json.decodeFromString(get("/v1/search?q=" + URLEncoder.encode(q.trim(), "UTF-8")))

    /** [fresh] asks the proxy to skip its cache, e.g. right after a clean-up changed the wallet. */
    suspend fun wallet(owner: String, cluster: String, fresh: Boolean = false): WalletReport =
        if (cluster == "devnet") DevnetRpc.wallet(owner)
        else json.decodeFromString(get("/v1/wallet/$owner?cluster=$cluster" + if (fresh) "&fresh=1" else ""))

    suspend fun buildReclaim(req: ReclaimRequest): ReclaimBuild =
        json.decodeFromString(post("/v1/reclaim/build", json.encodeToString(ReclaimRequest.serializer(), req)))

    /** Asks the proxy to check a Sign In With Solana signature. */
    suspend fun verifySiws(req: SiwsVerifyRequest): SiwsVerifyResponse =
        json.decodeFromString(post("/v1/siws/verify", json.encodeToString(SiwsVerifyRequest.serializer(), req)))
}
