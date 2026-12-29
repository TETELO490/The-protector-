package com.theprotector.mt5

import android.app.Application
import com.theprotector.mt5.data.repository.ProtectorRepository
import com.theprotector.mt5.service.ProtectorForegroundService
import com.theprotector.mt5.util.AlertNotifier
import com.theprotector.mt5.util.PermissionChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ProtectorApp : Application() {

    lateinit var repository: ProtectorRepository
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        AlertNotifier.ensureChannels(this)
        repository = ProtectorRepository(this)
        appScope.launch {
            repository.initialize()
            val perms = PermissionChecker.checkAll(this@ProtectorApp)
            if (perms.requiredReady || repository.uiState.value.protectionStarted) {
                ProtectorForegroundService.start(this@ProtectorApp)
            }
        }
    }
}
