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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theprotector.mt5.data.db.EventLogEntity
import com.theprotector.mt5.data.model.BypassRequestType
import com.theprotector.mt5.data.model.GUARD_CONTROL_TYPES
import com.theprotector.mt5.data.model.GuardControlState
import com.theprotector.mt5.data.model.ProtectorUiState
import com.theprotector.mt5.domain.SessionClock
import com.theprotector.mt5.license.SubscriptionState
import com.theprotector.mt5.ui.theme.BorderSubtle
import com.theprotector.mt5.ui.theme.DangerRed
import com.theprotector.mt5.ui.theme.EmberAmber
import com.theprotector.mt5.ui.theme.FlameOrange
import com.theprotector.mt5.ui.theme.SafeGreen
import com.theprotector.mt5.ui.theme.SurfaceCard
import com.theprotector.mt5.ui.theme.TextPrimary
import com.theprotector.mt5.ui.theme.TextSecondary
import com.theprotector.mt5.util.PermissionChecker

@Composable
fun ProtectionScreen(
    state: ProtectorUiState,
    events: List<EventLogEntity>,
    subscription: SubscriptionState,
    onOpenSubscription: () -> Unit,
    onOpenPermissions: () -> Unit,
    onSyncNetworkTime: ((Boolean) -> Unit) -> Unit,
    onSaveGuardProtection: (BypassRequestType, Boolean, (Boolean, String) -> Unit) -> Unit,
    onCancelPendingGuardProtection: (BypassRequestType) -> Unit,
    onSetTestingBypass: (Boolean) -> Unit,
    onApplyAllPendingNow: ((String) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val scroll = rememberScrollState()
    var syncFeedback by remember { mutableStateOf("") }
    var bypassFeedback by remember { mutableStateOf("") }
    var lastGuardFeedback by remember { mutableStateOf<Map<BypassRequestType, String>>(emptyMap()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Protection & Anti-Bypass",
            color = TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "No unlock windows and no confirmation step. Turning protection ON applies immediately. Saving protection OFF starts a 24-hour countdown and applies automatically when it hits 00:00:00.",
            color = TextSecondary,
            fontSize = 12.sp
        )

        // Temporary Testing Bypass (Default OFF — easy to clear or remove later)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (state.testingBypassEnabled) Color(0xFF211A0E) else SurfaceCard
            ),
            border = BorderStroke(
                1.dp,
                if (state.testingBypassEnabled) EmberAmber else EmberAmber.copy(alpha = 0.45f)
            )
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("TEMPORARY TESTING BYPASS", color = EmberAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = if (state.testingBypassEnabled) "ACTIVE (LOGS PAUSED)" else "OFF (PROTECTED)",
                        color = if (state.testingBypassEnabled) EmberAmber else SafeGreen,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
                Text(
                    text = if (state.testingBypassEnabled) {
                        "ACTIVE — All Guard event logs are paused, MT5/MT4 overlays, locks, and setup gates are bypassed, and pending changes can be applied immediately. Admin app approval is still required. Clear this bypass when done testing."
                    } else {
                        "OFF — Real protection and Guard logging are active. Turn this ON only while testing to pause all logging and bypass locks, overlays, and setup gates. Admin app approval is always required."
                    },
                    color = TextSecondary,
                    fontSize = 11.sp
                )
                if (state.testingBypassEnabled) {
                    Button(
                        onClick = {
                            onSetTestingBypass(false)
                            bypassFeedback = "Testing bypass cleared — full protection and logging restored."
                        },
                        modifier = Modifier.fillMaxWidth().height(42.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = SafeGreen)
                    ) {
                        Text("CLEAR BYPASS & RESTORE PROTECTION", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = {
                            onApplyAllPendingNow { msg ->
                                bypassFeedback = msg
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(42.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = EmberAmber)
                    ) {
                        Text("APPLY ALL PENDING CHANGES NOW", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            onSetTestingBypass(true)
                            bypassFeedback = "Testing bypass enabled — no new events will be logged until cleared."
                        },
                        modifier = Modifier.fillMaxWidth().height(42.dp),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, EmberAmber)
                    ) {
                        Text("ENABLE TESTING BYPASS", color = EmberAmber, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (bypassFeedback.isNotBlank()) {
                    Text(text = bypassFeedback, color = EmberAmber, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        // Subscription Status card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, if (subscription.isActive) SafeGreen.copy(alpha = 0.6f) else DangerRed.copy(alpha = 0.7f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("OFFLINE SUBSCRIPTION", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                InfoRow("Device Code", subscription.deviceCode.ifBlank { "PRT-XXXXXX" }, EmberAmber)
                InfoRow(
                    "Plan",
                    if (subscription.planDays > 0) "${subscription.planDays} Days" else "Inactive",
                    if (subscription.isActive) SafeGreen else DangerRed
                )
                InfoRow(
                    "Expires (SAST)",
                    if (subscription.expiryEpochMs > 0L) SessionClock.formatDateTimeSast(subscription.expiryEpochMs) else "Not activated",
                    TextPrimary
                )
                InfoRow(
                    "Days Remaining",
                    if (subscription.isActive) "${subscription.daysRemaining}" else "0",
                    if (subscription.isActive) SafeGreen else DangerRed
                )
                Spacer(modifier = Modifier.height(2.dp))
                OutlinedButton(
                    onClick = onOpenSubscription,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, FlameOrange)
                ) {
                    Text("MANAGE / RENEW SUBSCRIPTION", color = FlameOrange, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }

        // Integrity & Network Time card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, BorderSubtle)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("SECURITY & TIME INTEGRITY", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                InfoRow("Accessibility Service", if (state.permissions.accessibilityEnabled) "ON" else "OFF", if (state.permissions.accessibilityEnabled) SafeGreen else DangerRed)
                InfoRow("Overlay Permission", if (state.permissions.overlayGranted) "ON" else "OFF", if (state.permissions.overlayGranted) SafeGreen else DangerRed)
                InfoRow("Device Admin", if (state.permissions.deviceAdminEnabled) "ACTIVE" else "OFF", if (state.permissions.deviceAdminEnabled) SafeGreen else EmberAmber)
                InfoRow("Network UTC Time", if (state.timeIntegrity.networkTimeSynced) state.timeIntegrity.networkSource else "Not synced", if (state.timeIntegrity.networkTimeSynced) SafeGreen else EmberAmber)
                InfoRow("Clock Integrity", if (state.timeIntegrity.tamperDetected) "TAMPER LOCKED" else "VERIFIED", if (state.timeIntegrity.tamperDetected) DangerRed else SafeGreen)
                if (state.timeIntegrity.tamperDetected && state.timeIntegrity.lastReason.isNotBlank()) {
                    Text(text = state.timeIntegrity.lastReason, color = DangerRed, fontSize = 12.sp)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onOpenPermissions,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, FlameOrange)
                    ) {
                        Text("CHECKLIST", color = FlameOrange, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            syncFeedback = "Syncing UTC..."
                            onSyncNetworkTime { ok ->
                                syncFeedback = if (ok) "UTC synced." else "Offline — monotonic anchor active."
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, BorderSubtle)
                    ) {
                        Text("SYNC UTC", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
                if (syncFeedback.isNotBlank()) {
                    Text(text = syncFeedback, color = EmberAmber, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        // Tier 1 Protection Controls (direct Save -> auto-apply 24h after Save)
        Text(
            text = "TIER 1 PROTECTION CONTROLS (AUTO-APPLIES 24H AFTER SAVE)",
            color = DangerRed,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )

        GUARD_CONTROL_TYPES.forEach { type ->
            val ctrl = state.guardControls[type] ?: GuardControlState(type = type, active = true)
            val isTimeChange = type == BypassRequestType.TIME_CHANGE
            val windowOpen = !isTimeChange && ctrl.isAllowedWindowOpen
            val activeLabel = when {
                isTimeChange -> if (state.timeIntegrity.tamperDetected) "LOCKED" else "VERIFIED"
                windowOpen -> "Allowed (30-min window)"
                ctrl.active -> "Blocked"
                else -> "Allowed"
            }
            val activeColor = when {
                isTimeChange -> if (state.timeIntegrity.tamperDetected) DangerRed else SafeGreen
                windowOpen -> EmberAmber
                ctrl.active -> SafeGreen
                else -> TextSecondary
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                border = BorderStroke(
                    1.dp,
                    when {
                        windowOpen -> DangerRed
                        ctrl.pendingOff -> EmberAmber
                        else -> BorderSubtle
                    }
                )
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(type.label, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text(type.description, color = TextSecondary, fontSize = 11.sp)
                    Text("Active: $activeLabel", color = activeColor, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)

                    if (windowOpen) {
                        Text(
                            text = "Window closes automatically at: ${ctrl.windowExpiresLabelSast} (${SessionClock.formatCountdown(ctrl.windowRemainingSeconds)} left)",
                            color = DangerRed,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (ctrl.pendingOff) {
                        Text(
                            text = "Active: $activeLabel | Pending: ${if (isTimeChange) "CLEARED" else "Allowed"} | Applies: ${ctrl.appliesLabelSast} (${SessionClock.formatCountdown(ctrl.remainingSeconds)} left)",
                            color = EmberAmber,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        OutlinedButton(
                            onClick = {
                                onCancelPendingGuardProtection(type)
                                lastGuardFeedback = lastGuardFeedback + (type to "Cancelled pending request — Active stays $activeLabel.")
                            },
                            modifier = Modifier.fillMaxWidth().height(38.dp),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, SafeGreen)
                        ) {
                            Text("CANCEL PENDING", color = SafeGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    lastGuardFeedback[type]?.let { msg ->
                        Text(msg, color = EmberAmber, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }

                    if (!isTimeChange && !ctrl.active) {
                        Button(
                            onClick = {
                                onSaveGuardProtection(type, true) { _, msg ->
                                    lastGuardFeedback = lastGuardFeedback + (type to msg)
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(42.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = SafeGreen)
                        ) {
                            Text("RE-BLOCK NOW", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    if ((!isTimeChange && ctrl.active) || (isTimeChange && state.timeIntegrity.tamperDetected)) {
                        Button(
                            onClick = {
                                onSaveGuardProtection(type, false) { _, msg ->
                                    lastGuardFeedback = lastGuardFeedback + (type to msg)
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(42.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = DangerRed)
                        ) {
                            Text(
                                text = when {
                                    ctrl.pendingOff -> "SAVE & RESTART 24H TIMER"
                                    isTimeChange -> "SAVE CLEAR TAMPER LOCK (+24H)"
                                    else -> "SAVE / REQUEST ALLOW (+24H)"
                                },
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (type == BypassRequestType.UNINSTALL && !ctrl.active) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { PermissionChecker.removeDeviceAdmin(context) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, DangerRed)
                            ) {
                                Text("Disable Admin", color = DangerRed, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { PermissionChecker.openAppDetailsSettings(context) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, DangerRed)
                            ) {
                                Text("Open App Info", color = DangerRed, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // Real Event Log
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("REAL EVENT LOG", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text("${events.size} recorded", color = TextSecondary, fontSize = 11.sp)
        }
        if (events.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Text(text = "No events logged yet.", color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
            }
        } else {
            events.forEach { ev ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                    border = BorderStroke(1.dp, BorderSubtle)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                ev.category,
                                color = when (ev.category) {
                                    "SECURITY", "TAMPER", "ALERT", "LOCK", "ANTI_BYPASS", "TIER 1" -> DangerRed
                                    "RULES", "MONITOR", "TIER 2", "FOMO" -> EmberAmber
                                    "LICENSE" -> SafeGreen
                                    else -> SafeGreen
                                },
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                            Text(ev.dateTimeSast, color = TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                        }
                        Text(ev.message, color = TextPrimary, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
