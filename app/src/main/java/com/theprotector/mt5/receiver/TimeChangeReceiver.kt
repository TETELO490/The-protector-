package com.theprotector.mt5.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.theprotector.mt5.BuildConfig
import com.theprotector.mt5.ProtectorApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class TimeChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (BuildConfig.IS_ADMIN_BUILD) return
        val app = context.applicationContext as? ProtectorApp ?: return
        val licenseActive = app.licenseManager.evaluateTick().isActive
        CoroutineScope(Dispatchers.Default).launch {
            if (licenseActive) {
                app.repository.onTimeChangedBroadcast(action)
            } else {
                app.repository.forceClearAllOverlaysForExpiredLicense()
            }
        }
    }
}
