package com.theprotector.mt5.license

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.ceil

/**
 * Manages offline subscription licensing for The Protector:
 * - Stable Device Code (`PRT-XXXXXX`) derived from Settings.Secure.ANDROID_ID
 * - ECDSA P-256 public-key verification of Approval Codes
 * - Used serial replay protection
 * - Renewal before expiry adds days onto the existing expiry
 * - Clock rollback vs last-seen timestamp expires immediately and reports tamper event
 */
class LicenseManager(
    context: Context,
    private val onGuardLog: (category: String, message: String) -> Unit
) {

    private val appContext = context.applicationContext
    private val store = LicenseStore(appContext)
    private val lock = Any()

    val deviceCode: String = readStableDeviceCode()

    private val _state = MutableStateFlow(SubscriptionState(deviceCode = deviceCode))
    val state: StateFlow<SubscriptionState> = _state.asStateFlow()

    companion object {
        private const val DAY_MS = 24L * 60L * 60L * 1000L
        private const val ROLLBACK_TOLERANCE_MS = 60_000L // 1 minute grace for NTP drift
    }

    init {
        evaluateTick()
    }

    @SuppressLint("HardwareIds")
    private fun readStableDeviceCode(): String {
        val androidId = try {
            Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
                ?: "UNKNOWN"
        } catch (_: Exception) {
            "UNKNOWN"
        }
        return LicenseCodec.deriveDeviceCode(androidId)
    }

    private fun readBootCount(): Int {
        return try {
            Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, -1)
        } catch (_: Exception) {
            -1
        }
    }

    fun isActive(): Boolean = evaluateTick().isActive

    /**
     * Checks expiry and clock rollback against last-seen timestamp.
     * Returns updated SubscriptionState and immediately expires on rollback.
     */
    fun evaluateTick(): SubscriptionState = synchronized(lock) {
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val bootCount = readBootCount()
        val record = store.read()

        val wallRollback = record.lastSeenEpochMs > 0L && (nowWall + ROLLBACK_TOLERANCE_MS < record.lastSeenEpochMs)
        val monoRollback = record.lastBootCount >= 0 &&
            bootCount >= 0 &&
            record.lastBootCount == bootCount &&
            record.lastSeenEpochMs > 0L &&
            nowElapsed >= record.lastElapsedRealtimeMs &&
            nowWall + ROLLBACK_TOLERANCE_MS < (record.lastSeenEpochMs + (nowElapsed - record.lastElapsedRealtimeMs))

        if ((wallRollback || monoRollback) && (record.expiryEpochMs > 0L || !record.tamperExpired)) {
            val reason = "Clock rollback detected vs last-seen timestamp — subscription expired immediately."
            store.markTamperExpired(reason, record.lastSeenEpochMs, nowElapsed, bootCount)
            onGuardLog("TAMPER", reason)
            val tampered = SubscriptionState(
                status = LicenseStatus.TAMPER_EXPIRED,
                deviceCode = deviceCode,
                planDays = record.planDays,
                activatedEpochMs = record.activatedEpochMs,
                expiryEpochMs = 0L,
                daysRemaining = 0,
                lastSeenEpochMs = record.lastSeenEpochMs,
                usedSerialCount = record.usedSerials.size,
                statusNote = reason
            )
            _state.value = tampered
            return tampered
        }

        if (!record.tamperExpired) {
            store.updateLastSeen(nowWall, nowElapsed, bootCount)
        }

        val computed = buildState(store.read(), nowWall)
        _state.value = computed
        return computed
    }

    fun activateCode(rawInput: String): ActivationResult = synchronized(lock) {
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val bootCount = readBootCount()
        val record = store.read()

        if (record.lastSeenEpochMs > 0L && nowWall + ROLLBACK_TOLERANCE_MS < record.lastSeenEpochMs) {
            val reason = "Cannot activate while phone clock is rolled back behind last-seen time."
            store.markTamperExpired(reason, record.lastSeenEpochMs, nowElapsed, bootCount)
            onGuardLog("TAMPER", "Blocked activation during clock rollback")
            val st = buildState(store.read(), nowWall)
            _state.value = st
            return ActivationResult(false, reason, st)
        }

        val decoded = LicenseCodec.decodeApprovalCode(rawInput)
            ?: return if (LicenseCodec.normalizeDeviceCode(rawInput) != null) {
                fail("That is your Device Code, not an Approval Code. Open the Admin app, enter ${LicenseCodec.normalizeDeviceCode(rawInput)} to generate a signed Approval Code, then paste that long code here.")
            } else {
                fail("Invalid Approval Code format. Check for typos and try again.")
            }

        if (!LicenseVerifier.verify(deviceCode, decoded)) {
            onGuardLog("TAMPER", "Rejected invalid or wrong-device Approval Code (serial ${decoded.serial})")
            return fail("Approval Code invalid or issued for a different Device Code.")
        }

        if (decoded.serial in record.usedSerials) {
            onGuardLog("TAMPER", "Rejected reused Approval Code (serial ${decoded.serial})")
            return fail("This Approval Code has already been used on this device.")
        }

        // Renewal before expiry adds days onto the existing expiry
        val baseMs = if (!record.tamperExpired && record.expiryEpochMs > nowWall) {
            record.expiryEpochMs
        } else {
            nowWall
        }
        val newExpiryMs = baseMs + decoded.days * DAY_MS
        val updatedSerials = record.usedSerials + decoded.serial

        store.writeActivation(
            planDays = decoded.days,
            activatedEpochMs = nowWall,
            expiryEpochMs = newExpiryMs,
            lastSeenEpochMs = maxOf(nowWall, record.lastSeenEpochMs),
            elapsedRealtimeMs = nowElapsed,
            bootCount = bootCount,
            usedSerials = updatedSerials
        )

        val renewed = !record.tamperExpired && record.expiryEpochMs > nowWall
        val actionText = if (renewed) "renewed (+${decoded.days}d added)" else "activated (${decoded.days} days)"
        onGuardLog("LICENSE", "Subscription $actionText — serial ${decoded.serial}")

        val updatedState = buildState(store.read(), nowWall)
        _state.value = updatedState
        return ActivationResult(
            ok = true,
            message = if (renewed) {
                "Renewed! Added ${decoded.days} days to your current expiry."
            } else {
                "Activated ${decoded.days}-day subscription!"
            },
            state = updatedState
        )
    }

    private fun fail(msg: String): ActivationResult {
        val current = _state.value
        return ActivationResult(false, msg, current)
    }

    private fun buildState(record: LicenseStore.StoredRecord, nowWall: Long): SubscriptionState {
        return when {
            record.tamperExpired -> SubscriptionState(
                status = LicenseStatus.TAMPER_EXPIRED,
                deviceCode = deviceCode,
                planDays = record.planDays,
                activatedEpochMs = record.activatedEpochMs,
                expiryEpochMs = 0L,
                daysRemaining = 0,
                lastSeenEpochMs = record.lastSeenEpochMs,
                usedSerialCount = record.usedSerials.size,
                statusNote = record.tamperReason.ifBlank { "Clock rollback detected — subscription expired." }
            )

            record.expiryEpochMs <= 0L -> SubscriptionState(
                status = LicenseStatus.NEVER_ACTIVATED,
                deviceCode = deviceCode,
                planDays = 0,
                activatedEpochMs = 0L,
                expiryEpochMs = 0L,
                daysRemaining = 0,
                lastSeenEpochMs = record.lastSeenEpochMs,
                usedSerialCount = record.usedSerials.size,
                statusNote = "Enter an Approval Code to activate The Protector."
            )

            nowWall >= record.expiryEpochMs -> SubscriptionState(
                status = LicenseStatus.EXPIRED,
                deviceCode = deviceCode,
                planDays = record.planDays,
                activatedEpochMs = record.activatedEpochMs,
                expiryEpochMs = record.expiryEpochMs,
                daysRemaining = 0,
                lastSeenEpochMs = record.lastSeenEpochMs,
                usedSerialCount = record.usedSerials.size,
                statusNote = "Subscription expired. All protection services are OFF."
            )

            else -> {
                val remMs = (record.expiryEpochMs - nowWall).coerceAtLeast(0L)
                val remDays = ceil(remMs.toDouble() / DAY_MS.toDouble()).toInt().coerceAtLeast(1)
                SubscriptionState(
                    status = LicenseStatus.ACTIVE,
                    deviceCode = deviceCode,
                    planDays = record.planDays,
                    activatedEpochMs = record.activatedEpochMs,
                    expiryEpochMs = record.expiryEpochMs,
                    daysRemaining = remDays,
                    lastSeenEpochMs = record.lastSeenEpochMs,
                    usedSerialCount = record.usedSerials.size,
                    statusNote = "Active offline"
                )
            }
        }
    }
}
