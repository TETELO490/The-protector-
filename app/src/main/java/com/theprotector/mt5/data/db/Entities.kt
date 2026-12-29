package com.theprotector.mt5.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Separate rows for:
 * - "ACTIVE": currently active rules (locked mid-session)
 * - "PENDING": Tier 2 trading rule changes (apply at next London 08:50 SAST only, no 24h delay)
 * - "PENDING_SESSION": Tier 1 session time changes (require 24h delay + CONFIRM, apply at next London 08:50 SAST)
 */
@Entity(tableName = "rules")
data class RulesEntity(
    @PrimaryKey val ruleType: String, // "ACTIVE", "PENDING", or "PENDING_SESSION"
    val propRiskUsd: Double,
    val countdownMinutes: Int,
    val londonStart: String,
    val londonEnd: String,
    val newYorkStart: String,
    val newYorkEnd: String,
    val setupsPerSession: Int,
    val liveDepositsPerSession: Int,
    val ratioFirstPct: Int = 40,
    val ratioSecondPct: Int = 60,
    val riskDistance: Double? = null,
    val openingPrice: Double? = null,
    val defaultLotSize: Double? = null,
    val propFirmModeEnabled: Boolean = true,
    val effectiveDateSast: String,
    val effectiveEpochMs: Long = 0L,
    val updatedAtEpochMs: Long
)

/**
 * Persisted session state that survives app kills, MT5 reopen, and device reboots.
 */
@Entity(tableName = "session_state")
data class SessionStateEntity(
    @PrimaryKey val id: Int = 1,
    val dateSast: String,
    val sessionKey: String, // e.g., "2026-12-28_LONDON"
    val accountMode: String, // AccountMode.name
    val setupsUsedSession: Int,
    val setupsUsedToday: Int,
    val depositsUsedSession: Int,
    val hadOpenTradeSession: Boolean,
    val lastKnownOpenPositions: Int,
    val lastKnownBalance: Double?,
    val knownPositionSignaturesCsv: String,
    val isSessionLocked: Boolean,
    val lockedUntilEpochMs: Long,
    val lockedUntilLabel: String,
    val lockReason: String,
    val isMonitorLockActive: Boolean,
    val countdownActive: Boolean,
    val countdownEndEpochMs: Long,
    val countdownEndElapsedMs: Long,
    val countdownBootCount: Int,
    val countdownTriggerPnl: Double?,
    val updatedAtEpochMs: Long
)

/**
 * Real audit & discipline log (no fake/sample entries ever inserted).
 */
@Entity(tableName = "event_logs")
data class EventLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampEpochMs: Long,
    val dateTimeSast: String,
    val category: String,
    val message: String
)
