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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class ProtectorAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var livePollJob: Job? = null
    private var lastParseTimeMs = 0L
    private var lastSettingsCheckMs = 0L

    private val guardedSystemPackages = setOf(
        "com.android.settings",
        "com.samsung.android.settings",
        "com.android.settings.intelligence",
        "com.google.android.settings.intelligence",
        "com.miui.securitycenter",
        "com.coloros.settings",
        "com.oplus.settings",
        "com.heytap.settings",
        "com.huawei.systemmanager",
        "com.vivo.settings",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.oplus.packageinstaller",
        "com.miui.packageinstaller",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.samsung.android.lool",
        "com.samsung.android.sm"
    )

    private val protectorIdentifiers = listOf(
        "com.theprotector.mt5",
        "com.theprotector.mt5.admin",
        "the protector",
        "protector mt5 watcher",
        "protector admin"
    )

    private fun isGuardedSystemPackage(pkg: String): Boolean {
        val lower = pkg.lowercase()
        return lower in guardedSystemPackages ||
            lower.contains("packageinstaller") ||
            lower.endsWith(".settings")
    }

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
            app.repository.onServiceRestartResetMultiAccountVerification()
            app.repository.initialize()
            app.repository.onAccessibilityStateChanged(enabled = true)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        val app = application as ProtectorApp

        // Expired / never approved / Admin build: ALL protection OFF, MT5/MT4 & Settings fully unlocked
        if (BuildConfig.IS_ADMIN_BUILD || !app.licenseManager.evaluateTick().isActive) {
            stopLivePolling()
            ProtectorForegroundService.stop(this)
            scope.launch {
                app.repository.forceClearAllOverlaysForExpiredLicense()
            }
            return
        }

        val now = System.currentTimeMillis()

        // 1. Guard Android Settings / Package Installer against bypassing The Protector
        if (isGuardedSystemPackage(pkg)) {
            if (findVisibleTradingWindowPackage() == null) {
                stopLivePolling()
                scope.launch {
                    app.repository.onTradingAppExitedForeground()
                }
            }
            val eventClass = event.className?.toString().orEmpty()
            val isInstantEvent = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
            if (!isInstantEvent && now - lastSettingsCheckMs < 80L) {
                return
            }
            lastSettingsCheckMs = now
            checkProtectedSettingsPage(app, pkg, eventClass)
            return
        }

        // 1b. Ignore our own overlay window events so taking focus over MT5 never removes the lock overlay!
        val eventClassName = event.className?.toString().orEmpty()
        if (pkg == packageName) {
            // Only clear MT5 overlay if the user actually opened The Protector MainActivity itself
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                eventClassName.endsWith("MainActivity")
            ) {
                stopLivePolling()
                scope.launch {
                    app.repository.onProtectedSettingsExited()
                    app.repository.onTradingAppExitedForeground()
                }
            }
            return
        }

        // 1c. Ignore transient SystemUI (status bar, volume bar, shade, nav gestures), Android system & keyboard/IME events
        val pkgLower = pkg.lowercase()
        if (pkgLower == "com.android.systemui" ||
            pkgLower == "android" ||
            pkgLower.contains("inputmethod") ||
            pkgLower.contains("honeyboard") ||
            pkgLower.contains("gboard") ||
            pkgLower.contains("swiftkey") ||
            pkgLower.contains(".ime") ||
            pkgLower.contains("cocktailbarservice") ||
            pkgLower.contains("sidegesturepad") ||
            pkgLower.contains("onehandoperation")
        ) {
            return
        }

        // 2. Check if ANY MT5 or MT4 window is visible in ANY form (full-screen, split-screen, or floating window)
        val visibleTradingPkg = findVisibleTradingWindowPackage()
        val isTradingEvent = pkg in MONITORED_TRADING_PACKAGES
        if (!isTradingEvent && visibleTradingPkg == null) {
            // While a full-screen lock overlay (e.g. MODE_PROMPT, APP_LOCK_MT5) is covering MT5,
            // Android often hides occluded MT5 from getWindows(). Only clear the overlay when a real
            // non-trading app (e.g. Home Launcher, Chrome) genuinely enters the foreground.
            val overlayActive = app.repository.isFullLockOverlayActive()
            if (overlayActive) {
                if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                    app.repository.isFullOverlayJustSettling() ||
                    !hasOtherRealAppWindowInForeground(pkg)
                ) {
                    return
                }
            }
            stopLivePolling()
            scope.launch {
                app.repository.onProtectedSettingsExited()
                app.repository.onTradingAppExitedForeground()
            }
            return
        }

        // 2b. INSTANT HARD-LOCK FAST PATH (0ms delay — no mutex, no DB read, no network wait, no node parsing):
        // The moment MetaTrader is tapped while the session is closed or locked, cover it on the very
        // first frame AND kick immediately to Home so zero MT5 buttons can ever be pressed.
        val instantHardLock = app.repository.evaluateHardLockSync()
        if (instantHardLock != null) {
            stopLivePolling()
            app.repository.showImmediateHardLockSync(instantHardLock)
            val wentHome = performGlobalAction(GLOBAL_ACTION_HOME)
            if (!wentHome) {
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
            if (!app.repository.shouldThrottleBackgroundTickAfterHardLock()) {
                scope.launch {
                    app.repository.tick(null)
                }
            }
            return
        }

        // 3. While an opaque modal overlay (MODE_PROMPT, APP_LOCK_MT5, etc.) covers MT5,
        // don't churn accessibility tree parses behind it; keep Multi-Account cutouts & rotation active.
        if (app.repository.isOpaqueModalOverlayActive()) {
            ensureLivePolling(app)
            return
        }

        // Throttle noisy content changes while keeping window state/clicks/Monitor Lock instantaneous
        val noNewTradesActive = app.repository.isNoNewTradesAllowedSync()
        val contentThrottleMs = when {
            noNewTradesActive -> 40L
            app.repository.isMultiAccountModeActive() -> 75L
            else -> 200L
        }
        val bypassThrottle = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
        if (!bypassThrottle && now - lastParseTimeMs < contentThrottleMs) {
            ensureLivePolling(app)
            return
        }
        lastParseTimeMs = now

        val targetPkg = if (isTradingEvent) pkg else visibleTradingPkg
        val snapshot = parseTradingSnapshot(targetPkg, now)

        if (snapshot.rawNodeCount == 0 && app.repository.hasRecentValidMt5Snapshot()) {
            ensureLivePolling(app)
            return
        }

        val portraitLock = app.repository.evaluatePortraitOnlyLockSync(snapshot)
        if (portraitLock != null) {
            app.repository.showImmediateNewOrderBlockSync(portraitLock)
        } else {
            // Instant 0ms New Order screen block when Monitor Lock or Prop Firm 1-setup limit is active
            val instantNewOrderBlock = app.repository.evaluateNewOrderBlockSync(snapshot)
            if (instantNewOrderBlock != null) {
                app.repository.showImmediateNewOrderBlockSync(instantNewOrderBlock)
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
        }

        scope.launch {
            app.repository.onMt5Snapshot(snapshot, accessibilityEnabled = true)
        }
        ensureLivePolling(app)
    }

    private fun parseTradingSnapshot(targetPkg: String?, now: Long): Mt5Snapshot {
        var primarySnapshot: Mt5Snapshot? = null
        val active = try { rootInActiveWindow } catch (_: Exception) { null }
        if (active != null) {
            try {
                if (active.packageName?.toString() in MONITORED_TRADING_PACKAGES) {
                    runCatching { active.refresh() }
                    val parsed = Mt5ScreenParser.parseRoot(active, now)
                    primarySnapshot = parsed
                    if (parsed.source != "ACCESSIBILITY_NON_TRADE_TAB") {
                        return parsed
                    }
                }
            } finally {
                @Suppress("DEPRECATION")
                active.recycle()
            }
        }

        val fallbackRoot = findTradingWindowRoot(targetPkg)
        if (fallbackRoot != null) {
            try {
                if (fallbackRoot.packageName?.toString() in MONITORED_TRADING_PACKAGES) {
                    runCatching { fallbackRoot.refresh() }
                    val fallbackParsed = Mt5ScreenParser.parseRoot(fallbackRoot, now)
                    if (primarySnapshot == null || fallbackParsed.source != "ACCESSIBILITY_NON_TRADE_TAB") {
                        return fallbackParsed
                    }
                }
            } finally {
                @Suppress("DEPRECATION")
                fallbackRoot.recycle()
            }
        }

        return primarySnapshot ?: Mt5Snapshot(
            isMt5Foreground = true,
            lastUpdatedEpochMs = now,
            source = "WINDOW_VISIBLE:${targetPkg ?: "UNKNOWN"}"
        )
    }

    private fun ensureLivePolling(app: ProtectorApp) {
        if (livePollJob?.isActive == true) return
        livePollJob = scope.launch {
            while (isActive) {
                delay(400L)
                if (BuildConfig.IS_ADMIN_BUILD || !app.licenseManager.evaluateTick().isActive) {
                    break
                }
                val visiblePkg = findVisibleTradingWindowPackage() ?: run {
                    val activeRoot = try { rootInActiveWindow } catch (_: Exception) { null }
                    try {
                        activeRoot?.packageName?.toString()?.takeIf { it in MONITORED_TRADING_PACKAGES }
                    } finally {
                        @Suppress("DEPRECATION")
                        activeRoot?.recycle()
                    }
                }
                if (visiblePkg == null) {
                    val overlayActive = app.repository.isFullLockOverlayActive()
                    if (overlayActive && !hasOtherRealAppWindowInForeground(null)) {
                        // Full-screen overlay (MODE_PROMPT / APP_LOCK_MT5) is covering MT5 cleanly; wait without flickering
                        if (app.repository.isPortraitOnlyLockActive() &&
                            app.repository.evaluatePortraitOnlyLockSync(null) == null
                        ) {
                            app.repository.tick(true)
                        }
                        continue
                    }
                    app.repository.onTradingAppExitedForeground()
                    break
                }
                if (app.repository.evaluateHardLockSync() != null) {
                    continue
                }
                if (app.repository.isOpaqueModalOverlayActive()) {
                    continue
                }
                val now = System.currentTimeMillis()
                lastParseTimeMs = now
                val snapshot = parseTradingSnapshot(visiblePkg, now)
                if (snapshot.rawNodeCount > 0 || !app.repository.hasRecentValidMt5Snapshot()) {
                    val portraitLock = app.repository.evaluatePortraitOnlyLockSync(snapshot)
                    if (portraitLock != null) {
                        app.repository.showImmediateNewOrderBlockSync(portraitLock)
                    } else {
                        val pollNewOrderBlock = app.repository.evaluateNewOrderBlockSync(snapshot)
                        if (pollNewOrderBlock != null) {
                            app.repository.showImmediateNewOrderBlockSync(pollNewOrderBlock)
                            performGlobalAction(GLOBAL_ACTION_BACK)
                        }
                    }
                    app.repository.onMt5Snapshot(snapshot, accessibilityEnabled = true)
                }
            }
            livePollJob = null
        }
    }

    private fun stopLivePolling() {
        livePollJob?.cancel()
        livePollJob = null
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

    /**
     * Checks whether a genuine non-Protector, non-MT5 application (such as Home Launcher or another app)
     * is currently visible in Accessibility windows, distinguishing real app switches from transient
     * overlay occlusion.
     */
    private fun hasOtherRealAppWindowInForeground(eventPkg: String?): Boolean {
        fun isTransientPkg(p: String): Boolean {
            val lower = p.lowercase()
            return lower == packageName.lowercase() ||
                lower in MONITORED_TRADING_PACKAGES ||
                lower == "com.android.systemui" ||
                lower == "android" ||
                lower.contains("inputmethod") ||
                lower.contains("honeyboard") ||
                lower.contains("gboard") ||
                lower.contains("swiftkey") ||
                lower.contains(".ime") ||
                lower.contains("cocktailbarservice") ||
                lower.contains("sidegesturepad") ||
                lower.contains("onehandoperation")
        }
        return try {
            val allWindows = windows ?: return (eventPkg != null && !isTransientPkg(eventPkg))
            val bounds = android.graphics.Rect()
            for (win in allWindows) {
                if (win.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) continue
                win.getBoundsInScreen(bounds)
                if (bounds.width() < 200 || bounds.height() < 200) continue
                val root = win.root ?: continue
                try {
                    val winPkg = root.packageName?.toString().orEmpty()
                    if (winPkg.isNotBlank() && !isTransientPkg(winPkg)) {
                        return true
                    }
                } finally {
                    @Suppress("DEPRECATION")
                    root.recycle()
                }
            }
            false
        } catch (_: Exception) {
            eventPkg != null && !isTransientPkg(eventPkg)
        }
    }

    private fun findTradingWindowRoot(targetPkg: String?): AccessibilityNodeInfo? {
        return try {
            val allWindows = windows ?: return null
            var fallback: AccessibilityNodeInfo? = null
            for (win in allWindows) {
                val root = win.root ?: continue
                val pkg = root.packageName?.toString()
                if (pkg in MONITORED_TRADING_PACKAGES && (targetPkg == null || pkg == targetPkg)) {
                    if (win.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION && root.childCount > 0) {
                        @Suppress("DEPRECATION")
                        fallback?.recycle()
                        return root
                    }
                    if (fallback == null || (fallback.childCount == 0 && root.childCount > 0)) {
                        @Suppress("DEPRECATION")
                        fallback?.recycle()
                        fallback = root
                        continue
                    }
                }
                @Suppress("DEPRECATION")
                root.recycle()
            }
            fallback
        } catch (_: Exception) {
            null
        }
    }

    private fun checkProtectedSettingsPage(app: ProtectorApp, pkg: String, eventClass: String) {
        val texts = mutableListOf<String>()
        val activeRoot = try { rootInActiveWindow } catch (_: Exception) { null }
        if (activeRoot != null) {
            try {
                collectSmallTextTree(activeRoot, texts, 0)
            } finally {
                @Suppress("DEPRECATION")
                activeRoot.recycle()
            }
        }
        // Also scan all interactive windows so dialogs / pop-up sheets cannot evade detection
        try {
            val allWindows = windows
            if (allWindows != null) {
                for (win in allWindows) {
                    val root = win.root ?: continue
                    try {
                        val winPkg = root.packageName?.toString().orEmpty()
                        if (isGuardedSystemPackage(winPkg)) {
                            collectSmallTextTree(root, texts, 0)
                        }
                    } finally {
                        @Suppress("DEPRECATION")
                        root.recycle()
                    }
                }
            }
        } catch (_: Exception) {
        }

        if (texts.isEmpty() && eventClass.isBlank()) return

        val joined = texts.joinToString(" ").lowercase()
        val pkgLower = pkg.lowercase()
        val classLower = eventClass.lowercase()

        // Strictly Protector-only check: NEVER block App Info or settings for MT5 or any other app
        val mentionsProtector = protectorIdentifiers.any { joined.contains(it) }
        if (!mentionsProtector) {
            scope.launch { app.repository.onProtectedSettingsExited() }
            return
        }

        // Extra safety: if another trading app package is explicitly named and Protector package is not, allow it
        val mentionsOtherTradingApp = joined.contains("net.metaquotes.metatrader") ||
            (joined.contains("metatrader 5") && !joined.contains("com.theprotector.mt5") && !joined.contains("protector mt5 watcher")) ||
            (joined.contains("metatrader 4") && !joined.contains("com.theprotector.mt5") && !joined.contains("protector mt5 watcher"))
        if (mentionsOtherTradingApp && !joined.contains("com.theprotector.mt5") && !joined.contains("protector mt5 watcher")) {
            scope.launch { app.repository.onProtectedSettingsExited() }
            return
        }

        val deviceAdminActive = PermissionChecker.isDeviceAdminEnabled(this)

        val isDeviceAdminScreen = classLower.contains("deviceadminadd") ||
            classLower.contains("deviceadminsettings") ||
            joined.contains("device admin") ||
            joined.contains("device administrator") ||
            joined.contains("deactivate") ||
            joined.contains("remove active admin") ||
            joined.contains("turn off admin")

        val isUninstallDialog = pkgLower.contains("packageinstaller") ||
            classLower.contains("uninstall") ||
            joined.contains("do you want to uninstall") ||
            joined.contains("uninstall this app") ||
            (joined.contains("uninstall") && joined.contains("cancel") && !isDeviceAdminScreen)

        val isAppInfoScreen = classLower.contains("installedappdetails") ||
            classLower.contains("appinfodashboard") ||
            classLower.contains("appinfoactivity") ||
            classLower.contains("applicationdetails") ||
            classLower.contains("appstoragesettings") ||
            joined.contains("force stop") ||
            joined.contains("clear storage") ||
            joined.contains("clear data") ||
            joined.contains("storage & cache") ||
            (joined.contains("disable") && joined.contains("uninstall"))

        // Only block Protector's own Accessibility detail/toggle screen, NOT the general Installed Apps list
        val isAccessibilityToggleScreen = classLower.contains("toggleaccessibilityservice") ||
            classLower.contains("accessibilityservicepreference") ||
            classLower.contains("accessibilitydetails") ||
            ((joined.contains("protector mt5 watcher") || (joined.contains("the protector") && joined.contains("accessibility"))) &&
                (joined.contains("use service") ||
                    joined.contains("use the protector") ||
                    joined.contains("shortcut") ||
                    joined.contains("turn off") ||
                    joined.contains("stop") ||
                    joined.contains("allow restricted")))

        val isDeviceAdminActivatePrompt = !deviceAdminActive &&
            isDeviceAdminScreen &&
            !joined.contains("deactivate") &&
            !joined.contains("remove active admin") &&
            !pkgLower.contains("packageinstaller") &&
            !isAppInfoScreen

        val isDeviceAdminDeactivateScreen = isDeviceAdminScreen && !isDeviceAdminActivatePrompt &&
            (deviceAdminActive || joined.contains("deactivate") || joined.contains("remove active admin") || joined.contains("turn off admin"))

        val detectedReason = when {
            isDeviceAdminActivatePrompt -> null
            isDeviceAdminDeactivateScreen -> "Device Admin Deactivation Screen ($pkg / $eventClass)"
            isUninstallDialog -> "Uninstall Confirmation Dialog ($pkg / $eventClass)"
            isAppInfoScreen -> "App Info Screen — Force Stop / Clear Data / Uninstall / Disable ($pkg / $eventClass)"
            isAccessibilityToggleScreen -> "Accessibility Service Toggle Screen ($pkg / $eventClass)"
            else -> null
        }

        if (detectedReason != null) {
            // Synchronous check so we kick off protected Android 12-15 Settings screens immediately
            // (Android hides TYPE_APPLICATION_OVERLAY over Settings via HIDE_NON_SYSTEM_OVERLAY_WINDOWS)
            if (app.repository.isProtectedScreenCurrentlyBlocked(detectedReason)) {
                val wentHome = performGlobalAction(GLOBAL_ACTION_HOME)
                if (!wentHome) {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                }
                scope.launch {
                    app.repository.onProtectedSettingsPageDetected(detectedReason)
                }
            }
        } else {
            scope.launch {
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
        stopLivePolling()
        // Keep watching; no fake data emitted
    }

    override fun onDestroy() {
        super.onDestroy()
        stopLivePolling()
        if (instance === this) {
            instance = null
        }
        val app = application as ProtectorApp
        app.repository.onServiceRestartResetMultiAccountVerification()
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
