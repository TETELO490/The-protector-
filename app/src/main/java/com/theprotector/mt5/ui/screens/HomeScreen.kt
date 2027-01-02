package com.theprotector.mt5.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theprotector.mt5.data.model.AccountMode
import com.theprotector.mt5.data.model.ProtectorUiState
import com.theprotector.mt5.data.model.SessionType
import com.theprotector.mt5.data.model.UNKNOWN_MT5_TEXT
import com.theprotector.mt5.data.repository.ProtectorRepository
import com.theprotector.mt5.domain.SessionClock
import com.theprotector.mt5.ui.theme.BorderSubtle
import com.theprotector.mt5.ui.theme.DangerRed
import com.theprotector.mt5.ui.theme.EmberAmber
import com.theprotector.mt5.ui.theme.FlameOrange
import com.theprotector.mt5.ui.theme.LiveBlue
import com.theprotector.mt5.ui.theme.SafeGreen
import com.theprotector.mt5.ui.theme.SurfaceCard
import com.theprotector.mt5.ui.theme.TextPrimary
import com.theprotector.mt5.ui.theme.TextSecondary

@Composable
fun HomeScreen(
    state: ProtectorUiState,
    onChooseAccountMode: (AccountMode) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLive: () -> Unit,
    onOpenSetup: () -> Unit
) {
    val scroll = rememberScrollState()
    val snapshot = state.mt5Snapshot
    val missingCorePerms = !state.permissions.accessibilityEnabled || !state.permissions.overlayGranted
    val needsModeChoice = state.currentSession != SessionType.CLOSED && state.accountMode == AccountMode.NONE

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "The Protector 🔥",
                    color = TextPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${state.currentSastDate}  •  SAST (${if (state.timeIntegrity.networkTimeSynced) "Network UTC" else "Monotonic Clock"})",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
            Text(
                text = state.currentSastTime.ifBlank { "--:--:--" },
                color = EmberAmber,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )
        }

        // Core permissions warning if Accessibility or Overlay is turned off
        if (missingCorePerms && !state.testingBypassEnabled) {
            AlertBannerCard(
                title = "ACCESSIBILITY OR OVERLAY IS OFF",
                body = "MT5/MT4 protection stays locked until both Accessibility Service and Display Over Other Apps are enabled.",
                color = DangerRed,
                actionLabel = "OPEN SETUP",
                onAction = onOpenSetup
            )
        }

        // Time tamper warning if detected
        if (state.timeIntegrity.tamperDetected) {
            AlertBannerCard(
                title = "TIME CHANGE DETECTED",
                body = "${state.timeIntegrity.lastReason}. Locks are enforced using monotonic elapsed time.",
                color = DangerRed
            )
        }

        val activeRiskUsd = if (state.multiAccountModeEnabled && state.verifiedAccountNumber != null) {
            state.registeredAccounts.find { it.accountNumber == state.verifiedAccountNumber }?.riskPerSetupUsd
                ?: state.activeRules.propRiskUsd
        } else {
            state.activeRules.propRiskUsd
        }

        // Active drawdown countdown alert banner
        if (state.countdownActive) {
            AlertBannerCard(
                title = "⚠️ Risk -$${String.format("%.0f", activeRiskUsd)} Hit — MT5/MT4 Will Lock",
                body = "Remaining: ${SessionClock.formatCountdown(state.countdownRemainingSeconds)} • Locks when timer ends or trade closes",
                color = DangerRed
            )
        }

        // Session & Chosen Mode Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, BorderSubtle)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("CURRENT SESSION", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = state.currentSession.label.uppercase(),
                            color = if (state.currentSession == SessionType.CLOSED) DangerRed else SafeGreen,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = when (state.accountMode) {
                            AccountMode.PROP_FIRM -> FlameOrange.copy(alpha = 0.2f)
                            AccountMode.LIVE_ACCOUNT -> LiveBlue.copy(alpha = 0.2f)
                            AccountMode.NONE -> Color(0xFF283040)
                        }
                    ) {
                        Text(
                            text = state.accountMode.label,
                            color = when (state.accountMode) {
                                AccountMode.PROP_FIRM -> FlameOrange
                                AccountMode.LIVE_ACCOUNT -> LiveBlue
                                AccountMode.NONE -> TextSecondary
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                HorizontalDivider(color = BorderSubtle)

                InfoRow(
                    "Next Session",
                    "${SessionClock.formatCountdown(state.nextSessionCountdownSeconds)}  •  ${state.nextSessionLabel}"
                )
                InfoRow(
                    "Protection Status",
                    when {
                        state.testingBypassEnabled -> "TESTING BYPASS ON (Logs & Locks Paused)"
                        state.sessionLocked -> "LOCKED (${state.sessionLockReason.ifBlank { "Until next session" }})"
                        state.monitorLockActive -> "🔒 MONITOR LOCK (No New Trades)"
                        state.countdownActive -> "⚠️ SL COUNTDOWN (${SessionClock.formatCountdown(state.countdownRemainingSeconds)})"
                        state.currentSession == SessionType.CLOSED -> "OUTSIDE SESSION - MT5 LOCKED"
                        else -> "ACTIVE WATCHING"
                    },
                    valueColor = when {
                        state.testingBypassEnabled -> EmberAmber
                        state.sessionLocked || state.countdownActive -> DangerRed
                        state.monitorLockActive || state.currentSession == SessionType.CLOSED -> EmberAmber
                        else -> SafeGreen
                    }
                )
                InfoRow(
                    "Anti-Bypass Lock",
                    when {
                        state.testingBypassEnabled -> "Bypassed for testing"
                        ProtectorRepository.TESTING_EASY_UNINSTALL_MODE -> "Paused for testing (Normal uninstall OK)"
                        state.uninstallLock.requestActive -> "Tier 1 pending change active"
                        else -> "Anti-bypass lock armed"
                    },
                    valueColor = when {
                        state.testingBypassEnabled -> EmberAmber
                        ProtectorRepository.TESTING_EASY_UNINSTALL_MODE -> SafeGreen
                        state.uninstallLock.requestActive -> DangerRed
                        else -> TextSecondary
                    }
                )
                InfoRow(
                    "FOMO Protection",
                    when {
                        state.fomoPendingOff -> "ON (Pending OFF ${state.fomoPendingOffDateSast})"
                        state.fomoProtectionEnabled -> "ON"
                        else -> "OFF"
                    },
                    valueColor = when {
                        state.fomoPendingOff -> EmberAmber
                        state.fomoProtectionEnabled -> SafeGreen
                        else -> TextSecondary
                    }
                )
                InfoRow("Prop Setups Used", "${state.setupsUsedThisSession} / ${state.activeRules.setupsPerSession} (Today: ${state.setupsUsedToday})")
                InfoRow("Live Deposits Used", "${state.depositsUsedThisSession} / ${state.activeRules.liveDepositsPerSession}")
            }
        }

        // Multi-Account Status Card (only shown when enabled)
        if (state.multiAccountModeEnabled) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("MULTI-ACCOUNT STATUS", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = state.verifiedAccountNumber?.let { "Verified: $it" } ?: state.multiAccountVerifyState.label,
                            color = if (state.verifiedAccountNumber != null) SafeGreen else EmberAmber,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    state.registeredAccounts.forEach { acc ->
                        val riskLbl = acc.riskPerSetupUsd?.let { "$${String.format("%.0f", it)}/setup" }
                            ?: "$${String.format("%.0f", state.activeRules.propRiskUsd)} def"
                        InfoRow(
                            label = if (acc.label.isNotBlank()) "${acc.accountNumber} (${acc.label}) • $riskLbl" else "${acc.accountNumber} • $riskLbl",
                            value = if (acc.lockedThisSession) "LOCKED" else "ACTIVE",
                            valueColor = if (acc.lockedThisSession) DangerRed else SafeGreen
                        )
                    }
                }
            }
        }

        // Real MT5 Snapshot Card (never invents values)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, BorderSubtle)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("MT5 LIVE SNAPSHOT", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                if (!snapshot.hasAccountData) {
                    Text(
                        text = UNKNOWN_MT5_TEXT,
                        color = EmberAmber,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = "The Protector only displays real text read from MetaTrader 5. It never uses placeholder or simulated balances.",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                } else {
                    InfoRow("Balance", snapshot.balanceText ?: UNKNOWN_MT5_TEXT)
                    InfoRow("Equity", snapshot.equityText ?: UNKNOWN_MT5_TEXT)
                    InfoRow(
                        "Floating PnL",
                        snapshot.floatingPnlText ?: UNKNOWN_MT5_TEXT,
                        valueColor = when {
                            (snapshot.floatingPnl ?: 0.0) <= -activeRiskUsd -> DangerRed
                            (snapshot.floatingPnl ?: 0.0) < 0.0 -> EmberAmber
                            (snapshot.floatingPnl ?: 0.0) > 0.0 -> SafeGreen
                            else -> TextPrimary
                        }
                    )
                    InfoRow("Open Positions", snapshot.detectedPositionCount?.toString() ?: UNKNOWN_MT5_TEXT)
                }
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedButton(
                    onClick = onOpenLive,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, BorderSubtle)
                ) {
                    Text("INSPECT LIVE MT5 READER", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                }
            }
        }

        // Active Today's Rules (read-only) + in-app Mode Selector matching preview
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, BorderSubtle)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("TODAY'S ACTIVE RULES (LOCKED)", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                InfoRow("London Session", "${state.activeRules.londonStart} – ${state.activeRules.londonEnd} SAST")
                InfoRow("New York Session", "${state.activeRules.newYorkStart} – ${state.activeRules.newYorkEnd} SAST")
                InfoRow("Risk Limit Trigger", "-$${String.format("%.2f", state.activeRules.propRiskUsd)}")
                InfoRow("Countdown Timer", "${state.activeRules.countdownMinutes}:00")
                InfoRow("Prop Setups / Session", "${state.activeRules.setupsPerSession}")
                InfoRow("Live Deposits / Session", "${state.activeRules.liveDepositsPerSession}")
                InfoRow("Ratio (Split)", "${state.activeRules.ratioFirstPct}/${state.activeRules.ratioSecondPct}")
                InfoRow("Entry Zone Distance", state.activeRules.riskDistance?.toString() ?: "Not set")
                InfoRow("Opening Price", state.activeRules.openingPrice?.toString() ?: "Not set")
                InfoRow("Lot Size Rule", state.activeRules.defaultLotSize?.toString() ?: "Not set")
                InfoRow("Prop Firm Mode", if (state.activeRules.propFirmModeEnabled) "ON" else "OFF")

                if (state.pendingTier2Items.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    state.pendingTier2Items.values.forEach { item ->
                        Text(
                            text = "Pending ${item.key.label}: ${item.displayValue} | Applies: ${item.appliesLabelSast}",
                            color = EmberAmber,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
                state.pendingSessionTimes?.let { ps ->
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Pending Session Times: London ${ps.londonStart}-${ps.londonEnd}, NY ${ps.newYorkStart}-${ps.newYorkEnd} | Applies: ${ps.appliesLabelSast}",
                        color = EmberAmber,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace
                    )
                }

                if (needsModeChoice) {
                    Spacer(modifier = Modifier.height(4.dp))
                    HorizontalDivider(color = BorderSubtle)
                    Text(
                        text = "What are you trading this session? Choice locks until the next session.",
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onChooseAccountMode(AccountMode.PROP_FIRM) },
                            modifier = Modifier.weight(1f).height(44.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = FlameOrange)
                        ) {
                            Text("PROP FIRM", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        Button(
                            onClick = { onChooseAccountMode(AccountMode.LIVE_ACCOUNT) },
                            modifier = Modifier.weight(1f).height(44.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = LiveBlue)
                        ) {
                            Text("LIVE ACCOUNT", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onOpenSettings,
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FlameOrange)
                ) {
                    Text("Edit Rules", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun AlertBannerCard(
    title: String,
    body: String,
    color: Color,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.14f)),
        border = BorderStroke(1.dp, color.copy(alpha = 0.6f))
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = color, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(body, color = TextPrimary, fontSize = 12.sp)
            if (actionLabel != null && onAction != null) {
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FlameOrange),
                    modifier = Modifier.height(36.dp)
                ) {
                    Text(actionLabel, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun InfoRow(label: String, value: String, valueColor: Color = TextPrimary) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, color = TextSecondary, fontSize = 13.sp)
        Text(
            text = value,
            color = valueColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace
        )
    }
}
