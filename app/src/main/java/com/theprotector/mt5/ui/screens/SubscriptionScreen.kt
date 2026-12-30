package com.theprotector.mt5.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theprotector.mt5.R
import com.theprotector.mt5.domain.SessionClock
import com.theprotector.mt5.license.ActivationResult
import com.theprotector.mt5.license.LicenseStatus
import com.theprotector.mt5.license.SubscriptionState
import com.theprotector.mt5.ui.theme.BorderSubtle
import com.theprotector.mt5.ui.theme.DangerRed
import com.theprotector.mt5.ui.theme.EmberAmber
import com.theprotector.mt5.ui.theme.FlameOrange
import com.theprotector.mt5.ui.theme.SafeGreen
import com.theprotector.mt5.ui.theme.SurfaceCard
import com.theprotector.mt5.ui.theme.TextPrimary
import com.theprotector.mt5.ui.theme.TextSecondary

@Composable
fun SubscriptionScreen(
    subscription: SubscriptionState,
    onActivateCode: (String) -> ActivationResult,
    onBack: (() -> Unit)? = null
) {
    val clipboard = LocalClipboardManager.current
    var approvalInput by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var copiedNotice by remember { mutableStateOf(false) }

    val badgeColor = when (subscription.status) {
        LicenseStatus.ACTIVE -> SafeGreen
        LicenseStatus.TAMPER_EXPIRED -> DangerRed
        LicenseStatus.EXPIRED -> EmberAmber
        LicenseStatus.NEVER_ACTIVATED -> FlameOrange
    }
    val badgeLabel = when (subscription.status) {
        LicenseStatus.ACTIVE -> "ACTIVE OFFLINE"
        LicenseStatus.TAMPER_EXPIRED -> "CLOCK ROLLBACK EXPIRED"
        LicenseStatus.EXPIRED -> "SUBSCRIPTION EXPIRED"
        LicenseStatus.NEVER_ACTIVATED -> "NOT ACTIVATED"
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        Image(
            painter = painterResource(id = R.drawable.protector_logo),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0x61000000),
                            Color(0x33000000),
                            Color(0x7A000000)
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "The Protector 🔥",
                color = TextPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = badgeLabel,
                color = badgeColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp
            )

            if (!subscription.isActive) {
                Text(
                    text = "An Approval Code from the Admin app is required before this app can function, even with bypasses. All protection services stay OFF and MT5/MT4 stays unlocked until activated.",
                    color = TextSecondary,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
            }

            if (subscription.statusNote.isNotBlank() && !subscription.isActive) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = badgeColor.copy(alpha = 0.14f)),
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.6f))
                ) {
                    Text(
                        text = subscription.statusNote,
                        color = TextPrimary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // Device Code card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                border = BorderStroke(1.dp, EmberAmber.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "YOUR DEVICE CODE",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = subscription.deviceCode,
                        color = EmberAmber,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 2.sp
                    )
                    Text(
                        text = "Send this Device Code to get a 7, 14, or 30 day Approval Code.",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(subscription.deviceCode))
                            copiedNotice = true
                        },
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, EmberAmber)
                    ) {
                        Text(
                            text = if (copiedNotice) "COPIED" else "COPY DEVICE CODE",
                            color = EmberAmber,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            // Active plan details
            if (subscription.isActive) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                    border = BorderStroke(1.dp, SafeGreen.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "CURRENT PLAN",
                            color = SafeGreen,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        InfoRow("Plan", "${subscription.planDays} Days", SafeGreen)
                        InfoRow("Expires", SessionClock.formatDateTimeSast(subscription.expiryEpochMs), TextPrimary)
                        InfoRow("Days Remaining", "${subscription.daysRemaining} day(s)", EmberAmber)
                        Text(
                            text = "Renewing before expiry adds the new plan's days onto your current expiry date.",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            // Activation / Renewal form
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (subscription.isActive) "RENEW SUBSCRIPTION" else "ENTER APPROVAL CODE",
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Plans: 7, 14, or 30 days. Verified offline with ECDSA public key.",
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                    OutlinedTextField(
                        value = approvalInput,
                        onValueChange = { approvalInput = it },
                        label = { Text("Approval Code", fontSize = 12.sp) },
                        placeholder = { Text("Paste long Approval Code from Admin app", fontSize = 12.sp) },
                        minLines = 3,
                        maxLines = 5,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedBorderColor = FlameOrange,
                            unfocusedBorderColor = BorderSubtle,
                            focusedLabelColor = FlameOrange,
                            unfocusedLabelColor = TextSecondary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    feedback?.let { (ok, msg) ->
                        Text(
                            text = msg,
                            color = if (ok) SafeGreen else DangerRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val text = clipboard.getText()?.text.orEmpty()
                                if (text.isNotBlank()) approvalInput = text.trim()
                            },
                            modifier = Modifier.weight(1f).height(48.dp),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, BorderSubtle)
                        ) {
                            Text("PASTE", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        Button(
                            onClick = {
                                val result = onActivateCode(approvalInput)
                                feedback = result.ok to result.message
                                if (result.ok) approvalInput = ""
                            },
                            modifier = Modifier.weight(2f).height(48.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = FlameOrange)
                        ) {
                            Text(
                                text = if (subscription.isActive) "RENEW PLAN" else "ACTIVATE",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }

            if (onBack != null && subscription.isActive) {
                OutlinedButton(
                    onClick = onBack,
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, BorderSubtle)
                ) {
                    Text("BACK TO THE PROTECTOR", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }

            Text(
                text = "Offline note: Clearing app data never grants free days and never changes your Android ID Device Code (PRT-XXXXXX). Without a server, Android wipes local app storage on Clear Data.",
                color = TextSecondary,
                fontSize = 10.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
            )
        }
    }
}
