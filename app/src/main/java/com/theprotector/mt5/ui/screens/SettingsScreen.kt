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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theprotector.mt5.data.model.PendingTier2Item
import com.theprotector.mt5.data.model.ProtectorUiState
import com.theprotector.mt5.data.model.Tier2FieldKey
import com.theprotector.mt5.domain.SessionClock
import com.theprotector.mt5.ui.theme.BorderSubtle
import com.theprotector.mt5.ui.theme.DangerRed
import com.theprotector.mt5.ui.theme.EmberAmber
import com.theprotector.mt5.ui.theme.FlameOrange
import com.theprotector.mt5.ui.theme.SafeGreen
import com.theprotector.mt5.ui.theme.SurfaceCard
import com.theprotector.mt5.ui.theme.TextPrimary
import com.theprotector.mt5.ui.theme.TextSecondary

@Composable
fun SettingsScreen(
    state: ProtectorUiState,
    onSaveTier2Setting: (Tier2FieldKey, String, (Boolean, String) -> Unit) -> Unit,
    onCancelPendingTier2Setting: (Tier2FieldKey) -> Unit,
    onSaveSessionTimes: (String, String, String, String, (Boolean, String) -> Unit) -> Unit,
    onCancelPendingSessionTimes: () -> Unit
) {
    val active = state.activeRules
    val pending = state.pendingTier2Items
    val pendingT1 = state.pendingSessionTimes
    val londonLabel = active.londonStart.ifBlank { "08:50" }

    var defaultLotSize by remember(active.defaultLotSize, pending[Tier2FieldKey.DEFAULT_LOT_SIZE]?.encodedValue) {
        mutableStateOf(pending[Tier2FieldKey.DEFAULT_LOT_SIZE]?.encodedValue ?: active.defaultLotSize?.toString().orEmpty())
    }
    var propRisk by remember(active.propRiskUsd, pending[Tier2FieldKey.PROP_RISK_USD]?.encodedValue) {
        mutableStateOf(
            pending[Tier2FieldKey.PROP_RISK_USD]?.encodedValue
                ?: String.format("%.2f", active.propRiskUsd).removeSuffix(".00")
        )
    }
    var countdownMins by remember(active.countdownMinutes, pending[Tier2FieldKey.COUNTDOWN_MINUTES]?.encodedValue) {
        mutableStateOf(pending[Tier2FieldKey.COUNTDOWN_MINUTES]?.encodedValue ?: active.countdownMinutes.toString())
    }
    var liveDeposits by remember(active.liveDepositsPerSession, pending[Tier2FieldKey.LIVE_DEPOSITS_PER_SESSION]?.encodedValue) {
        mutableStateOf(pending[Tier2FieldKey.LIVE_DEPOSITS_PER_SESSION]?.encodedValue ?: active.liveDepositsPerSession.toString())
    }
    var propFirmModeEnabled by remember(active.propFirmModeEnabled, pending[Tier2FieldKey.PROP_FIRM_MODE]?.encodedValue) {
        mutableStateOf(
            pending[Tier2FieldKey.PROP_FIRM_MODE]?.encodedValue?.equals("true", ignoreCase = true)
                ?: active.propFirmModeEnabled
        )
    }

    var londonStart by remember(active.londonStart, pendingT1?.londonStart) {
        mutableStateOf(pendingT1?.londonStart ?: active.londonStart)
    }
    var londonEnd by remember(active.londonEnd, pendingT1?.londonEnd) {
        mutableStateOf(pendingT1?.londonEnd ?: active.londonEnd)
    }
    var nyStart by remember(active.newYorkStart, pendingT1?.newYorkStart) {
        mutableStateOf(pendingT1?.newYorkStart ?: active.newYorkStart)
    }
    var nyEnd by remember(active.newYorkEnd, pendingT1?.newYorkEnd) {
        mutableStateOf(pendingT1?.newYorkEnd ?: active.newYorkEnd)
    }

    var lotFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var riskFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var timerFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var depositsFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var propModeFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var tier1Feedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    val scroll = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Rules Settings",
            color = TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Every setting is editable anytime — no unlock window, no confirm step. Press Save to start its pending timer; it applies automatically when due. Opening/entry rules live on the FOMO page.",
            color = TextSecondary,
            fontSize = 13.sp
        )

        Text(
            text = "TIER 2 — RISK & ACCOUNT RULES (NEXT LONDON $londonLabel SAST)",
            color = EmberAmber,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )

        SettingsRuleCard(
            title = "Lot Size Rule",
            activeValue = active.defaultLotSize?.toString() ?: "Not set",
            pendingItem = pending[Tier2FieldKey.DEFAULT_LOT_SIZE],
            trustedNowMs = state.lastTrustedEpochMs,
            feedback = lotFeedback,
            onCancel = { onCancelPendingTier2Setting(Tier2FieldKey.DEFAULT_LOT_SIZE) },
            onSave = {
                val t = defaultLotSize.trim()
                val v = if (t.isEmpty()) null else t.toDoubleOrNull()
                if (t.isNotEmpty() && (v == null || v <= 0.0)) {
                    lotFeedback = false to "Lot size must be greater than 0."
                } else {
                    onSaveTier2Setting(Tier2FieldKey.DEFAULT_LOT_SIZE, t) { ok, msg -> lotFeedback = ok to msg }
                }
            }
        ) {
            RuleField("Lot Size (blank = Not set)", defaultLotSize, { defaultLotSize = it }, KeyboardType.Decimal, true, Modifier.fillMaxWidth())
        }

        SettingsRuleCard(
            title = "Risk Amount / SL Warning Threshold ($)",
            activeValue = "$${String.format("%.2f", active.propRiskUsd)}",
            pendingItem = pending[Tier2FieldKey.PROP_RISK_USD],
            trustedNowMs = state.lastTrustedEpochMs,
            feedback = riskFeedback,
            onCancel = { onCancelPendingTier2Setting(Tier2FieldKey.PROP_RISK_USD) },
            onSave = {
                val v = propRisk.toDoubleOrNull()
                if (v == null || v < 1.0) {
                    riskFeedback = false to "Risk / SL threshold must be at least $1."
                } else {
                    onSaveTier2Setting(Tier2FieldKey.PROP_RISK_USD, v.toString()) { ok, msg -> riskFeedback = ok to msg }
                }
            }
        ) {
            RuleField("Risk / SL Threshold ($)", propRisk, { propRisk = it }, KeyboardType.Decimal, true, Modifier.fillMaxWidth())
        }

        SettingsRuleCard(
            title = "SL Warning Countdown Timer",
            activeValue = "${active.countdownMinutes} min",
            pendingItem = pending[Tier2FieldKey.COUNTDOWN_MINUTES],
            trustedNowMs = state.lastTrustedEpochMs,
            feedback = timerFeedback,
            onCancel = { onCancelPendingTier2Setting(Tier2FieldKey.COUNTDOWN_MINUTES) },
            onSave = {
                val v = countdownMins.toIntOrNull()
                if (v == null || v !in 1..60) {
                    timerFeedback = false to "SL timer must be between 1 and 60 minutes."
                } else {
                    onSaveTier2Setting(Tier2FieldKey.COUNTDOWN_MINUTES, v.toString()) { ok, msg -> timerFeedback = ok to msg }
                }
            }
        ) {
            RuleField("SL Timer (min, 1-60)", countdownMins, { countdownMins = it }, KeyboardType.Number, true, Modifier.fillMaxWidth())
        }

        SettingsRuleCard(
            title = "Live Deposits per Session",
            activeValue = active.liveDepositsPerSession.toString(),
            pendingItem = pending[Tier2FieldKey.LIVE_DEPOSITS_PER_SESSION],
            trustedNowMs = state.lastTrustedEpochMs,
            feedback = depositsFeedback,
            onCancel = { onCancelPendingTier2Setting(Tier2FieldKey.LIVE_DEPOSITS_PER_SESSION) },
            onSave = {
                val v = liveDeposits.toIntOrNull()
                if (v == null || v !in 1..10) {
                    depositsFeedback = false to "Live deposits must be between 1 and 10."
                } else {
                    onSaveTier2Setting(Tier2FieldKey.LIVE_DEPOSITS_PER_SESSION, v.toString()) { ok, msg -> depositsFeedback = ok to msg }
                }
            }
        ) {
            RuleField("Live Deposits / Session (1-10)", liveDeposits, { liveDeposits = it }, KeyboardType.Number, true, Modifier.fillMaxWidth())
        }

        SettingsRuleCard(
            title = "Prop Firm Mode",
            activeValue = if (active.propFirmModeEnabled) "ON" else "OFF",
            pendingItem = pending[Tier2FieldKey.PROP_FIRM_MODE],
            trustedNowMs = state.lastTrustedEpochMs,
            feedback = propModeFeedback,
            onCancel = { onCancelPendingTier2Setting(Tier2FieldKey.PROP_FIRM_MODE) },
            onSave = {
                onSaveTier2Setting(Tier2FieldKey.PROP_FIRM_MODE, propFirmModeEnabled.toString()) { ok, msg ->
                    propModeFeedback = ok to msg
                }
            }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    if (propFirmModeEnabled) "ON — Prompts Prop Firm or Live Account"
                    else "OFF — Sessions auto-lock to Live Account",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = propFirmModeEnabled,
                    onCheckedChange = { propFirmModeEnabled = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = FlameOrange)
                )
            }
        }

        // TIER 1: Session Times — ALWAYS EDITABLE, AUTO-APPLIES EXACTLY 24H AFTER SAVE
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, if (pendingT1 != null) EmberAmber else DangerRed.copy(alpha = 0.6f))
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "TIER 1 — SESSION TIMES (AUTO-APPLIES 24H AFTER SAVE)",
                    color = DangerRed,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Edit London/NY times anytime and press Save. The 24-hour countdown starts immediately and applies automatically when it reaches 00:00:00 — no unlock window, no confirm step.",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                Text(
                    text = "Active: London ${active.londonStart}-${active.londonEnd} | NY ${active.newYorkStart}-${active.newYorkEnd}",
                    color = SafeGreen,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
                if (pendingT1 != null) {
                    Text(
                        text = "Pending: London ${pendingT1.londonStart}-${pendingT1.londonEnd} | NY ${pendingT1.newYorkStart}-${pendingT1.newYorkEnd}",
                        color = EmberAmber,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = "Applies: ${pendingT1.appliesLabelSast} (${SessionClock.formatCountdown(pendingT1.remainingSeconds)} left)",
                        color = EmberAmber,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    OutlinedButton(
                        onClick = {
                            onCancelPendingSessionTimes()
                            tier1Feedback = true to "Pending Session Times cancelled — Active times kept."
                        },
                        modifier = Modifier.fillMaxWidth().height(38.dp),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, SafeGreen)
                    ) {
                        Text("CANCEL PENDING", color = SafeGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RuleField("London Start (HH:mm)", londonStart, { londonStart = it }, KeyboardType.Text, true, Modifier.weight(1f))
                    RuleField("London End (HH:mm)", londonEnd, { londonEnd = it }, KeyboardType.Text, true, Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RuleField("NY Start (HH:mm)", nyStart, { nyStart = it }, KeyboardType.Text, true, Modifier.weight(1f))
                    RuleField("NY End (HH:mm)", nyEnd, { nyEnd = it }, KeyboardType.Text, true, Modifier.weight(1f))
                }

                tier1Feedback?.let { (ok, msg) ->
                    Text(msg, color = if (ok) EmberAmber else DangerRed, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }

                Button(
                    onClick = {
                        if (!SessionClock.isValidTimeFormat(londonStart) || !SessionClock.isValidTimeFormat(londonEnd) ||
                            !SessionClock.isValidTimeFormat(nyStart) || !SessionClock.isValidTimeFormat(nyEnd)
                        ) {
                            tier1Feedback = false to "Times must use HH:mm format (e.g. 08:50, 11:00)."
                        } else {
                            onSaveSessionTimes(londonStart, londonEnd, nyStart, nyEnd) { ok, msg ->
                                tier1Feedback = ok to msg
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed)
                ) {
                    Text(
                        text = if (pendingT1 != null) "SAVE & RESTART 24H TIMER (TIER 1)" else "SAVE SESSION TIMES (APPLIES +24H)",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
private fun SettingsRuleCard(
    title: String,
    activeValue: String,
    pendingItem: PendingTier2Item?,
    trustedNowMs: Long,
    feedback: Pair<Boolean, String>?,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        border = BorderStroke(1.dp, if (pendingItem != null) EmberAmber.copy(alpha = 0.6f) else BorderSubtle)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(text = "Active: $activeValue", color = SafeGreen, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            if (pendingItem != null) {
                val remSec = if (trustedNowMs > 0L) {
                    ((pendingItem.appliesAtEpochMs - trustedNowMs).coerceAtLeast(0L) + 999L) / 1000L
                } else 0L
                Text(
                    text = "Pending: ${pendingItem.displayValue} | Applies: ${pendingItem.appliesLabelSast} (${SessionClock.formatCountdown(remSec)} left)",
                    color = EmberAmber,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.fillMaxWidth().height(38.dp),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, SafeGreen)
                ) {
                    Text("CANCEL PENDING", color = SafeGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            content()
            feedback?.let { (ok, msg) ->
                Text(text = msg, color = if (ok) EmberAmber else DangerRed, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
            Button(
                onClick = onSave,
                modifier = Modifier.fillMaxWidth().height(42.dp),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = FlameOrange)
            ) {
                Text(
                    text = if (pendingItem != null) "SAVE & RESTART PENDING TIMER" else "SAVE",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun RuleField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    keyboardType: KeyboardType,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        enabled = enabled,
        label = { Text(label, fontSize = 11.sp) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary,
            disabledTextColor = TextSecondary,
            focusedBorderColor = FlameOrange,
            unfocusedBorderColor = BorderSubtle,
            disabledBorderColor = BorderSubtle,
            focusedLabelColor = FlameOrange,
            unfocusedLabelColor = TextSecondary,
            disabledLabelColor = TextSecondary
        ),
        modifier = modifier
    )
}
