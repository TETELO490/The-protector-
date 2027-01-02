package com.theprotector.mt5.data.store

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.theprotector.mt5.data.model.BypassRequestType
import com.theprotector.mt5.data.model.GUARD_CONTROL_TYPES
import com.theprotector.mt5.data.model.GuardControlState
import com.theprotector.mt5.data.model.PendingSessionTimesState
import com.theprotector.mt5.data.model.PendingTier2Item
import com.theprotector.mt5.data.model.RegisteredTradingAccount
import com.theprotector.mt5.data.model.Tier2FieldKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.protectorPrefs by preferencesDataStore(name = "the_protector_prefs")

data class AnchorData(
    val trustedWallClockMs: Long = 0L,
    val trustedElapsedRealtimeMs: Long = 0L,
    val trustedBootCount: Int = -1,
    val networkTimeSynced: Boolean = false,
    val networkSource: String = "Not synced yet",
    val tamperDetected: Boolean = false,
    val tamperReason: String = "",
    val protectionStarted: Boolean = false,
    val accessibilityWasEnabled: Boolean = false,
    val fomoProtectionEnabled: Boolean = false,
    val fomoPendingOff: Boolean = false,
    val fomoSavedAtEpochMs: Long = 0L,
    val fomoSavedAtSast: String = "",
    val fomoPendingOffDateSast: String = "",
    val fomoPendingOffEpochMs: Long = 0L,
    val fomoPendingOffLabelSast: String = "",
    val pendingTier2Json: String = "",
    val pendingSessionTimesJson: String = "",
    val guardControlsJson: String = "",
    val testingBypassEnabled: Boolean = false,
    val appLockEnabled: Boolean = false,
    val appLockMt5Enabled: Boolean = true,
    val appLockMethod: String = "BOTH",
    val appLockPinHash: String = "",
    val appLockPatternHash: String = "",
    val appLockFailedAttempts: Int = 0,
    val appLockLockoutUntilMs: Long = 0L,
    val multiAccountModeEnabled: Boolean = false,
    val registeredAccountsJson: String = "",
    val multiAccountSessionKey: String = ""
)

class ProtectorDataStore(private val context: Context) {

    private object Keys {
        val TRUSTED_WALL_MS = longPreferencesKey("trusted_wall_ms")
        val TRUSTED_ELAPSED_MS = longPreferencesKey("trusted_elapsed_ms")
        val TRUSTED_BOOT_COUNT = intPreferencesKey("trusted_boot_count")
        val NETWORK_SYNCED = booleanPreferencesKey("network_synced")
        val NETWORK_SOURCE = stringPreferencesKey("network_source")
        val TAMPER_DETECTED = booleanPreferencesKey("tamper_detected")
        val TAMPER_REASON = stringPreferencesKey("tamper_reason")

        val PROTECTION_STARTED = booleanPreferencesKey("protection_started")
        val ACCESSIBILITY_WAS_ENABLED = booleanPreferencesKey("accessibility_was_enabled")

        val FOMO_ENABLED = booleanPreferencesKey("fomo_protection_enabled")
        val FOMO_PENDING_OFF = booleanPreferencesKey("fomo_pending_off")
        val FOMO_SAVED_AT_MS = longPreferencesKey("fomo_saved_at_ms")
        val FOMO_SAVED_AT_SAST = stringPreferencesKey("fomo_saved_at_sast")
        val FOMO_PENDING_OFF_DATE = stringPreferencesKey("fomo_pending_off_date_sast")
        val FOMO_PENDING_OFF_EPOCH = longPreferencesKey("fomo_pending_off_epoch_ms")
        val FOMO_PENDING_OFF_LABEL = stringPreferencesKey("fomo_pending_off_label_sast")

        val PENDING_TIER2_JSON = stringPreferencesKey("tier2_pending_map_json")
        val PENDING_SESSION_TIMES_JSON = stringPreferencesKey("tier1_session_times_json")
        val GUARD_CONTROLS_JSON = stringPreferencesKey("tier1_guards_json")
        val TESTING_BYPASS = booleanPreferencesKey("testing_bypass_enabled")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val APP_LOCK_MT5_ENABLED = booleanPreferencesKey("app_lock_mt5_enabled")
        val APP_LOCK_METHOD = stringPreferencesKey("app_lock_method")
        val APP_LOCK_PIN_HASH = stringPreferencesKey("app_lock_pin_hash")
        val APP_LOCK_PATTERN_HASH = stringPreferencesKey("app_lock_pattern_hash")
        val APP_LOCK_FAILED_ATTEMPTS = intPreferencesKey("app_lock_failed_attempts")
        val APP_LOCK_LOCKOUT_UNTIL_MS = longPreferencesKey("app_lock_lockout_until_ms")
        val MULTI_ACCOUNT_ENABLED = booleanPreferencesKey("multi_account_mode_enabled")
        val REGISTERED_ACCOUNTS_JSON = stringPreferencesKey("multi_account_registered_json")
        val MULTI_ACCOUNT_SESSION_KEY = stringPreferencesKey("multi_account_session_key")
    }

    val anchorFlow: Flow<AnchorData> = context.protectorPrefs.data.map { p ->
        AnchorData(
            trustedWallClockMs = p[Keys.TRUSTED_WALL_MS] ?: 0L,
            trustedElapsedRealtimeMs = p[Keys.TRUSTED_ELAPSED_MS] ?: 0L,
            trustedBootCount = p[Keys.TRUSTED_BOOT_COUNT] ?: -1,
            networkTimeSynced = p[Keys.NETWORK_SYNCED] ?: false,
            networkSource = p[Keys.NETWORK_SOURCE] ?: "Not synced yet",
            tamperDetected = p[Keys.TAMPER_DETECTED] ?: false,
            tamperReason = p[Keys.TAMPER_REASON] ?: "",
            protectionStarted = p[Keys.PROTECTION_STARTED] ?: false,
            accessibilityWasEnabled = p[Keys.ACCESSIBILITY_WAS_ENABLED] ?: false,
            fomoProtectionEnabled = p[Keys.FOMO_ENABLED] ?: false,
            fomoPendingOff = p[Keys.FOMO_PENDING_OFF] ?: false,
            fomoSavedAtEpochMs = p[Keys.FOMO_SAVED_AT_MS] ?: 0L,
            fomoSavedAtSast = p[Keys.FOMO_SAVED_AT_SAST] ?: "",
            fomoPendingOffDateSast = p[Keys.FOMO_PENDING_OFF_DATE] ?: "",
            fomoPendingOffEpochMs = p[Keys.FOMO_PENDING_OFF_EPOCH] ?: 0L,
            fomoPendingOffLabelSast = p[Keys.FOMO_PENDING_OFF_LABEL] ?: "",
            pendingTier2Json = p[Keys.PENDING_TIER2_JSON] ?: "",
            pendingSessionTimesJson = p[Keys.PENDING_SESSION_TIMES_JSON] ?: "",
            guardControlsJson = p[Keys.GUARD_CONTROLS_JSON] ?: "",
            testingBypassEnabled = p[Keys.TESTING_BYPASS] ?: false,
            appLockEnabled = p[Keys.APP_LOCK_ENABLED] ?: false,
            appLockMt5Enabled = p[Keys.APP_LOCK_MT5_ENABLED] ?: true,
            appLockMethod = p[Keys.APP_LOCK_METHOD] ?: "BOTH",
            appLockPinHash = p[Keys.APP_LOCK_PIN_HASH] ?: "",
            appLockPatternHash = p[Keys.APP_LOCK_PATTERN_HASH] ?: "",
            appLockFailedAttempts = p[Keys.APP_LOCK_FAILED_ATTEMPTS] ?: 0,
            appLockLockoutUntilMs = p[Keys.APP_LOCK_LOCKOUT_UNTIL_MS] ?: 0L,
            multiAccountModeEnabled = p[Keys.MULTI_ACCOUNT_ENABLED] ?: false,
            registeredAccountsJson = p[Keys.REGISTERED_ACCOUNTS_JSON] ?: "",
            multiAccountSessionKey = p[Keys.MULTI_ACCOUNT_SESSION_KEY] ?: ""
        )
    }

    suspend fun getAnchor(): AnchorData = anchorFlow.first()

    suspend fun saveClockAnchor(
        wallMs: Long,
        elapsedMs: Long,
        bootCount: Int,
        networkSynced: Boolean,
        networkSource: String,
        tamperDetected: Boolean,
        tamperReason: String
    ) {
        context.protectorPrefs.edit { p ->
            p[Keys.TRUSTED_WALL_MS] = wallMs
            p[Keys.TRUSTED_ELAPSED_MS] = elapsedMs
            p[Keys.TRUSTED_BOOT_COUNT] = bootCount
            p[Keys.NETWORK_SYNCED] = networkSynced
            p[Keys.NETWORK_SOURCE] = networkSource
            p[Keys.TAMPER_DETECTED] = tamperDetected
            p[Keys.TAMPER_REASON] = tamperReason
        }
    }

    suspend fun setProtectionStarted(started: Boolean) {
        context.protectorPrefs.edit { p ->
            p[Keys.PROTECTION_STARTED] = started
        }
    }

    suspend fun setAccessibilityWasEnabled(enabled: Boolean) {
        context.protectorPrefs.edit { p ->
            p[Keys.ACCESSIBILITY_WAS_ENABLED] = enabled
        }
    }

    suspend fun setTestingBypass(enabled: Boolean) {
        context.protectorPrefs.edit { p ->
            p[Keys.TESTING_BYPASS] = enabled
        }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        context.protectorPrefs.edit { p ->
            p[Keys.APP_LOCK_ENABLED] = enabled
        }
    }

    suspend fun setAppLockMt5Enabled(enabled: Boolean) {
        context.protectorPrefs.edit { p ->
            p[Keys.APP_LOCK_MT5_ENABLED] = enabled
        }
    }

    suspend fun setAppLockMethod(method: String) {
        context.protectorPrefs.edit { p ->
            p[Keys.APP_LOCK_METHOD] = method
        }
    }

    suspend fun setAppLockPinHash(hash: String) {
        context.protectorPrefs.edit { p ->
            p[Keys.APP_LOCK_PIN_HASH] = hash
        }
    }

    suspend fun setAppLockPatternHash(hash: String) {
        context.protectorPrefs.edit { p ->
            p[Keys.APP_LOCK_PATTERN_HASH] = hash
        }
    }

    suspend fun setAppLockLockout(failedAttempts: Int, lockoutUntilMs: Long) {
        context.protectorPrefs.edit { p ->
            p[Keys.APP_LOCK_FAILED_ATTEMPTS] = failedAttempts
            p[Keys.APP_LOCK_LOCKOUT_UNTIL_MS] = lockoutUntilMs
        }
    }

    suspend fun setMultiAccountModeEnabled(enabled: Boolean) {
        context.protectorPrefs.edit { p ->
            p[Keys.MULTI_ACCOUNT_ENABLED] = enabled
        }
    }

    suspend fun saveRegisteredAccounts(accounts: List<RegisteredTradingAccount>, sessionKey: String) {
        val arr = JSONArray()
        accounts.forEach { acc ->
            val obj = JSONObject().apply {
                put("accountNumber", acc.accountNumber)
                put("label", acc.label)
                acc.riskPerSetupUsd?.takeIf { it >= 1.0 }?.let { put("riskPerSetupUsd", it) }
                put("lockedThisSession", acc.lockedThisSession)
                put("lockReason", acc.lockReason)
                put("lockedAtEpochMs", acc.lockedAtEpochMs)
                put("monitorLockActive", acc.monitorLockActive)
                put("countdownActive", acc.countdownActive)
                put("countdownEndEpochMs", acc.countdownEndEpochMs)
                put("countdownEndElapsedMs", acc.countdownEndElapsedMs)
                put("countdownBootCount", acc.countdownBootCount)
                acc.countdownTriggerPnl?.let { put("countdownTriggerPnl", it) }
                put("setupsUsedSession", acc.setupsUsedSession)
                put("depositsUsedSession", acc.depositsUsedSession)
                put("hadOpenTradeSession", acc.hadOpenTradeSession)
                put("lastKnownOpenPositions", acc.lastKnownOpenPositions)
                acc.lastKnownBalance?.let { put("lastKnownBalance", it) }
                put("knownPositionSignaturesCsv", acc.knownPositionSignaturesCsv)
            }
            arr.put(obj)
        }
        context.protectorPrefs.edit { p ->
            p[Keys.REGISTERED_ACCOUNTS_JSON] = arr.toString()
            p[Keys.MULTI_ACCOUNT_SESSION_KEY] = sessionKey
        }
    }

    suspend fun setFomoState(
        enabled: Boolean,
        pendingOff: Boolean,
        savedAtEpochMs: Long,
        savedAtSast: String,
        pendingOffDateSast: String,
        pendingOffEpochMs: Long,
        pendingOffLabelSast: String
    ) {
        context.protectorPrefs.edit { p ->
            p[Keys.FOMO_ENABLED] = enabled
            p[Keys.FOMO_PENDING_OFF] = pendingOff
            p[Keys.FOMO_SAVED_AT_MS] = savedAtEpochMs
            p[Keys.FOMO_SAVED_AT_SAST] = savedAtSast
            p[Keys.FOMO_PENDING_OFF_DATE] = pendingOffDateSast
            p[Keys.FOMO_PENDING_OFF_EPOCH] = pendingOffEpochMs
            p[Keys.FOMO_PENDING_OFF_LABEL] = pendingOffLabelSast
        }
    }

    suspend fun savePendingTier2Map(map: Map<Tier2FieldKey, PendingTier2Item>) {
        val root = JSONObject()
        for ((k, item) in map) {
            val obj = JSONObject()
            obj.put("encodedValue", item.encodedValue)
            obj.put("displayValue", item.displayValue)
            obj.put("savedAtEpochMs", item.savedAtEpochMs)
            obj.put("savedAtSast", item.savedAtSast)
            obj.put("appliesAtEpochMs", item.appliesAtEpochMs)
            obj.put("appliesDateSast", item.appliesDateSast)
            obj.put("appliesLabelSast", item.appliesLabelSast)
            root.put(k.name, obj)
        }
        context.protectorPrefs.edit { p ->
            p[Keys.PENDING_TIER2_JSON] = root.toString()
        }
    }

    suspend fun savePendingSessionTimes(pending: PendingSessionTimesState?) {
        val serialized = if (pending == null) {
            ""
        } else {
            JSONObject().apply {
                put("londonStart", pending.londonStart)
                put("londonEnd", pending.londonEnd)
                put("newYorkStart", pending.newYorkStart)
                put("newYorkEnd", pending.newYorkEnd)
                put("savedAtEpochMs", pending.savedAtEpochMs)
                put("savedAtSast", pending.savedAtSast)
                put("appliesAtEpochMs", pending.appliesAtEpochMs)
                put("appliesElapsedMs", pending.appliesElapsedMs)
                put("bootCount", pending.bootCount)
                put("appliesLabelSast", pending.appliesLabelSast)
            }.toString()
        }
        context.protectorPrefs.edit { p ->
            p[Keys.PENDING_SESSION_TIMES_JSON] = serialized
        }
    }

    suspend fun saveGuardControls(map: Map<BypassRequestType, GuardControlState>) {
        val root = JSONObject()
        for ((type, state) in map) {
            val obj = JSONObject()
            obj.put("active", state.active)
            obj.put("pendingOff", state.pendingOff)
            obj.put("savedAtEpochMs", state.savedAtEpochMs)
            obj.put("savedAtSast", state.savedAtSast)
            obj.put("appliesAtEpochMs", state.appliesAtEpochMs)
            obj.put("appliesElapsedMs", state.appliesElapsedMs)
            obj.put("bootCount", state.bootCount)
            obj.put("appliesLabelSast", state.appliesLabelSast)
            obj.put("windowExpiresAtEpochMs", state.windowExpiresAtEpochMs)
            obj.put("windowExpiresElapsedMs", state.windowExpiresElapsedMs)
            obj.put("windowExpiresBootCount", state.windowExpiresBootCount)
            obj.put("windowExpiresLabelSast", state.windowExpiresLabelSast)
            root.put(type.name, obj)
        }
        context.protectorPrefs.edit { p ->
            p[Keys.GUARD_CONTROLS_JSON] = root.toString()
        }
    }

    companion object {
        fun parsePendingTier2Map(json: String): Map<Tier2FieldKey, PendingTier2Item> {
            if (json.isBlank()) return emptyMap()
            return try {
                val root = JSONObject(json)
                val out = LinkedHashMap<Tier2FieldKey, PendingTier2Item>()
                for (key in Tier2FieldKey.entries) {
                    if (!root.has(key.name)) continue
                    val obj = root.optJSONObject(key.name) ?: continue
                    out[key] = PendingTier2Item(
                        key = key,
                        encodedValue = obj.optString("encodedValue", ""),
                        displayValue = obj.optString("displayValue", ""),
                        savedAtEpochMs = obj.optLong("savedAtEpochMs", 0L),
                        savedAtSast = obj.optString("savedAtSast", ""),
                        appliesAtEpochMs = obj.optLong("appliesAtEpochMs", 0L),
                        appliesDateSast = obj.optString("appliesDateSast", ""),
                        appliesLabelSast = obj.optString("appliesLabelSast", "")
                    )
                }
                out
            } catch (_: Exception) {
                emptyMap()
            }
        }

        fun parsePendingSessionTimes(json: String): PendingSessionTimesState? {
            if (json.isBlank()) return null
            return try {
                val obj = JSONObject(json)
                PendingSessionTimesState(
                    londonStart = obj.optString("londonStart", "08:50"),
                    londonEnd = obj.optString("londonEnd", "11:00"),
                    newYorkStart = obj.optString("newYorkStart", "14:30"),
                    newYorkEnd = obj.optString("newYorkEnd", "17:00"),
                    savedAtEpochMs = obj.optLong("savedAtEpochMs", 0L),
                    savedAtSast = obj.optString("savedAtSast", ""),
                    appliesAtEpochMs = obj.optLong("appliesAtEpochMs", 0L),
                    appliesElapsedMs = obj.optLong("appliesElapsedMs", 0L),
                    bootCount = obj.optInt("bootCount", -1),
                    appliesLabelSast = obj.optString("appliesLabelSast", "")
                )
            } catch (_: Exception) {
                null
            }
        }

        fun parseGuardControls(json: String): Map<BypassRequestType, GuardControlState> {
            val defaults = GUARD_CONTROL_TYPES.associateWith { GuardControlState(type = it, active = true) }.toMutableMap()
            if (json.isBlank()) return defaults
            return try {
                val root = JSONObject(json)
                for (type in GUARD_CONTROL_TYPES) {
                    if (!root.has(type.name)) continue
                    val obj = root.optJSONObject(type.name) ?: continue
                    defaults[type] = GuardControlState(
                        type = type,
                        active = obj.optBoolean("active", true),
                        pendingOff = obj.optBoolean("pendingOff", false),
                        savedAtEpochMs = obj.optLong("savedAtEpochMs", 0L),
                        savedAtSast = obj.optString("savedAtSast", ""),
                        appliesAtEpochMs = obj.optLong("appliesAtEpochMs", 0L),
                        appliesElapsedMs = obj.optLong("appliesElapsedMs", 0L),
                        bootCount = obj.optInt("bootCount", -1),
                        appliesLabelSast = obj.optString("appliesLabelSast", ""),
                        windowExpiresAtEpochMs = obj.optLong("windowExpiresAtEpochMs", 0L),
                        windowExpiresElapsedMs = obj.optLong("windowExpiresElapsedMs", 0L),
                        windowExpiresBootCount = obj.optInt("windowExpiresBootCount", -1),
                        windowExpiresLabelSast = obj.optString("windowExpiresLabelSast", "")
                    )
                }
                defaults
            } catch (_: Exception) {
                defaults
            }
        }

        fun parseRegisteredAccounts(json: String): List<RegisteredTradingAccount> {
            if (json.isBlank()) return emptyList()
            return try {
                val arr = JSONArray(json)
                val out = mutableListOf<RegisteredTradingAccount>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val number = obj.optString("accountNumber", "").trim()
                    if (number.isEmpty()) continue
                    val parsedRisk = if (obj.has("riskPerSetupUsd") && !obj.isNull("riskPerSetupUsd")) {
                        obj.optDouble("riskPerSetupUsd", Double.NaN).takeIf { !it.isNaN() && it >= 1.0 }
                    } else {
                        null
                    }
                    val parsedTriggerPnl = if (obj.has("countdownTriggerPnl") && !obj.isNull("countdownTriggerPnl")) {
                        obj.optDouble("countdownTriggerPnl", Double.NaN).takeIf { !it.isNaN() }
                    } else null
                    val parsedBalance = if (obj.has("lastKnownBalance") && !obj.isNull("lastKnownBalance")) {
                        obj.optDouble("lastKnownBalance", Double.NaN).takeIf { !it.isNaN() }
                    } else null
                    out.add(
                        RegisteredTradingAccount(
                            accountNumber = number,
                            label = obj.optString("label", ""),
                            riskPerSetupUsd = parsedRisk,
                            lockedThisSession = obj.optBoolean("lockedThisSession", false),
                            lockReason = obj.optString("lockReason", ""),
                            lockedAtEpochMs = obj.optLong("lockedAtEpochMs", 0L),
                            monitorLockActive = obj.optBoolean("monitorLockActive", false),
                            countdownActive = obj.optBoolean("countdownActive", false),
                            countdownEndEpochMs = obj.optLong("countdownEndEpochMs", 0L),
                            countdownEndElapsedMs = obj.optLong("countdownEndElapsedMs", 0L),
                            countdownBootCount = obj.optInt("countdownBootCount", -1),
                            countdownTriggerPnl = parsedTriggerPnl,
                            setupsUsedSession = obj.optInt("setupsUsedSession", 0),
                            depositsUsedSession = obj.optInt("depositsUsedSession", 0),
                            hadOpenTradeSession = obj.optBoolean("hadOpenTradeSession", false),
                            lastKnownOpenPositions = obj.optInt("lastKnownOpenPositions", 0),
                            lastKnownBalance = parsedBalance,
                            knownPositionSignaturesCsv = obj.optString("knownPositionSignaturesCsv", "")
                        )
                    )
                }
                out
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
