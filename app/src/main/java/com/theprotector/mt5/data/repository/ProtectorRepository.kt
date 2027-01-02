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
import com.theprotector.mt5.data.model.MultiAccountOverlaySpec
import com.theprotector.mt5.data.model.MultiAccountVerifyState
import com.theprotector.mt5.data.model.OverlayDecision
import com.theprotector.mt5.data.model.OverlayType
import com.theprotector.mt5.data.model.PendingSessionTimesState
import com.theprotector.mt5.data.model.PendingTier2Item
import com.theprotector.mt5.data.model.ProtectorUiState
import com.theprotector.mt5.data.model.RegisteredTradingAccount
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
import com.theprotector.mt5.domain.SessionEvaluation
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
    private var propSecondSetupBlockedCached: Boolean = false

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

    @Volatile
    private var multiAccountModeEnabledCached: Boolean = false

    @Volatile
    private var verifiedAccountNumber: String? = null

    @Volatile
    private var multiAccountVerifyState: MultiAccountVerifyState = MultiAccountVerifyState.NOT_NEEDED

    @Volatile
    private var sawManageAccountsScreen: Boolean = false

    @Volatile
    private var lastLoggedReadAccount: String? = null

    @Volatile
    private var lastLoggedReadFailedElapsedMs: Long = 0L

    @Volatile
    private var multiAccountLastReadAccount: String? = null

    @Volatile
    private var multiAccountLastReadFailed: Boolean = false

    @Volatile
    private var lastMt5VerifiedSeenElapsedMs: Long = 0L

    @Volatile
    private var lastLockedAccountPromptNumber: String = ""

    @Volatile
    private var lastActiveVerifiedAccountForBalance: String? = null

    fun isMultiAccountModeActive(): Boolean = multiAccountModeEnabledCached

    fun hasRecentValidMt5Snapshot(): Boolean {
        val snap = latestSnapshot
        return snap.rawNodeCount > 0 && (System.currentTimeMillis() - snap.lastUpdatedEpochMs) < 5_000L
    }

    fun onServiceRestartResetMultiAccountVerification() {
        verifiedAccountNumber = null
        lastActiveVerifiedAccountForBalance = null
        sawManageAccountsScreen = false
        lastLoggedReadAccount = null
        multiAccountLastReadAccount = null
        multiAccountLastReadFailed = false
        lastLockedAccountPromptNumber = ""
        multiAccountVerifyState = if (multiAccountModeEnabledCached) {
            MultiAccountVerifyState.VERIFY
        } else {
            MultiAccountVerifyState.NOT_NEEDED
        }
    }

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
            OverlayType.APP_LOCK_MT5,
            OverlayType.MULTI_ACCOUNT_VERIFY,
            OverlayType.MULTI_ACCOUNT_LOCKED_SWITCH,
            OverlayType.MULTI_ACCOUNT_UNREGISTERED,
            OverlayType.PORTRAIT_ONLY_LOCK -> true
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

    private fun canEditMultiAccountConfigLocked(
        anchor: AnchorData,
        accounts: List<RegisteredTradingAccount>,
        sessionEval: SessionEvaluation,
        lastKnownOpenPositions: Int
    ): Pair<Boolean, String> {
        if (sessionEval.sessionType != SessionType.CLOSED) {
            return false to "Multi-Account settings can only be changed when no session is active."
        }
        if (accounts.any { it.lockedThisSession }) {
            return false to "Cannot change Multi-Account settings while an account is locked."
        }
        if (lastKnownOpenPositions > 0) {
            return false to "Close all open trades before changing Multi-Account settings."
        }
        if (anchor.multiAccountModeEnabled && accounts.size < 2 && sessionEval.sessionType != SessionType.CLOSED) {
            return false to "At least 2 accounts are required while Multi-Account Mode is ON."
        }
        return true to ""
    }

    suspend fun setMultiAccountModeEnabled(enabled: Boolean): Pair<Boolean, String> = mutex.withLock {
        val anchor = dataStore.getAnchor()
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = trustedNowLocked(anchor, nowElapsed, bootCount)
        val activeRules = loadActiveRules()
        val sessionEval = SessionClock.evaluateSession(trustedMs, activeRules)
        val sessionState = dao.getSessionState()
        val accounts = ProtectorDataStore.parseRegisteredAccounts(anchor.registeredAccountsJson)

        val (canEdit, reason) = canEditMultiAccountConfigLocked(
            anchor,
            accounts,
            sessionEval,
            sessionState?.lastKnownOpenPositions ?: 0
        )
        if (!canEdit) {
            return@withLock false to reason
        }
        if (enabled && accounts.size < 2) {
            return@withLock false to "Register at least 2 account numbers before enabling Multi-Account Mode."
        }

        dataStore.setMultiAccountModeEnabled(enabled)
        multiAccountModeEnabledCached = enabled
        verifiedAccountNumber = null
        sawManageAccountsScreen = false
        lastLoggedReadAccount = null
        multiAccountLastReadAccount = null
        multiAccountLastReadFailed = false
        lastLockedAccountPromptNumber = ""
        multiAccountVerifyState = if (enabled) MultiAccountVerifyState.VERIFY else MultiAccountVerifyState.NOT_NEEDED
        logEvent(
            "MULTI_ACCOUNT",
            if (enabled) "Multi-Account Mode turned ON (${accounts.size} registered accounts)" else "Multi-Account Mode turned OFF (single-account mode restored)",
            trustedMs
        )
        evaluateLocked(null, null, null)
        return@withLock true to if (enabled) "Multi-Account Mode enabled." else "Multi-Account Mode disabled."
    }

    suspend fun addRegisteredAccount(
        rawAccountNumber: String,
        rawLabel: String = "",
        rawRiskPerSetupUsd: Double? = null
    ): Pair<Boolean, String> = mutex.withLock {
        val anchor = dataStore.getAnchor()
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = trustedNowLocked(anchor, nowElapsed, bootCount)
        val activeRules = loadActiveRules()
        val sessionEval = SessionClock.evaluateSession(trustedMs, activeRules)
        val sessionState = dao.getSessionState()
        val accounts = ProtectorDataStore.parseRegisteredAccounts(anchor.registeredAccountsJson)

        val (canEdit, reason) = canEditMultiAccountConfigLocked(
            anchor,
            accounts,
            sessionEval,
            sessionState?.lastKnownOpenPositions ?: 0
        )
        if (!canEdit) {
            return@withLock false to reason
        }

        val cleanNum = rawAccountNumber.trim().filter { it.isDigit() }
        if (!Regex("^\\d{6,12}$").matches(cleanNum)) {
            return@withLock false to "Enter a valid full account number (6–12 digits, e.g. 1049856080)."
        }
        if (accounts.any { it.accountNumber == cleanNum }) {
            return@withLock false to "Account $cleanNum is already registered."
        }
        if (rawRiskPerSetupUsd != null && (rawRiskPerSetupUsd.isNaN() || rawRiskPerSetupUsd < 1.0)) {
            return@withLock false to "Risk per setup must be at least $1 (or leave blank to use default)."
        }

        val updated = accounts + RegisteredTradingAccount(
            accountNumber = cleanNum,
            label = rawLabel.trim().take(24),
            riskPerSetupUsd = rawRiskPerSetupUsd
        )
        dataStore.saveRegisteredAccounts(updated, anchor.multiAccountSessionKey)
        val riskNote = rawRiskPerSetupUsd?.let { " | Risk/setup: $${String.format("%.2f", it)}" }.orEmpty()
        logEvent("MULTI_ACCOUNT", "Registered account $cleanNum${if (rawLabel.isNotBlank()) " (${rawLabel.trim()})" else ""}$riskNote", trustedMs)
        evaluateLocked(null, null, null)
        return@withLock true to "Registered account $cleanNum$riskNote."
    }

    suspend fun updateRegisteredAccountRisk(
        accountNumber: String,
        rawRiskPerSetupUsd: Double?
    ): Pair<Boolean, String> = mutex.withLock {
        val anchor = dataStore.getAnchor()
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = trustedNowLocked(anchor, nowElapsed, bootCount)
        val activeRules = loadActiveRules()
        val sessionEval = SessionClock.evaluateSession(trustedMs, activeRules)
        val sessionState = dao.getSessionState()
        val accounts = ProtectorDataStore.parseRegisteredAccounts(anchor.registeredAccountsJson)

        val (canEdit, reason) = canEditMultiAccountConfigLocked(
            anchor,
            accounts,
            sessionEval,
            sessionState?.lastKnownOpenPositions ?: 0
        )
        if (!canEdit) {
            return@withLock false to reason
        }
        if (accounts.none { it.accountNumber == accountNumber }) {
            return@withLock false to "Account not found."
        }
        if (rawRiskPerSetupUsd != null && (rawRiskPerSetupUsd.isNaN() || rawRiskPerSetupUsd < 1.0)) {
            return@withLock false to "Risk per setup must be at least $1 (or leave blank to use default)."
        }

        val updated = accounts.map { acc ->
            if (acc.accountNumber == accountNumber) acc.copy(riskPerSetupUsd = rawRiskPerSetupUsd) else acc
        }
        dataStore.saveRegisteredAccounts(updated, anchor.multiAccountSessionKey)
        val riskLabel = rawRiskPerSetupUsd?.let { "$${String.format("%.2f", it)}" } ?: "Default ($${String.format("%.2f", activeRules.propRiskUsd)})"
        logEvent("MULTI_ACCOUNT", "Account $accountNumber risk per setup set to $riskLabel", trustedMs)
        evaluateLocked(null, null, null)
        return@withLock true to "Account $accountNumber risk per setup saved: $riskLabel."
    }

    suspend fun removeRegisteredAccount(accountNumber: String): Pair<Boolean, String> = mutex.withLock {
        val anchor = dataStore.getAnchor()
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = trustedNowLocked(anchor, nowElapsed, bootCount)
        val activeRules = loadActiveRules()
        val sessionEval = SessionClock.evaluateSession(trustedMs, activeRules)
        val sessionState = dao.getSessionState()
        val accounts = ProtectorDataStore.parseRegisteredAccounts(anchor.registeredAccountsJson)

        val (canEdit, reason) = canEditMultiAccountConfigLocked(
            anchor,
            accounts,
            sessionEval,
            sessionState?.lastKnownOpenPositions ?: 0
        )
        if (!canEdit) {
            return@withLock false to reason
        }

        val updated = accounts.filterNot { it.accountNumber == accountNumber }
        if (updated.size == accounts.size) {
            return@withLock false to "Account not found."
        }
        if (anchor.multiAccountModeEnabled && updated.size < 2) {
            return@withLock false to "Keep at least 2 accounts while Multi-Account Mode is ON (or turn it OFF first)."
        }

        dataStore.saveRegisteredAccounts(updated, anchor.multiAccountSessionKey)
        if (verifiedAccountNumber == accountNumber) {
            verifiedAccountNumber = null
        }
        logEvent("MULTI_ACCOUNT", "Removed registered account $accountNumber", trustedMs)
        evaluateLocked(null, null, null)
        return@withLock true to "Removed account $accountNumber."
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
                secondaryText = tamperReasonCached.ifBlank { "Wait for network UTC verification or tap CLEAR TAMPER LOCK NOW in Guard." }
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

    fun isNoNewTradesAllowedSync(): Boolean {
        if (testingBypassCached || !protectionStartedCached) return false
        val app = context.applicationContext as? ProtectorApp
        if (app?.isLicenseInitializedAndActive() != true) return false
        return monitorLockActiveCached || propSecondSetupBlockedCached
    }

    fun evaluatePortraitOnlyLockSync(snapshot: Mt5Snapshot? = null): OverlayDecision? {
        if (testingBypassCached || !protectionStartedCached) return null
        val app = context.applicationContext as? ProtectorApp
        if (app?.isLicenseInitializedAndActive() != true) return null
        val landscape = snapshot?.isLandscape == true || overlayController.isDeviceLandscape()
        if (!landscape) return null
        return OverlayDecision(
            type = OverlayType.PORTRAIT_ONLY_LOCK,
            title = "Portrait Mode Only",
            message = "Landscape mode is not allowed",
            secondaryText = "Rotate your phone upright to continue."
        )
    }

    fun evaluateNewOrderBlockSync(snapshot: Mt5Snapshot): OverlayDecision? {
        if (!snapshot.isMt5Foreground || !snapshot.isNewOrderScreenDetected) return null
        if (!isNoNewTradesAllowedSync()) return null
        return if (monitorLockActiveCached) {
            OverlayDecision(
                type = OverlayType.MONITOR_NEW_ORDER_BLOCK,
                title = "Monitor Lock - No New Trades",
                message = "You may watch charts, check Trade tab, tighten SL, or close your open position only.",
                secondaryText = "🔒 MONITOR LOCK"
            )
        } else {
            OverlayDecision(
                type = OverlayType.PROP_SECOND_SETUP_BLOCK,
                title = "Prop Firm Limit - No 2nd Trade",
                message = "You already used your setup limit for this session.",
                secondaryText = "Manage your current position only."
            )
        }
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

    /**
     * Immediately covers New Order screens on the main thread when Monitor Lock or Prop Firm
     * 1-setup limit is active, without triggering the Home-exit hold timer.
     */
    fun showImmediateNewOrderBlockSync(decision: OverlayDecision) {
        currentOverlayType = decision.type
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
        const val TESTING_EASY_UNINSTALL_MODE = true // Set back to false after testing to restore anti-uninstall/Device Admin locks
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
            var anchor = dataStore.getAnchor()
            if (anchor.testingBypassEnabled) {
                dataStore.setTestingBypass(false)
                anchor = dataStore.getAnchor()
            }
            testingBypassCached = false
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
            if (TESTING_EASY_UNINSTALL_MODE) {
                if (PermissionChecker.isDeviceAdminEnabled(context)) {
                    PermissionChecker.removeDeviceAdmin(context)
                }
                ensureEasyUninstallGuardsUnlockedLocked()
            }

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
        if (TESTING_EASY_UNINSTALL_MODE || testingBypassCached || !protectionStartedCached) return false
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
        // Always require fresh ☰ drawer verification when MT5 is minimized/closed and reopened
        if (multiAccountModeEnabledCached) {
            verifiedAccountNumber = null
            lastActiveVerifiedAccountForBalance = null
            sawManageAccountsScreen = false
            lastLoggedReadAccount = null
            multiAccountLastReadAccount = null
            lastLockedAccountPromptNumber = ""
            multiAccountVerifyState = MultiAccountVerifyState.VERIFY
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
        val disableProtActive = !TESTING_EASY_UNINSTALL_MODE && (guards[BypassRequestType.DISABLE_ACCESSIBILITY]?.active ?: true)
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

    // ---- FOMO PROTECTION TOGGLE (Applies immediately for testing) ----
    suspend fun setFomoProtection(turnOn: Boolean): Pair<Boolean, String> = mutex.withLock {
        val anchor = dataStore.getAnchor()
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = trustedNowLocked(anchor, nowElapsed, bootCount)
        val savedSast = SessionClock.formatDateTimeSast(trustedMs)

        dataStore.setFomoState(
            enabled = turnOn,
            pendingOff = false,
            savedAtEpochMs = 0L,
            savedAtSast = "",
            pendingOffDateSast = "",
            pendingOffEpochMs = 0L,
            pendingOffLabelSast = ""
        )
        logEvent(
            "FOMO",
            "FOMO Protection set to ${if (turnOn) "ON" else "OFF"} (applied immediately) | At: $savedSast",
            trustedMs
        )
        evaluateLocked(null, null, null)
        return@withLock true to "FOMO Protection is now ${if (turnOn) "ON" else "OFF"} immediately."
    }

    suspend fun cancelPendingFomoOff() = mutex.withLock {
        val anchor = dataStore.getAnchor()
        if (!anchor.fomoPendingOff) return@withLock
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = trustedNowLocked(anchor, nowElapsed, bootCount)
        val cancelledSast = SessionClock.formatDateTimeSast(trustedMs)
        dataStore.setFomoState(
            enabled = true,
            pendingOff = false,
            savedAtEpochMs = 0L,
            savedAtSast = "",
            pendingOffDateSast = "",
            pendingOffEpochMs = 0L,
            pendingOffLabelSast = ""
        )
        logEvent("FOMO", "Cleared pending FOMO OFF | At: $cancelledSast", trustedMs)
        evaluateLocked(null, null, null)
    }

    // ---- TIER 2 PER-SETTING SAVE (Applies immediately for testing) ----
    suspend fun saveTier2Setting(key: Tier2FieldKey, encodedValue: String): Pair<Boolean, String> = mutex.withLock {
        if (key == Tier2FieldKey.LIVE_DEPOSITS_PER_SESSION) {
            return@withLock false to "Live accounts are locked to strictly 1 deposit per session."
        }
        val anchor = dataStore.getAnchor()
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = trustedNowLocked(anchor, nowElapsed, bootCount)
        val savedSast = SessionClock.formatDateTimeSast(trustedMs)
        val todaySast = SessionClock.todayDateSast(trustedMs)
        ensureDefaultActiveRules(todaySast, trustedMs)
        val currentEntity = dao.getRules("ACTIVE") ?: return@withLock false to "Rules not initialized."
        val activeDisplay = formatActiveTier2(key, currentEntity.toConfig())
        val cleanEncoded = encodedValue.trim()
        val displayNew = formatEncodedTier2(key, cleanEncoded)

        val item = PendingTier2Item(
            key = key,
            encodedValue = cleanEncoded,
            displayValue = displayNew,
            savedAtEpochMs = trustedMs,
            savedAtSast = savedSast,
            appliesAtEpochMs = trustedMs,
            appliesDateSast = todaySast,
            appliesLabelSast = savedSast
        )
        val updatedEntity = applyTier2ItemToEntity(currentEntity, item, trustedMs)
        dao.upsertRules(updatedEntity)

        val pendingMap = ProtectorDataStore.parsePendingTier2Map(anchor.pendingTier2Json).toMutableMap()
        if (pendingMap.remove(key) != null) {
            dataStore.savePendingTier2Map(pendingMap)
        }

        logEvent(
            key.category,
            "UPDATED ${key.label} (immediate) | Old: $activeDisplay | New: $displayNew | At: $savedSast",
            trustedMs
        )
        evaluateLocked(null, null, null)
        return@withLock true to "${key.label} applied immediately: $displayNew"
    }

    suspend fun cancelPendingTier2Setting(key: Tier2FieldKey) = mutex.withLock {
        val anchor = dataStore.getAnchor()
        val pendingMap = ProtectorDataStore.parsePendingTier2Map(anchor.pendingTier2Json).toMutableMap()
        val removed = pendingMap.remove(key) ?: return@withLock
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = trustedNowLocked(anchor, nowElapsed, bootCount)
        val cancelledSast = SessionClock.formatDateTimeSast(trustedMs)
        dataStore.savePendingTier2Map(pendingMap)
        logEvent(
            key.category,
            "CLEARED Pending ${key.label} (${removed.displayValue}) | At: $cancelledSast",
            trustedMs
        )
        evaluateLocked(null, null, null)
    }

    // ---- SESSION TIMES (Applies immediately for testing) ----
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
        ensureDefaultActiveRules(SessionClock.todayDateSast(trustedMs), trustedMs)
        val activeEntity = dao.getRules("ACTIVE") ?: return@withLock false to "Rules not initialized."

        val ls = londonStart.trim()
        val le = londonEnd.trim()
        val ns = newYorkStart.trim()
        val ne = newYorkEnd.trim()
        val oldStr = "London ${activeEntity.londonStart}-${activeEntity.londonEnd}, NY ${activeEntity.newYorkStart}-${activeEntity.newYorkEnd}"
        val newStr = "London $ls-$le, NY $ns-$ne"

        dao.upsertRules(
            activeEntity.copy(
                londonStart = ls,
                londonEnd = le,
                newYorkStart = ns,
                newYorkEnd = ne,
                updatedAtEpochMs = trustedMs
            )
        )
        if (anchor.pendingSessionTimesJson.isNotBlank()) {
            dataStore.savePendingSessionTimes(null)
        }
        logEvent(
            "TIER 1",
            "UPDATED Session Times (immediate) | Old: $oldStr | New: $newStr | At: $savedSast",
            trustedMs
        )
        evaluateLocked(null, null, null)
        return@withLock true to "Session Times applied immediately: $newStr"
    }

    suspend fun cancelPendingSessionTimes() = mutex.withLock {
        val anchor = dataStore.getAnchor()
        if (anchor.pendingSessionTimesJson.isBlank()) return@withLock
        dataStore.savePendingSessionTimes(null)
        evaluateLocked(null, null, null)
    }

    // ---- GUARD PROTECTIONS (Applies immediately — no 24h wait during testing) ----
    suspend fun saveGuardProtection(type: BypassRequestType, turnOn: Boolean): Pair<Boolean, String> = mutex.withLock {
        if (type == BypassRequestType.SESSION_TIMES) return@withLock false to "Use Settings -> Session Times."
        if (TESTING_EASY_UNINSTALL_MODE && type != BypassRequestType.TIME_CHANGE) {
            return@withLock false to "Anti-uninstall & settings locks are paused during testing so you can uninstall anytime."
        }
        val anchor = dataStore.getAnchor()
        val nowElapsed = SessionClock.elapsedRealtime()
        val bootCount = SessionClock.getBootCount(context)
        val trustedMs = trustedNowLocked(anchor, nowElapsed, bootCount)
        val savedSast = SessionClock.formatDateTimeSast(trustedMs)
        val guards = ProtectorDataStore.parseGuardControls(anchor.guardControlsJson).toMutableMap()

        if (turnOn) {
            guards[type] = GuardControlState(type = type, active = true)
            guardControlsCached = guards.toMap()
            dataStore.saveGuardControls(guards)
            logEvent("TIER 1", "BLOCKED ${type.label} (immediate) | At: $savedSast", trustedMs)
            evaluateLocked(null, null, null)
            return@withLock true to "${type.label} is now Blocked immediately."
        }

        if (type == BypassRequestType.TIME_CHANGE) {
            guards[type] = GuardControlState(type = type, active = true)
            guardControlsCached = guards.toMap()
            dataStore.saveGuardControls(guards)
            dataStore.saveClockAnchor(
                wallMs = trustedMs,
                elapsedMs = nowElapsed,
                bootCount = bootCount,
                networkSynced = anchor.networkTimeSynced,
                networkSource = anchor.networkSource,
                tamperDetected = false,
                tamperReason = ""
            )
            tamperDetectedCached = false
            tamperReasonCached = ""
            logEvent("TIER 1", "CLEARED ${type.label} (immediate) | At: $savedSast", trustedMs)
            evaluateLocked(null, null, null)
            return@withLock true to "Time tamper lock cleared immediately."
        }

        guards[type] = GuardControlState(
            type = type,
            active = false,
            pendingOff = false,
            savedAtEpochMs = trustedMs,
            savedAtSast = savedSast
        )
        guardControlsCached = guards.toMap()
        dataStore.saveGuardControls(guards)
        blockedSettingsReason = null
        logEvent("TIER 1", "ALLOWED ${type.label} (immediate) | At: $savedSast", trustedMs)
        evaluateLocked(null, null, null)
        return@withLock true to "${type.label} is now Allowed immediately — you can disable/uninstall now."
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
                guards[type] = GuardControlState(
                    type = type,
                    active = false,
                    pendingOff = false,
                    savedAtEpochMs = trustedMs,
                    savedAtSast = SessionClock.formatDateTimeSast(trustedMs)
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
        val disableAccProtOn = !TESTING_EASY_UNINSTALL_MODE && (guardsWithRemaining[BypassRequestType.DISABLE_ACCESSIBILITY]?.active ?: true)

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

        val licenseActiveNow = (context.applicationContext as? ProtectorApp)?.isLicenseInitializedAndActive() ?: false
        val multiEnabled = anchor.multiAccountModeEnabled
        multiAccountModeEnabledCached = multiEnabled
        var registeredAccounts = ProtectorDataStore.parseRegisteredAccounts(anchor.registeredAccountsJson)

        // Multi-Account session reset: when a new active session starts, unlock eligible registered accounts
        val allLockedPreviously = registeredAccounts.isNotEmpty() && registeredAccounts.all { it.lockedThisSession }
        if (multiEnabled &&
            sessionEval.sessionType != SessionType.CLOSED &&
            anchor.multiAccountSessionKey != sessionEval.sessionKey
        ) {
            var anyAccountReset = false
            val hadLocked = registeredAccounts.any { it.lockedThisSession }
            registeredAccounts = registeredAccounts.map { acc ->
                val canResetAcc = (!acc.monitorLockActive && acc.lastKnownOpenPositions == 0) ||
                    (allLockedPreviously && currentSessionState.sessionKey != sessionEval.sessionKey)
                if (canResetAcc) {
                    anyAccountReset = true
                    acc.copy(
                        lockedThisSession = false,
                        lockReason = "",
                        lockedAtEpochMs = 0L,
                        monitorLockActive = false,
                        countdownActive = false,
                        countdownEndEpochMs = 0L,
                        countdownEndElapsedMs = 0L,
                        countdownBootCount = -1,
                        countdownTriggerPnl = null,
                        setupsUsedSession = 0,
                        depositsUsedSession = 0,
                        hadOpenTradeSession = false,
                        lastKnownOpenPositions = 0,
                        lastKnownBalance = null,
                        knownPositionSignaturesCsv = ""
                    )
                } else {
                    acc
                }
            }
            if (anyAccountReset || anchor.multiAccountSessionKey.isBlank()) {
                dataStore.saveRegisteredAccounts(registeredAccounts, sessionEval.sessionKey)
            }
            verifiedAccountNumber = null
            sawManageAccountsScreen = false
            lastLoggedReadAccount = null
            lastLockedAccountPromptNumber = ""
            multiAccountVerifyState = MultiAccountVerifyState.VERIFY
            if (hadLocked && anyAccountReset && !anchor.testingBypassEnabled) {
                logEvent(
                    "MULTI_ACCOUNT",
                    "Multi-Account session reset (${sessionEval.sessionType.label}): unlocked ready accounts",
                    trustedMs
                )
            }
        } else if (!multiEnabled) {
            verifiedAccountNumber = null
            sawManageAccountsScreen = false
            lastLoggedReadAccount = null
            multiAccountVerifyState = MultiAccountVerifyState.NOT_NEEDED
        }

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

        // Multi-Account verification state machine (MT5 drawer ☰ read — never guess)
        var multiAccountPassthroughManageScreen = false
        val allAccountsLockedBeforeEval = multiEnabled &&
            registeredAccounts.isNotEmpty() &&
            registeredAccounts.all { it.lockedThisSession }

        if (multiEnabled &&
            snapshot.isMt5Foreground &&
            !anchor.testingBypassEnabled &&
            licenseActiveNow &&
            anchor.protectionStarted &&
            !anchor.tamperDetected &&
            sessionEval.sessionType != SessionType.CLOSED &&
            !allAccountsLockedBeforeEval
        ) {
            when {
                snapshot.detectedManageAccountsScreen -> {
                    // User opened MT5's Manage accounts screen — temporarily allow tapping another account,
                    // then ALWAYS force full ☰ re-verification when returning to MT5 main screen.
                    verifiedAccountNumber = null
                    lastLoggedReadAccount = null
                    sawManageAccountsScreen = true
                    multiAccountVerifyState = MultiAccountVerifyState.VERIFY
                    multiAccountPassthroughManageScreen = true
                }
                sawManageAccountsScreen -> {
                    // Returned from Manage accounts screen — NEVER trust previous verified account.
                    sawManageAccountsScreen = false
                    verifiedAccountNumber = null
                    lastLoggedReadAccount = null
                    multiAccountLastReadAccount = null
                    lastLockedAccountPromptNumber = ""
                    multiAccountVerifyState = MultiAccountVerifyState.VERIFY
                }
                snapshot.detectedDrawerOpen -> {
                    val readAcc = snapshot.detectedAccountNumber
                    if (readAcc.isNullOrBlank()) {
                        verifiedAccountNumber = null
                        multiAccountLastReadFailed = true
                        multiAccountVerifyState = MultiAccountVerifyState.VERIFY
                        if (nowElapsed - lastLoggedReadFailedElapsedMs >= 3_000L) {
                            lastLoggedReadFailedElapsedMs = nowElapsed
                            logEvent("MULTI_ACCOUNT", "Verify FAILED to read account", trustedMs)
                        }
                    } else {
                        multiAccountLastReadAccount = readAcc
                        multiAccountLastReadFailed = false
                        if (lastLoggedReadAccount != readAcc) {
                            lastLoggedReadAccount = readAcc
                            logEvent("MULTI_ACCOUNT", "Verify read account: $readAcc", trustedMs)
                        }
                        val matched = registeredAccounts.find { it.accountNumber == readAcc }
                        when {
                            matched == null -> {
                                verifiedAccountNumber = null
                                lastLockedAccountPromptNumber = readAcc
                                multiAccountVerifyState = MultiAccountVerifyState.UNREGISTERED
                            }
                            matched.lockedThisSession -> {
                                verifiedAccountNumber = null
                                lastLockedAccountPromptNumber = readAcc
                                multiAccountVerifyState = MultiAccountVerifyState.LOCKED
                            }
                            else -> {
                                verifiedAccountNumber = readAcc
                                lastLockedAccountPromptNumber = ""
                                multiAccountVerifyState = MultiAccountVerifyState.ACTIVE
                                lastMt5VerifiedSeenElapsedMs = nowElapsed
                            }
                        }
                    }
                }
                verifiedAccountNumber != null -> {
                    val activeMatched = registeredAccounts.find { it.accountNumber == verifiedAccountNumber }
                    when {
                        activeMatched == null -> {
                            verifiedAccountNumber = null
                            multiAccountVerifyState = MultiAccountVerifyState.UNREGISTERED
                        }
                        activeMatched.lockedThisSession -> {
                            verifiedAccountNumber = null
                            lastLockedAccountPromptNumber = activeMatched.accountNumber
                            multiAccountVerifyState = MultiAccountVerifyState.LOCKED
                        }
                        else -> {
                            multiAccountVerifyState = MultiAccountVerifyState.ACTIVE
                            lastMt5VerifiedSeenElapsedMs = nowElapsed
                        }
                    }
                }
                else -> {
                    val lockedPromptMatched = lastLockedAccountPromptNumber.isNotBlank() &&
                        registeredAccounts.any { it.accountNumber == lastLockedAccountPromptNumber && it.lockedThisSession }
                    multiAccountVerifyState = if (lockedPromptMatched) {
                        MultiAccountVerifyState.LOCKED
                    } else {
                        lastLockedAccountPromptNumber = ""
                        MultiAccountVerifyState.VERIFY
                    }
                }
            }
        } else if (multiEnabled && allAccountsLockedBeforeEval) {
            verifiedAccountNumber = null
            multiAccountVerifyState = MultiAccountVerifyState.ALL_LOCKED
        } else if (multiEnabled && !snapshot.isMt5Foreground && !allAccountsLockedBeforeEval) {
            multiAccountVerifyState = MultiAccountVerifyState.VERIFY
        }

        val verifiedAccountRiskUsd = if (multiEnabled && verifiedAccountNumber != null) {
            registeredAccounts.find { it.accountNumber == verifiedAccountNumber }?.riskPerSetupUsd
        } else {
            null
        }
        val effectiveRules = if (verifiedAccountRiskUsd != null && verifiedAccountRiskUsd >= 1.0) {
            activeRules.copy(propRiskUsd = verifiedAccountRiskUsd)
        } else {
            activeRules
        }

        val switchedVerifiedAccount = multiEnabled &&
            verifiedAccountNumber != null &&
            verifiedAccountNumber != lastActiveVerifiedAccountForBalance
        if (multiEnabled && verifiedAccountNumber != null) {
            lastActiveVerifiedAccountForBalance = verifiedAccountNumber
        } else if (!multiEnabled) {
            lastActiveVerifiedAccountForBalance = null
        }

        val engineInputState = if (switchedVerifiedAccount && verifiedAccountNumber != null) {
            val activeAcc = registeredAccounts.find { it.accountNumber == verifiedAccountNumber }
            if (activeAcc != null) {
                currentSessionState.copy(
                    isSessionLocked = false,
                    lockedUntilEpochMs = 0L,
                    lockedUntilLabel = "",
                    lockReason = "",
                    isMonitorLockActive = activeAcc.monitorLockActive,
                    countdownActive = activeAcc.countdownActive,
                    countdownEndEpochMs = activeAcc.countdownEndEpochMs,
                    countdownEndElapsedMs = activeAcc.countdownEndElapsedMs,
                    countdownBootCount = activeAcc.countdownBootCount,
                    countdownTriggerPnl = activeAcc.countdownTriggerPnl,
                    setupsUsedSession = activeAcc.setupsUsedSession,
                    depositsUsedSession = activeAcc.depositsUsedSession,
                    hadOpenTradeSession = activeAcc.hadOpenTradeSession,
                    lastKnownOpenPositions = activeAcc.lastKnownOpenPositions,
                    lastKnownBalance = activeAcc.lastKnownBalance,
                    knownPositionSignaturesCsv = activeAcc.knownPositionSignaturesCsv
                )
            } else {
                currentSessionState.copy(
                    isSessionLocked = false,
                    lockedUntilEpochMs = 0L,
                    lockedUntilLabel = "",
                    lockReason = "",
                    isMonitorLockActive = false,
                    hadOpenTradeSession = false,
                    lastKnownOpenPositions = 0,
                    lastKnownBalance = null,
                    knownPositionSignaturesCsv = "",
                    setupsUsedSession = 0,
                    depositsUsedSession = 0,
                    countdownActive = false,
                    countdownEndEpochMs = 0L,
                    countdownEndElapsedMs = 0L,
                    countdownBootCount = -1,
                    countdownTriggerPnl = null
                )
            }
        } else {
            currentSessionState
        }

        val alarmAccountNumber = verifiedAccountNumber
        val result = DisciplineEngine.evaluate(
            previous = engineInputState,
            sessionEval = sessionEval,
            rules = effectiveRules,
            snapshot = snapshot,
            accessibilityEnabled = effectiveAccessibility,
            nowElapsedMs = nowElapsed,
            bootCount = bootCount,
            lockImmediatelyOnRiskBreach = false
        )

        // In Multi-Account Mode, do NOT attribute balance/position/loss events unless an account is actively verified
        val allowDisciplineMutation = !multiEnabled ||
            verifiedAccountNumber != null ||
            sessionEval.sessionType == SessionType.CLOSED ||
            allAccountsLockedBeforeEval

        var effectiveSessionState = if (allowDisciplineMutation) result.updatedState else currentSessionState
        var allAccountsLockedNow = allAccountsLockedBeforeEval

        if (multiEnabled && !anchor.testingBypassEnabled && allowDisciplineMutation && verifiedAccountNumber != null) {
            val targetAccNum = verifiedAccountNumber!!
            if (effectiveSessionState.isSessionLocked) {
                val targetReason = effectiveSessionState.lockReason.ifBlank { "Account risk limit reached" }
                val updatedAccounts = registeredAccounts.map { acc ->
                    if (acc.accountNumber == targetAccNum) {
                        acc.copy(
                            lockedThisSession = true,
                            lockReason = if (acc.lockedThisSession && acc.lockReason.isNotBlank()) acc.lockReason else targetReason,
                            lockedAtEpochMs = if (acc.lockedThisSession && acc.lockedAtEpochMs > 0L) acc.lockedAtEpochMs else trustedMs,
                            monitorLockActive = false,
                            countdownActive = false,
                            countdownEndEpochMs = 0L,
                            countdownEndElapsedMs = 0L,
                            countdownBootCount = -1,
                            countdownTriggerPnl = null,
                            lastKnownOpenPositions = 0,
                            knownPositionSignaturesCsv = ""
                        )
                    } else {
                        acc
                    }
                }
                val justLocked = registeredAccounts.any { it.accountNumber == targetAccNum && !it.lockedThisSession }
                registeredAccounts = updatedAccounts
                dataStore.saveRegisteredAccounts(registeredAccounts, sessionEval.sessionKey)
                if (justLocked) {
                    logEvent("MULTI_ACCOUNT", "Account $targetAccNum LOCKED this session: $targetReason", trustedMs)
                }

                allAccountsLockedNow = registeredAccounts.isNotEmpty() && registeredAccounts.all { it.lockedThisSession }
                if (allAccountsLockedNow) {
                    multiAccountVerifyState = MultiAccountVerifyState.ALL_LOCKED
                    verifiedAccountNumber = null
                    if (justLocked) {
                        logEvent("MULTI_ACCOUNT", "ALL registered accounts locked this session — full MT5 block", trustedMs)
                    }
                } else {
                    // Other ACTIVE accounts remain tradable — clear global session lock and require switching via Quotes -> ☰!
                    effectiveSessionState = effectiveSessionState.copy(
                        isSessionLocked = false,
                        lockedUntilEpochMs = 0L,
                        lockedUntilLabel = "",
                        lockReason = "",
                        setupsUsedSession = 0,
                        hadOpenTradeSession = false,
                        depositsUsedSession = 0,
                        lastKnownOpenPositions = 0,
                        lastKnownBalance = null,
                        knownPositionSignaturesCsv = "",
                        isMonitorLockActive = false,
                        countdownActive = false,
                        countdownEndEpochMs = 0L,
                        countdownEndElapsedMs = 0L,
                        countdownBootCount = -1,
                        countdownTriggerPnl = null
                    )
                    verifiedAccountNumber = null
                    lastLoggedReadAccount = null
                    lastLockedAccountPromptNumber = targetAccNum
                    multiAccountVerifyState = MultiAccountVerifyState.LOCKED
                }
            } else {
                // Persist Monitor Lock, Countdown, setups & open-position tracking per account so switching never leaks or loses state
                val prevAcc = registeredAccounts.find { it.accountNumber == targetAccNum }
                if (prevAcc != null) {
                    val syncedAcc = prevAcc.copy(
                        monitorLockActive = effectiveSessionState.isMonitorLockActive,
                        countdownActive = effectiveSessionState.countdownActive,
                        countdownEndEpochMs = effectiveSessionState.countdownEndEpochMs,
                        countdownEndElapsedMs = effectiveSessionState.countdownEndElapsedMs,
                        countdownBootCount = effectiveSessionState.countdownBootCount,
                        countdownTriggerPnl = effectiveSessionState.countdownTriggerPnl,
                        setupsUsedSession = effectiveSessionState.setupsUsedSession,
                        depositsUsedSession = effectiveSessionState.depositsUsedSession,
                        hadOpenTradeSession = effectiveSessionState.hadOpenTradeSession,
                        lastKnownOpenPositions = effectiveSessionState.lastKnownOpenPositions,
                        lastKnownBalance = effectiveSessionState.lastKnownBalance,
                        knownPositionSignaturesCsv = effectiveSessionState.knownPositionSignaturesCsv
                    )
                    if (syncedAcc != prevAcc) {
                        registeredAccounts = registeredAccounts.map { if (it.accountNumber == targetAccNum) syncedAcc else it }
                        dataStore.saveRegisteredAccounts(registeredAccounts, sessionEval.sessionKey)
                    }
                }
            }
        }
        if (multiEnabled && !allAccountsLockedNow && verifiedAccountNumber == null && effectiveSessionState.isSessionLocked) {
            effectiveSessionState = effectiveSessionState.copy(
                isSessionLocked = false,
                lockedUntilEpochMs = 0L,
                lockedUntilLabel = "",
                lockReason = ""
            )
        }

        if (!anchor.testingBypassEnabled && allowDisciplineMutation) {
            dao.upsertSessionState(effectiveSessionState)
            for ((cat, msg) in result.logs) {
                logEvent(cat, msg, trustedMs)
            }
        }

        if (result.triggerDrawdownAlarm && !anchor.testingBypassEnabled && allowDisciplineMutation) {
            AlertNotifier.triggerAlarmVibrationAndSound(context)
            if (multiEnabled && alarmAccountNumber != null) {
                if (allAccountsLockedNow) {
                    AlertNotifier.showDrawdownAlertNotification(
                        context,
                        "⚠️ Risk Limit Reached — MT5/MT4 Locked",
                        "Account $alarmAccountNumber hit risk limit (-$${String.format("%.2f", effectiveRules.propRiskUsd)}). All registered accounts are now locked until ${sessionEval.nextSessionLabel}."
                    )
                } else if (effectiveSessionState.countdownActive) {
                    AlertNotifier.showDrawdownAlertNotification(
                        context,
                        "⚠️ Account $alarmAccountNumber Risk -$${String.format("%.0f", effectiveRules.propRiskUsd)} Hit",
                        "Countdown (${effectiveRules.countdownMinutes}:00) started — enters Monitor Mode while trade stays open, or locks this account on close."
                    )
                } else {
                    AlertNotifier.showDrawdownAlertNotification(
                        context,
                        "⚠️ Account $alarmAccountNumber Locked",
                        "Risk limit (-$${String.format("%.2f", effectiveRules.propRiskUsd)}) reached — trading on this account is blocked for this session. Go to Quotes -> ☰ to switch."
                    )
                }
            } else if (effectiveSessionState.isSessionLocked) {
                AlertNotifier.showDrawdownAlertNotification(
                    context,
                    "⚠️ Risk Limit (-$${String.format("%.2f", effectiveRules.propRiskUsd)}) Hit — MT5/MT4 Locked",
                    "Trading is locked until ${effectiveSessionState.lockedUntilLabel.ifBlank { sessionEval.nextSessionLabel }}."
                )
            } else {
                AlertNotifier.showDrawdownAlertNotification(
                    context,
                    "⚠️ Risk -$${String.format("%.0f", effectiveRules.propRiskUsd)} Hit — MT5/MT4 Will Lock",
                    "Countdown started (${effectiveRules.countdownMinutes}:00). Place hard SL or close — MT5/MT4 locks when timer ends or trade closes."
                )
            }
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

        val isAllAccountsHardLocked = multiEnabled && allAccountsLockedNow && snapshot.isMt5Foreground
        val isHardDisciplineLock = when (result.overlayDecision.type) {
            OverlayType.ACCESSIBILITY_OFF_LOCK,
            OverlayType.OUTSIDE_SESSION_LOCK,
            OverlayType.SESSION_FULL_LOCK -> !multiEnabled || allAccountsLockedNow || result.overlayDecision.type != OverlayType.SESSION_FULL_LOCK
            else -> false
        }

        val appLockBlocksMt5Now = snapshot.isMt5Foreground && isAppLockRequiredForMt5() && !isHardDisciplineLock && !isAllAccountsHardLocked

        val multiNeedsOverlay = multiEnabled &&
            snapshot.isMt5Foreground &&
            !allAccountsLockedNow &&
            !effectiveSessionState.isSessionLocked &&
            sessionEval.sessionType != SessionType.CLOSED &&
            !multiAccountPassthroughManageScreen &&
            multiAccountVerifyState in setOf(
                MultiAccountVerifyState.VERIFY,
                MultiAccountVerifyState.LOCKED,
                MultiAccountVerifyState.UNREGISTERED
            )

        var multiOverlaySpec: MultiAccountOverlaySpec? = null

        val overlayToShow = when {
            anchor.testingBypassEnabled -> OverlayDecision(type = OverlayType.NONE)
            !licenseActiveNow -> OverlayDecision(type = OverlayType.NONE)

            anchor.protectionStarted && shouldBlockSettingsPage && matchingGuardControl != null -> {
                OverlayDecision(
                    type = OverlayType.SETTINGS_PROTECT_BLOCK,
                    title = "The Protector 🔥 — Blocked",
                    message = "Blocked! Open Guard -> Allow Deactivate / Uninstall to unlock Settings / uninstall immediately.",
                    secondaryText = "Blocked screen: $settingsBlockReasonNow",
                    countdownRemainingSeconds = 0L
                )
            }

            anchor.protectionStarted && anchor.tamperDetected && snapshot.isMt5Foreground -> {
                OverlayDecision(
                    type = OverlayType.TIME_TAMPER_LOCK,
                    title = "The Protector 🔥 — Time Tamper Lock",
                    message = "MT5/MT4 Locked — Manual clock change detected",
                    secondaryText = anchor.tamperReason.ifBlank { "Wait for network UTC verification or tap Clear Tamper Lock in Guard." }
                )
            }

            anchor.protectionStarted && snapshot.isMt5Foreground && (snapshot.isLandscape || overlayController.isDeviceLandscape()) && perms.overlayGranted -> {
                OverlayDecision(
                    type = OverlayType.PORTRAIT_ONLY_LOCK,
                    title = "Portrait Mode Only",
                    message = "Landscape mode is not allowed",
                    secondaryText = "Rotate your phone upright to continue."
                )
            }

            anchor.protectionStarted && isAllAccountsHardLocked && (perms.overlayGranted || (!effectiveAccessibility && snapshot.isMt5Foreground)) -> {
                val remainingSec = ((sessionEval.nextSessionEpochMs - trustedMs).coerceAtLeast(0L) + 999L) / 1000L
                OverlayDecision(
                    type = OverlayType.SESSION_FULL_LOCK,
                    title = "The Protector 🔥 - MT5/MT4 Locked",
                    message = "Next session: ${sessionEval.nextSessionLabel}",
                    secondaryText = "All registered accounts are locked for this session.",
                    countdownRemainingSeconds = remainingSec
                )
            }

            anchor.protectionStarted && isHardDisciplineLock && (perms.overlayGranted || (!effectiveAccessibility && snapshot.isMt5Foreground)) ->
                result.overlayDecision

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

            anchor.protectionStarted && multiNeedsOverlay && perms.overlayGranted -> {
                val showQuotesHoleOnly = !snapshot.detectedDrawerOpen &&
                    !snapshot.isQuotesTab &&
                    snapshot.quotesNavHole != null &&
                    (multiAccountVerifyState == MultiAccountVerifyState.LOCKED ||
                        multiAccountVerifyState == MultiAccountVerifyState.UNREGISTERED)
                val highlightCircleOnQuotes = snapshot.isQuotesTab && !snapshot.detectedDrawerOpen

                when (multiAccountVerifyState) {
                    MultiAccountVerifyState.LOCKED -> {
                        val acctLabel = lastLockedAccountPromptNumber.ifBlank { multiAccountLastReadAccount.orEmpty() }
                        val lockedAcc = registeredAccounts.find { it.accountNumber == acctLabel }
                        val reasonDetail = lockedAcc?.lockReason?.takeIf { it.isNotBlank() }
                        val msg = when {
                            showQuotesHoleOnly -> if (reasonDetail != null) {
                                "Account $acctLabel is locked ($reasonDetail). Tap Quotes at bottom-left, then tap ☰ to switch."
                            } else {
                                "Account $acctLabel is locked. Tap Quotes at bottom-left, then tap ☰ to switch."
                            }
                            highlightCircleOnQuotes -> "Account $acctLabel is locked. Press inside the ☰ circle ONLY to check or switch account."
                            reasonDetail != null -> "$acctLabel locked this session ($reasonDetail). Tap ☰ -> Manage accounts to switch."
                            else -> "$acctLabel locked this session. Tap Manage accounts and switch account."
                        }
                        multiOverlaySpec = MultiAccountOverlaySpec(
                            state = MultiAccountVerifyState.LOCKED,
                            accountNumber = acctLabel,
                            message = msg,
                            hamburgerHole = snapshot.hamburgerBounds,
                            manageAccountsHole = snapshot.manageAccountsBounds,
                            quotesNavHole = snapshot.quotesNavHole,
                            showQuotesSwitchOnly = showQuotesHoleOnly,
                            highlightHamburgerCircle = highlightCircleOnQuotes
                        )
                        OverlayDecision(
                            type = OverlayType.MULTI_ACCOUNT_LOCKED_SWITCH,
                            title = "⚠️ Account $acctLabel Locked",
                            message = msg,
                            secondaryText = when {
                                showQuotesHoleOnly -> "Only the bottom-left Quotes tab is unlocked."
                                highlightCircleOnQuotes -> "Only the ☰ circle is clickable on Quotes."
                                else -> "Only ☰ and Manage accounts are allowed."
                            }
                        )
                    }
                    MultiAccountVerifyState.UNREGISTERED -> {
                        val acctLabel = lastLockedAccountPromptNumber.ifBlank { multiAccountLastReadAccount.orEmpty() }
                        val msg = when {
                            showQuotesHoleOnly -> "Unregistered account blocked. Tap Quotes at bottom-left, then tap ☰ to switch."
                            highlightCircleOnQuotes -> "Press inside the ☰ circle ONLY -> Manage accounts to switch to a registered account."
                            else -> "Unregistered account blocked."
                        }
                        multiOverlaySpec = MultiAccountOverlaySpec(
                            state = MultiAccountVerifyState.UNREGISTERED,
                            accountNumber = acctLabel,
                            message = msg,
                            hamburgerHole = snapshot.hamburgerBounds,
                            manageAccountsHole = snapshot.manageAccountsBounds,
                            quotesNavHole = snapshot.quotesNavHole,
                            showQuotesSwitchOnly = showQuotesHoleOnly,
                            highlightHamburgerCircle = highlightCircleOnQuotes
                        )
                        OverlayDecision(
                            type = OverlayType.MULTI_ACCOUNT_UNREGISTERED,
                            title = "Unregistered Account",
                            message = msg,
                            secondaryText = when {
                                showQuotesHoleOnly -> "Only the bottom-left Quotes tab is unlocked."
                                acctLabel.isNotBlank() -> "Account $acctLabel is not registered. Tap Manage accounts to switch."
                                else -> "Tap Manage accounts to switch to a registered account."
                            }
                        )
                    }
                    else -> {
                        val msg = if (highlightCircleOnQuotes) {
                            "Press inside the ☰ circle ONLY so Protector can check your active account."
                        } else {
                            "Tap ☰ to verify account"
                        }
                        multiOverlaySpec = MultiAccountOverlaySpec(
                            state = MultiAccountVerifyState.VERIFY,
                            accountNumber = "",
                            message = msg,
                            hamburgerHole = snapshot.hamburgerBounds,
                            manageAccountsHole = null,
                            quotesNavHole = snapshot.quotesNavHole,
                            showQuotesSwitchOnly = false,
                            highlightHamburgerCircle = highlightCircleOnQuotes
                        )
                        OverlayDecision(
                            type = OverlayType.MULTI_ACCOUNT_VERIFY,
                            title = "Verify MT5 Account",
                            message = msg,
                            secondaryText = if (multiAccountLastReadFailed) {
                                "Could not read account number — keep drawer open so Protector can read it."
                            } else if (highlightCircleOnQuotes) {
                                "Only the top-left ☰ circle is pressable on Quotes."
                            } else {
                                "Trading stays blocked until your account number is verified."
                            }
                        )
                    }
                }
            }

            anchor.protectionStarted && multiAccountPassthroughManageScreen -> OverlayDecision(type = OverlayType.NONE)

            anchor.protectionStarted && (perms.overlayGranted || (!effectiveAccessibility && snapshot.isMt5Foreground)) ->
                result.overlayDecision

            else -> OverlayDecision(type = OverlayType.NONE)
        }

        // In Multi-Account Mode (with other unlocked accounts available):
        // - On Quotes page (or drawer open) while Monitor Lock is active: allow ONLY top-left ☰ circle (& Manage accounts in drawer).
        // - On Trade / Charts / History / Messages while Monitor Lock is active: keep Monitor rectangles AND leave bottom-left Quotes clickable.
        val monitorOnQuotesMulti = overlayToShow.type == OverlayType.MONITOR_LOCK_BANNER &&
            multiEnabled &&
            !allAccountsLockedNow &&
            (snapshot.isQuotesTab || snapshot.detectedDrawerOpen)

        val specToRender = if (monitorOnQuotesMulti) {
            MultiAccountOverlaySpec(
                state = MultiAccountVerifyState.ACTIVE,
                accountNumber = verifiedAccountNumber.orEmpty(),
                message = if (snapshot.detectedDrawerOpen) {
                    "Tap Manage accounts to switch to another account."
                } else {
                    "Monitor Mode: press inside the ☰ circle ONLY to check or switch account."
                },
                hamburgerHole = snapshot.hamburgerBounds,
                manageAccountsHole = snapshot.manageAccountsBounds,
                quotesNavHole = snapshot.quotesNavHole,
                showQuotesSwitchOnly = false,
                highlightHamburgerCircle = snapshot.isQuotesTab && !snapshot.detectedDrawerOpen
            )
        } else {
            multiOverlaySpec
        }

        val monitorRectsToRender = if (overlayToShow.type == OverlayType.MONITOR_LOCK_BANNER && multiEnabled && !allAccountsLockedNow) {
            val qHole = snapshot.quotesNavHole
            if (qHole != null) {
                snapshot.monitorBlockRects.filterNot { it == qHole }
            } else {
                snapshot.monitorBlockRects
            }
        } else {
            snapshot.monitorBlockRects
        }

        currentOverlayType = overlayToShow.type
        mainHandler.post {
            if (specToRender != null && (
                    overlayToShow.type == OverlayType.MULTI_ACCOUNT_VERIFY ||
                        overlayToShow.type == OverlayType.MULTI_ACCOUNT_LOCKED_SWITCH ||
                        overlayToShow.type == OverlayType.MULTI_ACCOUNT_UNREGISTERED ||
                        monitorOnQuotesMulti
                    )
            ) {
                overlayController.updateMultiAccountOverlay(overlayToShow, specToRender)
            } else if (overlayToShow.type == OverlayType.MONITOR_LOCK_BANNER) {
                overlayController.updateMonitorLockOverlay(overlayToShow, monitorRectsToRender)
            } else {
                overlayController.update(overlayToShow)
            }
        }

        val modeEnum = runCatching { AccountMode.valueOf(effectiveSessionState.accountMode) }
            .getOrDefault(AccountMode.NONE)

        val countdownSec = if (effectiveSessionState.countdownActive) {
            computeRemainingSec(
                effectiveSessionState.countdownEndEpochMs,
                effectiveSessionState.countdownEndElapsedMs,
                effectiveSessionState.countdownBootCount,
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
            multiEnabled && verifiedAccountNumber == null -> "Verify MT5 account via ☰ drawer"
            !snapshot.isTradeTabDetected && snapshot.floatingPnl != null -> {
                if (multiEnabled && verifiedAccountNumber != null) {
                    "Live PnL from MT5 bar (Acct $verifiedAccountNumber)"
                } else {
                    "Live PnL from MT5 bar (open Trade tab for full metrics)"
                }
            }
            !snapshot.isTradeTabDetected -> UNKNOWN_MT5_TEXT
            !snapshot.hasAccountData -> UNKNOWN_MT5_TEXT
            multiEnabled && verifiedAccountNumber != null -> "Reading MT5 Trade tab (Acct $verifiedAccountNumber)"
            else -> "Reading MT5 Trade tab"
        }

        // Refresh volatile caches used by zero-delay synchronous hard-lock checks
        activeRulesCached = activeRules
        sessionLockedCached = if (multiEnabled) allAccountsLockedNow else effectiveSessionState.isSessionLocked
        lockedUntilEpochMsCached = if (multiEnabled && allAccountsLockedNow) sessionEval.nextSessionEpochMs else effectiveSessionState.lockedUntilEpochMs
        lockedUntilLabelCached = if (multiEnabled && allAccountsLockedNow) sessionEval.nextSessionLabel else effectiveSessionState.lockedUntilLabel
        lockReasonCached = if (multiEnabled && allAccountsLockedNow) "All registered accounts are locked for this session." else effectiveSessionState.lockReason
        val effectiveModeEnum = runCatching { AccountMode.valueOf(effectiveSessionState.accountMode) }
            .getOrDefault(AccountMode.NONE)
        monitorLockActiveCached = effectiveSessionState.isMonitorLockActive
        propSecondSetupBlockedCached = activeRules.propFirmModeEnabled &&
            effectiveModeEnum == AccountMode.PROP_FIRM &&
            effectiveSessionState.setupsUsedSession >= activeRules.setupsPerSession
        lastKnownOpenPositionsCached = effectiveSessionState.lastKnownOpenPositions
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
            sessionLocked = if (anchor.testingBypassEnabled) false else ((if (multiEnabled) allAccountsLockedNow else effectiveSessionState.isSessionLocked) || anchor.tamperDetected),
            sessionLockReason = if (anchor.testingBypassEnabled) "" else if (anchor.tamperDetected) "Time tamper lock: ${anchor.tamperReason}" else if (multiEnabled && allAccountsLockedNow) "All registered accounts are locked for this session." else effectiveSessionState.lockReason,
            monitorLockActive = if (anchor.testingBypassEnabled) false else effectiveSessionState.isMonitorLockActive,
            countdownActive = effectiveSessionState.countdownActive,
            countdownRemainingSeconds = countdownSec,
            countdownTriggerPnl = effectiveSessionState.countdownTriggerPnl,
            setupsUsedThisSession = effectiveSessionState.setupsUsedSession,
            setupsUsedToday = effectiveSessionState.setupsUsedToday,
            depositsUsedThisSession = effectiveSessionState.depositsUsedSession,
            lastKnownBalance = effectiveSessionState.lastKnownBalance,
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
            multiAccountModeEnabled = multiEnabled,
            registeredAccounts = registeredAccounts,
            verifiedAccountNumber = verifiedAccountNumber,
            multiAccountVerifyState = multiAccountVerifyState,
            multiAccountLastReadAccount = multiAccountLastReadAccount,
            multiAccountLastReadFailed = multiAccountLastReadFailed,
            lastReadError = readStatus,
            lastTrustedEpochMs = trustedMs
        )
    }

    private fun resolveGuardControlForSettingsReason(
        reason: String,
        guards: Map<BypassRequestType, GuardControlState>
    ): GuardControlState? {
        if (TESTING_EASY_UNINSTALL_MODE) return null
        // Unified "Allow Deactivate / Uninstall" (active == false) allows ALL 4 protected screens immediately
        val masterAllow = guards[BypassRequestType.UNINSTALL]
        if (masterAllow != null && !masterAllow.active) {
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
        if (specificCtrl != null && !specificCtrl.active) {
            return null
        }
        if (lower.contains("app info")) {
            val forceCtrl = guards[BypassRequestType.FORCE_STOP]
            val clearCtrl = guards[BypassRequestType.CLEAR_DATA]
            val forceAllowed = forceCtrl != null && !forceCtrl.active
            val clearAllowed = clearCtrl != null && !clearCtrl.active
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

        // Promote any leftover pending changes from earlier versions immediately
        val pendingSession = ProtectorDataStore.parsePendingSessionTimes(anchor.pendingSessionTimesJson)
        if (pendingSession != null) {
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
            logEvent("TIER 1", "ACTIVATED pending Session Times immediately | At: $activatedSast", trustedMs)
        }

        val guards = ProtectorDataStore.parseGuardControls(anchor.guardControlsJson).toMutableMap()
        var guardsChanged = false
        for (type in GUARD_CONTROL_TYPES) {
            val g = guards[type] ?: continue
            if (!g.pendingOff) continue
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
            } else {
                guards[type] = GuardControlState(type = type, active = false)
            }
        }
        if (guardsChanged) {
            guardControlsCached = guards.toMap()
            dataStore.saveGuardControls(guards)
        }

        var latestActive = dao.getRules("ACTIVE") ?: return
        anchor = dataStore.getAnchor()
        val pendingMap = ProtectorDataStore.parsePendingTier2Map(anchor.pendingTier2Json)
        if (pendingMap.isNotEmpty()) {
            for ((_, item) in pendingMap) {
                latestActive = applyTier2ItemToEntity(latestActive, item, trustedMs)
            }
            dao.upsertRules(latestActive)
            dataStore.savePendingTier2Map(emptyMap())
        }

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
        }
    }

    private suspend fun ensureEasyUninstallGuardsUnlockedLocked() {
        val anchor = dataStore.getAnchor()
        val guards = ProtectorDataStore.parseGuardControls(anchor.guardControlsJson).toMutableMap()
        var changed = false
        for (type in GUARD_CONTROL_TYPES) {
            if (type == BypassRequestType.TIME_CHANGE) continue
            val current = guards[type]
            if (current == null || current.active || current.pendingOff) {
                guards[type] = GuardControlState(type = type, active = false)
                changed = true
            }
        }
        if (changed) {
            guardControlsCached = guards.toMap()
            dataStore.saveGuardControls(guards)
        }
        blockedSettingsReason = null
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
