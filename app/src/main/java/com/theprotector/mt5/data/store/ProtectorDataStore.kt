package com.theprotector.mt5.data.store

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.protectorPrefs by preferencesDataStore(name = "the_protector_prefs")

data class AnchorData(
    val trustedWallClockMs: Long = 0L,
    val trustedElapsedRealtimeMs: Long = 0L,
    val trustedBootCount: Int = -1,
    val networkTimeSynced: Boolean = false,
    val networkSource: String = "Not synced yet",
    val tamperDetected: Boolean = false,
    val tamperReason: String = "",
    val uninstallRequestActive: Boolean = false,
    val uninstallRequestType: String = "UNINSTALL",
    val uninstallTargetEpochMs: Long = 0L,
    val uninstallTargetElapsedMs: Long = 0L,
    val uninstallBootCount: Int = -1,
    val unlockWindowActive: Boolean = false,
    val unlockWindowEndEpochMs: Long = 0L,
    val unlockWindowEndElapsedMs: Long = 0L,
    val unlockWindowBootCount: Int = -1,
    val protectionStarted: Boolean = false,
    val lastPendingRulesEffectiveDate: String = "",
    val accessibilityWasEnabled: Boolean = false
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

        val UNINSTALL_ACTIVE = booleanPreferencesKey("uninstall_active")
        val UNINSTALL_TYPE = stringPreferencesKey("uninstall_type")
        val UNINSTALL_TARGET_EPOCH_MS = longPreferencesKey("uninstall_target_epoch_ms")
        val UNINSTALL_TARGET_ELAPSED_MS = longPreferencesKey("uninstall_target_elapsed_ms")
        val UNINSTALL_BOOT_COUNT = intPreferencesKey("uninstall_boot_count")

        val WINDOW_ACTIVE = booleanPreferencesKey("unlock_window_active")
        val WINDOW_END_EPOCH_MS = longPreferencesKey("unlock_window_end_epoch_ms")
        val WINDOW_END_ELAPSED_MS = longPreferencesKey("unlock_window_end_elapsed_ms")
        val WINDOW_BOOT_COUNT = intPreferencesKey("unlock_window_boot_count")

        val PROTECTION_STARTED = booleanPreferencesKey("protection_started")
        val LAST_PENDING_DATE = stringPreferencesKey("last_pending_date")
        val ACCESSIBILITY_WAS_ENABLED = booleanPreferencesKey("accessibility_was_enabled")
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
            uninstallRequestActive = p[Keys.UNINSTALL_ACTIVE] ?: false,
            uninstallRequestType = p[Keys.UNINSTALL_TYPE] ?: "UNINSTALL",
            uninstallTargetEpochMs = p[Keys.UNINSTALL_TARGET_EPOCH_MS] ?: 0L,
            uninstallTargetElapsedMs = p[Keys.UNINSTALL_TARGET_ELAPSED_MS] ?: 0L,
            uninstallBootCount = p[Keys.UNINSTALL_BOOT_COUNT] ?: -1,
            unlockWindowActive = p[Keys.WINDOW_ACTIVE] ?: false,
            unlockWindowEndEpochMs = p[Keys.WINDOW_END_EPOCH_MS] ?: 0L,
            unlockWindowEndElapsedMs = p[Keys.WINDOW_END_ELAPSED_MS] ?: 0L,
            unlockWindowBootCount = p[Keys.WINDOW_BOOT_COUNT] ?: -1,
            protectionStarted = p[Keys.PROTECTION_STARTED] ?: false,
            lastPendingRulesEffectiveDate = p[Keys.LAST_PENDING_DATE] ?: "",
            accessibilityWasEnabled = p[Keys.ACCESSIBILITY_WAS_ENABLED] ?: false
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

    suspend fun setUninstallRequest(
        active: Boolean,
        typeName: String,
        targetEpochMs: Long,
        targetElapsedMs: Long,
        bootCount: Int
    ) {
        context.protectorPrefs.edit { p ->
            p[Keys.UNINSTALL_ACTIVE] = active
            p[Keys.UNINSTALL_TYPE] = typeName
            p[Keys.UNINSTALL_TARGET_EPOCH_MS] = targetEpochMs
            p[Keys.UNINSTALL_TARGET_ELAPSED_MS] = targetElapsedMs
            p[Keys.UNINSTALL_BOOT_COUNT] = bootCount
            if (!active) {
                p[Keys.WINDOW_ACTIVE] = false
                p[Keys.WINDOW_END_EPOCH_MS] = 0L
                p[Keys.WINDOW_END_ELAPSED_MS] = 0L
                p[Keys.WINDOW_BOOT_COUNT] = -1
            }
        }
    }

    suspend fun setUnlockWindow(
        active: Boolean,
        endEpochMs: Long,
        endElapsedMs: Long,
        bootCount: Int
    ) {
        context.protectorPrefs.edit { p ->
            p[Keys.WINDOW_ACTIVE] = active
            p[Keys.WINDOW_END_EPOCH_MS] = endEpochMs
            p[Keys.WINDOW_END_ELAPSED_MS] = endElapsedMs
            p[Keys.WINDOW_BOOT_COUNT] = bootCount
            if (active) {
                p[Keys.UNINSTALL_ACTIVE] = false
                p[Keys.UNINSTALL_TARGET_EPOCH_MS] = 0L
                p[Keys.UNINSTALL_TARGET_ELAPSED_MS] = 0L
            }
        }
    }

    suspend fun setProtectionStarted(started: Boolean) {
        context.protectorPrefs.edit { p ->
            p[Keys.PROTECTION_STARTED] = started
        }
    }

    suspend fun setLastPendingDate(dateSast: String) {
        context.protectorPrefs.edit { p ->
            p[Keys.LAST_PENDING_DATE] = dateSast
        }
    }

    suspend fun setAccessibilityWasEnabled(enabled: Boolean) {
        context.protectorPrefs.edit { p ->
            p[Keys.ACCESSIBILITY_WAS_ENABLED] = enabled
        }
    }
}
