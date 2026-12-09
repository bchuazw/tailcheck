package com.tailcheck

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.tailcheck.data.Store
import com.tailcheck.wallet.WalletManager
import com.tailcheck.work.AlertWorker

class TailcheckApp : Application() {
    lateinit var store: Store
        private set
    lateinit var wallet: WalletManager
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        store = Store(this)
        wallet = WalletManager(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(ALERTS_CHANNEL, "Token alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Price, liquidity and risk alerts for tokens you watch"
                }
            )
        }
        AlertWorker.schedule(this)
    }

    companion object {
        const val ALERTS_CHANNEL = "alerts"
        lateinit var instance: TailcheckApp
            private set
    }
}
