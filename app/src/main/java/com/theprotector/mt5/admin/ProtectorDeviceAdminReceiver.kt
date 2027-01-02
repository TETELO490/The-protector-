package com.theprotector.mt5.admin

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import com.theprotector.mt5.BuildConfig
import com.theprotector.mt5.ProtectorApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ProtectorDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        if (BuildConfig.IS_ADMIN_BUILD) return
        val app = context.applicationContext as? ProtectorApp ?: return
        CoroutineScope(Dispatchers.Default).launch {
            app.repository.logSystemEvent("ADMIN", "Device Admin enabled")
        }
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        if (BuildConfig.IS_ADMIN_BUILD) return ""
        val app = context.applicationContext as? ProtectorApp
        if (app != null) {
            CoroutineScope(Dispatchers.Default).launch {
                app.repository.logSystemEvent("TAMPER", "Attempted to disable Device Admin")
            }
        }
        return "Guard protection is active. Tap ALLOW IMMEDIATELY in Guard -> Allow Deactivate / Uninstall before removing Device Admin."
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        if (BuildConfig.IS_ADMIN_BUILD) return
        val app = context.applicationContext as? ProtectorApp ?: return
        CoroutineScope(Dispatchers.Default).launch {
            app.repository.logSystemEvent("TAMPER", "Device Admin disabled")
        }
    }
}
