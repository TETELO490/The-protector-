package com.theprotector.mt5.license

import android.content.Context
import android.content.SharedPreferences

/**
 * Persists offline subscription state, last-seen timestamp (for clock-rollback detection),
 * and used approval-code serials.
 *
 * Honest Android platform limit:
 * - Clearing app data wipes all app-private storage (SharedPreferences, Room, DataStore, Keystore).
 * - Clearing data NEVER grants free days (empty state = EXPIRED / locked to Subscription screen).
 * - Device Code is derived from Settings.Secure.ANDROID_ID, which persists across Clear Data on Android 8+.
 * - Without a remote server, local `usedSerials` cannot survive Clear Data if a user deletes app data.
 */
class LicenseStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    data class StoredRecord(
        val planDays: Int,
        val activatedEpochMs: Long,
        val expiryEpochMs: Long,
        val lastSeenEpochMs: Long,
        val lastElapsedRealtimeMs: Long,
        val lastBootCount: Int,
        val tamperExpired: Boolean,
        val tamperReason: String,
        val usedSerials: Set<Long>
    )

    fun read(): StoredRecord {
        val rawSerials = prefs.getString(KEY_USED_SERIALS, "") ?: ""
        val serials = rawSerials
            .split(",")
            .mapNotNull { it.trim().toLongOrNull() }
            .toSet()

        return StoredRecord(
            planDays = prefs.getInt(KEY_PLAN_DAYS, 0),
            activatedEpochMs = prefs.getLong(KEY_ACTIVATED_MS, 0L),
            expiryEpochMs = prefs.getLong(KEY_EXPIRY_MS, 0L),
            lastSeenEpochMs = prefs.getLong(KEY_LAST_SEEN_MS, 0L),
            lastElapsedRealtimeMs = prefs.getLong(KEY_LAST_ELAPSED_MS, 0L),
            lastBootCount = prefs.getInt(KEY_LAST_BOOT_COUNT, -1),
            tamperExpired = prefs.getBoolean(KEY_TAMPER_EXPIRED, false),
            tamperReason = prefs.getString(KEY_TAMPER_REASON, "") ?: "",
            usedSerials = serials
        )
    }

    fun writeActivation(
        planDays: Int,
        activatedEpochMs: Long,
        expiryEpochMs: Long,
        lastSeenEpochMs: Long,
        elapsedRealtimeMs: Long,
        bootCount: Int,
        usedSerials: Set<Long>
    ) {
        prefs.edit()
            .putInt(KEY_PLAN_DAYS, planDays)
            .putLong(KEY_ACTIVATED_MS, activatedEpochMs)
            .putLong(KEY_EXPIRY_MS, expiryEpochMs)
            .putLong(KEY_LAST_SEEN_MS, maxOf(lastSeenEpochMs, activatedEpochMs))
            .putLong(KEY_LAST_ELAPSED_MS, elapsedRealtimeMs)
            .putInt(KEY_LAST_BOOT_COUNT, bootCount)
            .putBoolean(KEY_TAMPER_EXPIRED, false)
            .putString(KEY_TAMPER_REASON, "")
            .putString(KEY_USED_SERIALS, usedSerials.joinToString(","))
            .apply()
    }

    fun updateLastSeen(nowMs: Long, elapsedRealtimeMs: Long, bootCount: Int) {
        val currentLast = prefs.getLong(KEY_LAST_SEEN_MS, 0L)
        prefs.edit()
            .putLong(KEY_LAST_SEEN_MS, maxOf(currentLast, nowMs))
            .putLong(KEY_LAST_ELAPSED_MS, elapsedRealtimeMs)
            .putInt(KEY_LAST_BOOT_COUNT, bootCount)
            .apply()
    }

    fun markTamperExpired(reason: String, lastSeenMs: Long, elapsedRealtimeMs: Long, bootCount: Int) {
        val currentLast = prefs.getLong(KEY_LAST_SEEN_MS, 0L)
        prefs.edit()
            .putLong(KEY_EXPIRY_MS, 0L)
            .putBoolean(KEY_TAMPER_EXPIRED, true)
            .putString(KEY_TAMPER_REASON, reason)
            .putLong(KEY_LAST_SEEN_MS, maxOf(currentLast, lastSeenMs))
            .putLong(KEY_LAST_ELAPSED_MS, elapsedRealtimeMs)
            .putInt(KEY_LAST_BOOT_COUNT, bootCount)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "the_protector_license_v1"
        private const val KEY_PLAN_DAYS = "plan_days"
        private const val KEY_ACTIVATED_MS = "activated_ms"
        private const val KEY_EXPIRY_MS = "expiry_ms"
        private const val KEY_LAST_SEEN_MS = "last_seen_ms"
        private const val KEY_LAST_ELAPSED_MS = "last_elapsed_ms"
        private const val KEY_LAST_BOOT_COUNT = "last_boot_count"
        private const val KEY_TAMPER_EXPIRED = "tamper_expired"
        private const val KEY_TAMPER_REASON = "tamper_reason"
        private const val KEY_USED_SERIALS = "used_serials"
    }
}
