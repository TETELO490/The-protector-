package com.theprotector.mt5.data.repository

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.theprotector.mt5.ProtectorApp
import com.theprotector.mt5.data.db.EventLogEntity
import com.theprotector.mt5.data.db.ProtectorDatabase
import com.theprotector.mt5.data.db.RulesEntity
import com.theprotector.mt5.data.model.AccountMode
import com.theprotector.mt5.data.model.AppLockMethod
import com.theprotector.mt5.data.model.AppLockState
import com.theprotector.mt5.data.model.BypassRequestType
import com.theprotector.mt5.data.model.GUARD_CONTROL_TYPES
import com.theprotector.mt5.data.model.GuardControlState
import com.theprotector.mt5.data.model.Mt5Snapshot
import com.theprotector.mt5.data.model.OverlayDecision
import com.theprotector.mt5.data.model.OverlayType
import com.theprotector.mt5.data.model.PendingSessionTimesState
import com.theprotector.mt5.data.model.PendingTier2Item
import com.theprotector.mt5.data.model.ProtectorUiState
import com.theprotector.mt5.data.model.RulesConfig
import com.theprotector.mt5.data.model.SessionType
import com.theprotector.mt5.data.model.Tier2FieldKey
import com.theprotector.mt5.data.model.TimeIntegrityState
import com.theprotector.mt5.data.model.UNKNOWN_MT5_TEXT
import com.theprotector.mt5.data.model.UninstallLockState
import com.theprotector.mt5.data.store.AnchorData
import com.theprotector.mt5.data.store.ProtectorDataStore
import com.theprotector.mt5.domain.DisciplineEngine
import com.theprotector.mt5.domain.NetworkTimeSync
import com.theprotector.mt5.domain.SessionClock
import com.theprotector.mt5.overlay.OverlayController
import com.theprotector.mt5.security.AppLockCrypto
import com.theprotector.mt5.util.AlertNotifier
import com.theprotector.mt5.util.PermissionChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class ProtectorRepository(private val context: Context) {

    private val database = ProtectorDatabase.getInstance(context)
    private val dao = database.protectorDao()
    private val dataStore = ProtectorDataStore(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()

    private val overlayController = OverlayController(
        context = context,
        onModeChosen = { chosenMode ->
            scope.launch {
                selectAccountMode(chosenMode)
            }
        },
        onUserDismissedOverlay = {
            scope.launch {
                mutex.withLock {
                    latestSnapshot = latestSnapshot.copy(isMt5Foreground = false)
                    blockedSettingsReason = null
                    lastSettingsBlockElapsedMs = 0L
                    lastHardLockKickElapsedMs = 0L
                    currentOverlayType = OverlayType.NONE
                    evaluateLocked(false, null, null)
                }
            }
        },
        appLockVerifyPin = { pin -> verifyAppLockPinSync(pin) },
        appLockVerifyPattern = { dots -> verifyAppLockPatternSync(dots) },
        appLockStatusProvider = {
            com.theprotector.mt5.overlay.AppLockOverlayConfig(
                method = appLockMethodCached,
                hasPin = appLockHasPinCached,
                hasPattern = appLockHasPatternCached,
                lockoutRemainingSec = getAppLockLockoutRemainingSec()
            )
        },
        onMt5AppLockUnlocked = {
            mt5UnlockedForCurrentVisit = true
            lastMt5UnlockedVisitSeenMs = SessionClock.elapsedRealtime()
            scope.launch {
                mutex.withLock {
                    logEvent("SECURITY", "MT5/MT4 unlocked via App Lock", System.currentTimeMillis())
                    evaluateLocked(null, null, null)
                }
            }
        }
    )

    private val _uiState = MutableStateFlow(ProtectorUiState())
    val uiState: StateFlow<ProtectorUiState> = _uiState.asStateFlow()

    val recentEventsFlow: Flow<List<EventLogEntity>> = dao.observeRecentEvents()

    @Volatile
    private var latestSnapshot: Mt5Snapshot = Mt5Snapshot()

    @Volatile
    private var blockedSettingsReason: String? = null

    @Volatile
    private var lastNetworkSyncAttemptElapsedMs: Long = 0L

    @Volatile
    private var testingBypassCached: Boolean = false

    @Volatile
    private var protectionStartedCached: Boolean = false

    @Volatile
    private var guardControlsCached: Map<BypassRequestType, GuardControlState> =
        GUARD_CONTROL_TYPES.associateWith { GuardControlState(type = it, active = true) }

    @Volatile
    private var lastSettingsBlockElapsedMs: Long = 0L

    @Volatile
    private var lastLoggedBlockReason: String? = null

    @Volatile
    private var lastLoggedBlockElapsedMs: Long = 0L

    @Volatile
    private var currentOverlayType: OverlayType = OverlayType.NONE

    @Volatile
    private var activeRulesCached: RulesConfig = RulesConfig()

    @Volatile
    private var sessionLockedCached: Boolean = false

    @Volatile
    private var lockedUntilEpochMsCached: Long = 0L

    @Volatile
    private var lockedUntilLabelCached: String = ""

    @Volatile
    private var lockReasonCached: String = ""

    @Volatile
    private var monitorLockActiveCached: Boolean = false

    @Volatile
    private var lastKnownOpenPositionsCached: Int = 0

    @Volatile
    private var tamperDetectedCached: Boolean = false

    @Volatile
    private var tamperReasonCached: String = ""

    @Volatile
    private var lastTrustedWallMsCached: Long = 0L

    @Volatile
    private var lastTrustedElapsedMsCached: Long = 0L

    @Volatile
    private var lastTrustedBootCountCached: Int = -1

    @Volatile
    private var lastHardLockKickElapsedMs: Long = 0L

    @Volatile
    private var lastHardLockTickElapsedMs: Long = 0L

    @Volatile
    private var appLockEnabledCached: Boolean = false

    @Volatile
    private var appLockMt5EnabledCached: Boolean = true

    @Volatile
    private var appLockMethodCached: AppLockMethod = AppLockMethod.BOTH

    @Volatile
    private var appLockHasPinCached: Boolean = false

    @Volatile
    private var appLockHasPatternCached: Boolean = false

    @Volatile
    private var appLockPinHashCached: String = ""

    @Volatile
    private var appLockPatternHashCached: String = ""

    @Volatile
    private var appLockFailedAttemptsCached: Int = 0

    @Volatile
    private var appLockLockoutUntilMsCached: Long = 0L

    @Volatile
    private var mt5UnlockedForCurrentVisit: Boolean = false

    @Volatile
    private var lastMt5UnlockedVisitSeenMs: Long = 0L

    fun isFullLockOverlayActive(): Boolean {
        return when (currentOverlayType) {
            OverlayType.ACCESSIBILITY_OFF_LOCK,
            OverlayType.SETTINGS_PROTECT_BLOCK,
            OverlayType.TIME_TAMPER_LOCK,
            OverlayType.OUTSIDE_SESSION_LOCK,
            OverlayType.SESSION_FULL_LOCK,
            OverlayType.MODE_PROMPT,
            OverlayType.MONITOR_NEW_ORDER_BLOCK,
            OverlayType.PROP_SECOND_SETUP_BLOCK,
            OverlayType.APP_LOCK_MT5 -> true
            else -> false
        }
    }

    private fun isAppLockRequiredForMt5(): Boolean {
        if (!appLockEnabledCached || !appLockMt5EnabledCached) return false
        val hasAnyConfigured = appLockHasPinCached || appLockHasPatternCached
        if (!hasAnyConfigured) return false
        return !mt5UnlockedForCurrentVisit
    }

    fun getAppLockLockoutRemainingSec(): Long {
        val rem = appLockLockoutUntilMsCached - System.currentTimeMillis()
        return if (rem > 0L) ((rem + 999L) / 1000L) else 0L
    }

    private fun recordAppLockFailureSync() {
        val nextAttempts = appLockFailedAttemptsCached + 1
        val nextLockout = if (nextAttempts >= AppLockCrypto.MAX_FAILED_ATTEMPTS) {
            System.currentTimeMillis() + AppLockCrypto.LOCKOUT_DURATION_MS
        } else {
            0L
        }
        appLockFailedAttemptsCached = if (nextLockout > 0L) 0 else nextAttempts
        appLockLockoutUntilMsCached = nextLockout
        val saveAttempts = appLockFailedAttemptsCached
        scope.launch {
            dataStore.setAppLockLockout(saveAttempts, nextLockout)
            if (nextLockout > 0L) {
                logEvent("SECURITY", "App Lock: 5 wrong attempts — locked for 30s", System.currentTimeMillis())
            }
        }
    }

    private fun clearAppLockFailuresSync() {
        if (appLockFailedAttemptsCached != 0 || appLockLockoutUntilMsCached != 0L) {
            appLockFailedAttemptsCached = 0
            appLockLockoutUntilMsCached = 0L
            scope.launch {
                dataStore.setAppLockLockout(0, 0L)
            }
        }
    }

    fun verifyAppLockPinSync(pin: String): Pair<Boolean, String> {
        val rem = getAppLockLockoutRemainingSec()
        if (rem > 0L) return false to "Too many wrong attempts. Wait ${rem}s."
        if (appLockPinHashCached.isBlank()) return false to "No PIN is configured."
        val ok = AppLockCrypto.verifySecret(pin.trim(), appLockPinHashCached)
        return if (ok) {
            clearAppLockFailuresSync()
            true to "PIN verified."
        } else {
            recordAppLockFailureSync()
            val afterRem = getAppLockLockoutRemainingSec()
            if (afterRem > 0L) {
                false to "Too many wrong attempts. Wait ${afterRem}s."
            } else {
                val left = (AppLockCrypto.MAX_FAILED_ATTEMPTS - appLockFailedAttemptsCached).coerceAtLeast(1)
                false to "Incorrect PIN ($left attempts left before cooldown)."
            }
        }
    }

    fun verifyAppLockPatternSync(dots: List<Int>): Pair<Boolean, String> {
        val rem = getAppLockLockoutRemainingSec()
        if (rem > 0L) return false to "Too many wrong attempts. Wait ${rem}s."
        if (appLockPatternHashCached.isBlank()) return false to "No Pattern is configured."
        if (!AppLockCrypto.isValidPattern(dots)) return false to "Connect at least 4 dots."
        val ok = AppLockCrypto.verifySecret(AppLockCrypto.patternToKey(dots), appLockPatternHashCached)
        return if (ok) {
            clearAppLockFailuresSync()
            true to "Pattern verified."
        } else {
            recordAppLockFailureSync()
            val afterRem = getAppLockLockoutRemainingSec()
            if (afterRem > 0L) {
                false to "Too many wrong attempts. Wait ${afterRem}s."
            } else {
                val left = (AppLockCrypto.MAX_FAILED_ATTEMPTS - appLockFailedAttemptsCached).coerceAtLeast(1)
                false to "Incorrect Pattern ($left attempts left before cooldown)."
            }
        }
    }

    suspend fun setAppLockPin(pin: String): Pair<Boolean, String> = mutex.withLock {
        val clean = pin.trim()
        if (!AppLockCrypto.isValidPin(clean)) {
            return@withLock false to "PIN must be 4 to 6 digits."
        }
        val hash = AppLockCrypto.hashSecret(clean)
        dataStore.setAppLockPinHash(hash)
        appLockPinHashCached = hash
        appLockHasPinCached = true
        logEvent("SECURITY", "App Lock PIN updated", System.currentTimeMillis())
        evaluateLocked(null, null, null)
        return@withLock true to "PIN saved."
    }

    suspend fun setAppLockPattern(dots: List<Int>): Pair<Boolean, String> = mutex.withLock {
        if (!AppLockCrypto.isValidPattern(dots)) {
            return@withLock false to "Pattern must connect at least 4 dots."
        }
        val hash = AppLockCrypto.hashSecret(AppLockCrypto.patternToKey(dots))
        dataStore.setAppLockPatternHash(hash)
        appLockPatternHashCached = hash
        appLockHasPatternCached = true
        logEvent("SECURITY", "App Lock Pattern updated", System.currentTimeMillis())
        evaluateLocked(null, null, null)
        return@withLock true to "Pattern saved."
    }

    suspend fun setAppLockMethod(method: AppLockMethod): Pair<Boolean, String> = mutex.withLock {
        if (method == AppLockMethod.BOTH && (!appLockHasPinCached || !appLockHasPatternCached)) {
            return@withLock false to "Set both a PIN and a Pattern first."
        }
        if (method == AppLockMethod.PIN_ONLY && !appLockHasPinCached) {
            return@withLock false to "Set a PIN first."
        }
        if (method == AppLockMethod.PATTERN_ONLY && !appLockHasPatternCached) {
            return@withLock false to "Set a Pattern first."
        }
        dataStore.setAppLockMethod(method.name)
        appLockMethodCached = method
        mt5UnlockedForCurrentVisit = false
        logEvent("SECURITY", "App Lock method set to ${method.label}", System.currentTimeMillis())
        evaluateLocked(null, null, null)
        return@withLock true to "Unlock method set to ${method.label}."
    }

    suspend fun setAppLockEnabled(enabled: Boolean): Pair<Boolean, String> = mutex.withLock {
        if (enabled && !appLockHasPinCached && !appLockHasPatternCached) {
            return@withLock false to "Set a PIN or Pattern before enabling App Lock."
        }
        if (enabled) {
            val resolvedMethod = when {
                appLockHasPinCached && appLockHasPatternCached -> appLockMethodCached
                appLockHasPinCached -> AppLockMethod.PIN_ONLY
                else -> AppLockMethod.PATTERN_ONLY
            }
            dataStore.setAppLockMethod(resolvedMethod.name)
            appLockMethodCached = resolvedMethod
        }
        dataStore.setAppLockEnabled(enabled)
        appLockEnabledCached = enabled
        mt5UnlockedForCurrentVisit = false
        logEvent("SECURITY", if (enabled) "App Lock enabled" else "App Lock disabled", System.currentTimeMillis())
        evaluateLocked(null, null, null)
        return@withLock true to if (enabled) "App Lock enabled." else "App Lock disabled."
    }

    suspend fun setAppLockMt5Enabled(enabled: Boolean): Pair<Boolean, String> = mutex.withLock {
        dataStore.setAppLockMt5Enabled(enabled)
        appLockMt5EnabledCached = enabled
        mt5UnlockedForCurrentVisit = false
        logEvent("SECURITY", if (enabled) "MT5/MT4 PIN/Pattern lock enabled" else "MT5/MT4 PIN/Pattern lock disabled", System.currentTimeMillis())
        evaluateLocked(null, null, null)
        return@withLock true to if (enabled) "MT5/MT4 lock enabled." else "MT5/MT4 lock disabled."
    }

    fun lockMt5Now() {
        mt5UnlockedForCurrentVisit = false
    }

    /**
     * Zero-delay, lock-free synchronous hard-lock evaluation called directly from
     * AccessibilityService.onAccessibilityEvent() before any coroutine, DB read, mutex, or parsing.
     * Ensures MetaTrader cannot receive even a single tap when the session is closed or locked.
     */
    fun evaluateHardLockSync(): OverlayDecision? {
        if (testingBypassCached || !protectionStartedCached) return null
        val app = context.applicationContext as? ProtectorApp
        if (app?.isLicenseInitializedAndActive() != true) return null

        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val nowMs = if (lastTrustedWallMsCached > 0L &&
            lastTrustedBootCountCached >= 0 &&
            lastTrustedBootCountCached == bootCount &&
            nowElapsed >= lastTrustedElapsedMsCached
        ) {
            lastTrustedWallMsCached + (nowElapsed - lastTrustedElapsedMsCached)
        } else {
            System.currentTimeMillis()
        }

        if (tamperDetectedCached) {
            return OverlayDecision(
                type = OverlayType.TIME_TAMPER_LOCK,
                title = "The Protector 🔥 — Time Tamper Lock",
                message = "MT5/MT4 Locked — Manual clock change detected",
                secondaryText = tamperReasonCached.ifBlank { "Wait for network UTC verification or save Clear Tamper Lock (+24h) in Guard." }
            )
        }

        if (sessionLockedCached && nowMs < lockedUntilEpochMsCached) {
            val rules = activeRulesCached
            val sessionEval = SessionClock.evaluateSession(nowMs, rules)
            val label = lockedUntilLabelCached.ifBlank { sessionEval.nextSessionLabel }
            val remainingSec = ((lockedUntilEpochMsCached - nowMs).coerceAtLeast(0L) + 999L) / 1000L
            return OverlayDecision(
                type = OverlayType.SESSION_FULL_LOCK,
                title = "The Protector 🔥 - MT5/MT4 Locked",
                message = "Next session: $label",
                secondaryText = lockReasonCached,
                countdownRemainingSeconds = remainingSec
            )
        }

        val rules = activeRulesCached
        val sessionEval = SessionClock.evaluateSession(nowMs, rules)
        if (sessionEval.sessionType == SessionType.CLOSED &&
            !monitorLockActiveCached &&
            lastKnownOpenPositionsCached == 0
        ) {
            val remainingSec = ((sessionEval.nextSessionEpochMs - nowMs).coerceAtLeast(0L) + 999L) / 1000L
            return OverlayDecision(
                type = OverlayType.OUTSIDE_SESSION_LOCK,
                title = "The Protector 🔥 - MT5/MT4 Locked",
                message = "Next session ${sessionEval.nextSessionLabel}",
                secondaryText = "London: ${rules.londonStart}–${rules.londonEnd}  |  NY: ${rules.newYorkStart}–${rules.newYorkEnd} (SAST)",
                countdownRemainingSeconds = remainingSec
            )
        }

        return null
    }

    /**
     * Immediately renders a hard lock overlay on the main thread (0ms dispatch delay when called
     * from AccessibilityService.onAccessibilityEvent) and arms a brief hold so kicking MT5 back
     * to Home doesn't instantly flash away the countdown explanation.
     */
    fun showImmediateHardLockSync(decision: OverlayDecision) {
        currentOverlayType = decision.type
        lastHardLockKickElapsedMs = SessionClock.elapsedRealtime()
        latestSnapshot = latestSnapshot.copy(isMt5Foreground = true)
        if (Looper.myLooper() == Looper.getMainLooper()) {
            overlayController.update(decision)
        } else {
            mainHandler.post {
                overlayController.update(decision)
            }
        }
    }

    fun shouldThrottleBackgroundTickAfterHardLock(): Boolean {
        val elapsedNow = SessionClock.elapsedRealtime()
        if (elapsedNow - lastHardLockTickElapsedMs < 500L) return true
        lastHardLockTickElapsedMs = elapsedNow
        return false
    }

    companion object {
        const val TIER1_DELAY_MS = 24L * 60L * 60L * 1000L // Exact 24h after Save
        const val TIER1_ALLOW_WINDOW_MS = 30L * 60L * 1000L // 30-minute limited window after 24h
        const val NETWORK_SYNC_INTERVAL_MS = 10L * 60L * 1000L
        private const val SETTINGS_OVERLAY_HOLD_MS = 3_000L
        private const val HARD_LOCK_OVERLAY_HOLD_MS = 2_000L
        private const val SETTINGS_LOG_DEBOUNCE_MS = 2_000L
    }

    suspend fun initialize() {
        // Evaluate local state & arm volatile caches FIRST (0ms network wait on startup/reboot)
        mutex.withLock {
            val anchor = dataStore.getAnchor()
            testingBypassCached = anchor.testingBypassEnabled
            val nowElapsed = SessionClock.elapsedRealtime()
            val bootCount = SessionClock.getBootCount(context)
            val trustedMs = computeAndRecordClockAnchor(
                nowWall = System.currentTimeMillis(),
                nowElapsed = nowElapsed,
                bootCount = bootCount,
                anchor = anchor
            )
            val todaySast = SessionClock.todayDateSast(trustedMs)

            ensureDefaultActiveRules(todaySast, trustedMs)
            promoteDueChangesLocked(trustedMs, nowElapsed, bootCount)

            val activeRules = loadActiveRules()
            val sessionEval = SessionClock.evaluateSession(trustedMs, activeRules)
            if (dao.getSessionState() == null) {
                dao.upsertSessionState(DisciplineEngine.defaultSessionState(sessionEval))
            }

            evaluateLocked(null, null, null)
        }
        // Network UTC sync runs asynchronously OUTSIDE the mutex so it never delays locking MT5
        scope.launch {
            if (syncNetworkTimeIfNeeded(force = true)) {
                mutex.withLock {
                    evaluateLocked(null, null, null)
                }
            }
        }
    }

    suspend fun tick(mt5ForegroundFromUsageStats: Boolean?) {
        // Run network HTTP check OUTSIDE mutex so lock decisions never stall behind network timeouts
        syncNetworkTimeIfNeeded(force = false)
        mutex.withLock {
            evaluateLocked(mt5ForegroundFromUsageStats, null, null)
        }
    }

    suspend fun syncNetworkTimeNow(): Boolean {
        val synced = syncNetworkTimeIfNeeded(force = true)
        mutex.withLock {
            evaluateLocked(null, null, null)
        }
        return synced
    }

    suspend fun onMt5Snapshot(snapshot: Mt5Snapshot, accessibilityEnabled: Boolean) = mutex.withLock {
        latestSnapshot = snapshot
        blockedSettingsReason = null
        evaluateLocked(snapshot.isMt5Foreground, snapshot, accessibilityEnabled)
    }

    /**
     * Fast synchronous check called directly inside AccessibilityService before dispatching
     * coroutines, so GLOBAL_ACTION_HOME / overlay can fire instantaneously on Android 12-15.
     */
    fun isProtectedScreenCurrentlyBlocked(reason: String): Boolean {
        if (testingBypassCached || !protectionStartedCached) return false
        val app = context.applicationContext as? ProtectorApp
        if (app?.isLicenseInitializedAndActive() != true) return false
        return resolveGuardControlForSettingsReason(reason, guardControlsCached) != null
    }

    suspend fun onProtectedSettingsPageDetected(reason: String) = mutex.withLock {
        val nowElapsed = SessionClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        blockedSettingsReason = reason
        lastSettingsBlockElapsedMs = nowElapsed
        val shouldLog = lastLoggedBlockReason != reason || (nowElapsed - lastLoggedBlockElapsedMs) >= SETTINGS_LOG_DEBOUNCE_MS
        if (shouldLog) {
            lastLoggedBlockReason = reason
            lastLoggedBlockElapsedMs = nowElapsed
            logEvent("ANTI_BYPASS", "BLOCKED protected screen: $reason", nowWall)
        }
        evaluateLocked(null, null, null)
    }

    suspend fun onProtectedSettingsExited() = mutex.withLock {
        if (blockedSettingsReason != null) {
            val elapsedSinceBlock = SessionClock.elapsedRealtime() - lastSettingsBlockElapsedMs
            if (elapsedSinceBlock < SETTINGS_OVERLAY_HOLD_MS) return@withLock
            blockedSettingsReason = null
            evaluateLocked(null, null, null)
        }
    }

    fun clearSettingsBlockOverlayNow() {
        blockedSettingsReason = null
        lastSettingsBlockElapsedMs = 0L
        scope.launch {
            mutex.withLock {
                evaluateLocked(null, null, null)
            }
        }
    }

    suspend fun onTradingAppExitedForeground() = mutex.withLock {
        // Keep the instant hard-lock overlay visible briefly after kicking MT5 back to Home
        // so the user sees the countdown explanation instead of a blank flash.
        val elapsedSinceHardKick = SessionClock.elapsedRealtime() - lastHardLockKickElapsedMs
        if (lastHardLockKickElapsedMs > 0L && elapsedSinceHardKick < HARD_LOCK_OVERLAY_HOLD_MS) {
            return@withLock
        }
        if (latestSnapshot.isMt5Foreground) {
            latestSnapshot = latestSnapshot.copy(isMt5Foreground = false)
            evaluateLocked(false, null, null)
        }
        // Re-arm MT5/MT4 PIN & Pattern lock when the user leaves MT5/MT4
        if (mt5UnlockedForCurrentVisit) {
            val nowElapsed = SessionClock.elapsedRealtime()
            if (lastMt5UnlockedVisitSeenMs == 0L || nowElapsed - lastMt5UnlockedVisitSeenMs > 2_000L) {
                mt5UnlockedForCurrentVisit = false
            }
        }
    }

    suspend fun forceClearAllOverlaysForExpiredLicense() = mutex.withLock {
        latestSnapshot = latestSnapshot.copy(isMt5Foreground = false)
        blockedSettingsReason = null
        currentOverlayType = OverlayType.NONE
        mainHandler.post {
            overlayController.removeOverlay()
        }
        val current = _uiState.value
        if (current.overlayDecision.type != OverlayType.NONE) {
            _uiState.value = current.copy(overlayDecision = OverlayDecision(type = OverlayType.NONE))
        }
    }

    suspend fun onAccessibilityStateChanged(enabled: Boolean) = mutex.withLock {
        val anchor = dataStore.getAnchor()
        testingBypassCached = anchor.testingBypassEnabled
        val guards = ProtectorDataStore.parseGuardControls(anchor.guardControlsJson)
        val disableProtActive = guards[BypassRequestType.DISABLE_ACCESSIBILITY]?.active ?: true
        if (!anchor.testingBypassEnabled && !enabled && anchor.protectionStarted && disableProtActive) {
            AlertNotifier.showAccessibilityOffNotification(context)
            logEvent(
                category = "TAMPER",
                message = "Accessibility Service was turned OFF while protection is active",
                epochMs = System.currentTimeMillis()
            )
        } else if (enabled || anchor.testingBypassEnabled) {
            AlertNotifier.clearAccessibilityOffNotification(context)
            if (enabled && !anchor.accessibilityWasEnabled) {
                logEvent(
                    category = "SYSTEM",
                    message = "Accessibility Service connected and watching MT5/MT4 + Settings",
                    epochMs = System.currentTimeMillis()
                )
            }
        }
        dataStore.setAccessibilityWasEnabled(enabled)
        evaluateLocked(null, null, enabled)
    }

    suspend fun onTimeChangedBroadcast(action: String) = mutex.withLock {
        val anchor = dataStore.getAnchor()
        testingBypassCached = anchor.testingBypassEnabled
        if (anchor.testingBypassEnabled) return@withLock
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)

        val (driftDetected, driftReason) = SessionClock.detectDrift(
            nowWallMs = nowWall,
            nowElapsedMs = nowElapsed,
            nowBootCount = bootCount,
            lastWallMs = anchor.trustedWallClockMs,
            lastElapsedMs = anchor.trustedElapsedRealtimeMs,
            lastBootCount = anchor.trustedBootCount
        )

        val reason = if (driftDetected) driftReason else "Manual clock broadcast: $action"
        dataStore.saveClockAnchor(
            wallMs = anchor.trustedWallClockMs.takeIf { it > 0L } ?: nowWall,
            elapsedMs = nowElapsed,
            bootCount = bootCount,
            networkSynced = anchor.networkTimeSynced,
            networkSource = anchor.networkSource,
            tamperDetected = true,
            tamperReason = reason
        )

        logEvent("TAMPER", "Clock tamper attempt detected ($reason) — staying locked", anchor.trustedWallClockMs.takeIf { it > 0L } ?: nowWall)
        evaluateLocked(null, null, null)
    }

    suspend fun markProtectionStarted(): Boolean = mutex.withLock {
        val perms = PermissionChecker.checkAll(context)
        if (!perms.requiredReady) return false
        dataStore.setProtectionStarted(true)
        dataStore.setAccessibilityWasEnabled(perms.accessibilityEnabled)
        logEvent("SYSTEM", "Protection started by user", System.currentTimeMillis())
        evaluateLocked(null, null, null)
        return true
    }

    suspend fun selectAccountMode(mode: AccountMode) = mutex.withLock {
        if (mode == AccountMode.NONE) return@withLock
        val currentState = dao.getSessionState() ?: return@withLock
        val currentMode = runCatching { AccountMode.valueOf(currentState.accountMode) }.getOrDefault(AccountMode.NONE)
        if (currentMode != AccountMode.NONE) return@withLock

        dao.upsertSessionState(
            currentState.copy(
                accountMode = mode.name,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
        logEvent("MODE", "Session mode locked to ${mode.label}", System.currentTimeMillis())
        evaluateLocked(null, null, null)
    }

    // ---- FOMO PROTECTION TOGGLE (ON immediate; OFF auto-applies next London start) ----
    suspend fun setFomoProtection(turnOn: Boolean): Pair<Boolean, String> = mutex.withLock {
        val anchor = dataStore.getAnchor()
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = trustedNowLocked(anchor, nowElapsed, bootCount)
        val savedSast = SessionClock.formatDateTimeSast(trustedMs)
        val active = loadActiveRules()
        val londonLabel = active.londonStart.ifBlank { "08:50" }

        if (turnOn) {
            val wasPending = anchor.fomoPendingOff
            dataStore.setFomoState(
                enabled = true,
                pendingOff = false,
                savedAtEpochMs = 0L,
                savedAtSast = "",
                pendingOffDateSast = "",
                pendingOffEpochMs = 0L,
                pendingOffLabelSast = ""
            )
            val msg = if (wasPending) {
                "CANCELLED Pending FOMO Protection OFF | Active stays: ON | At: $savedSast"
            } else {
                "ACTIVATED FOMO Protection | Old: OFF | New: ON (immediate) | Saved: $savedSast | Activated: $savedSast"
            }
            logEvent("FOMO", msg, trustedMs)
            evaluateLocked(null, null, null)
            return@withLock true to "FOMO Protection is ON immediately."
        }

        if (!anchor.fomoProtectionEnabled) {
            return@withLock true to "FOMO Protection is already OFF."
        }

        val (effectiveDate, effectiveEpochMs) = SessionClock.nextLondonEffectiveDateAndEpoch(
            trustedEpochMs = trustedMs,
            londonStartHhMm = londonLabel
        )
        val appliesLabel = "$effectiveDate $londonLabel SAST"
        val restarted = anchor.fomoPendingOff
        dataStore.setFomoState(
            enabled = true,
            pendingOff = true,
            savedAtEpochMs = trustedMs,
            savedAtSast = savedSast,
            pendingOffDateSast = effectiveDate,
            pendingOffEpochMs = effectiveEpochMs,
            pendingOffLabelSast = appliesLabel
        )
        logEvent(
            "FOMO",
            "${if (restarted) "PENDING RESTARTED" else "PENDING SAVED"} FOMO Protection | Old: ON | New: OFF | Saved: $savedSast | Applies: $appliesLabel",
            trustedMs
        )
        evaluateLocked(null, null, null)
        return@withLock true to "Pending: OFF | Applies: $appliesLabel"
    }

    suspend fun cancelPendingFomoOff() = mutex.withLock {
        val anchor = dataStore.getAnchor()
        if (!anchor.fomoPendingOff) return@withLock
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = trustedNowLocked(anchor, nowElapsed, bootCount)
        val cancelledSast = SessionClock.formatDateTimeSast(trustedMs)
        val oldLabel = anchor.fomoPendingOffLabelSast
        dataStore.setFomoState(
            enabled = true,
            pendingOff = false,
            savedAtEpochMs = 0L,
            savedAtSast = "",
            pendingOffDateSast = "",
            pendingOffEpochMs = 0L,
            pendingOffLabelSast = ""
        )
        logEvent(
            "FOMO",
            "CANCELLED Pending FOMO Protection | Active stays: ON | Cancelled Pending: OFF (was $oldLabel) | At: $cancelledSast",
            trustedMs
        )
        evaluateLocked(null, null, null)
    }

    // ---- TIER 2 PER-SETTING SAVE / RESTART / CANCEL (next London start after Save) ----
    suspend fun saveTier2Setting(key: Tier2FieldKey, encodedValue: String): Pair<Boolean, String> = mutex.withLock {
        if (key == Tier2FieldKey.LIVE_DEPOSITS_PER_SESSION) {
            return@withLock false to "Live accounts are locked to strictly 1 deposit per session."
        }
        val anchor = dataStore.getAnchor()
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = trustedNowLocked(anchor, nowElapsed, bootCount)
        val savedSast = SessionClock.formatDateTimeSast(trustedMs)
        val active = loadActiveRules()
        val londonLabel = active.londonStart.ifBlank { "08:50" }
        val (effectiveDate, effectiveEpochMs) = SessionClock.nextLondonEffectiveDateAndEpoch(
            trustedEpochMs = trustedMs,
            londonStartHhMm = londonLabel
        )
        val appliesLabel = "$effectiveDate $londonLabel SAST"
        val cleanEncoded = encodedValue.trim()
        val displayNew = formatEncodedTier2(key, cleanEncoded)
        val activeDisplay = formatActiveTier2(key, active)

        val pendingMap = ProtectorDataStore.parsePendingTier2Map(anchor.pendingTier2Json).toMutableMap()
        if (displayNew == activeDisplay) {
            if (pendingMap.remove(key) != null) {
                dataStore.savePendingTier2Map(pendingMap)
                logEvent(
                    key.category,
                    "CANCELLED Pending ${key.label} (matches Active $activeDisplay) | At: $savedSast",
                    trustedMs
                )
                evaluateLocked(null, null, null)
            }
            return@withLock true to "${key.label} already Active: $activeDisplay"
        }

        val restarted = pendingMap.containsKey(key)
        pendingMap[key] = PendingTier2Item(
            key = key,
            encodedValue = cleanEncoded,
            displayValue = displayNew,
            savedAtEpochMs = trustedMs,
            savedAtSast = savedSast,
            appliesAtEpochMs = effectiveEpochMs,
            appliesDateSast = effectiveDate,
            appliesLabelSast = appliesLabel
        )
        dataStore.savePendingTier2Map(pendingMap)
        logEvent(
            key.category,
            "${if (restarted) "PENDING RESTARTED" else "PENDING SAVED"} ${key.label} | Old: $activeDisplay | New: $displayNew | Saved: $savedSast | Applies: $appliesLabel",
            trustedMs
        )
        evaluateLocked(null, null, null)
        return@withLock true to "${key.label} saved — Pending: $displayNew | Applies: $appliesLabel"
    }

    suspend fun cancelPendingTier2Setting(key: Tier2FieldKey) = mutex.withLock {
        val anchor = dataStore.getAnchor()
        val pendingMap = ProtectorDataStore.parsePendingTier2Map(anchor.pendingTier2Json).toMutableMap()
        val removed = pendingMap.remove(key) ?: return@withLock
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = trustedNowLocked(anchor, nowElapsed, bootCount)
        val cancelledSast = SessionClock.formatDateTimeSast(trustedMs)
        val activeDisplay = formatActiveTier2(key, loadActiveRules())
        dataStore.savePendingTier2Map(pendingMap)
        logEvent(
            key.category,
            "CANCELLED Pending ${key.label} | Active stays: $activeDisplay | Cancelled Pending: ${removed.displayValue} (was ${removed.appliesLabelSast}) | At: $cancelledSast",
            trustedMs
        )
        evaluateLocked(null, null, null)
    }

    // ---- TIER 1 SESSION TIMES (ALWAYS EDITABLE, AUTO-APPLIES EXACTLY 24H AFTER SAVE) ----
    suspend fun saveSessionTimes(
        londonStart: String,
        londonEnd: String,
        newYorkStart: String,
        newYorkEnd: String
    ): Pair<Boolean, String> = mutex.withLock {
        val anchor = dataStore.getAnchor()
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = trustedNowLocked(anchor, nowElapsed, bootCount)
        val savedSast = SessionClock.formatDateTimeSast(trustedMs)

        val ls = londonStart.trim()
        val le = londonEnd.trim()
        val ns = newYorkStart.trim()
        val ne = newYorkEnd.trim()
        val active = loadActiveRules()
        val oldStr = "London ${active.londonStart}-${active.londonEnd}, NY ${active.newYorkStart}-${active.newYorkEnd}"
        val newStr = "London $ls-$le, NY $ns-$ne"

        val existing = ProtectorDataStore.parsePendingSessionTimes(anchor.pendingSessionTimesJson)
        if (ls == active.londonStart && le == active.londonEnd && ns == active.newYorkStart && ne == active.newYorkEnd) {
            if (existing != null) {
                dataStore.savePendingSessionTimes(null)
                logEvent(
                    "TIER 1",
                    "CANCELLED Pending Session Times (matches Active: $oldStr) | At: $savedSast",
                    trustedMs
                )
                evaluateLocked(null, null, null)
            }
            return@withLock true to "Session times already Active: $oldStr"
        }

        val appliesAtEpochMs = trustedMs + TIER1_DELAY_MS
        val appliesElapsedMs = nowElapsed + TIER1_DELAY_MS
        val appliesLabel = SessionClock.formatDateTimeSast(appliesAtEpochMs)
        val pending = PendingSessionTimesState(
            londonStart = ls,
            londonEnd = le,
            newYorkStart = ns,
            newYorkEnd = ne,
            savedAtEpochMs = trustedMs,
            savedAtSast = savedSast,
            appliesAtEpochMs = appliesAtEpochMs,
            appliesElapsedMs = appliesElapsedMs,
            bootCount = bootCount,
            appliesLabelSast = appliesLabel
        )
        dataStore.savePendingSessionTimes(pending)
        logEvent(
            "TIER 1",
            "${if (existing != null) "PENDING RESTARTED" else "PENDING SAVED"} Session Times | Old: $oldStr | New: $newStr | Saved: $savedSast | Applies: $appliesLabel",
            trustedMs
        )
        evaluateLocked(null, null, null)
        return@withLock true to "Pending Session Times saved — Applies automatically: $appliesLabel"
    }

    suspend fun cancelPendingSessionTimes() = mutex.withLock {
        val anchor = dataStore.getAnchor()
        val existing = ProtectorDataStore.parsePendingSessionTimes(anchor.pendingSessionTimesJson) ?: return@withLock
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = trustedNowLocked(anchor, nowElapsed, bootCount)
        val cancelledSast = SessionClock.formatDateTimeSast(trustedMs)
        val a = loadActiveRules()
        dataStore.savePendingSessionTimes(null)
        logEvent(
            "TIER 1",
            "CANCELLED Pending Session Times | Active stays: London ${a.londonStart}-${a.londonEnd}, NY ${a.newYorkStart}-${a.newYorkEnd} | Cancelled Pending: London ${existing.londonStart}-${existing.londonEnd}, NY ${existing.newYorkStart}-${existing.newYorkEnd} | At: $cancelledSast",
            trustedMs
        )
        evaluateLocked(null, null, null)
    }

    // ---- TIER 1 GUARD PROTECTIONS (ON immediate; OFF auto-applies 24h after Save) ----
    suspend fun saveGuardProtection(type: BypassRequestType, turnOn: Boolean): Pair<Boolean, String> = mutex.withLock {
        if (type == BypassRequestType.SESSION_TIMES) return@withLock false to "Use Settings -> Session Times."
        val anchor = dataStore.getAnchor()
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = trustedNowLocked(anchor, nowElapsed, bootCount)
        val savedSast = SessionClock.formatDateTimeSast(trustedMs)
        val guards = ProtectorDataStore.parseGuardControls(anchor.guardControlsJson).toMutableMap()
        val current = guards[type] ?: GuardControlState(type = type, active = true)

        if (turnOn) {
            if (current.active && !current.pendingOff) {
                return@withLock true to "${type.label} is already ON."
            }
            guards[type] = GuardControlState(type = type, active = true)
            guardControlsCached = guards.toMap()
            dataStore.saveGuardControls(guards)
            logEvent(
                "TIER 1",
                when {
                    current.pendingOff -> "CANCELLED Pending ${type.label} | Active stays: Blocked | At: $savedSast"
                    current.isAllowedWindowOpen -> "RE-BLOCKED ${type.label} | Window closed manually | At: $savedSast"
                    else -> "ACTIVATED ${type.label} | Active: Blocked (immediate) | Saved: $savedSast"
                },
                trustedMs
            )
            evaluateLocked(null, null, null)
            return@withLock true to "${type.label} is now Blocked immediately."
        }

        if (!current.active && current.windowExpiresAtEpochMs > trustedMs && type != BypassRequestType.TIME_CHANGE) {
            val remSec = computeRemainingSec(
                current.windowExpiresAtEpochMs,
                current.windowExpiresElapsedMs,
                current.windowExpiresBootCount,
                trustedMs,
                nowElapsed,
                bootCount
            )
            return@withLock true to "Allowed window already open (${SessionClock.formatCountdown(remSec)} left)."
        }

        val appliesAtEpochMs = trustedMs + TIER1_DELAY_MS
        val appliesElapsedMs = nowElapsed + TIER1_DELAY_MS
        val appliesLabel = SessionClock.formatDateTimeSast(appliesAtEpochMs)
        val restarted = current.pendingOff
        guards[type] = GuardControlState(
            type = type,
            active = current.active,
            pendingOff = true,
            savedAtEpochMs = trustedMs,
            savedAtSast = savedSast,
            appliesAtEpochMs = appliesAtEpochMs,
            appliesElapsedMs = appliesElapsedMs,
            bootCount = bootCount,
            appliesLabelSast = appliesLabel
        )
        guardControlsCached = guards.toMap()
        dataStore.saveGuardControls(guards)
        val oldLbl = if (type == BypassRequestType.TIME_CHANGE) "LOCKED" else "Blocked"
        val newLbl = if (type == BypassRequestType.TIME_CHANGE) "CLEARED" else "Allowed (30-min window)"
        logEvent(
            "TIER 1",
            "${if (restarted) "PENDING RESTARTED" else "PENDING REQUESTED"} ${type.label} | Active: $oldLbl | Pending: $newLbl | Saved: $savedSast | Applies: $appliesLabel",
            trustedMs
        )
        evaluateLocked(null, null, null)
        return@withLock true to "Pending: $newLbl | Applies: $appliesLabel"
    }

    suspend fun cancelPendingGuardProtection(type: BypassRequestType) = mutex.withLock {
        val anchor = dataStore.getAnchor()
        val guards = ProtectorDataStore.parseGuardControls(anchor.guardControlsJson).toMutableMap()
        val current = guards[type] ?: return@withLock
        if (!current.pendingOff) return@withLock
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = trustedNowLocked(anchor, nowElapsed, bootCount)
        val cancelledSast = SessionClock.formatDateTimeSast(trustedMs)
        val oldLabel = current.appliesLabelSast
        guards[type] = GuardControlState(type = type, active = current.active)
        guardControlsCached = guards.toMap()
        dataStore.saveGuardControls(guards)
        val activeLbl = if (type == BypassRequestType.TIME_CHANGE) "LOCKED" else "Blocked"
        logEvent(
            "TIER 1",
            "CANCELLED Pending ${type.label} | Active stays: $activeLbl | Cancelled was: $oldLabel | At: $cancelledSast",
            trustedMs
        )
        evaluateLocked(null, null, null)
    }

    suspend fun setTestingBypass(enabled: Boolean) = mutex.withLock {
        val app = context.applicationContext as? ProtectorApp
        if (enabled && app?.isLicenseInitializedAndActive() != true) {
            return@withLock
        }
        testingBypassCached = enabled
        dataStore.setTestingBypass(enabled)
        if (enabled) {
            blockedSettingsReason = null
            currentOverlayType = OverlayType.NONE
            AlertNotifier.clearAccessibilityOffNotification(context)
            mainHandler.post {
                overlayController.removeOverlay()
            }
        } else {
            val perms = PermissionChecker.checkAll(context)
            if (app?.isLicenseInitializedAndActive() == true &&
                (perms.requiredReady || dataStore.getAnchor().protectionStarted)
            ) {
                com.theprotector.mt5.service.ProtectorForegroundService.start(context)
            }
        }
        evaluateLocked(null, null, null)
    }

    suspend fun applyAllPendingNowForTesting(): String = mutex.withLock {
        val anchor = dataStore.getAnchor()
        if (!anchor.testingBypassEnabled) {
            return@withLock "Enable Temporary Testing Bypass first."
        }
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = trustedNowLocked(anchor, nowElapsed, bootCount)
        ensureDefaultActiveRules(SessionClock.todayDateSast(trustedMs), trustedMs)

        var appliedCount = 0
        var activeEntity = dao.getRules("ACTIVE")

        // 1. Apply pending Session Times immediately
        val pendingSession = ProtectorDataStore.parsePendingSessionTimes(anchor.pendingSessionTimesJson)
        if (pendingSession != null) {
            activeEntity = activeEntity?.copy(
                londonStart = pendingSession.londonStart,
                londonEnd = pendingSession.londonEnd,
                newYorkStart = pendingSession.newYorkStart,
                newYorkEnd = pendingSession.newYorkEnd,
                updatedAtEpochMs = trustedMs
            )
            dataStore.savePendingSessionTimes(null)
            appliedCount += 1
        }

        // 2. Apply all pending Tier 2 settings immediately
        val pendingMap = ProtectorDataStore.parsePendingTier2Map(anchor.pendingTier2Json)
        if (pendingMap.isNotEmpty()) {
            val initialEntity = activeEntity
            if (initialEntity != null) {
                var acc: RulesEntity = initialEntity
                for ((_, item) in pendingMap) {
                    acc = applyTier2ItemToEntity(acc, item, trustedMs)
                    appliedCount += 1
                }
                activeEntity = acc
            }
            dataStore.savePendingTier2Map(emptyMap())
        }

        val finalEntity = activeEntity
        if (finalEntity != null && appliedCount > 0) {
            dao.upsertRules(finalEntity)
        }

        // 3. Apply all pending Tier 1 Guard control changes immediately
        val guards = ProtectorDataStore.parseGuardControls(anchor.guardControlsJson).toMutableMap()
        var guardsChanged = false
        for (type in GUARD_CONTROL_TYPES) {
            val g = guards[type] ?: continue
            if (!g.pendingOff) continue
            guardsChanged = true
            appliedCount += 1
            if (type == BypassRequestType.TIME_CHANGE) {
                guards[type] = GuardControlState(type = type, active = true)
                dataStore.saveClockAnchor(
                    wallMs = trustedMs,
                    elapsedMs = nowElapsed,
                    bootCount = bootCount,
                    networkSynced = anchor.networkTimeSynced,
                    networkSource = anchor.networkSource,
                    tamperDetected = false,
                    tamperReason = ""
                )
            } else {
                val windowEndMs = trustedMs + TIER1_ALLOW_WINDOW_MS
                val windowEndElapsed = nowElapsed + TIER1_ALLOW_WINDOW_MS
                guards[type] = GuardControlState(
                    type = type,
                    active = false,
                    windowExpiresAtEpochMs = windowEndMs,
                    windowExpiresElapsedMs = windowEndElapsed,
                    windowExpiresBootCount = bootCount,
                    windowExpiresLabelSast = SessionClock.formatDateTimeSast(windowEndMs)
                )
            }
        }
        if (guardsChanged) {
            guardControlsCached = guards.toMap()
            dataStore.saveGuardControls(guards)
        }

        // 4. Apply pending FOMO OFF immediately
        if (anchor.fomoPendingOff) {
            dataStore.setFomoState(
                enabled = false,
                pendingOff = false,
                savedAtEpochMs = 0L,
                savedAtSast = "",
                pendingOffDateSast = "",
                pendingOffEpochMs = 0L,
                pendingOffLabelSast = ""
            )
            appliedCount += 1
        }

        evaluateLocked(null, null, null)
        return@withLock if (appliedCount > 0) {
            "Applied $appliedCount pending change${if (appliedCount == 1) "" else "s"} immediately (unlogged)."
        } else {
            "No pending changes to apply."
        }
    }

    suspend fun logSystemEvent(category: String, message: String) = mutex.withLock {
        logEvent(category, message, System.currentTimeMillis())
    }

    private fun trustedNowLocked(anchor: AnchorData, nowElapsed: Long, bootCount: Int): Long {
        return SessionClock.computeTrustedEpochMs(
            System.currentTimeMillis(),
            nowElapsed,
            bootCount,
            anchor.trustedWallClockMs,
            anchor.trustedElapsedRealtimeMs,
            anchor.trustedBootCount,
            anchor.tamperDetected
        )
    }

    private suspend fun syncNetworkTimeIfNeeded(force: Boolean): Boolean {
        val elapsedNow = SessionClock.elapsedRealtime()
        if (!force && lastNetworkSyncAttemptElapsedMs > 0L &&
            elapsedNow - lastNetworkSyncAttemptElapsedMs < NETWORK_SYNC_INTERVAL_MS
        ) {
            return false
        }
        lastNetworkSyncAttemptElapsedMs = elapsedNow

        // HTTP call runs strictly OUTSIDE mutex so lock overlays never wait on network timeouts
        val netResult = NetworkTimeSync.fetchNetworkUtcEpochMs() ?: return false
        return mutex.withLock {
            val anchor = dataStore.getAnchor()
            testingBypassCached = anchor.testingBypassEnabled
            val nowWall = System.currentTimeMillis()
            val bootCount = SessionClock.getBootCount(context)

            val wallSkewMs = kotlin.math.abs(nowWall - netResult.epochMs)
            val skewed = !anchor.testingBypassEnabled && wallSkewMs > SessionClock.DRIFT_THRESHOLD_MS
            val tamperDetected = anchor.tamperDetected || skewed
            val reason = when {
                skewed -> "Phone clock differs from network UTC by ${wallSkewMs / 1000L}s (${netResult.sourceHost})"
                else -> anchor.tamperReason
            }

            if (skewed && !anchor.tamperDetected) {
                logEvent("TAMPER", "Network UTC check flagged clock jump: $reason", netResult.epochMs)
            }

            dataStore.saveClockAnchor(
                wallMs = netResult.epochMs,
                elapsedMs = SessionClock.elapsedRealtime(),
                bootCount = bootCount,
                networkSynced = true,
                networkSource = netResult.sourceHost,
                tamperDetected = tamperDetected,
                tamperReason = reason
            )
            tamperDetectedCached = tamperDetected
            tamperReasonCached = reason
            lastTrustedWallMsCached = netResult.epochMs
            lastTrustedElapsedMsCached = SessionClock.elapsedRealtime()
            lastTrustedBootCountCached = bootCount
            true
        }
    }

    private suspend fun evaluateLocked(
        mt5ForegroundOverride: Boolean?,
        explicitSnapshot: Mt5Snapshot?,
        accessibilityOverride: Boolean?
    ) {
        var anchor = dataStore.getAnchor()
        testingBypassCached = anchor.testingBypassEnabled
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)

        val trustedMs = computeAndRecordClockAnchor(nowWall, nowElapsed, bootCount, anchor)
        val todaySast = SessionClock.todayDateSast(trustedMs)
        ensureDefaultActiveRules(todaySast, trustedMs)
        promoteDueChangesLocked(trustedMs, nowElapsed, bootCount)

        anchor = dataStore.getAnchor()
        testingBypassCached = anchor.testingBypassEnabled
        val activeRules = loadActiveRules()
        val pendingTier2Map = ProtectorDataStore.parsePendingTier2Map(anchor.pendingTier2Json)
        val rawPendingSession = ProtectorDataStore.parsePendingSessionTimes(anchor.pendingSessionTimesJson)
        val pendingSession = rawPendingSession?.copy(
            remainingSeconds = computeRemainingSec(
                rawPendingSession.appliesAtEpochMs,
                rawPendingSession.appliesElapsedMs,
                rawPendingSession.bootCount,
                trustedMs,
                nowElapsed,
                bootCount
            )
        )
        val rawGuards = ProtectorDataStore.parseGuardControls(anchor.guardControlsJson)
        val guardsWithRemaining = rawGuards.mapValues { (_, g) ->
            when {
                g.pendingOff -> g.copy(
                    remainingSeconds = computeRemainingSec(
                        g.appliesAtEpochMs,
                        g.appliesElapsedMs,
                        g.bootCount,
                        trustedMs,
                        nowElapsed,
                        bootCount
                    )
                )
                !g.active && g.windowExpiresAtEpochMs > 0L -> g.copy(
                    windowRemainingSeconds = computeRemainingSec(
                        g.windowExpiresAtEpochMs,
                        g.windowExpiresElapsedMs,
                        g.windowExpiresBootCount,
                        trustedMs,
                        nowElapsed,
                        bootCount
                    )
                )
                else -> g
            }
        }
        protectionStartedCached = anchor.protectionStarted
        guardControlsCached = guardsWithRemaining

        val perms = PermissionChecker.checkAll(context)
        val effectiveAccessibility = accessibilityOverride ?: perms.accessibilityEnabled
        val disableAccProtOn = guardsWithRemaining[BypassRequestType.DISABLE_ACCESSIBILITY]?.active ?: true

        if (!anchor.testingBypassEnabled && anchor.protectionStarted && !effectiveAccessibility && disableAccProtOn) {
            AlertNotifier.showAccessibilityOffNotification(context)
            if (anchor.accessibilityWasEnabled) {
                logEvent("TAMPER", "Accessibility Service detected OFF", trustedMs)
                dataStore.setAccessibilityWasEnabled(false)
            }
        } else if (effectiveAccessibility || anchor.testingBypassEnabled) {
            AlertNotifier.clearAccessibilityOffNotification(context)
            if (effectiveAccessibility && !anchor.accessibilityWasEnabled) {
                dataStore.setAccessibilityWasEnabled(true)
            }
        }

        val sessionEval = SessionClock.evaluateSession(trustedMs, activeRules)
        val currentSessionState = dao.getSessionState()
            ?: DisciplineEngine.defaultSessionState(sessionEval)

        val baseSnapshot = explicitSnapshot ?: latestSnapshot
        val effectiveForeground = mt5ForegroundOverride ?: baseSnapshot.isMt5Foreground
        val snapshot = baseSnapshot.copy(isMt5Foreground = effectiveForeground)
        latestSnapshot = snapshot

        val result = DisciplineEngine.evaluate(
            previous = currentSessionState,
            sessionEval = sessionEval,
            rules = activeRules,
            snapshot = snapshot,
            accessibilityEnabled = effectiveAccessibility,
            nowElapsedMs = nowElapsed,
            bootCount = bootCount
        )

        if (!anchor.testingBypassEnabled) {
            dao.upsertSessionState(result.updatedState)
            for ((cat, msg) in result.logs) {
                logEvent(cat, msg, trustedMs)
            }
        }

        if (result.triggerDrawdownAlarm && !anchor.testingBypassEnabled) {
            AlertNotifier.triggerAlarmVibrationAndSound(context)
            AlertNotifier.showDrawdownAlertNotification(
                context,
                "⚠️ PnL -$${String.format("%.0f", activeRules.propRiskUsd)} - MAKE SURE HARD SL IS PLACED",
                "Countdown started (${activeRules.countdownMinutes}:00). Timer will not cancel."
            )
        }

        // Determine if any detected Android Settings page is still actively protected
        val settingsBlockReasonNow = blockedSettingsReason
        val matchingGuardControl = settingsBlockReasonNow?.let { reason ->
            resolveGuardControlForSettingsReason(reason, guardsWithRemaining)
        }
        val shouldBlockSettingsPage = matchingGuardControl != null

        // Build summary uninstallLock for Home status badge
        val activePendingGuard = GUARD_CONTROL_TYPES
            .mapNotNull { guardsWithRemaining[it]?.takeIf { c -> c.pendingOff } }
            .minByOrNull { it.remainingSeconds }
        val uninstallState = when {
            activePendingGuard != null -> UninstallLockState(
                requestActive = true,
                requestType = activePendingGuard.type,
                remainingSeconds = activePendingGuard.remainingSeconds
            )
            pendingSession != null -> UninstallLockState(
                requestActive = true,
                requestType = BypassRequestType.SESSION_TIMES,
                remainingSeconds = pendingSession.remainingSeconds
            )
            else -> UninstallLockState(requestActive = false)
        }

        val licenseActiveNow = (context.applicationContext as? ProtectorApp)?.isLicenseInitializedAndActive() ?: false
        // Sync App Lock volatile caches from DataStore anchor before overlay decision
        appLockEnabledCached = anchor.appLockEnabled
        appLockMt5EnabledCached = anchor.appLockMt5Enabled
        appLockMethodCached = runCatching { AppLockMethod.valueOf(anchor.appLockMethod) }.getOrDefault(AppLockMethod.BOTH)
        appLockPinHashCached = anchor.appLockPinHash
        appLockPatternHashCached = anchor.appLockPatternHash
        appLockHasPinCached = anchor.appLockPinHash.isNotBlank()
        appLockHasPatternCached = anchor.appLockPatternHash.isNotBlank()
        appLockFailedAttemptsCached = anchor.appLockFailedAttempts
        appLockLockoutUntilMsCached = anchor.appLockLockoutUntilMs

        if (snapshot.isMt5Foreground && mt5UnlockedForCurrentVisit) {
            lastMt5UnlockedVisitSeenMs = nowElapsed
        }

        val appLockBlocksMt5Now = snapshot.isMt5Foreground && isAppLockRequiredForMt5() && when (result.overlayDecision.type) {
            OverlayType.NONE,
            OverlayType.MODE_PROMPT,
            OverlayType.COUNTDOWN_BANNER,
            OverlayType.MONITOR_LOCK_BANNER -> true
            else -> false
        }

        val overlayToShow = when {
            anchor.testingBypassEnabled -> OverlayDecision(type = OverlayType.NONE)
            !licenseActiveNow -> OverlayDecision(type = OverlayType.NONE)

            anchor.protectionStarted && shouldBlockSettingsPage && matchingGuardControl != null -> {
                val msg = if (matchingGuardControl.pendingOff && matchingGuardControl.remainingSeconds > 0L) {
                    "Active: Blocked | Pending: Allowed in ${SessionClock.formatCountdown(matchingGuardControl.remainingSeconds)} (${matchingGuardControl.appliesLabelSast})"
                } else {
                    "Blocked! To deactivate, force stop, clear data, or uninstall, open Guard -> Allow Deactivate / Uninstall (+24h)."
                }
                OverlayDecision(
                    type = OverlayType.SETTINGS_PROTECT_BLOCK,
                    title = "The Protector 🔥 — Blocked",
                    message = msg,
                    secondaryText = "Blocked screen: $settingsBlockReasonNow",
                    countdownRemainingSeconds = if (matchingGuardControl.pendingOff) matchingGuardControl.remainingSeconds else 0L
                )
            }

            anchor.protectionStarted && anchor.tamperDetected && snapshot.isMt5Foreground -> {
                OverlayDecision(
                    type = OverlayType.TIME_TAMPER_LOCK,
                    title = "The Protector 🔥 — Time Tamper Lock",
                    message = "MT5/MT4 Locked — Manual clock change detected",
                    secondaryText = anchor.tamperReason.ifBlank { "Wait for network UTC verification or save Clear Tamper Lock (+24h) in Guard." }
                )
            }

            anchor.protectionStarted && appLockBlocksMt5Now && (perms.overlayGranted || (!effectiveAccessibility && snapshot.isMt5Foreground)) -> {
                OverlayDecision(
                    type = OverlayType.APP_LOCK_MT5,
                    title = "The Protector 🔥 — Unlock MT5/MT4",
                    message = when (appLockMethodCached) {
                        AppLockMethod.BOTH -> "Enter PIN and draw Pattern to unlock"
                        AppLockMethod.EITHER -> "Enter PIN or draw Pattern to unlock"
                        AppLockMethod.PIN_ONLY -> "Enter PIN to unlock"
                        AppLockMethod.PATTERN_ONLY -> "Draw Pattern to unlock"
                    },
                    secondaryText = "Unlocks access only — active trading rules still apply."
                )
            }

            anchor.protectionStarted && (perms.overlayGranted || (!effectiveAccessibility && snapshot.isMt5Foreground)) ->
                result.overlayDecision

            else -> OverlayDecision(type = OverlayType.NONE)
        }

        currentOverlayType = overlayToShow.type
        mainHandler.post {
            overlayController.update(overlayToShow)
        }

        val modeEnum = runCatching { AccountMode.valueOf(result.updatedState.accountMode) }
            .getOrDefault(AccountMode.NONE)

        val countdownSec = if (result.updatedState.countdownActive) {
            computeRemainingSec(
                result.updatedState.countdownEndEpochMs,
                result.updatedState.countdownEndElapsedMs,
                result.updatedState.countdownBootCount,
                trustedMs,
                nowElapsed,
                bootCount
            )
        } else 0L

        val fomoRemSec = if (anchor.fomoPendingOff && anchor.fomoPendingOffEpochMs > 0L) {
            ((anchor.fomoPendingOffEpochMs - trustedMs).coerceAtLeast(0L) + 999L) / 1000L
        } else 0L

        val readStatus = when {
            !effectiveAccessibility -> "Accessibility Service OFF"
            !snapshot.isMt5Foreground -> UNKNOWN_MT5_TEXT
            !snapshot.isTradeTabDetected -> UNKNOWN_MT5_TEXT
            !snapshot.hasAccountData -> UNKNOWN_MT5_TEXT
            else -> "Reading MT5 Trade tab"
        }

        // Refresh volatile caches used by zero-delay synchronous hard-lock checks
        activeRulesCached = activeRules
        sessionLockedCached = result.updatedState.isSessionLocked
        lockedUntilEpochMsCached = result.updatedState.lockedUntilEpochMs
        lockedUntilLabelCached = result.updatedState.lockedUntilLabel
        lockReasonCached = result.updatedState.lockReason
        monitorLockActiveCached = result.updatedState.isMonitorLockActive
        lastKnownOpenPositionsCached = result.updatedState.lastKnownOpenPositions
        tamperDetectedCached = anchor.tamperDetected
        tamperReasonCached = anchor.tamperReason
        lastTrustedWallMsCached = trustedMs
        lastTrustedElapsedMsCached = nowElapsed
        lastTrustedBootCountCached = bootCount

        _uiState.value = ProtectorUiState(
            currentSastDate = sessionEval.dateSast,
            currentSastTime = sessionEval.timeSast,
            currentSession = sessionEval.sessionType,
            nextSessionLabel = sessionEval.nextSessionLabel,
            nextSessionCountdownSeconds = ((sessionEval.nextSessionEpochMs - trustedMs).coerceAtLeast(0L)) / 1000L,
            accountMode = modeEnum,
            activeRules = activeRules,
            pendingTier2Items = pendingTier2Map,
            pendingSessionTimes = pendingSession,
            guardControls = guardsWithRemaining,
            fomoProtectionEnabled = anchor.fomoProtectionEnabled,
            fomoPendingOff = anchor.fomoPendingOff,
            fomoSavedAtEpochMs = anchor.fomoSavedAtEpochMs,
            fomoSavedAtSast = anchor.fomoSavedAtSast,
            fomoPendingOffDateSast = anchor.fomoPendingOffDateSast,
            fomoPendingOffEpochMs = anchor.fomoPendingOffEpochMs,
            fomoPendingOffLabelSast = anchor.fomoPendingOffLabelSast,
            fomoPendingRemainingSeconds = fomoRemSec,
            mt5Snapshot = snapshot,
            permissions = perms.copy(accessibilityEnabled = effectiveAccessibility),
            overlayDecision = overlayToShow,
            sessionLocked = if (anchor.testingBypassEnabled) false else (result.updatedState.isSessionLocked || anchor.tamperDetected),
            sessionLockReason = if (anchor.testingBypassEnabled) "" else if (anchor.tamperDetected) "Time tamper lock: ${anchor.tamperReason}" else result.updatedState.lockReason,
            monitorLockActive = if (anchor.testingBypassEnabled) false else result.updatedState.isMonitorLockActive,
            countdownActive = result.updatedState.countdownActive,
            countdownRemainingSeconds = countdownSec,
            countdownTriggerPnl = result.updatedState.countdownTriggerPnl,
            setupsUsedThisSession = result.updatedState.setupsUsedSession,
            setupsUsedToday = result.updatedState.setupsUsedToday,
            depositsUsedThisSession = result.updatedState.depositsUsedSession,
            lastKnownBalance = result.updatedState.lastKnownBalance,
            uninstallLock = uninstallState,
            timeIntegrity = TimeIntegrityState(
                tamperDetected = anchor.tamperDetected,
                networkTimeSynced = anchor.networkTimeSynced,
                networkSource = anchor.networkSource,
                lastReason = anchor.tamperReason,
                lastTrustedEpochMs = trustedMs
            ),
            protectionStarted = anchor.protectionStarted,
            testingBypassEnabled = anchor.testingBypassEnabled,
            appLock = AppLockState(
                enabled = anchor.appLockEnabled,
                lockMt5Enabled = anchor.appLockMt5Enabled,
                method = appLockMethodCached,
                hasPin = appLockHasPinCached,
                hasPattern = appLockHasPatternCached,
                failedAttempts = appLockFailedAttemptsCached,
                lockoutUntilEpochMs = appLockLockoutUntilMsCached
            ),
            lastReadError = readStatus,
            lastTrustedEpochMs = trustedMs
        )
    }

    private fun resolveGuardControlForSettingsReason(
        reason: String,
        guards: Map<BypassRequestType, GuardControlState>
    ): GuardControlState? {
        // Unified Tier 1 "Allow Deactivate / Uninstall" 30-min window allows ALL 4 protected screens
        val masterAllow = guards[BypassRequestType.UNINSTALL]
        if (masterAllow != null && !masterAllow.active && masterAllow.windowExpiresAtEpochMs > 0L) {
            return null
        }

        val lower = reason.lowercase()
        val specificKey = when {
            lower.contains("accessibility") -> BypassRequestType.DISABLE_ACCESSIBILITY
            lower.contains("device admin") || lower.contains("uninstall") -> BypassRequestType.UNINSTALL
            lower.contains("clear data") || lower.contains("clear storage") -> BypassRequestType.CLEAR_DATA
            lower.contains("force stop") || lower.contains("app info") -> BypassRequestType.FORCE_STOP
            else -> BypassRequestType.UNINSTALL
        }
        val specificCtrl = guards[specificKey]
        if (specificCtrl != null && !specificCtrl.active && specificCtrl.windowExpiresAtEpochMs > 0L) {
            return null
        }
        if (lower.contains("app info")) {
            val forceCtrl = guards[BypassRequestType.FORCE_STOP]
            val clearCtrl = guards[BypassRequestType.CLEAR_DATA]
            val forceAllowed = forceCtrl != null && !forceCtrl.active && forceCtrl.windowExpiresAtEpochMs > 0L
            val clearAllowed = clearCtrl != null && !clearCtrl.active && clearCtrl.windowExpiresAtEpochMs > 0L
            if (forceAllowed && clearAllowed) return null
            return (forceCtrl?.takeIf { it.active } ?: clearCtrl?.takeIf { it.active } ?: masterAllow?.takeIf { it.active })
        }
        return specificCtrl?.takeIf { it.active } ?: masterAllow?.takeIf { it.active }
    }

    private suspend fun promoteDueChangesLocked(
        trustedMs: Long,
        nowElapsed: Long,
        bootCount: Int
    ) {
        val activatedSast = SessionClock.formatDateTimeSast(trustedMs)
        var anchor = dataStore.getAnchor()
        val activeEntity = dao.getRules("ACTIVE") ?: return

        // 1. Auto-apply Tier 1 Session Times EXACTLY 24h after Save (no return/confirm required)
        val pendingSession = ProtectorDataStore.parsePendingSessionTimes(anchor.pendingSessionTimesJson)
        if (pendingSession != null) {
            val remSec = computeRemainingSec(
                pendingSession.appliesAtEpochMs,
                pendingSession.appliesElapsedMs,
                pendingSession.bootCount,
                trustedMs,
                nowElapsed,
                bootCount
            )
            if (remSec <= 0L) {
                val oldStr = "London ${activeEntity.londonStart}-${activeEntity.londonEnd}, NY ${activeEntity.newYorkStart}-${activeEntity.newYorkEnd}"
                val newStr = "London ${pendingSession.londonStart}-${pendingSession.londonEnd}, NY ${pendingSession.newYorkStart}-${pendingSession.newYorkEnd}"
                dao.upsertRules(
                    activeEntity.copy(
                        londonStart = pendingSession.londonStart,
                        londonEnd = pendingSession.londonEnd,
                        newYorkStart = pendingSession.newYorkStart,
                        newYorkEnd = pendingSession.newYorkEnd,
                        updatedAtEpochMs = trustedMs
                    )
                )
                dataStore.savePendingSessionTimes(null)
                logEvent(
                    "TIER 1",
                    "ACTIVATED Session Times | Old: $oldStr | New: $newStr | Saved: ${pendingSession.savedAtSast} | Scheduled: ${pendingSession.appliesLabelSast} | Activated: $activatedSast",
                    trustedMs
                )
            }
        }

        // 2. Auto-apply Tier 1 Guard Protections (24h -> 30-min allowed window; auto-reblocks on expiry)
        val guards = ProtectorDataStore.parseGuardControls(anchor.guardControlsJson).toMutableMap()
        var guardsChanged = false
        for (type in GUARD_CONTROL_TYPES) {
            val g = guards[type] ?: continue

            // 2a. Auto-expire open 30-min allowed window back to Blocked
            if (!g.active && g.windowExpiresAtEpochMs > 0L && type != BypassRequestType.TIME_CHANGE) {
                val winRemSec = computeRemainingSec(
                    g.windowExpiresAtEpochMs,
                    g.windowExpiresElapsedMs,
                    g.windowExpiresBootCount,
                    trustedMs,
                    nowElapsed,
                    bootCount
                )
                if (winRemSec <= 0L) {
                    guards[type] = GuardControlState(type = type, active = true)
                    guardsChanged = true
                    logEvent(
                        "TIER 1",
                        "WINDOW EXPIRED ${type.label} | Blocking resumed automatically | Closed: ${g.windowExpiresLabelSast} | At: $activatedSast",
                        trustedMs
                    )
                    continue
                }
            }

            if (!g.pendingOff) continue
            val remSec = computeRemainingSec(
                g.appliesAtEpochMs,
                g.appliesElapsedMs,
                g.bootCount,
                trustedMs,
                nowElapsed,
                bootCount
            )
            if (remSec <= 0L) {
                guardsChanged = true
                if (type == BypassRequestType.TIME_CHANGE) {
                    guards[type] = GuardControlState(type = type, active = true)
                    anchor = dataStore.getAnchor()
                    dataStore.saveClockAnchor(
                        wallMs = trustedMs,
                        elapsedMs = nowElapsed,
                        bootCount = bootCount,
                        networkSynced = anchor.networkTimeSynced,
                        networkSource = anchor.networkSource,
                        tamperDetected = false,
                        tamperReason = ""
                    )
                    logEvent(
                        "TIER 1",
                        "ACTIVATED ${type.label} | Old: LOCKED | New: CLEARED | Saved: ${g.savedAtSast} | Scheduled: ${g.appliesLabelSast} | Activated: $activatedSast",
                        trustedMs
                    )
                } else {
                    val windowEndMs = trustedMs + TIER1_ALLOW_WINDOW_MS
                    val windowEndElapsed = nowElapsed + TIER1_ALLOW_WINDOW_MS
                    val windowEndLabel = SessionClock.formatDateTimeSast(windowEndMs)
                    guards[type] = GuardControlState(
                        type = type,
                        active = false,
                        windowExpiresAtEpochMs = windowEndMs,
                        windowExpiresElapsedMs = windowEndElapsed,
                        windowExpiresBootCount = bootCount,
                        windowExpiresLabelSast = windowEndLabel
                    )
                    logEvent(
                        "TIER 1",
                        "WINDOW OPENED (30m) ${type.label} | Active: Allowed until $windowEndLabel | Saved: ${g.savedAtSast} | Activated: $activatedSast",
                        trustedMs
                    )
                }
            }
        }
        if (guardsChanged) {
            guardControlsCached = guards.toMap()
            dataStore.saveGuardControls(guards)
        }

        // 3. Auto-apply Tier 2 settings & FOMO OFF strictly at next London start (never NY, never mid-session)
        var latestActive = dao.getRules("ACTIVE") ?: return
        val sessionEval = SessionClock.evaluateSession(trustedMs, latestActive.toConfig())
        val currentState = dao.getSessionState()
        val safeBetweenSessions = currentState == null || (
            currentState.lastKnownOpenPositions == 0 &&
                !currentState.isMonitorLockActive &&
                (sessionEval.sessionType == SessionType.CLOSED ||
                    currentState.setupsUsedSession == 0 ||
                    currentState.sessionKey != sessionEval.sessionKey)
            )
        if (!safeBetweenSessions) return

        anchor = dataStore.getAnchor()
        val pendingMap = ProtectorDataStore.parsePendingTier2Map(anchor.pendingTier2Json).toMutableMap()
        var tier2Changed = false
        for ((key, item) in pendingMap.toList()) {
            if (trustedMs >= item.appliesAtEpochMs && item.appliesAtEpochMs > 0L) {
                val oldDisplay = formatActiveTier2(key, latestActive.toConfig())
                latestActive = applyTier2ItemToEntity(latestActive, item, trustedMs)
                pendingMap.remove(key)
                tier2Changed = true
                logEvent(
                    key.category,
                    "ACTIVATED ${key.label} | Old: $oldDisplay | New: ${item.displayValue} | Saved: ${item.savedAtSast} | Scheduled: ${item.appliesLabelSast} | Activated: $activatedSast",
                    trustedMs
                )
            }
        }
        if (tier2Changed) {
            dao.upsertRules(latestActive)
            dataStore.savePendingTier2Map(pendingMap)
        }

        // 4. Auto-apply pending FOMO OFF at next London start
        if (anchor.fomoPendingOff && anchor.fomoPendingOffEpochMs > 0L && trustedMs >= anchor.fomoPendingOffEpochMs) {
            val savedSast = anchor.fomoSavedAtSast.ifBlank { "unknown" }
            val scheduledLabel = anchor.fomoPendingOffLabelSast
            dataStore.setFomoState(
                enabled = false,
                pendingOff = false,
                savedAtEpochMs = 0L,
                savedAtSast = "",
                pendingOffDateSast = "",
                pendingOffEpochMs = 0L,
                pendingOffLabelSast = ""
            )
            logEvent(
                "FOMO",
                "ACTIVATED FOMO Protection | Old: ON | New: OFF | Saved: $savedSast | Scheduled: $scheduledLabel | Activated: $activatedSast",
                trustedMs
            )
        }
    }

    private suspend fun computeAndRecordClockAnchor(
        nowWall: Long,
        nowElapsed: Long,
        bootCount: Int,
        anchor: AnchorData
    ): Long {
        val (driftDetected, driftReason) = SessionClock.detectDrift(
            nowWallMs = nowWall,
            nowElapsedMs = nowElapsed,
            nowBootCount = bootCount,
            lastWallMs = anchor.trustedWallClockMs,
            lastElapsedMs = anchor.trustedElapsedRealtimeMs,
            lastBootCount = anchor.trustedBootCount
        )

        val trustedMs = if (anchor.trustedWallClockMs > 0L &&
            anchor.trustedBootCount >= 0 &&
            anchor.trustedBootCount == bootCount
        ) {
            anchor.trustedWallClockMs + (nowElapsed - anchor.trustedElapsedRealtimeMs).coerceAtLeast(0L)
        } else {
            maxOf(nowWall, anchor.trustedWallClockMs)
        }

        val effectiveTamper = if (anchor.testingBypassEnabled) anchor.tamperDetected else (anchor.tamperDetected || driftDetected)
        val effectiveReason = when {
            !anchor.testingBypassEnabled && driftDetected -> driftReason
            effectiveTamper -> anchor.tamperReason
            else -> ""
        }

        if (driftDetected && !anchor.testingBypassEnabled) {
            logEvent("TAMPER", "Manual clock jump ignored & locked: $driftReason", trustedMs)
        }

        dataStore.saveClockAnchor(
            wallMs = trustedMs,
            elapsedMs = nowElapsed,
            bootCount = bootCount,
            networkSynced = anchor.networkTimeSynced,
            networkSource = anchor.networkSource,
            tamperDetected = effectiveTamper,
            tamperReason = effectiveReason
        )
        return trustedMs
    }

    private fun computeRemainingSec(
        targetEpochMs: Long,
        targetElapsedMs: Long,
        targetBootCount: Int,
        trustedNowMs: Long,
        nowElapsedMs: Long,
        bootCount: Int
    ): Long {
        val remMs = if (targetBootCount >= 0 && targetBootCount == bootCount) {
            targetElapsedMs - nowElapsedMs
        } else {
            targetEpochMs - trustedNowMs
        }
        return (remMs.coerceAtLeast(0L) + 999L) / 1000L
    }

    private suspend fun ensureDefaultActiveRules(todaySast: String, nowMs: Long) {
        if (dao.getRules("ACTIVE") == null) {
            dao.upsertRules(
                RulesEntity(
                    ruleType = "ACTIVE",
                    propRiskUsd = 20.0,
                    countdownMinutes = 2,
                    londonStart = "08:50",
                    londonEnd = "11:00",
                    newYorkStart = "14:30",
                    newYorkEnd = "17:00",
                    setupsPerSession = 1,
                    liveDepositsPerSession = 1,
                    effectiveDateSast = todaySast,
                    updatedAtEpochMs = nowMs
                )
            )
        }
    }

    private fun formatActiveTier2(key: Tier2FieldKey, rules: RulesConfig): String = when (key) {
        Tier2FieldKey.RATIO -> "${rules.ratioFirstPct}/${rules.ratioSecondPct}"
        Tier2FieldKey.OPENING_PRICE -> rules.openingPrice?.toString() ?: "Not set"
        Tier2FieldKey.RISK_DISTANCE -> rules.riskDistance?.toString() ?: "Not set"
        Tier2FieldKey.SETUPS_PER_SESSION -> rules.setupsPerSession.toString()
        Tier2FieldKey.DEFAULT_LOT_SIZE -> rules.defaultLotSize?.toString() ?: "Not set"
        Tier2FieldKey.PROP_RISK_USD -> "$${String.format("%.2f", rules.propRiskUsd)}"
        Tier2FieldKey.COUNTDOWN_MINUTES -> "${rules.countdownMinutes} min"
        Tier2FieldKey.LIVE_DEPOSITS_PER_SESSION -> rules.liveDepositsPerSession.toString()
        Tier2FieldKey.PROP_FIRM_MODE -> if (rules.propFirmModeEnabled) "ON" else "OFF"
    }

    private fun formatEncodedTier2(key: Tier2FieldKey, encoded: String): String = when (key) {
        Tier2FieldKey.RATIO -> {
            val first = encoded.toIntOrNull()?.coerceIn(0, 100) ?: 40
            "$first/${100 - first}"
        }
        Tier2FieldKey.OPENING_PRICE,
        Tier2FieldKey.RISK_DISTANCE,
        Tier2FieldKey.DEFAULT_LOT_SIZE -> encoded.ifBlank { "Not set" }
        Tier2FieldKey.SETUPS_PER_SESSION -> (encoded.toIntOrNull()?.coerceIn(1, 10) ?: 1).toString()
        Tier2FieldKey.PROP_RISK_USD -> "$${String.format("%.2f", encoded.toDoubleOrNull()?.coerceAtLeast(1.0) ?: 20.0)}"
        Tier2FieldKey.COUNTDOWN_MINUTES -> "${encoded.toIntOrNull()?.coerceIn(1, 60) ?: 2} min"
        Tier2FieldKey.LIVE_DEPOSITS_PER_SESSION -> "1"
        Tier2FieldKey.PROP_FIRM_MODE -> if (encoded.equals("true", ignoreCase = true) || encoded.equals("ON", ignoreCase = true)) "ON" else "OFF"
    }

    private fun applyTier2ItemToEntity(entity: RulesEntity, item: PendingTier2Item, trustedMs: Long): RulesEntity =
        when (item.key) {
            Tier2FieldKey.RATIO -> {
                val first = item.encodedValue.toIntOrNull()?.coerceIn(0, 100) ?: entity.ratioFirstPct
                entity.copy(ratioFirstPct = first, ratioSecondPct = 100 - first, updatedAtEpochMs = trustedMs)
            }
            Tier2FieldKey.OPENING_PRICE -> {
                val v = item.encodedValue.takeIf { it.isNotBlank() }?.toDoubleOrNull()?.takeIf { it >= 0.0 }
                entity.copy(openingPrice = v, updatedAtEpochMs = trustedMs)
            }
            Tier2FieldKey.RISK_DISTANCE -> {
                val v = item.encodedValue.takeIf { it.isNotBlank() }?.toDoubleOrNull()?.takeIf { it >= 0.0 }
                entity.copy(riskDistance = v, updatedAtEpochMs = trustedMs)
            }
            Tier2FieldKey.SETUPS_PER_SESSION -> {
                val v = item.encodedValue.toIntOrNull()?.coerceIn(1, 10) ?: entity.setupsPerSession
                entity.copy(setupsPerSession = v, updatedAtEpochMs = trustedMs)
            }
            Tier2FieldKey.DEFAULT_LOT_SIZE -> {
                val v = item.encodedValue.takeIf { it.isNotBlank() }?.toDoubleOrNull()?.takeIf { it > 0.0 }
                entity.copy(defaultLotSize = v, updatedAtEpochMs = trustedMs)
            }
            Tier2FieldKey.PROP_RISK_USD -> {
                val v = item.encodedValue.toDoubleOrNull()?.coerceAtLeast(1.0) ?: entity.propRiskUsd
                entity.copy(propRiskUsd = v, updatedAtEpochMs = trustedMs)
            }
            Tier2FieldKey.COUNTDOWN_MINUTES -> {
                val v = item.encodedValue.toIntOrNull()?.coerceIn(1, 60) ?: entity.countdownMinutes
                entity.copy(countdownMinutes = v, updatedAtEpochMs = trustedMs)
            }
            Tier2FieldKey.LIVE_DEPOSITS_PER_SESSION -> {
                entity.copy(liveDepositsPerSession = 1, updatedAtEpochMs = trustedMs)
            }
            Tier2FieldKey.PROP_FIRM_MODE -> {
                val v = item.encodedValue.equals("true", ignoreCase = true) || item.encodedValue.equals("ON", ignoreCase = true)
                entity.copy(propFirmModeEnabled = v, updatedAtEpochMs = trustedMs)
            }
        }

    private suspend fun loadActiveRules(): RulesConfig {
        return dao.getRules("ACTIVE")?.toConfig() ?: RulesConfig()
    }

    private suspend fun logEvent(category: String, message: String, epochMs: Long) {
        if (testingBypassCached || dataStore.getAnchor().testingBypassEnabled) return
        dao.insertEvent(
            EventLogEntity(
                timestampEpochMs = epochMs,
                dateTimeSast = SessionClock.formatDateTimeSast(epochMs),
                category = category,
                message = message
            )
        )
        dao.trimOldEvents()
    }

    private fun RulesEntity.toConfig(): RulesConfig = RulesConfig(
        propRiskUsd = propRiskUsd,
        countdownMinutes = countdownMinutes,
        londonStart = londonStart,
        londonEnd = londonEnd,
        newYorkStart = newYorkStart,
        newYorkEnd = newYorkEnd,
        setupsPerSession = setupsPerSession,
        liveDepositsPerSession = 1,
        ratioFirstPct = ratioFirstPct,
        ratioSecondPct = ratioSecondPct,
        riskDistance = riskDistance,
        openingPrice = openingPrice,
        defaultLotSize = defaultLotSize,
        propFirmModeEnabled = propFirmModeEnabled,
        effectiveDateSast = effectiveDateSast,
        effectiveEpochMs = effectiveEpochMs
    )
}
