package com.theprotector.mt5

import android.app.Application
import com.theprotector.mt5.data.repository.ProtectorRepository
import com.theprotector.mt5.license.LicenseManager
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

    lateinit var licenseManager: LicenseManager
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        repository = ProtectorRepository(this)
        licenseManager = LicenseManager(this) { category, message ->
            appScope.launch {
                repository.logSystemEvent(category, message)
            }
        }

        // Protector Admin build does NOT start any MT5 watcher or overlay service
        if (BuildConfig.IS_ADMIN_BUILD) {
            return
        }

        AlertNotifier.ensureChannels(this)
        appScope.launch {
            repository.initialize()
            val perms = PermissionChecker.checkAll(this@ProtectorApp)
            if (licenseManager.isActive() && (perms.requiredReady || repository.uiState.value.protectionStarted)) {
                ProtectorForegroundService.start(this@ProtectorApp)
            } else if (!licenseManager.isActive()) {
                repository.forceClearAllOverlaysForExpiredLicense()
            }
        }
    }

    fun isLicenseInitializedAndActive(): Boolean {
        return !BuildConfig.IS_ADMIN_BUILD && ::licenseManager.isInitialized && licenseManager.isActive()
    }
}
