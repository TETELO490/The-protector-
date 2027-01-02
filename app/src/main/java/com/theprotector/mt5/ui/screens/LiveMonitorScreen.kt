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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theprotector.mt5.data.model.MT5_PACKAGE_NAME
import com.theprotector.mt5.data.model.ProtectorUiState
import com.theprotector.mt5.data.model.UNKNOWN_MT5_TEXT
import com.theprotector.mt5.domain.SessionClock
import com.theprotector.mt5.ui.theme.BorderSubtle
import com.theprotector.mt5.ui.theme.DangerRed
import com.theprotector.mt5.ui.theme.EmberAmber
import com.theprotector.mt5.ui.theme.SafeGreen
import com.theprotector.mt5.ui.theme.SurfaceCard
import com.theprotector.mt5.ui.theme.TextPrimary
import com.theprotector.mt5.ui.theme.TextSecondary
import com.theprotector.mt5.util.PermissionChecker

@Composable
fun LiveMonitorScreen(state: ProtectorUiState) {
    val context = LocalContext.current
    val mt5Installed = PermissionChecker.isMt5Installed(context)
    val snap = state.mt5Snapshot
    val activeRiskUsd = if (state.multiAccountModeEnabled && state.verifiedAccountNumber != null) {
        state.registeredAccounts.find { it.accountNumber == state.verifiedAccountNumber }?.riskPerSetupUsd
            ?: state.activeRules.propRiskUsd
    } else {
        state.activeRules.propRiskUsd
    }
    val scroll = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Live MT5 Reader",
            color = TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Target package: $MT5_PACKAGE_NAME",
            color = TextSecondary,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace
        )

        if (state.testingBypassEnabled || !state.permissions.overlayGranted || !state.permissions.accessibilityEnabled) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = DangerRed.copy(alpha = 0.16f)),
                border = BorderStroke(1.dp, DangerRed)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "ENFORCEMENT PAUSED / INCOMPLETE",
                        color = DangerRed,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (state.testingBypassEnabled) {
                        Text(
                            "• TEST BYPASS is ON — alarms, countdown warnings, and MT5/MT4 locks are PAUSED. Tap Clear at the top bar to test real warnings/locks.",
                            color = TextPrimary,
                            fontSize = 12.sp
                        )
                    }
                    if (!state.permissions.overlayGranted) {
                        Text(
                            "• Display Over Other Apps permission is OFF — countdown banner and lock screens cannot appear over MT5/MT4.",
                            color = TextPrimary,
                            fontSize = 12.sp
                        )
                    }
                    if (!state.permissions.accessibilityEnabled) {
                        Text(
                            "• Accessibility Service is OFF — cannot read live MT5/MT4 trades.",
                            color = TextPrimary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, BorderSubtle)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoRow("MT5 Installed", if (mt5Installed) "YES" else "NO", if (mt5Installed) SafeGreen else DangerRed)
                InfoRow("Overlay Permission", if (state.permissions.overlayGranted) "YES" else "OFF", if (state.permissions.overlayGranted) SafeGreen else DangerRed)
                InfoRow("MT5 Foreground", if (snap.isMt5Foreground) "YES" else "NO", if (snap.isMt5Foreground) SafeGreen else TextSecondary)
                InfoRow("Trade Tab Detected", if (snap.isTradeTabDetected) "YES" else "NO", if (snap.isTradeTabDetected) SafeGreen else EmberAmber)
                InfoRow("New Order Screen", if (snap.isNewOrderScreenDetected) "DETECTED" else "NO", if (snap.isNewOrderScreenDetected) DangerRed else TextSecondary)
                if (state.multiAccountModeEnabled) {
                    InfoRow(
                        "Multi-Account",
                        state.verifiedAccountNumber?.let { "Verified: $it" } ?: state.multiAccountVerifyState.label,
                        if (state.verifiedAccountNumber != null) SafeGreen else EmberAmber
                    )
                }
                InfoRow(
                    "Last Read",
                    if (snap.lastUpdatedEpochMs > 0L) SessionClock.formatDateTimeSast(snap.lastUpdatedEpochMs) else "Never"
                )
                InfoRow("Status", state.lastReadError, if (snap.hasAccountData) SafeGreen else EmberAmber)
                InfoRow("Parser Source", "${snap.source} (${snap.rawNodeCount} nodes)", TextSecondary)
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, BorderSubtle)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ACCOUNT METRICS (REAL ACCESSIBILITY DATA)", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                InfoRow("Balance", snap.balanceText ?: UNKNOWN_MT5_TEXT, if (snap.balanceText != null) TextPrimary else EmberAmber)
                InfoRow("Equity", snap.equityText ?: UNKNOWN_MT5_TEXT, if (snap.equityText != null) TextPrimary else EmberAmber)
                InfoRow("Margin", snap.marginText ?: UNKNOWN_MT5_TEXT, if (snap.marginText != null) TextPrimary else EmberAmber)
                InfoRow("Free Margin", snap.freeMarginText ?: UNKNOWN_MT5_TEXT, if (snap.freeMarginText != null) TextPrimary else EmberAmber)
                InfoRow(
                    "Floating PnL",
                    snap.floatingPnlText ?: UNKNOWN_MT5_TEXT,
                    when {
                        snap.floatingPnl == null -> EmberAmber
                        snap.floatingPnl <= -activeRiskUsd -> DangerRed
                        snap.floatingPnl < 0.0 -> EmberAmber
                        else -> SafeGreen
                    }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("OPEN POSITIONS", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Trigger threshold -$${String.format("%.2f", activeRiskUsd)}",
                color = EmberAmber,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
        }

        if (!snap.isTradeTabDetected || snap.positions.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = if (snap.isTradeTabDetected && snap.detectedPositionCount == 0) {
                            "0 open positions detected on MT5 Trade tab."
                        } else {
                            UNKNOWN_MT5_TEXT
                        },
                        color = if (snap.isTradeTabDetected && snap.detectedPositionCount == 0) TextPrimary else EmberAmber,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Last known persisted open count: ${state.mt5Snapshot.detectedPositionCount ?: "UNKNOWN"}",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        } else {
            snap.positions.forEach { pos ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                    border = BorderStroke(1.dp, BorderSubtle)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                "${pos.symbol}  ${pos.side} ${pos.lots}",
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                pos.profitText,
                                color = when {
                                    (pos.profit ?: 0.0) <= -activeRiskUsd -> DangerRed
                                    (pos.profit ?: 0.0) < 0.0 -> EmberAmber
                                    else -> SafeGreen
                                },
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Text(
                            "S/L: ${pos.stopLoss ?: "Not visible"}   •   T/P: ${pos.takeProfit ?: "Not visible"}",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        // Automatic Discipline Rules summary matching preview
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, BorderSubtle)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "AUTOMATIC DISCIPLINE RULES ENFORCED ON ANDROID",
                    color = TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "• Prop Firm: blocks a 2nd setup and locks MT5/MT4 until next session after trade closes.",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                Text(
                    "• Live Account: 1 deposit per session; locks on 2nd deposit or blown account.",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                Text(
                    "• -$${String.format("%.0f", state.activeRules.propRiskUsd)} rule: triggers vibration, sound, and a non-cancellable ${state.activeRules.countdownMinutes}:00 countdown banner, then enters Monitor Lock Mode if still open.",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                Text(
                    "• Monitor Lock Mode: allows watching charts, tightening SL, and closing trades, while blocking New Order screens.",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
        }
    }
}
