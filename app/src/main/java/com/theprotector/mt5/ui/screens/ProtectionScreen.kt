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
import com.theprotector.mt5.data.repository.ProtectorRepository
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
    onCancelPendingGuardProtection: (BypassRequestType) -> Unit
) {
    val context = LocalContext.current
    val scroll = rememberScrollState()
    var syncFeedback by remember { mutableStateOf("") }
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
            text = if (ProtectorRepository.TESTING_EASY_UNINSTALL_MODE) {
                "Anti-Uninstall & Settings locks are PAUSED for testing — you can uninstall The Protector like a normal app anytime. All MT5/MT4 trading protection runs at full strength."
            } else {
                "All Guard protections and uninstall permissions apply immediately when toggled. Turn Allow Deactivate / Uninstall ON/Allowed anytime to disable Device Admin and uninstall without waiting."
            },
            color = TextSecondary,
            fontSize = 12.sp
        )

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
                InfoRow(
                    "Device Admin",
                    when {
                        ProtectorRepository.TESTING_EASY_UNINSTALL_MODE -> "PAUSED (Normal Uninstall)"
                        state.permissions.deviceAdminEnabled -> "ACTIVE"
                        else -> "OFF"
                    },
                    when {
                        ProtectorRepository.TESTING_EASY_UNINSTALL_MODE -> EmberAmber
                        state.permissions.deviceAdminEnabled -> SafeGreen
                        else -> EmberAmber
                    }
                )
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

        // Guard Protection Controls
        Text(
            text = if (ProtectorRepository.TESTING_EASY_UNINSTALL_MODE) {
                "GUARD PROTECTION CONTROLS (ANTI-UNINSTALL PAUSED FOR TESTING)"
            } else {
                "GUARD PROTECTION CONTROLS (APPLIES IMMEDIATELY)"
            },
            color = if (ProtectorRepository.TESTING_EASY_UNINSTALL_MODE) EmberAmber else DangerRed,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )

        GUARD_CONTROL_TYPES.forEach { type ->
            val ctrl = state.guardControls[type] ?: GuardControlState(type = type, active = true)
            val isTimeChange = type == BypassRequestType.TIME_CHANGE
            val pausedForTesting = ProtectorRepository.TESTING_EASY_UNINSTALL_MODE && !isTimeChange
            val windowOpen = !pausedForTesting && !isTimeChange && ctrl.isAllowedWindowOpen
            val activeLabel = when {
                isTimeChange -> if (state.timeIntegrity.tamperDetected) "LOCKED" else "VERIFIED"
                pausedForTesting -> "Paused for Testing (Normal uninstall enabled)"
                !ctrl.active -> "Allowed (ready to uninstall/change)"
                else -> "Blocked"
            }
            val activeColor = when {
                isTimeChange -> if (state.timeIntegrity.tamperDetected) DangerRed else SafeGreen
                pausedForTesting -> EmberAmber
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
                        !pausedForTesting && ctrl.pendingOff -> EmberAmber
                        else -> BorderSubtle
                    }
                )
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(type.label, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text(type.description, color = TextSecondary, fontSize = 11.sp)
                    Text("Active: $activeLabel", color = activeColor, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)

                    if (!pausedForTesting && windowOpen) {
                        Text(
                            text = "Window closes automatically at: ${ctrl.windowExpiresLabelSast} (${SessionClock.formatCountdown(ctrl.windowRemainingSeconds)} left)",
                            color = DangerRed,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (!pausedForTesting && ctrl.pendingOff) {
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

                    if (!pausedForTesting && !isTimeChange && !ctrl.active) {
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

                    if ((!pausedForTesting && !isTimeChange && ctrl.active) || (isTimeChange && state.timeIntegrity.tamperDetected)) {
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
                                    isTimeChange -> "CLEAR TAMPER LOCK NOW"
                                    else -> "ALLOW IMMEDIATELY"
                                },
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (!pausedForTesting && type == BypassRequestType.UNINSTALL && !ctrl.active) {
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
