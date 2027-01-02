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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theprotector.mt5.data.model.PermissionStatus
import com.theprotector.mt5.data.repository.ProtectorRepository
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
fun SetupPermissionsScreen(
    permissions: PermissionStatus,
    protectionStarted: Boolean = false,
    allowBackWithoutPermissions: Boolean = false,
    onBackToApp: (() -> Unit)? = null,
    onRequestNotificationRuntime: () -> Unit,
    onStartProtection: () -> Unit
) {
    val context = LocalContext.current
    val scroll = rememberScrollState()
    val enabledCount = listOf(
        permissions.accessibilityEnabled,
        permissions.overlayGranted,
        permissions.usageAccessGranted,
        permissions.notificationsGranted,
        permissions.deviceAdminEnabled,
        permissions.ignoringBatteryOptimizations,
        permissions.vibratorAvailable
    ).count { it }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                text = "Permission Setup",
                color = TextPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "$enabledCount of 7 enabled",
                color = TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Text(
            text = "Protection cannot start until Accessibility Service and Display Over Other Apps are both ON.",
            color = TextSecondary,
            fontSize = 13.sp
        )

        Spacer(modifier = Modifier.height(2.dp))

        PermissionRowCard(
            title = "1. Accessibility Service",
            subtitle = "Required. Detects MT5 and reads real Balance, Equity, PnL, positions, SL/TP, and New Order screen.",
            enabled = permissions.accessibilityEnabled,
            required = true,
            buttonLabel = "Open Accessibility",
            onClick = { PermissionChecker.openAccessibilitySettings(context) }
        )

        PermissionRowCard(
            title = "2. Display Over Other Apps",
            subtitle = "Required. Shows lock screens, mode selector, Monitor Lock banner, and -$20 countdown over MT5.",
            enabled = permissions.overlayGranted,
            required = true,
            buttonLabel = "Open Overlay",
            onClick = { PermissionChecker.openOverlaySettings(context) }
        )

        PermissionRowCard(
            title = "3. Usage Access",
            subtitle = "Backup foreground detector for MetaTrader 5 if Accessibility is disabled or interrupted.",
            enabled = permissions.usageAccessGranted,
            required = false,
            buttonLabel = "Open Usage Access",
            onClick = { PermissionChecker.openUsageAccessSettings(context) }
        )

        PermissionRowCard(
            title = "4. Notifications & Foreground Service",
            subtitle = "Keeps protection running in the background and alerts if Accessibility turns OFF.",
            enabled = permissions.notificationsGranted,
            required = false,
            buttonLabel = if (permissions.notificationsGranted) "Notification Settings" else "Allow Notifications",
            onClick = {
                if (!permissions.notificationsGranted) {
                    onRequestNotificationRuntime()
                } else {
                    PermissionChecker.openNotificationSettings(context)
                }
            }
        )

        if (ProtectorRepository.TESTING_EASY_UNINSTALL_MODE) {
            PermissionRowCard(
                title = "5. Device Admin (Paused for Testing)",
                subtitle = "Skipped during testing so you can uninstall The Protector like a normal app anytime.",
                enabled = true,
                required = false,
                buttonLabel = null,
                onClick = {}
            )
        } else {
            PermissionRowCard(
                title = "5. Device Admin",
                subtitle = "Prevents accidental uninstall while Guard protection is active.",
                enabled = permissions.deviceAdminEnabled,
                required = false,
                buttonLabel = "Enable Device Admin",
                onClick = { PermissionChecker.openDeviceAdminActivation(context) }
            )
        }

        PermissionRowCard(
            title = "6. Ignore Battery Optimization",
            subtitle = "Stops Android from killing The Protector during trading sessions.",
            enabled = permissions.ignoringBatteryOptimizations,
            required = false,
            buttonLabel = "Disable Optimization",
            onClick = { PermissionChecker.openBatteryOptimizationSettings(context) }
        )

        PermissionRowCard(
            title = "7. Vibration Hardware",
            subtitle = "Used for -$20 drawdown countdown and lock alerts.",
            enabled = permissions.vibratorAvailable,
            required = false,
            buttonLabel = null,
            onClick = {}
        )

        Spacer(modifier = Modifier.height(6.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, BorderSubtle)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (permissions.requiredReady) {
                        if (protectionStarted) "Protection checklist ready" else "Required permissions are ON"
                    } else {
                        "Waiting on Accessibility and Overlay"
                    },
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
                Text(
                    text = "On Android 13–15 sideloaded APKs, open App info -> Allow restricted settings before enabling Accessibility Service.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
                OutlinedButton(
                    onClick = { PermissionChecker.openAppDetailsSettings(context) },
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Open App Info", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Button(
            onClick = onStartProtection,
            enabled = permissions.requiredReady,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = FlameOrange,
                disabledContainerColor = Color(0xFF2B3240)
            )
        ) {
            Text(
                text = when {
                    !permissions.requiredReady -> "Turn ON Accessibility + Overlay First"
                    protectionStarted -> "RETURN TO HOME"
                    else -> "START PROTECTION"
                },
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = if (permissions.requiredReady) Color.White else TextSecondary
            )
        }

        if (allowBackWithoutPermissions && onBackToApp != null && !permissions.requiredReady) {
            OutlinedButton(
                onClick = onBackToApp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, EmberAmber)
            ) {
                Text(
                    text = "BACK TO APP (TESTING BYPASS ON)",
                    color = EmberAmber,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun PermissionRowCard(
    title: String,
    subtitle: String,
    enabled: Boolean,
    required: Boolean,
    buttonLabel: String?,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        border = BorderStroke(
            width = 1.dp,
            color = when {
                enabled -> SafeGreen.copy(alpha = 0.45f)
                required -> DangerRed.copy(alpha = 0.55f)
                else -> BorderSubtle
            }
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (enabled) SafeGreen.copy(alpha = 0.16f) else (if (required) DangerRed else EmberAmber).copy(alpha = 0.16f)
                ) {
                    Text(
                        text = if (enabled) "ON" else "OFF",
                        color = if (enabled) SafeGreen else if (required) DangerRed else EmberAmber,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
            if (buttonLabel != null) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onClick,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, if (enabled) BorderSubtle else FlameOrange),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = buttonLabel,
                        color = if (enabled) TextSecondary else FlameOrange,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}
