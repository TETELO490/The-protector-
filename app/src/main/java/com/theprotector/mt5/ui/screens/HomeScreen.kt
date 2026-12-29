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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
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
fun HomeScreen(state: ProtectorUiState) {
    val scroll = rememberScrollState()
    val snapshot = state.mt5Snapshot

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

        // Accessibility warning if turned off
        if (!state.permissions.accessibilityEnabled) {
            AlertBannerCard(
                title = "ACCESSIBILITY SERVICE IS OFF",
                body = "MT5 reading is blind and protection is compromised. Re-enable it immediately in the Protection tab.",
                color = DangerRed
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

        // Active -$20 countdown alert banner
        if (state.countdownActive) {
            AlertBannerCard(
                title = "⚠️ PnL -$${String.format("%.0f", state.activeRules.propRiskUsd)} - MAKE SURE HARD SL IS PLACED",
                body = "Remaining: ${SessionClock.formatCountdown(state.countdownRemainingSeconds)} (Cannot be cancelled)",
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

                InfoRow("Next Session", state.nextSessionLabel)
                InfoRow(
                    "Protection Status",
                    when {
                        state.sessionLocked -> "LOCKED (${state.sessionLockReason.ifBlank { "Until next session" }})"
                        state.monitorLockActive -> "🔒 MONITOR LOCK (No New Trades)"
                        state.countdownActive -> "⚠️ SL COUNTDOWN (${SessionClock.formatCountdown(state.countdownRemainingSeconds)})"
                        state.currentSession == SessionType.CLOSED -> "OUTSIDE SESSION - MT5 LOCKED"
                        else -> "ACTIVE WATCHING"
                    },
                    valueColor = when {
                        state.sessionLocked || state.countdownActive -> DangerRed
                        state.monitorLockActive || state.currentSession == SessionType.CLOSED -> EmberAmber
                        else -> SafeGreen
                    }
                )
                InfoRow("Prop Setups Used", "${state.setupsUsedThisSession} / ${state.activeRules.setupsPerSession} (Today: ${state.setupsUsedToday})")
                InfoRow("Live Deposits Used", "${state.depositsUsedThisSession} / ${state.activeRules.liveDepositsPerSession}")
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
                            (snapshot.floatingPnl ?: 0.0) <= -state.activeRules.propRiskUsd -> DangerRed
                            (snapshot.floatingPnl ?: 0.0) < 0.0 -> EmberAmber
                            (snapshot.floatingPnl ?: 0.0) > 0.0 -> SafeGreen
                            else -> TextPrimary
                        }
                    )
                    InfoRow("Open Positions", snapshot.detectedPositionCount?.toString() ?: UNKNOWN_MT5_TEXT)
                }
            }
        }

        // Active Today's Rules (read-only)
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
                if (state.pendingRules != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Pending - Applies Tomorrow (${state.pendingRules.effectiveDateSast} SAST)",
                        color = EmberAmber,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun AlertBannerCard(title: String, body: String, color: Color) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.14f)),
        border = BorderStroke(1.dp, color.copy(alpha = 0.6f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(title, color = color, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Spacer(modifier = Modifier.height(2.dp))
            Text(body, color = TextPrimary, fontSize = 12.sp)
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
