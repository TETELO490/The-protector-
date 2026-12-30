package com.theprotector.mt5.accessibility

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.theprotector.mt5.BuildConfig
import com.theprotector.mt5.ProtectorApp
import com.theprotector.mt5.data.model.MONITORED_TRADING_PACKAGES
import com.theprotector.mt5.data.model.Mt5Snapshot
import com.theprotector.mt5.service.ProtectorForegroundService
import com.theprotector.mt5.util.AlertNotifier
import com.theprotector.mt5.util.PermissionChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class ProtectorAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var lastParseTimeMs = 0L
    private var lastSettingsCheckMs = 0L

    private val guardedSystemPackages = setOf(
        "com.android.settings",
        "com.samsung.android.settings",
        "com.miui.securitycenter",
        "com.coloros.settings",
        "com.oplus.settings",
        "com.huawei.systemmanager",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.samsung.android.packageinstaller"
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        AlertNotifier.clearAccessibilityOffNotification(this)
        val app = application as ProtectorApp
        if (BuildConfig.IS_ADMIN_BUILD || !app.licenseManager.evaluateTick().isActive) {
            ProtectorForegroundService.stop(this)
            scope.launch {
                app.repository.forceClearAllOverlaysForExpiredLicense()
            }
            return
        }
        scope.launch {
            app.repository.onAccessibilityStateChanged(enabled = true)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        val app = application as ProtectorApp

        // Expired / never approved / Admin build: ALL protection OFF, MT5/MT4 & Settings fully unlocked
        if (BuildConfig.IS_ADMIN_BUILD || !app.licenseManager.evaluateTick().isActive) {
            ProtectorForegroundService.stop(this)
            scope.launch {
                app.repository.forceClearAllOverlaysForExpiredLicense()
            }
            return
        }

        val now = System.currentTimeMillis()

        // 1. Guard Android Settings / Package Installer against bypassing The Protector
        if (pkg in guardedSystemPackages) {
            if (findVisibleTradingWindowPackage() == null) {
                scope.launch {
                    app.repository.onTradingAppExitedForeground()
                }
            }
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
                now - lastSettingsCheckMs < 200L
            ) {
                return
            }
            lastSettingsCheckMs = now
            checkProtectedSettingsPage(app, pkg)
            return
        }

        // 2. Check if ANY MT5 or MT4 window is visible in ANY form (full-screen, split-screen, or floating window)
        val visibleTradingPkg = findVisibleTradingWindowPackage()
        val isTradingEvent = pkg in MONITORED_TRADING_PACKAGES
        if (!isTradingEvent && visibleTradingPkg == null) {
            // Immediately clear overlays when foreground app is not MT5/MT4 (works even without Usage Access)
            scope.launch {
                app.repository.onProtectedSettingsExited()
                app.repository.onTradingAppExitedForeground()
            }
            return
        }

        // 3. Throttle noisy content changes while keeping window state/split-screen events instantaneous
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            now - lastParseTimeMs < 200L
        ) {
            return
        }
        lastParseTimeMs = now

        val targetPkg = if (isTradingEvent) pkg else visibleTradingPkg
        val root = try {
            val active = rootInActiveWindow
            if (active != null && active.packageName?.toString() in MONITORED_TRADING_PACKAGES) {
                active
            } else {
                @Suppress("DEPRECATION")
                active?.recycle()
                findTradingWindowRoot(targetPkg)
            }
        } catch (_: Exception) {
            null
        }

        val snapshot = if (root != null) {
            try {
                if (root.packageName?.toString() in MONITORED_TRADING_PACKAGES) {
                    Mt5ScreenParser.parseRoot(root, now)
                } else {
                    Mt5Snapshot(
                        isMt5Foreground = true,
                        lastUpdatedEpochMs = now,
                        source = "WINDOW_VISIBLE:${targetPkg ?: "UNKNOWN"}"
                    )
                }
            } finally {
                @Suppress("DEPRECATION")
                root.recycle()
            }
        } else {
            Mt5Snapshot(
                isMt5Foreground = true,
                lastUpdatedEpochMs = now,
                source = "WINDOW_VISIBLE:${targetPkg ?: "UNKNOWN"}"
            )
        }

        scope.launch {
            app.repository.onMt5Snapshot(snapshot, accessibilityEnabled = true)
        }
    }

    /**
     * Scans all interactive windows on screen (split-screen, freeform/floating windows, pop-ups)
     * to detect whether MT5 or MT4 is visible in any form.
     */
    private fun findVisibleTradingWindowPackage(): String? {
        return try {
            val allWindows = windows ?: return null
            for (win in allWindows) {
                val root = win.root ?: continue
                try {
                    val pkg = root.packageName?.toString()
                    if (pkg in MONITORED_TRADING_PACKAGES) {
                        return pkg
                    }
                } finally {
                    @Suppress("DEPRECATION")
                    root.recycle()
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun findTradingWindowRoot(targetPkg: String?): AccessibilityNodeInfo? {
        return try {
            val allWindows = windows ?: return null
            for (win in allWindows) {
                val root = win.root ?: continue
                val pkg = root.packageName?.toString()
                if (pkg in MONITORED_TRADING_PACKAGES && (targetPkg == null || pkg == targetPkg)) {
                    return root
                }
                @Suppress("DEPRECATION")
                root.recycle()
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun checkProtectedSettingsPage(app: ProtectorApp, pkg: String) {
        val root = try {
            rootInActiveWindow
        } catch (_: Exception) {
            null
        } ?: return

        val detectedReason = try {
            val texts = mutableListOf<String>()
            collectSmallTextTree(root, texts, 0)
            val joined = texts.joinToString(" ").lowercase()

            val mentionsProtector = joined.contains("the protector") ||
                joined.contains("com.theprotector.mt5") ||
                joined.contains("protector mt5 watcher")

            if (!mentionsProtector) {
                null
            } else {
                val deviceAdminActive = PermissionChecker.isDeviceAdminEnabled(this)
                val isDeviceAdminActivateScreen = !deviceAdminActive &&
                    !pkg.contains("packageinstaller") &&
                    (joined.contains("device admin") || joined.contains("activate this device admin")) &&
                    !joined.contains("force stop") &&
                    !joined.contains("clear storage") &&
                    !joined.contains("clear data")
                val isDeviceAdminDeactivateScreen = joined.contains("deactivate") ||
                    joined.contains("remove active admin") ||
                    (deviceAdminActive && joined.contains("device admin") && !joined.contains("activate this device admin"))

                when {
                    isDeviceAdminActivateScreen -> null
                    pkg.contains("packageinstaller") && joined.contains("uninstall") -> "Uninstall The Protector"
                    joined.contains("force stop") || joined.contains("clear storage") || joined.contains("clear data") ->
                        "App Info (Force Stop / Clear Data / Uninstall)"
                    joined.contains("protector mt5 watcher") || joined.contains("accessibility") ->
                        "Accessibility Service Settings"
                    isDeviceAdminDeactivateScreen ->
                        "Device Admin Settings"
                    joined.contains("uninstall") -> "Uninstall Confirmation"
                    else -> null
                }
            }
        } finally {
            @Suppress("DEPRECATION")
            root.recycle()
        }

        scope.launch {
            if (detectedReason != null) {
                app.repository.onProtectedSettingsPageDetected(detectedReason)
            } else {
                app.repository.onProtectedSettingsExited()
            }
        }
    }

    private fun collectSmallTextTree(
        node: AccessibilityNodeInfo,
        out: MutableList<String>,
        depth: Int
    ) {
        if (depth > 20 || out.size > 200) return
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            try {
                collectSmallTextTree(child, out, depth + 1)
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
        }
    }

    override fun onInterrupt() {
        // Keep watching; no fake data emitted
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
        val app = application as ProtectorApp
        CoroutineScope(Dispatchers.Default).launch {
            app.repository.onAccessibilityStateChanged(enabled = false)
        }
        scope.cancel()
    }

    fun navigateBackInsideMt5() {
        performGlobalAction(GLOBAL_ACTION_BACK)
    }

    fun goHomeScreen() {
        performGlobalAction(GLOBAL_ACTION_HOME)
    }

    companion object {
        @Volatile
        var instance: ProtectorAccessibilityService? = null
            private set
    }
}
