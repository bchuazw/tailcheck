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
import com.solanamobile.seekerconnect.android.MwaSeekerLink
import com.solanamobile.seekerconnect.android.SharedPreferencesAuthorizationCache
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogState
import com.tailcheck.BuildConfig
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
    val address: StateFlow<String?> = _address.asStateFlow()

    private var cluster = "mainnet"
    private var connect = build(cluster)

    private fun build(c: String) = SeekerConnect(
        SeekerConnectConfig(
            identity = DappIdentity("Tailcheck", BuildConfig.API_BASE, "icon.png"),
            chain = "solana:$c",
        ),
        MwaSeekerLink(app),
        SharedPreferencesAuthorizationCache(app, "seeker_$c"),
        dialogs,
    )

    suspend fun useCluster(c: String) {
        if (c == cluster) return
        cluster = c
        connect = build(c)
        _address.value = null
        restore()
    }

    suspend fun restore() {
        _address.value = runCatching { connect.restore()?.accounts?.firstOrNull()?.address }.getOrNull()
    }

    suspend fun connect(host: ComponentActivity): String {
        val auth = connect.connect(host)
        val a = auth.accounts.first().address
        _address.value = a
        return a
    }

    suspend fun disconnect() {
        runCatching { connect.disconnect() }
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
