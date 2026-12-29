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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import com.theprotector.mt5.data.model.ProtectorUiState
import com.theprotector.mt5.domain.SessionClock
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
    onOpenPermissions: () -> Unit,
    onSyncNetworkTime: () -> Unit,
    onStartAntiBypassRequest: (BypassRequestType) -> Unit,
    onConfirmSecondStep: (String, (Boolean, String) -> Unit) -> Unit,
    onClearTamperFlag: () -> Unit,
    onCancelAntiBypass: () -> Unit
) {
    val context = LocalContext.current
    val scroll = rememberScrollState()
    val unlock = state.uninstallLock

    var selectedRequestType by remember { mutableStateOf(BypassRequestType.UNINSTALL) }
    var confirmationText by remember { mutableStateOf("") }
    var confirmFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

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

        // Integrity & Network Time card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, BorderSubtle)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("SECURITY & TIME INTEGRITY", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                InfoRow(
                    "Accessibility Service",
                    if (state.permissions.accessibilityEnabled) "ON" else "OFF",
                    if (state.permissions.accessibilityEnabled) SafeGreen else DangerRed
                )
                InfoRow(
                    "Overlay Permission",
                    if (state.permissions.overlayGranted) "ON" else "OFF",
                    if (state.permissions.overlayGranted) SafeGreen else DangerRed
                )
                InfoRow(
                    "Device Admin",
                    if (state.permissions.deviceAdminEnabled) "ACTIVE" else "OFF",
                    if (state.permissions.deviceAdminEnabled) SafeGreen else EmberAmber
                )
                InfoRow(
                    "Network UTC Time",
                    if (state.timeIntegrity.networkTimeSynced) state.timeIntegrity.networkSource else "Not synced",
                    if (state.timeIntegrity.networkTimeSynced) SafeGreen else EmberAmber
                )
                InfoRow(
                    "Clock Integrity",
                    if (state.timeIntegrity.tamperDetected) "TAMPER LOCKED" else "VERIFIED",
                    if (state.timeIntegrity.tamperDetected) DangerRed else SafeGreen
                )
                if (state.timeIntegrity.tamperDetected && state.timeIntegrity.lastReason.isNotBlank()) {
                    Text(
                        text = state.timeIntegrity.lastReason,
                        color = DangerRed,
                        fontSize = 12.sp
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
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
                        onClick = onSyncNetworkTime,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, BorderSubtle)
                    ) {
                        Text("SYNC UTC", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }

        // 24-hour anti-bypass + second confirmation + 5-minute window card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(
                1.dp,
                when {
                    unlock.unlockWindowActive -> EmberAmber
                    unlock.requestActive -> DangerRed.copy(alpha = 0.7f)
                    else -> BorderSubtle
                }
            )
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("ANTI-BYPASS — 24H DELAY + 5 MIN WINDOW", color = DangerRed, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "Uninstall, disable Accessibility, Force Stop, Clear Data, rule changes, and time-change bypass all require a 24h request inside this app. During the timer, Accessibility blocks Settings pages for The Protector.",
                    color = TextSecondary,
                    fontSize = 12.sp
                )

                when {
                    // Stage 1: No active request
                    !unlock.requestActive && !unlock.unlockWindowActive -> {
                        Text("Select Request Type:", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        BypassRequestType.entries.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { reqType ->
                                    val selected = selectedRequestType == reqType
                                    OutlinedButton(
                                        onClick = { selectedRequestType = reqType },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, if (selected) FlameOrange else BorderSubtle)
                                    ) {
                                        Text(
                                            text = reqType.label,
                                            color = if (selected) EmberAmber else TextSecondary,
                                            fontSize = 11.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                }
                                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                            }
                        }

                        Button(
                            onClick = {
                                confirmFeedback = null
                                confirmationText = ""
                                onStartAntiBypassRequest(selectedRequestType)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = DangerRed.copy(alpha = 0.9f))
                        ) {
                            Text(
                                "Start 24h Request (${selectedRequestType.label})",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }

                    // Stage 2: Waiting inside 24h timer
                    unlock.requestActive && !unlock.awaitSecondConfirmation -> {
                        Text(
                            text = "REQUEST: ${unlock.requestType.label.uppercase()}",
                            color = DangerRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "TIME REMAINING: ${SessionClock.formatCountdown(unlock.remainingSeconds)}",
                            color = EmberAmber,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = "Protection stays fully active. Settings pages for The Protector (Force Stop, Clear Data, Uninstall, Accessibility, Device Admin) are blocked with this timer.",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                        OutlinedButton(
                            onClick = onCancelAntiBypass,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, SafeGreen)
                        ) {
                            Text("CANCEL REQUEST & KEEP PROTECTION ON", color = SafeGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }

                    // Stage 3: 24h finished -> Require typed second confirmation ("UNINSTALL" or "CONFIRM")
                    unlock.awaitSecondConfirmation -> {
                        val expected = unlock.requestType.requiredKeyword
                        Text(
                            text = "24 HOURS COMPLETE — SECOND CONFIRMATION",
                            color = EmberAmber,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Type $expected exactly in capital letters to unlock a strict 5-minute window for ${unlock.requestType.label}.",
                            color = TextPrimary,
                            fontSize = 12.sp
                        )
                        OutlinedTextField(
                            value = confirmationText,
                            onValueChange = { confirmationText = it },
                            label = { Text("Type $expected", fontSize = 12.sp) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                focusedBorderColor = FlameOrange,
                                unfocusedBorderColor = BorderSubtle
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        confirmFeedback?.let { (ok, msg) ->
                            Text(msg, color = if (ok) SafeGreen else DangerRed, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Button(
                            onClick = {
                                onConfirmSecondStep(confirmationText) { ok, msg ->
                                    confirmFeedback = ok to msg
                                    if (ok) confirmationText = ""
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = FlameOrange)
                        ) {
                            Text("CONFIRM & OPEN 5-MINUTE WINDOW", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = onCancelAntiBypass,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, SafeGreen)
                        ) {
                            Text("CANCEL & STAY PROTECTED", color = SafeGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }

                    // Stage 4: Strict 5-minute unlocked window
                    unlock.unlockWindowActive -> {
                        Text(
                            text = "5-MINUTE WINDOW ACTIVE (${unlock.requestType.label})",
                            color = EmberAmber,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "WINDOW CLOSES IN: ${SessionClock.formatCountdown(unlock.windowRemainingSeconds)}",
                            color = DangerRed,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { PermissionChecker.removeDeviceAdmin(context) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = DangerRed)
                            ) {
                                Text("Disable Admin", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { PermissionChecker.openAppDetailsSettings(context) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, DangerRed)
                            ) {
                                Text("Open App Info", color = DangerRed, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        if (state.timeIntegrity.tamperDetected) {
                            OutlinedButton(
                                onClick = onClearTamperFlag,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, EmberAmber)
                            ) {
                                Text("CLEAR TIME-TAMPER LOCK (5M WINDOW)", color = EmberAmber, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        OutlinedButton(
                            onClick = onCancelAntiBypass,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, SafeGreen)
                        ) {
                            Text("RE-LOCK NOW", color = SafeGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Real Event Log
        Text("REAL EVENT LOG", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        if (events.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Text(
                    text = "No events logged yet.",
                    color = TextSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(16.dp)
                )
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
                                    "TAMPER", "ALERT", "LOCK", "ANTI_BYPASS" -> DangerRed
                                    "RULES", "MONITOR" -> EmberAmber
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
