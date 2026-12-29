package com.theprotector.mt5.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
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
            val app = context.applicationContext as? ProtectorApp
            if (app != null) {
                CoroutineScope(Dispatchers.Default).launch {
                    app.repository.initialize()
                    app.repository.logSystemEvent("SYSTEM", "Device restarted / updated ($action) — restoring state")
                }
            }
            ProtectorForegroundService.start(context)
        }
    }
}
