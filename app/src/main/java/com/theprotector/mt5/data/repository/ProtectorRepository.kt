package com.theprotector.mt5.data.repository

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.theprotector.mt5.data.db.EventLogEntity
import com.theprotector.mt5.data.db.ProtectorDatabase
import com.theprotector.mt5.data.db.RulesEntity
import com.theprotector.mt5.data.model.AccountMode
import com.theprotector.mt5.data.model.BypassRequestType
import com.theprotector.mt5.data.model.Mt5Snapshot
import com.theprotector.mt5.data.model.OverlayDecision
import com.theprotector.mt5.data.model.OverlayType
import com.theprotector.mt5.data.model.ProtectorUiState
import com.theprotector.mt5.data.model.RulesConfig
import com.theprotector.mt5.data.model.TimeIntegrityState
import com.theprotector.mt5.data.model.UNKNOWN_MT5_TEXT
import com.theprotector.mt5.data.model.UninstallLockState
import com.theprotector.mt5.data.store.AnchorData
import com.theprotector.mt5.data.store.ProtectorDataStore
import com.theprotector.mt5.domain.DisciplineEngine
import com.theprotector.mt5.domain.NetworkTimeSync
import com.theprotector.mt5.domain.SessionClock
import com.theprotector.mt5.overlay.OverlayController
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

    private val overlayController = OverlayController(context) { chosenMode ->
        scope.launch {
            selectAccountMode(chosenMode)
        }
    }

    private val _uiState = MutableStateFlow(ProtectorUiState())
    val uiState: StateFlow<ProtectorUiState> = _uiState.asStateFlow()

    val recentEventsFlow: Flow<List<EventLogEntity>> = dao.observeRecentEvents()

    @Volatile
    private var latestSnapshot: Mt5Snapshot = Mt5Snapshot()

    @Volatile
    private var blockedSettingsReason: String? = null

    @Volatile
    private var lastNetworkSyncAttemptElapsedMs: Long = 0L

    companion object {
        const val UNINSTALL_COOLDOWN_MS = 24L * 60L * 60L * 1000L // 24 hours
        const val UNLOCK_WINDOW_MS = 5L * 60L * 1000L // 5 minutes ONLY after typed confirmation
        const val NETWORK_SYNC_INTERVAL_MS = 10L * 60L * 1000L // re-sync UTC every 10 minutes
    }

    suspend fun initialize() = mutex.withLock {
        syncNetworkTimeIfNeededLocked(force = true)
        val anchor = dataStore.getAnchor()
        val trustedMs = computeAndRecordClockAnchor(
            nowWall = System.currentTimeMillis(),
            nowElapsed = SessionClock.elapsedRealtime(),
            bootCount = SessionClock.getBootCount(context),
            anchor = anchor
        )
        val todaySast = SessionClock.todayDateSast(trustedMs)

        ensureDefaultActiveRules(todaySast, trustedMs)
        promotePendingRulesIfDue(todaySast, trustedMs)

        val activeRules = loadActiveRules()
        val sessionEval = SessionClock.evaluateSession(trustedMs, activeRules)
        if (dao.getSessionState() == null) {
            dao.upsertSessionState(DisciplineEngine.defaultSessionState(sessionEval))
        }

        evaluateLocked(null, null, null)
    }

    suspend fun tick(mt5ForegroundFromUsageStats: Boolean?) = mutex.withLock {
        syncNetworkTimeIfNeededLocked(force = false)
        evaluateLocked(mt5ForegroundFromUsageStats, null, null)
    }

    suspend fun syncNetworkTimeNow(): Boolean = mutex.withLock {
        val synced = syncNetworkTimeIfNeededLocked(force = true)
        evaluateLocked(null, null, null)
        synced
    }

    suspend fun onMt5Snapshot(snapshot: Mt5Snapshot, accessibilityEnabled: Boolean) = mutex.withLock {
        latestSnapshot = snapshot
        blockedSettingsReason = null
        evaluateLocked(snapshot.isMt5Foreground, snapshot, accessibilityEnabled)
    }

    suspend fun onProtectedSettingsPageDetected(reason: String) = mutex.withLock {
        if (blockedSettingsReason != reason) {
            blockedSettingsReason = reason
            logEvent("ANTI_BYPASS", "Blocked Settings page: $reason", System.currentTimeMillis())
        }
        evaluateLocked(null, null, null)
    }

    suspend fun onProtectedSettingsExited() = mutex.withLock {
        if (blockedSettingsReason != null) {
            blockedSettingsReason = null
            evaluateLocked(null, null, null)
        }
    }

    suspend fun onTradingAppExitedForeground() = mutex.withLock {
        if (latestSnapshot.isMt5Foreground) {
            latestSnapshot = latestSnapshot.copy(isMt5Foreground = false)
            evaluateLocked(false, null, null)
        }
    }

    suspend fun onAccessibilityStateChanged(enabled: Boolean) = mutex.withLock {
        val anchor = dataStore.getAnchor()
        if (!enabled && anchor.protectionStarted) {
            AlertNotifier.showAccessibilityOffNotification(context)
            logEvent(
                category = "TAMPER",
                message = "Accessibility Service was turned OFF while protection is active",
                epochMs = System.currentTimeMillis()
            )
        } else if (enabled) {
            AlertNotifier.clearAccessibilityOffNotification(context)
            if (!anchor.accessibilityWasEnabled) {
                logEvent(
                    category = "SYSTEM",
                    message = "Accessibility Service connected and watching MT5 + Settings",
                    epochMs = System.currentTimeMillis()
                )
            }
        }
        dataStore.setAccessibilityWasEnabled(enabled)
        evaluateLocked(null, null, enabled)
    }

    suspend fun onTimeChangedBroadcast(action: String) = mutex.withLock {
        val anchor = dataStore.getAnchor()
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

    suspend fun savePendingRulesForTomorrow(newRules: RulesConfig): String = mutex.withLock {
        val anchor = dataStore.getAnchor()
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = SessionClock.computeTrustedEpochMs(
            System.currentTimeMillis(),
            nowElapsed,
            bootCount,
            anchor.trustedWallClockMs,
            anchor.trustedElapsedRealtimeMs,
            anchor.trustedBootCount,
            anchor.tamperDetected
        )
        val tomorrowSast = SessionClock.tomorrowDateSast(trustedMs)

        dao.upsertRules(
            RulesEntity(
                ruleType = "PENDING",
                propRiskUsd = newRules.propRiskUsd.coerceAtLeast(1.0),
                countdownMinutes = newRules.countdownMinutes.coerceIn(1, 60),
                londonStart = newRules.londonStart.trim(),
                londonEnd = newRules.londonEnd.trim(),
                newYorkStart = newRules.newYorkStart.trim(),
                newYorkEnd = newRules.newYorkEnd.trim(),
                setupsPerSession = newRules.setupsPerSession.coerceIn(1, 10),
                liveDepositsPerSession = newRules.liveDepositsPerSession.coerceIn(1, 10),
                effectiveDateSast = tomorrowSast,
                updatedAtEpochMs = trustedMs
            )
        )
        dataStore.setLastPendingDate(tomorrowSast)
        logEvent("RULES", "Saved pending rules (Pending - Applies Tomorrow: $tomorrowSast SAST)", trustedMs)
        evaluateLocked(null, null, null)
        return tomorrowSast
    }

    /**
     * Start a mandatory 24-hour anti-bypass request inside the app.
     * Protection stays fully active throughout the entire 24 hours.
     */
    suspend fun startAntiBypassRequest(type: BypassRequestType) = mutex.withLock {
        val anchor = dataStore.getAnchor()
        if (anchor.uninstallRequestActive || anchor.unlockWindowActive) return@withLock
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = SessionClock.computeTrustedEpochMs(
            System.currentTimeMillis(),
            nowElapsed,
            bootCount,
            anchor.trustedWallClockMs,
            anchor.trustedElapsedRealtimeMs,
            anchor.trustedBootCount,
            anchor.tamperDetected
        )
        dataStore.setUninstallRequest(
            active = true,
            typeName = type.name,
            targetEpochMs = trustedMs + UNINSTALL_COOLDOWN_MS,
            targetElapsedMs = nowElapsed + UNINSTALL_COOLDOWN_MS,
            bootCount = bootCount
        )
        logEvent(
            "ANTI_BYPASS",
            "24h request started for ${type.label} — protection stays fully active",
            trustedMs
        )
        evaluateLocked(null, null, null)
    }

    /**
     * After the 24h timer finishes, user must type exact keyword ("UNINSTALL" or "CONFIRM").
     * Only then does a strict 5-minute window open.
     */
    suspend fun confirmSecondStepAndOpen5MinWindow(typedText: String): Pair<Boolean, String> = mutex.withLock {
        val anchor = dataStore.getAnchor()
        if (!anchor.uninstallRequestActive) return false to "No active 24-hour request."
        val type = runCatching { BypassRequestType.valueOf(anchor.uninstallRequestType) }
            .getOrDefault(BypassRequestType.UNINSTALL)
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = SessionClock.computeTrustedEpochMs(
            System.currentTimeMillis(),
            nowElapsed,
            bootCount,
            anchor.trustedWallClockMs,
            anchor.trustedElapsedRealtimeMs,
            anchor.trustedBootCount,
            anchor.tamperDetected
        )
        val remaining = computeRemainingSec(
            anchor.uninstallTargetEpochMs,
            anchor.uninstallTargetElapsedMs,
            anchor.uninstallBootCount,
            trustedMs,
            nowElapsed,
            bootCount
        )
        if (remaining > 0L) {
            return false to "24-hour countdown not finished (${SessionClock.formatCountdown(remaining)} left)."
        }

        val expected = type.requiredKeyword
        if (!typedText.trim().equals(expected, ignoreCase = false)) {
            logEvent("TAMPER", "Incorrect second confirmation entered for ${type.label}", trustedMs)
            return false to "Type $expected exactly in capitals to unlock the 5-minute window."
        }

        dataStore.setUnlockWindow(
            active = true,
            endEpochMs = trustedMs + UNLOCK_WINDOW_MS,
            endElapsedMs = nowElapsed + UNLOCK_WINDOW_MS,
            bootCount = bootCount
        )
        logEvent("SECURITY", "Second confirmation ($expected) accepted — 5-minute window opened for ${type.label}", trustedMs)
        evaluateLocked(null, null, null)
        return true to "5-minute window active. Protection re-locks automatically when timer hits 0:00."
    }

    suspend fun cancelAntiBypassAndRelock() = mutex.withLock {
        dataStore.setUninstallRequest(
            active = false,
            typeName = BypassRequestType.UNINSTALL.name,
            targetEpochMs = 0L,
            targetElapsedMs = 0L,
            bootCount = -1
        )
        dataStore.setUnlockWindow(
            active = false,
            endEpochMs = 0L,
            endElapsedMs = 0L,
            bootCount = -1
        )
        logEvent("SECURITY", "Anti-bypass request / 5m window cancelled — full protection active", System.currentTimeMillis())
        evaluateLocked(null, null, null)
    }

    suspend fun clearTamperFlagDuringUnlockWindow(): Boolean = mutex.withLock {
        val anchor = dataStore.getAnchor()
        if (!anchor.unlockWindowActive) return false
        dataStore.saveClockAnchor(
            wallMs = anchor.trustedWallClockMs,
            elapsedMs = SessionClock.elapsedRealtime(),
            bootCount = SessionClock.getBootCount(context),
            networkSynced = anchor.networkTimeSynced,
            networkSource = anchor.networkSource,
            tamperDetected = false,
            tamperReason = ""
        )
        logEvent("SECURITY", "Time-tamper lock cleared during authorized 5-minute window", System.currentTimeMillis())
        evaluateLocked(null, null, null)
        return true
    }

    suspend fun logSystemEvent(category: String, message: String) = mutex.withLock {
        logEvent(category, message, System.currentTimeMillis())
    }

    private suspend fun syncNetworkTimeIfNeededLocked(force: Boolean): Boolean {
        val elapsedNow = SessionClock.elapsedRealtime()
        if (!force && lastNetworkSyncAttemptElapsedMs > 0L &&
            elapsedNow - lastNetworkSyncAttemptElapsedMs < NETWORK_SYNC_INTERVAL_MS
        ) {
            return false
        }
        lastNetworkSyncAttemptElapsedMs = elapsedNow

        val netResult = NetworkTimeSync.fetchNetworkUtcEpochMs() ?: return false
        val anchor = dataStore.getAnchor()
        val nowWall = System.currentTimeMillis()
        val bootCount = SessionClock.getBootCount(context)

        val wallSkewMs = kotlin.math.abs(nowWall - netResult.epochMs)
        val skewed = wallSkewMs > SessionClock.DRIFT_THRESHOLD_MS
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
            elapsedMs = elapsedNow,
            bootCount = bootCount,
            networkSynced = true,
            networkSource = netResult.sourceHost,
            tamperDetected = tamperDetected,
            tamperReason = reason
        )
        return true
    }

    private suspend fun evaluateLocked(
        mt5ForegroundOverride: Boolean?,
        explicitSnapshot: Mt5Snapshot?,
        accessibilityOverride: Boolean?
    ) {
        var anchor = dataStore.getAnchor()
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)

        val trustedMs = computeAndRecordClockAnchor(nowWall, nowElapsed, bootCount, anchor)
        anchor = dataStore.getAnchor()

        // Expire 5-minute window automatically when elapsed time reaches 0
        if (anchor.unlockWindowActive) {
            val winRemSec = computeRemainingSec(
                anchor.unlockWindowEndEpochMs,
                anchor.unlockWindowEndElapsedMs,
                anchor.unlockWindowBootCount,
                trustedMs,
                nowElapsed,
                bootCount
            )
            if (winRemSec <= 0L) {
                dataStore.setUnlockWindow(false, 0L, 0L, -1)
                logEvent("SECURITY", "5-minute unlock window expired — protection fully locked again", trustedMs)
                anchor = dataStore.getAnchor()
            }
        }

        val todaySast = SessionClock.todayDateSast(trustedMs)
        ensureDefaultActiveRules(todaySast, trustedMs)
        promotePendingRulesIfDue(todaySast, trustedMs)

        val activeRules = loadActiveRules()
        val pendingRules = loadPendingRules()
        val perms = PermissionChecker.checkAll(context)
        val effectiveAccessibility = accessibilityOverride ?: perms.accessibilityEnabled

        if (anchor.protectionStarted && !effectiveAccessibility && !anchor.unlockWindowActive) {
            AlertNotifier.showAccessibilityOffNotification(context)
            if (anchor.accessibilityWasEnabled) {
                logEvent("TAMPER", "Accessibility Service detected OFF", trustedMs)
                dataStore.setAccessibilityWasEnabled(false)
            }
        } else if (effectiveAccessibility) {
            AlertNotifier.clearAccessibilityOffNotification(context)
            if (!anchor.accessibilityWasEnabled) {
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

        dao.upsertSessionState(result.updatedState)
        for ((cat, msg) in result.logs) {
            logEvent(cat, msg, trustedMs)
        }

        if (result.triggerDrawdownAlarm) {
            AlertNotifier.triggerAlarmVibrationAndSound(context)
            AlertNotifier.showDrawdownAlertNotification(
                context,
                "⚠️ PnL -$${String.format("%.0f", activeRules.propRiskUsd)} - MAKE SURE HARD SL IS PLACED",
                "Countdown started (${activeRules.countdownMinutes}:00). Timer will not cancel."
            )
        }

        val reqType = runCatching { BypassRequestType.valueOf(anchor.uninstallRequestType) }
            .getOrDefault(BypassRequestType.UNINSTALL)
        val waitRemainingSec = if (anchor.uninstallRequestActive) {
            computeRemainingSec(
                anchor.uninstallTargetEpochMs,
                anchor.uninstallTargetElapsedMs,
                anchor.uninstallBootCount,
                trustedMs,
                nowElapsed,
                bootCount
            )
        } else 0L

        val windowRemainingSec = if (anchor.unlockWindowActive) {
            computeRemainingSec(
                anchor.unlockWindowEndEpochMs,
                anchor.unlockWindowEndElapsedMs,
                anchor.unlockWindowBootCount,
                trustedMs,
                nowElapsed,
                bootCount
            )
        } else 0L

        val uninstallState = UninstallLockState(
            requestActive = anchor.uninstallRequestActive,
            requestType = reqType,
            awaitSecondConfirmation = anchor.uninstallRequestActive && waitRemainingSec <= 0L,
            unlockWindowActive = anchor.unlockWindowActive && windowRemainingSec > 0L,
            unlockReady = anchor.unlockWindowActive && windowRemainingSec > 0L,
            remainingSeconds = waitRemainingSec,
            windowRemainingSeconds = windowRemainingSec
        )

        // Overlay priority:
        // 1. Settings protection block (Force Stop / Clear Data / Uninstall / Accessibility / Device Admin)
        // 2. Time-tamper lock when manual clock jump detected over MT5
        // 3. Normal MT5 discipline overlay
        val settingsBlockReasonNow = blockedSettingsReason
        val overlayToShow = when {
            anchor.protectionStarted && settingsBlockReasonNow != null && !uninstallState.unlockWindowActive -> {
                val msg = when {
                    uninstallState.requestActive && waitRemainingSec > 0L ->
                        "24h countdown remaining: ${SessionClock.formatCountdown(waitRemainingSec)}"
                    uninstallState.awaitSecondConfirmation ->
                        "Open The Protector and type ${reqType.requiredKeyword} to open the 5-minute window."
                    else ->
                        "Submit a 24-hour request inside The Protector first."
                }
                OverlayDecision(
                    type = OverlayType.SETTINGS_PROTECT_BLOCK,
                    title = "The Protector 🔥 — Blocked",
                    message = msg,
                    secondaryText = "Protected page: $settingsBlockReasonNow",
                    countdownRemainingSeconds = if (uninstallState.requestActive && waitRemainingSec > 0L) waitRemainingSec else 0L
                )
            }

            anchor.protectionStarted && anchor.tamperDetected && snapshot.isMt5Foreground && !uninstallState.unlockWindowActive -> {
                OverlayDecision(
                    type = OverlayType.TIME_TAMPER_LOCK,
                    title = "The Protector 🔥 — Time Tamper Lock",
                    message = "MT5/MT4 Locked — Manual clock change detected",
                    secondaryText = anchor.tamperReason.ifBlank { "Wait for network UTC verification or request 24h review inside app." }
                )
            }

            anchor.protectionStarted && (perms.overlayGranted || (!effectiveAccessibility && snapshot.isMt5Foreground)) ->
                result.overlayDecision

            else -> OverlayDecision(type = OverlayType.NONE)
        }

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

        val readStatus = when {
            !effectiveAccessibility -> "Accessibility Service OFF"
            !snapshot.isMt5Foreground -> UNKNOWN_MT5_TEXT
            !snapshot.isTradeTabDetected -> UNKNOWN_MT5_TEXT
            !snapshot.hasAccountData -> UNKNOWN_MT5_TEXT
            else -> "Reading MT5 Trade tab"
        }

        _uiState.value = ProtectorUiState(
            currentSastDate = sessionEval.dateSast,
            currentSastTime = sessionEval.timeSast,
            currentSession = sessionEval.sessionType,
            nextSessionLabel = sessionEval.nextSessionLabel,
            accountMode = modeEnum,
            activeRules = activeRules,
            pendingRules = pendingRules,
            mt5Snapshot = snapshot,
            permissions = perms.copy(accessibilityEnabled = effectiveAccessibility),
            overlayDecision = overlayToShow,
            sessionLocked = result.updatedState.isSessionLocked || (anchor.tamperDetected && !uninstallState.unlockWindowActive),
            sessionLockReason = if (anchor.tamperDetected) "Time tamper lock: ${anchor.tamperReason}" else result.updatedState.lockReason,
            monitorLockActive = result.updatedState.isMonitorLockActive,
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
            lastReadError = readStatus
        )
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

        // Strict anti-bypass: once network time is anchored on this boot,
        // compute session time ONLY from anchoredUtc + elapsedRealtime delta.
        // Never allow manual phone clock jumps to pull time forward or backward!
        val trustedMs = if (anchor.trustedWallClockMs > 0L &&
            anchor.trustedBootCount >= 0 &&
            anchor.trustedBootCount == bootCount
        ) {
            anchor.trustedWallClockMs + (nowElapsed - anchor.trustedElapsedRealtimeMs).coerceAtLeast(0L)
        } else {
            maxOf(nowWall, anchor.trustedWallClockMs)
        }

        val effectiveTamper = anchor.tamperDetected || driftDetected
        val effectiveReason = when {
            driftDetected -> driftReason
            effectiveTamper -> anchor.tamperReason
            else -> ""
        }

        if (driftDetected) {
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
                    newYorkStart = "14:50",
                    newYorkEnd = "16:30",
                    setupsPerSession = 1,
                    liveDepositsPerSession = 1,
                    effectiveDateSast = todaySast,
                    updatedAtEpochMs = nowMs
                )
            )
        }
    }

    private suspend fun promotePendingRulesIfDue(todaySast: String, nowMs: Long) {
        val pending = dao.getRules("PENDING") ?: return
        if (pending.effectiveDateSast.isNotBlank() && todaySast >= pending.effectiveDateSast) {
            dao.upsertRules(pending.copy(ruleType = "ACTIVE", updatedAtEpochMs = nowMs))
            dao.deletePendingRules()
            dataStore.setLastPendingDate("")
            logEvent("RULES", "Pending rules became ACTIVE for $todaySast SAST", nowMs)
        }
    }

    private suspend fun loadActiveRules(): RulesConfig {
        return dao.getRules("ACTIVE")?.toConfig() ?: RulesConfig()
    }

    private suspend fun loadPendingRules(): RulesConfig? {
        return dao.getRules("PENDING")?.toConfig()
    }

    private suspend fun logEvent(category: String, message: String, epochMs: Long) {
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
        liveDepositsPerSession = liveDepositsPerSession,
        effectiveDateSast = effectiveDateSast
    )
}
