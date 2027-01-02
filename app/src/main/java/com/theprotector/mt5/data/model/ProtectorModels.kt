package com.theprotector.mt5.data.model

const val MT5_PACKAGE_NAME = "net.metaquotes.metatrader5"
const val MT4_PACKAGE_NAME = "net.metaquotes.metatrader4"
val MONITORED_TRADING_PACKAGES = setOf(MT5_PACKAGE_NAME, MT4_PACKAGE_NAME)
const val UNKNOWN_MT5_TEXT = "UNKNOWN - Open MT5 Trade tab"
const val SAST_ZONE_ID = "Africa/Johannesburg"

enum class SessionType(val label: String) {
    LONDON("London"),
    NEW_YORK("New York"),
    CLOSED("Closed")
}

enum class AccountMode(val label: String) {
    NONE("Not Chosen"),
    PROP_FIRM("PROP FIRM"),
    LIVE_ACCOUNT("LIVE ACCOUNT")
}

enum class OverlayType {
    NONE,
    ACCESSIBILITY_OFF_LOCK,
    SETTINGS_PROTECT_BLOCK,
    TIME_TAMPER_LOCK,
    OUTSIDE_SESSION_LOCK,
    MODE_PROMPT,
    SESSION_FULL_LOCK,
    COUNTDOWN_BANNER,
    MONITOR_LOCK_BANNER,
    MONITOR_NEW_ORDER_BLOCK,
    PROP_SECOND_SETUP_BLOCK,
    APP_LOCK_MT5,
    MULTI_ACCOUNT_VERIFY,
    MULTI_ACCOUNT_LOCKED_SWITCH,
    MULTI_ACCOUNT_UNREGISTERED,
    PORTRAIT_ONLY_LOCK
}

enum class MultiAccountVerifyState(val label: String) {
    NOT_NEEDED("OFF"),
    VERIFY("VERIFY"),
    ACTIVE("ACTIVE"),
    LOCKED("LOCKED"),
    UNREGISTERED("UNREGISTERED"),
    ALL_LOCKED("ALL LOCKED")
}

data class RegisteredTradingAccount(
    val accountNumber: String,
    val label: String = "",
    val riskPerSetupUsd: Double? = null,
    val lockedThisSession: Boolean = false,
    val lockReason: String = "",
    val lockedAtEpochMs: Long = 0L,
    val monitorLockActive: Boolean = false,
    val countdownActive: Boolean = false,
    val countdownEndEpochMs: Long = 0L,
    val countdownEndElapsedMs: Long = 0L,
    val countdownBootCount: Int = -1,
    val countdownTriggerPnl: Double? = null,
    val setupsUsedSession: Int = 0,
    val depositsUsedSession: Int = 0,
    val hadOpenTradeSession: Boolean = false,
    val lastKnownOpenPositions: Int = 0,
    val lastKnownBalance: Double? = null,
    val knownPositionSignaturesCsv: String = ""
)

data class TouchHoleRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val isValid: Boolean
        get() = right > left && bottom > top
}

data class MultiAccountOverlaySpec(
    val state: MultiAccountVerifyState = MultiAccountVerifyState.VERIFY,
    val accountNumber: String = "",
    val message: String = "Tap ☰ to verify account",
    val hamburgerHole: TouchHoleRect? = null,
    val manageAccountsHole: TouchHoleRect? = null,
    val quotesNavHole: TouchHoleRect? = null,
    val showQuotesSwitchOnly: Boolean = false,
    val highlightHamburgerCircle: Boolean = false
)

enum class AppLockMethod(val label: String) {
    BOTH("PIN + Pattern (Both)"),
    EITHER("PIN or Pattern"),
    PIN_ONLY("PIN Only"),
    PATTERN_ONLY("Pattern Only")
}

data class AppLockState(
    val enabled: Boolean = false,
    val lockMt5Enabled: Boolean = true,
    val method: AppLockMethod = AppLockMethod.BOTH,
    val hasPin: Boolean = false,
    val hasPattern: Boolean = false,
    val failedAttempts: Int = 0,
    val lockoutUntilEpochMs: Long = 0L
)

enum class BypassRequestType(val label: String, val description: String) {
    UNINSTALL("Allow Deactivate / Uninstall", "Blocks Device Admin deactivation, App Info, Uninstall dialog & Accessibility disable. Applies immediately when allowed."),
    DISABLE_ACCESSIBILITY("Accessibility Disable Protection", "Blocks turning off Protector Accessibility Service in Settings. Applies immediately when allowed."),
    FORCE_STOP("Force Stop Protection", "Blocks App Info Force Stop / Disable for The Protector. Applies immediately when allowed."),
    CLEAR_DATA("Clear Data / Storage Protection", "Blocks App Info Clear Storage / Clear Data for The Protector. Applies immediately when allowed."),
    SESSION_TIMES("Session Times", "London and New York session windows (applies immediately on Save)."),
    TIME_CHANGE("Time-Change Lock Review", "Clears manual clock-tamper lock immediately.")
}

val GUARD_CONTROL_TYPES: List<BypassRequestType> = listOf(
    BypassRequestType.UNINSTALL,
    BypassRequestType.DISABLE_ACCESSIBILITY,
    BypassRequestType.FORCE_STOP,
    BypassRequestType.CLEAR_DATA,
    BypassRequestType.TIME_CHANGE
)

enum class Tier2FieldKey(val label: String, val category: String) {
    RATIO("Ratio (Split)", "FOMO"),
    OPENING_PRICE("Opening Price", "FOMO"),
    RISK_DISTANCE("Entry Zone Distance", "FOMO"),
    SETUPS_PER_SESSION("Max Trades / Setups per Session", "FOMO"),
    DEFAULT_LOT_SIZE("Lot Size Rule", "TIER 2"),
    PROP_RISK_USD("Risk / SL Threshold", "TIER 2"),
    COUNTDOWN_MINUTES("SL Countdown Timer", "TIER 2"),
    LIVE_DEPOSITS_PER_SESSION("Live Deposits per Session", "TIER 2"),
    PROP_FIRM_MODE("Prop Firm Mode", "TIER 2")
}

data class PendingTier2Item(
    val key: Tier2FieldKey,
    val encodedValue: String,
    val displayValue: String,
    val savedAtEpochMs: Long,
    val savedAtSast: String,
    val appliesAtEpochMs: Long,
    val appliesDateSast: String,
    val appliesLabelSast: String
)

data class PendingSessionTimesState(
    val londonStart: String,
    val londonEnd: String,
    val newYorkStart: String,
    val newYorkEnd: String,
    val savedAtEpochMs: Long,
    val savedAtSast: String,
    val appliesAtEpochMs: Long,
    val appliesElapsedMs: Long,
    val bootCount: Int,
    val appliesLabelSast: String,
    val remainingSeconds: Long = 0L
)

data class GuardControlState(
    val type: BypassRequestType,
    val active: Boolean = true,
    val pendingOff: Boolean = false,
    val savedAtEpochMs: Long = 0L,
    val savedAtSast: String = "",
    val appliesAtEpochMs: Long = 0L,
    val appliesElapsedMs: Long = 0L,
    val bootCount: Int = -1,
    val appliesLabelSast: String = "",
    val remainingSeconds: Long = 0L,
    val windowExpiresAtEpochMs: Long = 0L,
    val windowExpiresElapsedMs: Long = 0L,
    val windowExpiresBootCount: Int = -1,
    val windowExpiresLabelSast: String = "",
    val windowRemainingSeconds: Long = 0L
) {
    val isAllowedWindowOpen: Boolean
        get() = !active && windowExpiresAtEpochMs > 0L
}

data class Mt5Position(
    val signature: String,
    val symbol: String,
    val side: String,
    val lots: String,
    val profit: Double?,
    val profitText: String,
    val stopLoss: String?,
    val takeProfit: String?
)

data class Mt5Snapshot(
    val isMt5Foreground: Boolean = false,
    val isTradeTabDetected: Boolean = false,
    val isNewOrderScreenDetected: Boolean = false,
    val isChartOrOtherTab: Boolean = false,
    val balance: Double? = null,
    val equity: Double? = null,
    val margin: Double? = null,
    val freeMargin: Double? = null,
    val floatingPnl: Double? = null,
    val balanceText: String? = null,
    val equityText: String? = null,
    val marginText: String? = null,
    val freeMarginText: String? = null,
    val floatingPnlText: String? = null,
    val positions: List<Mt5Position> = emptyList(),
    val detectedPositionCount: Int? = null,
    val rawNodeCount: Int = 0,
    val lastUpdatedEpochMs: Long = 0L,
    val source: String = "NONE",
    val detectedDrawerOpen: Boolean = false,
    val detectedAccountNumber: String? = null,
    val detectedManageAccountsScreen: Boolean = false,
    val hamburgerBounds: TouchHoleRect? = null,
    val manageAccountsBounds: TouchHoleRect? = null,
    val quotesNavHole: TouchHoleRect? = null,
    val isQuotesTab: Boolean = false,
    val monitorBlockRects: List<TouchHoleRect> = emptyList(),
    val isLandscape: Boolean = false
) {
    val hasAccountData: Boolean
        get() = balance != null || equity != null || floatingPnl != null || positions.isNotEmpty()
}

data class RulesConfig(
    val propRiskUsd: Double = 20.0,
    val countdownMinutes: Int = 2,
    val londonStart: String = "08:50",
    val londonEnd: String = "11:00",
    val newYorkStart: String = "14:30",
    val newYorkEnd: String = "17:00",
    val setupsPerSession: Int = 1,
    val liveDepositsPerSession: Int = 1,
    val ratioFirstPct: Int = 40,
    val ratioSecondPct: Int = 60,
    val riskDistance: Double? = null,
    val openingPrice: Double? = null,
    val defaultLotSize: Double? = null,
    val propFirmModeEnabled: Boolean = true,
    val effectiveDateSast: String = "",
    val effectiveEpochMs: Long = 0L
)

data class PermissionStatus(
    val accessibilityEnabled: Boolean = false,
    val overlayGranted: Boolean = false,
    val usageAccessGranted: Boolean = false,
    val notificationsGranted: Boolean = false,
    val deviceAdminEnabled: Boolean = false,
    val ignoringBatteryOptimizations: Boolean = false,
    val vibratorAvailable: Boolean = false
) {
    val requiredReady: Boolean
        get() = accessibilityEnabled && overlayGranted
}

data class OverlayDecision(
    val type: OverlayType = OverlayType.NONE,
    val title: String = "",
    val message: String = "",
    val secondaryText: String = "",
    val countdownRemainingSeconds: Long = 0L
)

data class UninstallLockState(
    val requestActive: Boolean = false,
    val requestType: BypassRequestType = BypassRequestType.UNINSTALL,
    val remainingSeconds: Long = 0L
)

data class TimeIntegrityState(
    val tamperDetected: Boolean = false,
    val networkTimeSynced: Boolean = false,
    val networkSource: String = "Not synced yet",
    val lastReason: String = "",
    val lastTrustedEpochMs: Long = 0L
)

data class ProtectorUiState(
    val currentSastDate: String = "",
    val currentSastTime: String = "",
    val currentSession: SessionType = SessionType.CLOSED,
    val nextSessionLabel: String = "08:50 SAST",
    val nextSessionCountdownSeconds: Long = 0L,
    val accountMode: AccountMode = AccountMode.NONE,
    val activeRules: RulesConfig = RulesConfig(),
    val pendingTier2Items: Map<Tier2FieldKey, PendingTier2Item> = emptyMap(),
    val pendingSessionTimes: PendingSessionTimesState? = null,
    val guardControls: Map<BypassRequestType, GuardControlState> = GUARD_CONTROL_TYPES.associateWith {
        GuardControlState(type = it, active = true)
    },
    val fomoProtectionEnabled: Boolean = false,
    val fomoPendingOff: Boolean = false,
    val fomoSavedAtEpochMs: Long = 0L,
    val fomoSavedAtSast: String = "",
    val fomoPendingOffDateSast: String = "",
    val fomoPendingOffEpochMs: Long = 0L,
    val fomoPendingOffLabelSast: String = "",
    val fomoPendingRemainingSeconds: Long = 0L,
    val mt5Snapshot: Mt5Snapshot = Mt5Snapshot(),
    val permissions: PermissionStatus = PermissionStatus(),
    val overlayDecision: OverlayDecision = OverlayDecision(),
    val sessionLocked: Boolean = false,
    val sessionLockReason: String = "",
    val monitorLockActive: Boolean = false,
    val countdownActive: Boolean = false,
    val countdownRemainingSeconds: Long = 0L,
    val countdownTriggerPnl: Double? = null,
    val setupsUsedThisSession: Int = 0,
    val setupsUsedToday: Int = 0,
    val depositsUsedThisSession: Int = 0,
    val lastKnownBalance: Double? = null,
    val uninstallLock: UninstallLockState = UninstallLockState(),
    val timeIntegrity: TimeIntegrityState = TimeIntegrityState(),
    val protectionStarted: Boolean = false,
    val testingBypassEnabled: Boolean = false,
    val appLock: AppLockState = AppLockState(),
    val multiAccountModeEnabled: Boolean = false,
    val registeredAccounts: List<RegisteredTradingAccount> = emptyList(),
    val verifiedAccountNumber: String? = null,
    val multiAccountVerifyState: MultiAccountVerifyState = MultiAccountVerifyState.NOT_NEEDED,
    val multiAccountLastReadAccount: String? = null,
    val multiAccountLastReadFailed: Boolean = false,
    val lastReadError: String = UNKNOWN_MT5_TEXT,
    val lastTrustedEpochMs: Long = 0L
)
