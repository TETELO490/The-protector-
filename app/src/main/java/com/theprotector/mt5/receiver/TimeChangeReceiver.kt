package com.theprotector.mt5.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.theprotector.mt5.ProtectorApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class TimeChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val app = context.applicationContext as? ProtectorApp ?: return
        CoroutineScope(Dispatchers.Default).launch {
            app.repository.onTimeChangedBroadcast(action)
        }
    }
}
