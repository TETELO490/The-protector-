package com.theprotector.mt5.domain

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import com.theprotector.mt5.data.model.RulesConfig
import com.theprotector.mt5.data.model.SAST_ZONE_ID
import com.theprotector.mt5.data.model.SessionType
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs

data class SessionEvaluation(
    val dateSast: String,
    val timeSast: String,
    val dateTimeSast: String,
    val sessionType: SessionType,
    val sessionKey: String,
    val nextSessionEpochMs: Long,
    val nextSessionLabel: String,
    val currentEpochMs: Long
)

object SessionClock {
    val sastZone: ZoneId = ZoneId.of(SAST_ZONE_ID)
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val timeSecFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val dateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'SAST'")

    const val DRIFT_THRESHOLD_MS = 120_000L // 2 minutes

    fun getBootCount(context: Context): Int {
        return try {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
        } catch (_: Exception) {
            -1
        }
    }

    fun elapsedRealtime(): Long = SystemClock.elapsedRealtime()

    fun parseTime(hhMm: String, fallback: LocalTime): LocalTime {
        return try {
            LocalTime.parse(hhMm.trim(), timeFormatter)
        } catch (_: Exception) {
            fallback
        }
    }

    fun isValidTimeFormat(value: String): Boolean {
        return try {
            LocalTime.parse(value.trim(), timeFormatter)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun todayDateSast(epochMs: Long): String {
        return ZonedDateTime.ofInstant(Instant.ofEpochMilli(epochMs), sastZone)
            .toLocalDate()
            .format(dateFormatter)
    }

    fun tomorrowDateSast(epochMs: Long): String {
        return ZonedDateTime.ofInstant(Instant.ofEpochMilli(epochMs), sastZone)
            .toLocalDate()
            .plusDays(1)
            .format(dateFormatter)
    }

    /**
     * Tier 2 timing (strictly London 08:50 SAST, never NY, never mid-session):
     * - Before 08:50 SAST today -> applies TODAY at 08:50 SAST (stays for NY same day)
     * - At/after 08:50 SAST (during London, between sessions, during NY, or evening) -> TOMORROW at 08:50 SAST
     */
    fun nextLondonEffectiveDateAndEpoch(
        trustedEpochMs: Long,
        londonStartHhMm: String = "08:50"
    ): Pair<String, Long> {
        val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(trustedEpochMs), sastZone)
        val today = zdt.toLocalDate()
        val nowTime = zdt.toLocalTime()
        val londonStart = parseTime(londonStartHhMm, LocalTime.of(8, 50))
        val targetDate = if (nowTime.isBefore(londonStart)) today else today.plusDays(1)
        val targetZdt = ZonedDateTime.of(targetDate, londonStart, sastZone)
        return targetDate.format(dateFormatter) to targetZdt.toInstant().toEpochMilli()
    }

    fun formatDateTimeSast(epochMs: Long): String {
        return ZonedDateTime.ofInstant(Instant.ofEpochMilli(epochMs), sastZone)
            .format(dateTimeFormatter)
    }

    fun detectDrift(
        nowWallMs: Long,
        nowElapsedMs: Long,
        nowBootCount: Int,
        lastWallMs: Long,
        lastElapsedMs: Long,
        lastBootCount: Int
    ): Pair<Boolean, String> {
        if (lastWallMs <= 0L) return false to ""
        if (lastBootCount >= 0 && nowBootCount >= 0 && nowBootCount == lastBootCount) {
            val wallDelta = nowWallMs - lastWallMs
            val elapsedDelta = nowElapsedMs - lastElapsedMs
            val drift = abs(wallDelta - elapsedDelta)
            if (elapsedDelta >= 0L && drift > DRIFT_THRESHOLD_MS) {
                return true to "Clock shifted by ${drift / 1000L}s without reboot"
            }
        } else if (nowWallMs + DRIFT_THRESHOLD_MS < lastWallMs) {
            return true to "Clock moved backwards across reboot"
        }
        return false to ""
    }

    /**
     * Prevents users from bypassing locks or countdowns by moving the device clock backward or forward.
     */
    fun computeTrustedEpochMs(
        nowWallMs: Long,
        nowElapsedMs: Long,
        nowBootCount: Int,
        lastWallMs: Long,
        lastElapsedMs: Long,
        lastBootCount: Int,
        tamperActive: Boolean
    ): Long {
        if (lastWallMs <= 0L) return nowWallMs
        return if (lastBootCount >= 0 && nowBootCount >= 0 && nowBootCount == lastBootCount) {
            val projected = lastWallMs + (nowElapsedMs - lastElapsedMs).coerceAtLeast(0L)
            if (tamperActive) projected else maxOf(nowWallMs, projected)
        } else {
            maxOf(nowWallMs, lastWallMs)
        }
    }

    fun evaluateSession(trustedEpochMs: Long, rules: RulesConfig): SessionEvaluation {
        val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(trustedEpochMs), sastZone)
        val today: LocalDate = zdt.toLocalDate()
        val nowTime: LocalTime = zdt.toLocalTime()

        val londonStart = parseTime(rules.londonStart, LocalTime.of(8, 50))
        val londonEnd = parseTime(rules.londonEnd, LocalTime.of(11, 0))
        val nyStart = parseTime(rules.newYorkStart, LocalTime.of(14, 50))
        val nyEnd = parseTime(rules.newYorkEnd, LocalTime.of(16, 30))

        val inLondon = !nowTime.isBefore(londonStart) && nowTime.isBefore(londonEnd)
        val inNy = !nowTime.isBefore(nyStart) && nowTime.isBefore(nyEnd)

        val dateStr = today.format(dateFormatter)
        val (sessionType, sessionKey) = when {
            inLondon -> SessionType.LONDON to "${dateStr}_LONDON"
            inNy -> SessionType.NEW_YORK to "${dateStr}_NEW_YORK"
            else -> SessionType.CLOSED to "${dateStr}_CLOSED"
        }

        val (nextDateTime, nextLabel) = when {
            nowTime.isBefore(londonStart) -> {
                ZonedDateTime.of(today, londonStart, sastZone) to "Today ${rules.londonStart} SAST (London)"
            }
            inLondon || (!nowTime.isBefore(londonEnd) && nowTime.isBefore(nyStart)) -> {
                ZonedDateTime.of(today, nyStart, sastZone) to "Today ${rules.newYorkStart} SAST (New York)"
            }
            else -> {
                ZonedDateTime.of(today.plusDays(1), londonStart, sastZone) to "Tomorrow ${rules.londonStart} SAST (London)"
            }
        }

        return SessionEvaluation(
            dateSast = dateStr,
            timeSast = zdt.format(timeSecFormatter),
            dateTimeSast = zdt.format(dateTimeFormatter),
            sessionType = sessionType,
            sessionKey = sessionKey,
            nextSessionEpochMs = nextDateTime.toInstant().toEpochMilli(),
            nextSessionLabel = nextLabel,
            currentEpochMs = trustedEpochMs
        )
    }

    fun nextSessionFromSpecific(
        trustedEpochMs: Long,
        currentSession: SessionType,
        rules: RulesConfig
    ): Pair<Long, String> {
        val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(trustedEpochMs), sastZone)
        val today = zdt.toLocalDate()
        val londonStart = parseTime(rules.londonStart, LocalTime.of(8, 50))
        val nyStart = parseTime(rules.newYorkStart, LocalTime.of(14, 50))

        return if (currentSession == SessionType.LONDON) {
            ZonedDateTime.of(today, nyStart, sastZone).toInstant().toEpochMilli() to
                "Today ${rules.newYorkStart} SAST (New York)"
        } else {
            ZonedDateTime.of(today.plusDays(1), londonStart, sastZone).toInstant().toEpochMilli() to
                "Tomorrow ${rules.londonStart} SAST (London)"
        }
    }

    fun formatCountdown(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600L
        val mins = (safe % 3600L) / 60L
        val secs = safe % 60L
        return if (hours > 0) {
            String.format("%02d:%02d:%02d", hours, mins, secs)
        } else {
            String.format("%d:%02d", mins, secs)
        }
    }
}
