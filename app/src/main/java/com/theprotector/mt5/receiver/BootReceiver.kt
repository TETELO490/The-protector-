package com.theprotector.mt5.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.theprotector.mt5.BuildConfig
import com.theprotector.mt5.ProtectorApp
import com.theprotector.mt5.service.ProtectorForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.intent.action.QUICKBOOT_POWERON"
        ) {
            // Admin build never runs MT5/MT4 background protection
            if (BuildConfig.IS_ADMIN_BUILD) return

            val app = context.applicationContext as? ProtectorApp ?: return
            val licenseActive = app.licenseManager.evaluateTick().isActive
            CoroutineScope(Dispatchers.Default).launch {
                app.repository.initialize()
                if (licenseActive) {
                    app.repository.logSystemEvent("SYSTEM", "Device restarted / updated ($action) — restoring state")
                } else {
                    app.repository.forceClearAllOverlaysForExpiredLicense()
                    app.repository.logSystemEvent("LICENSE", "Device restarted ($action) — subscription inactive, services kept OFF")
                }
            }
            if (licenseActive) {
                ProtectorForegroundService.start(context)
            } else {
                ProtectorForegroundService.stop(context)
            }
        }
    }
}
