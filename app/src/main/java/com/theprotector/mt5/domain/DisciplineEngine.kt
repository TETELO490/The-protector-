package com.theprotector.mt5.domain

import com.theprotector.mt5.data.db.SessionStateEntity
import com.theprotector.mt5.data.model.AccountMode
import com.theprotector.mt5.data.model.Mt5Snapshot
import com.theprotector.mt5.data.model.OverlayDecision
import com.theprotector.mt5.data.model.OverlayType
import com.theprotector.mt5.data.model.RulesConfig
import com.theprotector.mt5.data.model.SessionType
import java.util.Locale
import kotlin.math.abs

data class EngineResult(
    val updatedState: SessionStateEntity,
    val overlayDecision: OverlayDecision,
    val triggerDrawdownAlarm: Boolean = false,
    val logs: List<Pair<String, String>> = emptyList()
)

object DisciplineEngine {

    private const val NEAR_ZERO_BALANCE_USD = 1.0
    private const val MIN_DEPOSIT_JUMP_USD = 5.0
    private const val MAX_LIVE_DEPOSITS_PER_SESSION = 1

    fun defaultSessionState(sessionEval: SessionEvaluation): SessionStateEntity {
        return SessionStateEntity(
            id = 1,
            dateSast = sessionEval.dateSast,
            sessionKey = sessionEval.sessionKey,
            accountMode = AccountMode.NONE.name,
            setupsUsedSession = 0,
            setupsUsedToday = 0,
            depositsUsedSession = 0,
            hadOpenTradeSession = false,
            lastKnownOpenPositions = 0,
            lastKnownBalance = null,
            knownPositionSignaturesCsv = "",
            isSessionLocked = false,
            lockedUntilEpochMs = 0L,
            lockedUntilLabel = "",
            lockReason = "",
            isMonitorLockActive = false,
            countdownActive = false,
            countdownEndEpochMs = 0L,
            countdownEndElapsedMs = 0L,
            countdownBootCount = -1,
            countdownTriggerPnl = null,
            updatedAtEpochMs = sessionEval.currentEpochMs
        )
    }

    fun evaluate(
        previous: SessionStateEntity,
        sessionEval: SessionEvaluation,
        rules: RulesConfig,
        snapshot: Mt5Snapshot,
        accessibilityEnabled: Boolean,
        nowElapsedMs: Long,
        bootCount: Int,
        lockImmediatelyOnRiskBreach: Boolean = false
    ): EngineResult {
        val logs = mutableListOf<Pair<String, String>>()
        var state = previous
        var triggerAlarm = false

        // 1. Reset daily counter if SAST date rolled over
        if (state.dateSast != sessionEval.dateSast) {
            state = state.copy(
                dateSast = sessionEval.dateSast,
                setupsUsedToday = 0
            )
            logs.add("SESSION" to "New SAST day started: ${sessionEval.dateSast}")
        }

        // 2. Check if active session lock has naturally expired
        val activeLockStillValid = state.isSessionLocked &&
            sessionEval.currentEpochMs < state.lockedUntilEpochMs

        if (state.isSessionLocked && !activeLockStillValid) {
            state = state.copy(
                isSessionLocked = false,
                lockedUntilEpochMs = 0L,
                lockedUntilLabel = "",
                lockReason = ""
            )
            logs.add("LOCK" to "Scheduled lock expired at ${sessionEval.timeSast} SAST")
        }

        // 3. Handle transition into a brand new session (only reset if no open trade & no active lock)
        if (state.sessionKey != sessionEval.sessionKey &&
            sessionEval.sessionType != SessionType.CLOSED &&
            !state.isSessionLocked &&
            !state.isMonitorLockActive &&
            state.lastKnownOpenPositions == 0
        ) {
            state = state.copy(
                sessionKey = sessionEval.sessionKey,
                accountMode = AccountMode.NONE.name,
                setupsUsedSession = 0,
                depositsUsedSession = 0,
                hadOpenTradeSession = false,
                knownPositionSignaturesCsv = "",
                countdownActive = false,
                countdownEndEpochMs = 0L,
                countdownEndElapsedMs = 0L,
                countdownTriggerPnl = null
            )
            logs.add("SESSION" to "Entered ${sessionEval.sessionType.label} session (${sessionEval.sessionKey})")
        }

        // 4. Observe real MT5 screen snapshot (balance/positions count strictly from Trade tab; floating PnL also read from MT5 bottom-nav Trade pill)
        val tradeTabConfirmed = snapshot.isMt5Foreground && snapshot.isTradeTabDetected
        val livePnlConfirmed = snapshot.isMt5Foreground && (snapshot.isTradeTabDetected || snapshot.floatingPnl != null)
        val currentPositionsCount: Int? = if (tradeTabConfirmed) {
            snapshot.detectedPositionCount ?: snapshot.positions.size
        } else {
            null
        }
        val currentBalance: Double? = if (tradeTabConfirmed) snapshot.balance else null
        val currentPnl: Double? = if (snapshot.isMt5Foreground) snapshot.floatingPnl else null
        val mode = runCatching { AccountMode.valueOf(state.accountMode) }.getOrDefault(AccountMode.NONE)

        // Persist real balance if read
        val prevBalance = state.lastKnownBalance
        if (currentBalance != null) {
            state = state.copy(lastKnownBalance = currentBalance)
        }

        // Detect open positions & setups
        if (tradeTabConfirmed && currentPositionsCount != null) {
            val prevKnownSigs = state.knownPositionSignaturesCsv
                .split("|")
                .filter { it.isNotBlank() }
                .toMutableSet()

            val newSigs = snapshot.positions.map { it.signature }.filter { it.isNotBlank() }
            val addedCount = if (newSigs.isNotEmpty()) {
                newSigs.count { it !in prevKnownSigs }
            } else {
                (currentPositionsCount - state.lastKnownOpenPositions).coerceAtLeast(0)
            }

            if (newSigs.isNotEmpty()) {
                prevKnownSigs.addAll(newSigs)
            }

            if (currentPositionsCount > 0 && addedCount > 0) {
                val updatedSessionSetups = state.setupsUsedSession + addedCount
                val updatedDailySetups = state.setupsUsedToday + addedCount
                state = state.copy(
                    hadOpenTradeSession = true,
                    setupsUsedSession = updatedSessionSetups,
                    setupsUsedToday = updatedDailySetups,
                    knownPositionSignaturesCsv = prevKnownSigs.joinToString("|")
                )
                logs.add("TRADE" to "New open position detected (session count: $updatedSessionSetups)")

                // Monitor Lock Mode: opening ANY new trade while locked immediately enforces full session lock
                if (state.isMonitorLockActive && !state.isSessionLocked) {
                    val (untilMs, untilLabel) = if (sessionEval.sessionType == SessionType.CLOSED) {
                        sessionEval.nextSessionEpochMs to sessionEval.nextSessionLabel
                    } else {
                        SessionClock.nextSessionFromSpecific(
                            sessionEval.currentEpochMs,
                            sessionEval.sessionType,
                            rules
                        )
                    }
                    state = state.copy(
                        isSessionLocked = true,
                        lockedUntilEpochMs = untilMs,
                        lockedUntilLabel = untilLabel,
                        lockReason = "Monitor Lock violation — new trade opened while blocked",
                        isMonitorLockActive = false,
                        countdownActive = false
                    )
                    triggerAlarm = true
                    logs.add("LOCK" to "Monitor Lock violation (new trade opened) -> Full MT5 lock until $untilLabel")
                } else if (rules.propFirmModeEnabled && mode == AccountMode.PROP_FIRM && updatedSessionSetups > rules.setupsPerSession) {
                    // Prop Firm: opening a 2nd position in same session immediately locks MT5
                    val (untilMs, untilLabel) = SessionClock.nextSessionFromSpecific(
                        sessionEval.currentEpochMs,
                        sessionEval.sessionType,
                        rules
                    )
                    state = state.copy(
                        isSessionLocked = true,
                        lockedUntilEpochMs = untilMs,
                        lockedUntilLabel = untilLabel,
                        lockReason = "Prop Firm: 2nd setup opened in same session",
                        isMonitorLockActive = false,
                        countdownActive = false
                    )
                    triggerAlarm = true
                    logs.add("LOCK" to "Prop Firm 2nd setup violation -> Locked until $untilLabel")
                }
            } else if (currentPositionsCount > 0) {
                state = state.copy(hadOpenTradeSession = true)
            }

            // Detect LIVE ACCOUNT deposit & blown rules (strictly 1 deposit per session).
            // Only runs when Trade tab explicitly confirms real MT5 balance/positions.
            val tradeCountDecreased = currentPositionsCount < state.lastKnownOpenPositions
            if (mode == AccountMode.LIVE_ACCOUNT && !state.isSessionLocked) {
                if (currentBalance != null) {
                    val isSecondDepositDetected = when {
                        state.depositsUsedSession == 0 && currentBalance > NEAR_ZERO_BALANCE_USD -> {
                            state = state.copy(depositsUsedSession = 1)
                            logs.add(
                                "LIVE" to "First deposit detected: $${String.format(Locale.US, "%.2f", currentBalance)} (1/$MAX_LIVE_DEPOSITS_PER_SESSION allowed this session)"
                            )
                            false
                        }
                        state.depositsUsedSession >= MAX_LIVE_DEPOSITS_PER_SESSION && prevBalance != null && (
                            (prevBalance <= NEAR_ZERO_BALANCE_USD && currentBalance > NEAR_ZERO_BALANCE_USD) ||
                                (!tradeCountDecreased && (currentBalance - prevBalance >= MIN_DEPOSIT_JUMP_USD))
                            ) -> {
                            true
                        }
                        else -> false
                    }

                    if (isSecondDepositDetected) {
                        val (untilMs, untilLabel) = SessionClock.nextSessionFromSpecific(
                            sessionEval.currentEpochMs,
                            sessionEval.sessionType,
                            rules
                        )
                        state = state.copy(
                            depositsUsedSession = state.depositsUsedSession + 1,
                            isSessionLocked = true,
                            lockedUntilEpochMs = untilMs,
                            lockedUntilLabel = untilLabel,
                            lockReason = "Live Account: Only 1 deposit per session allowed — 2nd deposit detected",
                            isMonitorLockActive = false,
                            countdownActive = false
                        )
                        logs.add("LOCK" to "Live Account 2nd deposit -> Locked until $untilLabel")
                    }

                    // Detect blown account after a trade was active (only when flat with 0 open positions)
                    if (currentPositionsCount == 0 && !state.isSessionLocked) {
                        val blown = state.hadOpenTradeSession &&
                            currentBalance <= NEAR_ZERO_BALANCE_USD &&
                            (prevBalance == null || prevBalance > NEAR_ZERO_BALANCE_USD || !state.isSessionLocked)

                        if (blown) {
                            val (untilMs, untilLabel) = SessionClock.nextSessionFromSpecific(
                                sessionEval.currentEpochMs,
                                sessionEval.sessionType,
                                rules
                            )
                            state = state.copy(
                                isSessionLocked = true,
                                lockedUntilEpochMs = untilMs,
                                lockedUntilLabel = untilLabel,
                                lockReason = if (sessionEval.sessionType == SessionType.LONDON) {
                                    "Live Account blown in London - No 2nd deposit until New York"
                                } else {
                                    "Live Account blown in New York - Locked until tomorrow ${rules.londonStart}"
                                },
                                isMonitorLockActive = false,
                                countdownActive = false
                            )
                            logs.add("LOCK" to "Live Account blown ($${String.format(Locale.US, "%.2f", currentBalance)}) -> Locked until $untilLabel")
                        }
                    }
                }
            }

            // Detect trade closed (win or lose) ONLY when Trade tab explicitly confirms 0 positions
            val tradeJustClosed = state.lastKnownOpenPositions > 0 && currentPositionsCount == 0
            if (tradeJustClosed) {
                logs.add("TRADE" to "Open position closed (confirmed on MT5 Trade tab)")
                val shouldFullLockOnClose = !state.isSessionLocked && (
                    (rules.propFirmModeEnabled && mode == AccountMode.PROP_FIRM) ||
                        state.isMonitorLockActive ||
                        state.countdownActive ||
                        sessionEval.sessionType == SessionType.CLOSED
                    )
                if (shouldFullLockOnClose) {
                    val untilMs = if (sessionEval.sessionType == SessionType.CLOSED) {
                        sessionEval.nextSessionEpochMs
                    } else {
                        SessionClock.nextSessionFromSpecific(
                            sessionEval.currentEpochMs,
                            sessionEval.sessionType,
                            rules
                        ).first
                    }
                    val untilLabel = if (sessionEval.sessionType == SessionType.CLOSED) {
                        sessionEval.nextSessionLabel
                    } else {
                        SessionClock.nextSessionFromSpecific(
                            sessionEval.currentEpochMs,
                            sessionEval.sessionType,
                            rules
                        ).second
                    }
                    state = state.copy(
                        isSessionLocked = true,
                        lockedUntilEpochMs = untilMs,
                        lockedUntilLabel = untilLabel,
                        lockReason = "Trade closed - Locked until next session",
                        isMonitorLockActive = false,
                        countdownActive = false,
                        countdownEndEpochMs = 0L,
                        countdownEndElapsedMs = 0L
                    )
                    logs.add("LOCK" to "Trade closed -> Full MT5 lock until $untilLabel")
                }
            }

            state = state.copy(lastKnownOpenPositions = currentPositionsCount)
        } else if (livePnlConfirmed && snapshot.detectedPositionCount != null && snapshot.detectedPositionCount > 0) {
            state = state.copy(
                hadOpenTradeSession = true,
                lastKnownOpenPositions = maxOf(state.lastKnownOpenPositions, snapshot.detectedPositionCount)
            )
        }

        // 5. Account / Risk Limit Rule
        val riskLimit = abs(rules.propRiskUsd)
        val eps = 1e-4
        val hasOpenTradeForFloatingRisk = if (tradeTabConfirmed) {
            (currentPositionsCount ?: 0) > 0
        } else {
            (snapshot.detectedPositionCount ?: 0) > 0
        }
        val singlePosBreach = hasOpenTradeForFloatingRisk &&
            snapshot.positions.any { (it.profit ?: 0.0) <= -riskLimit + eps }
        val totalPnlBreach = hasOpenTradeForFloatingRisk &&
            currentPnl != null && currentPnl <= -riskLimit + eps
        val tradeCountDecreasedNow = tradeTabConfirmed && currentPositionsCount != null &&
            previous.lastKnownOpenPositions > 0 &&
            currentPositionsCount < previous.lastKnownOpenPositions
        val realisedLossBreach = tradeTabConfirmed &&
            prevBalance != null &&
            currentBalance != null &&
            (prevBalance - currentBalance) >= riskLimit - eps &&
            tradeCountDecreasedNow

        if (lockImmediatelyOnRiskBreach) {
            if (livePnlConfirmed && !state.isSessionLocked && (totalPnlBreach || singlePosBreach || realisedLossBreach)) {
                val triggerAmount = when {
                    totalPnlBreach -> currentPnl
                    singlePosBreach -> snapshot.positions.mapNotNull { it.profit }.minOrNull()
                    else -> -(prevBalance!! - currentBalance!!)
                }
                val (untilMs, untilLabel) = if (sessionEval.sessionType == SessionType.CLOSED) {
                    sessionEval.nextSessionEpochMs to sessionEval.nextSessionLabel
                } else {
                    SessionClock.nextSessionFromSpecific(
                        sessionEval.currentEpochMs,
                        sessionEval.sessionType,
                        rules
                    )
                }
                val formattedLimit = String.format(Locale.US, "%.2f", riskLimit)
                val formattedTrigger = triggerAmount?.let { String.format(Locale.US, "$%.2f", it) } ?: "N/A"
                state = state.copy(
                    isSessionLocked = true,
                    lockedUntilEpochMs = untilMs,
                    lockedUntilLabel = untilLabel,
                    lockReason = "Risk per setup reached (-$$formattedLimit | hit $formattedTrigger)",
                    isMonitorLockActive = false,
                    countdownActive = false,
                    countdownEndEpochMs = 0L,
                    countdownEndElapsedMs = 0L,
                    countdownTriggerPnl = triggerAmount
                )
                triggerAlarm = true
                logs.add(
                    "LOCK" to "Account risk limit reached (-$$formattedLimit | hit $formattedTrigger) -> Blocking trading on this account until $untilLabel"
                )
            }
        } else if (livePnlConfirmed && !state.isSessionLocked) {
            if (realisedLossBreach) {
                val lossDelta = -(prevBalance!! - currentBalance!!)
                val (untilMs, untilLabel) = if (sessionEval.sessionType == SessionType.CLOSED) {
                    sessionEval.nextSessionEpochMs to sessionEval.nextSessionLabel
                } else {
                    SessionClock.nextSessionFromSpecific(
                        sessionEval.currentEpochMs,
                        sessionEval.sessionType,
                        rules
                    )
                }
                val formattedLimit = String.format(Locale.US, "%.2f", riskLimit)
                val formattedTrigger = String.format(Locale.US, "$%.2f", lossDelta)
                state = state.copy(
                    isSessionLocked = true,
                    lockedUntilEpochMs = untilMs,
                    lockedUntilLabel = untilLabel,
                    lockReason = "Risk limit reached (-$$formattedLimit | hit $formattedTrigger) — trade closed at loss",
                    isMonitorLockActive = false,
                    countdownActive = false,
                    countdownEndEpochMs = 0L,
                    countdownEndElapsedMs = 0L,
                    countdownTriggerPnl = lossDelta
                )
                triggerAlarm = true
                logs.add(
                    "LOCK" to "Risk limit reached (-$$formattedLimit | hit $formattedTrigger) -> MT5/MT4 locked until $untilLabel"
                )
            } else if (!state.countdownActive && !state.isMonitorLockActive && (totalPnlBreach || singlePosBreach)) {
                val triggerPnl = if (totalPnlBreach) {
                    currentPnl
                } else {
                    snapshot.positions.mapNotNull { it.profit }.minOrNull()
                }
                val durationMs = rules.countdownMinutes.coerceAtLeast(1) * 60_000L
                state = state.copy(
                    countdownActive = true,
                    countdownEndEpochMs = sessionEval.currentEpochMs + durationMs,
                    countdownEndElapsedMs = nowElapsedMs + durationMs,
                    countdownBootCount = bootCount,
                    countdownTriggerPnl = triggerPnl
                )
                triggerAlarm = true
                logs.add(
                    "ALERT" to "Risk -$riskLimit breached (${triggerPnl?.let { String.format("$%.2f", it) } ?: "N/A"}) -> ${rules.countdownMinutes}:00 lock warning countdown started"
                )
            }
        }

        // Compute remaining countdown seconds using monotonic clock when on same boot
        var countdownRemainingSec = 0L
        if (state.countdownActive) {
            val remainingMs = if (state.countdownBootCount >= 0 && state.countdownBootCount == bootCount) {
                maxOf(
                    state.countdownEndElapsedMs - nowElapsedMs,
                    state.countdownEndEpochMs - sessionEval.currentEpochMs
                )
            } else {
                state.countdownEndEpochMs - sessionEval.currentEpochMs
            }
            countdownRemainingSec = (remainingMs.coerceAtLeast(0L) + 999L) / 1000L

            if (remainingMs <= 0L) {
                val stillOpen = if (tradeTabConfirmed && currentPositionsCount != null) {
                    currentPositionsCount > 0
                } else {
                    state.lastKnownOpenPositions > 0
                }
                if (stillOpen) {
                    state = state.copy(
                        countdownActive = false,
                        countdownEndEpochMs = 0L,
                        countdownEndElapsedMs = 0L,
                        isMonitorLockActive = true
                    )
                    logs.add("MONITOR" to "Countdown ended with open trade -> Entered Monitor Lock Mode")
                } else {
                    val (untilMs, untilLabel) = if (sessionEval.sessionType == SessionType.CLOSED) {
                        sessionEval.nextSessionEpochMs to sessionEval.nextSessionLabel
                    } else {
                        SessionClock.nextSessionFromSpecific(
                            sessionEval.currentEpochMs,
                            sessionEval.sessionType,
                            rules
                        )
                    }
                    state = state.copy(
                        countdownActive = false,
                        countdownEndEpochMs = 0L,
                        countdownEndElapsedMs = 0L,
                        isMonitorLockActive = false,
                        isSessionLocked = true,
                        lockedUntilEpochMs = untilMs,
                        lockedUntilLabel = untilLabel,
                        lockReason = "Countdown ended and trade already closed"
                    )
                    logs.add("LOCK" to "Countdown ended with trade closed -> Full MT5 lock until $untilLabel")
                }
                countdownRemainingSec = 0L
            }
        }

        // 6. Session End Exception: keep Monitor Lock if trade is still open after session end
        if (sessionEval.sessionType == SessionType.CLOSED &&
            !state.isSessionLocked &&
            state.lastKnownOpenPositions > 0 &&
            !state.isMonitorLockActive
        ) {
            state = state.copy(isMonitorLockActive = true)
            logs.add("MONITOR" to "Session ended with open trade -> Entered Monitor Lock Mode")
        }

        // If Prop Firm mode is turned OFF in active rules, auto-route open session to LIVE ACCOUNT
        if (sessionEval.sessionType != SessionType.CLOSED &&
            !rules.propFirmModeEnabled &&
            state.accountMode == AccountMode.NONE.name
        ) {
            state = state.copy(accountMode = AccountMode.LIVE_ACCOUNT.name)
            logs.add("MODE" to "Prop Firm mode OFF — session locked to LIVE ACCOUNT")
        }

        state = state.copy(updatedAtEpochMs = sessionEval.currentEpochMs)

        // 7. Determine exact overlay to show over MT5
        val overlay = decideOverlay(
            state = state,
            sessionEval = sessionEval,
            rules = rules,
            snapshot = snapshot,
            accessibilityEnabled = accessibilityEnabled,
            countdownRemainingSec = countdownRemainingSec
        )

        return EngineResult(
            updatedState = state,
            overlayDecision = overlay,
            triggerDrawdownAlarm = triggerAlarm,
            logs = logs
        )
    }

    private fun decideOverlay(
        state: SessionStateEntity,
        sessionEval: SessionEvaluation,
        rules: RulesConfig,
        snapshot: Mt5Snapshot,
        accessibilityEnabled: Boolean,
        countdownRemainingSec: Long
    ): OverlayDecision {
        if (!snapshot.isMt5Foreground) {
            return OverlayDecision(type = OverlayType.NONE)
        }

        if (!accessibilityEnabled) {
            return OverlayDecision(
                type = OverlayType.ACCESSIBILITY_OFF_LOCK,
                title = "The Protector 🔥",
                message = "MT5/MT4 Locked - Accessibility Service is OFF",
                secondaryText = "Re-enable Accessibility Service to continue."
            )
        }

        if (state.isSessionLocked) {
            val label = state.lockedUntilLabel.ifBlank { sessionEval.nextSessionLabel }
            val targetMs = if (state.lockedUntilEpochMs > sessionEval.currentEpochMs) {
                state.lockedUntilEpochMs
            } else {
                sessionEval.nextSessionEpochMs
            }
            val remainingSec = ((targetMs - sessionEval.currentEpochMs).coerceAtLeast(0L) + 999L) / 1000L
            return OverlayDecision(
                type = OverlayType.SESSION_FULL_LOCK,
                title = "The Protector 🔥 - MT5/MT4 Locked",
                message = "Next session: $label",
                secondaryText = state.lockReason,
                countdownRemainingSeconds = remainingSec
            )
        }

        // Outside session: full block UNLESS a trade is still open (Monitor Lock Mode)
        if (sessionEval.sessionType == SessionType.CLOSED &&
            !state.isMonitorLockActive &&
            state.lastKnownOpenPositions == 0
        ) {
            val remainingSec = ((sessionEval.nextSessionEpochMs - sessionEval.currentEpochMs).coerceAtLeast(0L) + 999L) / 1000L
            return OverlayDecision(
                type = OverlayType.OUTSIDE_SESSION_LOCK,
                title = "The Protector 🔥 - MT5/MT4 Locked",
                message = "Next session ${sessionEval.nextSessionLabel}",
                secondaryText = "London: ${rules.londonStart}–${rules.londonEnd}  |  NY: ${rules.newYorkStart}–${rules.newYorkEnd} (SAST)",
                countdownRemainingSeconds = remainingSec
            )
        }

        // Monitor Lock Mode takes priority on New Order screens
        if (state.isMonitorLockActive) {
            return if (snapshot.isNewOrderScreenDetected) {
                OverlayDecision(
                    type = OverlayType.MONITOR_NEW_ORDER_BLOCK,
                    title = "Monitor Lock - No New Trades",
                    message = "You may watch charts, check Trade tab, tighten SL, or close your open position only.",
                    secondaryText = "🔒 MONITOR LOCK"
                )
            } else {
                OverlayDecision(
                    type = OverlayType.MONITOR_LOCK_BANNER,
                    title = "🔒 MONITOR LOCK",
                    message = "Close trade or manage SL only — new trades blocked"
                )
            }
        }

        // Active drawdown countdown banner (NON-blocking so user can set SL or close)
        if (state.countdownActive) {
            val riskText = String.format("%.0f", abs(rules.propRiskUsd))
            val pnlReadout = state.countdownTriggerPnl?.let {
                "Hit $${String.format("%.2f", it)}"
            } ?: "Limit: -$$riskText"
            return OverlayDecision(
                type = OverlayType.COUNTDOWN_BANNER,
                title = "⚠️ Risk -$$riskText Hit — MT5/MT4 Will Lock",
                message = "$pnlReadout • Locks when timer ends or trade closes",
                secondaryText = "Timer cannot be cancelled",
                countdownRemainingSeconds = countdownRemainingSec
            )
        }

        // First access in a session: require choosing PROP FIRM or LIVE ACCOUNT once
        val mode = runCatching { AccountMode.valueOf(state.accountMode) }.getOrDefault(AccountMode.NONE)
        if (sessionEval.sessionType != SessionType.CLOSED && mode == AccountMode.NONE) {
            return OverlayDecision(
                type = OverlayType.MODE_PROMPT,
                title = "The Protector 🔥",
                message = "What are you trading?",
                secondaryText = "Session: ${sessionEval.sessionType.label} — Choice locks for this session."
            )
        }

        // Prop Firm mode: block opening a 2nd trade on the New Order screen
        if (rules.propFirmModeEnabled &&
            mode == AccountMode.PROP_FIRM &&
            state.setupsUsedSession >= rules.setupsPerSession &&
            snapshot.isNewOrderScreenDetected
        ) {
            return OverlayDecision(
                type = OverlayType.PROP_SECOND_SETUP_BLOCK,
                title = "Prop Firm Limit - No 2nd Trade",
                message = "You already used ${state.setupsUsedSession}/${rules.setupsPerSession} setup in ${sessionEval.sessionType.label}.",
                secondaryText = "Manage your current position only."
            )
        }

        return OverlayDecision(type = OverlayType.NONE)
    }
}
