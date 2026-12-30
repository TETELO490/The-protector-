package com.theprotector.mt5.service

import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.theprotector.mt5.BuildConfig
import com.theprotector.mt5.ProtectorApp
import com.theprotector.mt5.data.model.MONITORED_TRADING_PACKAGES
import com.theprotector.mt5.util.AlertNotifier
import com.theprotector.mt5.util.PermissionChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Persistent foreground service that:
 * 1. Keeps The Protector alive while trading
 * 2. Uses UsageStatsManager as backup foreground detector for MT5 and MT4
 * 3. Ticks SAST session clock, -$20 countdown, and 24-hour disable countdown every second
 * 4. Alerts persistently if Accessibility Service is disabled
 */
class ProtectorForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var watchJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        AlertNotifier.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as ProtectorApp
        if (BuildConfig.IS_ADMIN_BUILD || !app.licenseManager.evaluateTick().isActive) {
            scope.launch {
                app.repository.forceClearAllOverlaysForExpiredLicense()
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = AlertNotifier.buildServiceNotification(
            context = this,
            title = "The Protector 🔥 Active",
            content = "Monitoring MT5/MT4 sessions & risk rules"
        )
        startForeground(AlertNotifier.SERVICE_NOTIFICATION_ID, notification)

        if (watchJob == null || watchJob?.isActive != true) {
            startWatchLoop()
        }
        return START_STICKY
    }

    private fun startWatchLoop() {
        val app = application as ProtectorApp
        watchJob = scope.launch {
            app.repository.initialize()
            while (isActive) {
                try {
                    if (BuildConfig.IS_ADMIN_BUILD || !app.licenseManager.evaluateTick().isActive) {
                        app.repository.forceClearAllOverlaysForExpiredLicense()
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                        break
                    }

                    val accessibilityOn = PermissionChecker.isAccessibilityServiceEnabled(this@ProtectorForegroundService)
                    val tradingInForeground: Boolean? = if (!accessibilityOn) {
                        val fgPkg = queryForegroundPackageViaUsageStats()
                        if (fgPkg != null) fgPkg in MONITORED_TRADING_PACKAGES else null
                    } else {
                        null
                    }
                    app.repository.tick(tradingInForeground)

                    val state = app.repository.uiState.value
                    val statusLine = when {
                        state.testingBypassEnabled -> "Testing Bypass ON — logs & locks paused"
                        !state.permissions.accessibilityEnabled -> "Accessibility OFF — MT5 locked"
                        state.countdownActive -> "⚠️ Countdown active — place hard SL"
                        state.monitorLockActive -> "🔒 Monitor Lock — no new trades"
                        state.sessionLocked -> "MT5 Locked until next session"
                        else -> "${state.currentSession.label} (${state.currentSastTime} SAST) • ${state.accountMode.label}"
                    }
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
                    nm?.notify(
                        AlertNotifier.SERVICE_NOTIFICATION_ID,
                        AlertNotifier.buildServiceNotification(
                            this@ProtectorForegroundService,
                            "The Protector 🔥",
                            statusLine
                        )
                    )
                } catch (_: Exception) {
                }
                delay(1000L)
            }
        }
    }

    private fun queryForegroundPackageViaUsageStats(): String? {
        if (!PermissionChecker.isUsageAccessGranted(this)) return null
        return try {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
                ?: return null
            val endTime = System.currentTimeMillis()
            val beginTime = endTime - 15_000L
            val events = usm.queryEvents(beginTime, endTime)
            val event = UsageEvents.Event()
            var lastPkg: String? = null
            var lastTs = 0L
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED && event.timeStamp >= lastTs) {
                    lastTs = event.timeStamp
                    lastPkg = event.packageName
                }
            }
            if (lastPkg != null) {
                lastPkg
            } else {
                val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, endTime - 120_000L, endTime)
                stats?.maxByOrNull { it.lastTimeUsed }?.packageName
            }
        } catch (_: Exception) {
            null
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        watchJob?.cancel()
        scope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun start(context: Context) {
            if (BuildConfig.IS_ADMIN_BUILD) return
            val intent = Intent(context, ProtectorForegroundService::class.java)
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, ProtectorForegroundService::class.java)
            runCatching {
                context.stopService(intent)
            }
        }
    }
}
