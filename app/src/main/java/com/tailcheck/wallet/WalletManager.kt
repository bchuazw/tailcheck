package com.tailcheck.wallet

import android.app.Application
import android.util.Base64
import androidx.activity.ComponentActivity
import com.funkatronics.encoders.Base58
import com.solanamobile.seekerconnect.DappIdentity
import com.solanamobile.seekerconnect.SeekerConnect
import com.solanamobile.seekerconnect.SeekerConnectConfig
import com.solanamobile.seekerconnect.SeekerConnectException
import com.solanamobile.seekerconnect.SeekerSignAndSendOptions
import com.solanamobile.seekerconnect.SeekerSignInPayload
import java.time.Instant
import java.util.UUID
import com.solanamobile.seekerconnect.android.MwaSeekerLink
import com.solanamobile.seekerconnect.android.SharedPreferencesAuthorizationCache
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogState
import com.tailcheck.BuildConfig
import com.tailcheck.data.Api
import com.tailcheck.data.SiwsVerifyRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One Seeker Connect session per cluster. Mainnet is the default; devnet exists so the wallet
 * clean-up can be tried end to end without real funds.
 */
class WalletManager(private val app: Application) {
    val dialogs = SeekerConnectDialogState()

    private val _address = MutableStateFlow<String?>(null)

    /** Set when the user proved ownership with Sign In With Solana in this session. */
    private val _verified = MutableStateFlow(false)
    val verified: StateFlow<Boolean> = _verified.asStateFlow()
    val address: StateFlow<String?> = _address.asStateFlow()

    private var cluster = "mainnet"
    private var connect = build(cluster)

    private fun build(c: String) = SeekerConnect(
        SeekerConnectConfig(
            // The public site, not the API host: wallets show this domain, and a workers.dev name looked like phishing.
            identity = DappIdentity("Tailcheck", BuildConfig.SITE_URL, "icon.png"),
            chain = "solana:$c",
        ),
        MwaSeekerLink(app),
        SharedPreferencesAuthorizationCache(app, "seeker_$c"),
        dialogs,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var verifyJob: Job? = null

    suspend fun useCluster(c: String) {
        if (c == cluster) return
        cluster = c
        connect = build(c)
        resetVerification()
        _address.value = null
        restore()
    }

    private fun resetVerification() {
        verifyJob?.cancel()
        _verified.value = false
    }

    /**
     * Has the proxy check the Sign In With Solana signature. Runs in the background so a slow or
     * failed check never blocks the connection; [verified] stays false unless the server confirms.
     */
    private fun verifyWithBackend(address: String, signedMessage: ByteArray, signature: ByteArray) {
        verifyJob?.cancel()
        verifyJob = scope.launch {
            val req = SiwsVerifyRequest(
                address = address,
                signedMessage = Base64.encodeToString(signedMessage, Base64.NO_WRAP),
                signature = Base64.encodeToString(signature, Base64.NO_WRAP),
            )
            val res = runCatching { Api.verifySiws(req) }.getOrNull()
            val ok = res != null && res.verified && (res.address == null || res.address == address)
            if (_address.value == address) _verified.value = ok
        }
    }

    suspend fun restore() {
        _address.value = runCatching { connect.restore()?.accounts?.firstOrNull()?.address }.getOrNull()
    }

    /**
     * Connects with Sign In With Solana: one wallet prompt that both authorizes the app and signs a
     * human-readable "prove you own this wallet" message (no transaction, no fee). Falls back to a
     * plain connect for wallets without sign-in support.
     */
    suspend fun connect(host: ComponentActivity): String {
        // "tailcheck.pages.dev": the backend accepts it as a Sign In With Solana domain. API calls stay on API_BASE.
        val domain = java.net.URI(BuildConfig.SITE_URL).host
        val payload = SeekerSignInPayload(
            domain = domain,
            statement = "Sign in to Tailcheck to prove you own this wallet. This is free and sends no transaction.",
            uri = BuildConfig.SITE_URL,
            version = "1",
            chainId = "solana:$cluster",
            nonce = UUID.randomUUID().toString().replace("-", "").take(16),
            issuedAt = Instant.now().toString(),
        )
        resetVerification()
        val signIn = try {
            connect.signIn(host, payload)
        } catch (e: SeekerConnectException) {
            if (e.code == SeekerConnectException.Code.AUTHORIZATION_DECLINED || e.code == SeekerConnectException.Code.CANCELLED) throw e
            null
        }
        val a = signIn?.address ?: connect.connect(host).accounts.first().address
        _address.value = a
        if (signIn != null && signIn.signature.isNotEmpty()) verifyWithBackend(a, signIn.signedMessage, signIn.signature)
        return a
    }

    suspend fun disconnect() {
        runCatching { connect.disconnect() }
        resetVerification()
        _address.value = null
    }

    /** Signs and sends base64 transactions built by the proxy; returns base58 signatures. */
    suspend fun signAndSend(host: ComponentActivity, base64Txs: List<String>): List<String> {
        val txs = base64Txs.map { Base64.decode(it, Base64.DEFAULT) }
        val sigs = connect.signAndSendTransactions(host, txs, SeekerSignAndSendOptions(commitment = "confirmed"))
        return sigs.map { Base58.encodeToString(it) }
    }

    suspend fun signMessage(host: ComponentActivity, message: String): String {
        val a = checkNotNull(_address.value) { "Connect a wallet first" }
        val sig = connect.signMessages(host, listOf(a), listOf(message.encodeToByteArray())).single()
        return Base58.encodeToString(sig)
    }

    companion object {
        fun describe(e: Throwable): String = when (e) {
            is SeekerConnectException -> when (e.code) {
                SeekerConnectException.Code.AUTHORIZATION_DECLINED, SeekerConnectException.Code.REQUEST_DECLINED,
                SeekerConnectException.Code.CANCELLED -> "You cancelled in your wallet."
                SeekerConnectException.Code.NO_WALLET_FOUND -> "No Solana wallet app found on this phone. Install one (e.g. Seed Vault Wallet, Phantom, Solflare) and try again."
                SeekerConnectException.Code.ASSOCIATION_FAILED, SeekerConnectException.Code.SESSION_CLOSED -> "Couldn't reach your wallet app. Try again."
                else -> "Your wallet reported an error. Try again."
            }
            else -> e.message ?: "Wallet error"
        }
    }
}
