package com.tailcheck.data

import com.tailcheck.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(val status: Int, override val message: String) : Exception(message)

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
        try {
            client.newCall(request.newBuilder().header("Accept", "application/json").build()).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) {
                    val err = runCatching { json.decodeFromString<ApiError>(text) }.getOrNull()
                    throw ApiException(r.code, friendly(r.code, err?.message ?: err?.error))
                }
                text
            }
        } catch (e: IOException) {
            throw ApiException(0, "No connection. Check your internet and try again.")
        }
    }

    private fun friendly(code: Int, msg: String?): String = when (code) {
        400 -> msg ?: "That doesn't look like a Solana token address."
        404 -> msg ?: "We couldn't find this token on Solana."
        429 -> "Too many checks in a short time. Try again in a minute."
        else -> msg ?: "Something went wrong (error $code). Try again."
    }

    suspend fun token(mint: String): TokenReport = json.decodeFromString(get("/v1/token/$mint"))

    suspend fun watch(mints: Collection<String>): WatchResponse =
        if (mints.isEmpty()) WatchResponse() else json.decodeFromString(get("/v1/watch?mints=" + mints.take(30).joinToString(",")))

    suspend fun radar(kind: String): RadarResponse = json.decodeFromString(get("/v1/radar?kind=$kind"))

    suspend fun wallet(owner: String, cluster: String): WalletReport =
        json.decodeFromString(get("/v1/wallet/$owner?cluster=$cluster"))

    suspend fun buildReclaim(req: ReclaimRequest): ReclaimBuild =
        json.decodeFromString(post("/v1/reclaim/build", json.encodeToString(ReclaimRequest.serializer(), req)))
}
