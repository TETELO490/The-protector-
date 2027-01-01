package com.theprotector.mt5.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material3.Surface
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
import com.theprotector.mt5.data.model.AppLockMethod
import com.theprotector.mt5.data.model.PendingTier2Item
import com.theprotector.mt5.data.model.ProtectorUiState
import com.theprotector.mt5.data.model.SessionType
import com.theprotector.mt5.data.model.Tier2FieldKey
import com.theprotector.mt5.domain.SessionClock
import com.theprotector.mt5.security.AppLockCrypto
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
    onCancelPendingSessionTimes: () -> Unit,
    onSetAppLockPin: (String, (Boolean, String) -> Unit) -> Unit = { _, _ -> },
    onSetAppLockPattern: (List<Int>, (Boolean, String) -> Unit) -> Unit = { _, _ -> },
    onSetAppLockMethod: (AppLockMethod, (Boolean, String) -> Unit) -> Unit = { _, _ -> },
    onSetAppLockEnabled: (Boolean, (Boolean, String) -> Unit) -> Unit = { _, _ -> },
    onSetAppLockMt5Enabled: (Boolean, (Boolean, String) -> Unit) -> Unit = { _, _ -> },
    onVerifyCurrentPin: (String) -> Pair<Boolean, String> = { false to "Not available" },
    onVerifyCurrentPattern: (List<Int>) -> Pair<Boolean, String> = { false to "Not available" },
    onSetMultiAccountModeEnabled: (Boolean, (Boolean, String) -> Unit) -> Unit = { _, _ -> },
    onAddRegisteredAccount: (String, String, Double?, (Boolean, String) -> Unit) -> Unit = { _, _, _, _ -> },
    onUpdateRegisteredAccountRisk: (String, Double?, (Boolean, String) -> Unit) -> Unit = { _, _, _ -> },
    onRemoveRegisteredAccount: (String, (Boolean, String) -> Unit) -> Unit = { _, _ -> }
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
                val v = propRisk.trim().replace(',', '.').toDoubleOrNull()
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

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, BorderSubtle)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Live Deposits per Session",
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Active: 1 (Fixed)",
                    color = EmberAmber,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Live accounts are strictly limited to 1 deposit per session. A 2nd deposit or top-up in the same session locks MetaTrader until the next session.",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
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

        MultiAccountSettingsCard(
            state = state,
            onSetMultiAccountModeEnabled = onSetMultiAccountModeEnabled,
            onAddRegisteredAccount = onAddRegisteredAccount,
            onUpdateRegisteredAccountRisk = onUpdateRegisteredAccountRisk,
            onRemoveRegisteredAccount = onRemoveRegisteredAccount
        )

        Spacer(modifier = Modifier.height(6.dp))

        AppLockSettingsCard(
            state = state,
            onSetAppLockPin = onSetAppLockPin,
            onSetAppLockPattern = onSetAppLockPattern,
            onSetAppLockMethod = onSetAppLockMethod,
            onSetAppLockEnabled = onSetAppLockEnabled,
            onSetAppLockMt5Enabled = onSetAppLockMt5Enabled,
            onVerifyCurrentPin = onVerifyCurrentPin,
            onVerifyCurrentPattern = onVerifyCurrentPattern
        )

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun MultiAccountSettingsCard(
    state: ProtectorUiState,
    onSetMultiAccountModeEnabled: (Boolean, (Boolean, String) -> Unit) -> Unit,
    onAddRegisteredAccount: (String, String, Double?, (Boolean, String) -> Unit) -> Unit,
    onUpdateRegisteredAccountRisk: (String, Double?, (Boolean, String) -> Unit) -> Unit,
    onRemoveRegisteredAccount: (String, (Boolean, String) -> Unit) -> Unit
) {
    val anyLocked = state.registeredAccounts.any { it.lockedThisSession }
    val sessionActive = state.currentSession != SessionType.CLOSED
    val canEdit = !sessionActive && !anyLocked && state.mt5Snapshot.detectedPositionCount.let { it == null || it == 0 }
    val defaultRisk = state.activeRules.propRiskUsd

    var accountNumDraft by remember { mutableStateOf("") }
    var accountLabelDraft by remember { mutableStateOf("") }
    var accountRiskDraft by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        border = BorderStroke(1.dp, if (state.multiAccountModeEnabled) SafeGreen.copy(alpha = 0.55f) else BorderSubtle)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Multi-Account Mode",
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (state.multiAccountModeEnabled) {
                            "ON — ${state.registeredAccounts.size} accounts | Per-account risk & locks"
                        } else {
                            "OFF — Standard single-account locking"
                        },
                        color = if (state.multiAccountModeEnabled) SafeGreen else TextSecondary,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = state.multiAccountModeEnabled,
                    enabled = canEdit,
                    onCheckedChange = { enabled ->
                        onSetMultiAccountModeEnabled(enabled) { ok, msg -> feedback = ok to msg }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = SafeGreen
                    )
                )
            }

            Text(
                text = "When ON, MT5 requires tapping ☰ to verify the active account number before trading. Each account has its own risk per setup ($); blank uses the default ($${String.format("%.2f", defaultRisk)}). As soon as that account hits its risk limit, trading on that account is immediately blocked for the session. Full MT5 block triggers only when all registered accounts are locked.",
                color = TextSecondary,
                fontSize = 11.sp
            )

            if (!canEdit) {
                Text(
                    text = when {
                        sessionActive -> "Editing locked while ${state.currentSession.label} session is active."
                        anyLocked -> "Editing locked while an account is locked for this session."
                        else -> "Close open trades before changing Multi-Account settings."
                    },
                    color = EmberAmber,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (state.registeredAccounts.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.registeredAccounts.forEach { acc ->
                        val isVerified = state.verifiedAccountNumber == acc.accountNumber
                        var riskEditText by remember(acc.accountNumber, acc.riskPerSetupUsd) {
                            mutableStateOf(
                                acc.riskPerSetupUsd?.let { String.format("%.2f", it).removeSuffix(".00") }.orEmpty()
                            )
                        }
                        val activeRiskLabel = acc.riskPerSetupUsd?.let {
                            "$${String.format("%.2f", it)} / setup"
                        } ?: "Default ($${String.format("%.2f", defaultRisk)})"

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF0C0E12), RoundedCornerShape(8.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = acc.accountNumber + if (isVerified) "  • VERIFIED" else "",
                                        color = if (acc.lockedThisSession) DangerRed else TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace
                                    )
                                    if (acc.label.isNotBlank()) {
                                        Text(acc.label, color = TextSecondary, fontSize = 10.sp)
                                    }
                                    Text(
                                        text = "Risk per setup: $activeRiskLabel",
                                        color = EmberAmber,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                    if (acc.lockedThisSession && acc.lockReason.isNotBlank()) {
                                        Text(acc.lockReason, color = DangerRed, fontSize = 10.sp)
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (acc.lockedThisSession) DangerRed.copy(alpha = 0.2f) else SafeGreen.copy(alpha = 0.2f)
                                    ) {
                                        Text(
                                            text = if (acc.lockedThisSession) "LOCKED" else "ACTIVE",
                                            color = if (acc.lockedThisSession) DangerRed else SafeGreen,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                    if (canEdit) {
                                        OutlinedButton(
                                            onClick = {
                                                onRemoveRegisteredAccount(acc.accountNumber) { ok, msg -> feedback = ok to msg }
                                            },
                                            shape = RoundedCornerShape(6.dp),
                                            border = BorderStroke(1.dp, BorderSubtle),
                                            modifier = Modifier.height(30.dp)
                                        ) {
                                            Text("Remove", color = TextSecondary, fontSize = 10.sp)
                                        }
                                    }
                                }
                            }

                            if (canEdit) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RuleField(
                                        label = "Risk / Setup ($)",
                                        value = riskEditText,
                                        onChange = { riskEditText = it },
                                        keyboardType = KeyboardType.Decimal,
                                        enabled = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(
                                        onClick = {
                                            val t = riskEditText.trim().replace(',', '.')
                                            val parsed = if (t.isEmpty()) null else t.toDoubleOrNull()
                                            if (t.isNotEmpty() && (parsed == null || parsed < 1.0)) {
                                                feedback = false to "Risk per setup for ${acc.accountNumber} must be at least $1."
                                            } else {
                                                onUpdateRegisteredAccountRisk(acc.accountNumber, parsed) { ok, msg ->
                                                    feedback = ok to msg
                                                }
                                            }
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = FlameOrange),
                                        modifier = Modifier.height(48.dp)
                                    ) {
                                        Text("SAVE RISK", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = "No accounts registered yet. Add at least 2 full account numbers (e.g. 1049856080).",
                    color = EmberAmber,
                    fontSize = 11.sp
                )
            }

            if (canEdit) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RuleField(
                        label = "Account Number",
                        value = accountNumDraft,
                        onChange = { accountNumDraft = it.filter { ch -> ch.isDigit() }.take(12) },
                        keyboardType = KeyboardType.Number,
                        enabled = canEdit,
                        modifier = Modifier.weight(1.25f)
                    )
                    RuleField(
                        label = "Label (optional)",
                        value = accountLabelDraft,
                        onChange = { accountLabelDraft = it.take(24) },
                        keyboardType = KeyboardType.Text,
                        enabled = canEdit,
                        modifier = Modifier.weight(1f)
                    )
                }
                RuleField(
                    label = "Risk / Setup ($) — blank = default ($${String.format("%.2f", defaultRisk)})",
                    value = accountRiskDraft,
                    onChange = { accountRiskDraft = it },
                    keyboardType = KeyboardType.Decimal,
                    enabled = canEdit,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        val t = accountRiskDraft.trim().replace(',', '.')
                        val parsedRisk = if (t.isEmpty()) null else t.toDoubleOrNull()
                        if (t.isNotEmpty() && (parsedRisk == null || parsedRisk < 1.0)) {
                            feedback = false to "Risk per setup must be at least $1 (or leave blank for default)."
                        } else {
                            onAddRegisteredAccount(accountNumDraft, accountLabelDraft, parsedRisk) { ok, msg ->
                                feedback = ok to msg
                                if (ok) {
                                    accountNumDraft = ""
                                    accountLabelDraft = ""
                                    accountRiskDraft = ""
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(42.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FlameOrange)
                ) {
                    Text("REGISTER ACCOUNT", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            feedback?.let { (ok, msg) ->
                Text(
                    text = msg,
                    color = if (ok) SafeGreen else DangerRed,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun AppLockSettingsCard(
    state: ProtectorUiState,
    onSetAppLockPin: (String, (Boolean, String) -> Unit) -> Unit,
    onSetAppLockPattern: (List<Int>, (Boolean, String) -> Unit) -> Unit,
    onSetAppLockMethod: (AppLockMethod, (Boolean, String) -> Unit) -> Unit,
    onSetAppLockEnabled: (Boolean, (Boolean, String) -> Unit) -> Unit,
    onSetAppLockMt5Enabled: (Boolean, (Boolean, String) -> Unit) -> Unit,
    onVerifyCurrentPin: (String) -> Pair<Boolean, String>,
    onVerifyCurrentPattern: (List<Int>) -> Pair<Boolean, String>
) {
    val appLock = state.appLock
    var pinDraft by remember { mutableStateOf("") }
    var pinConfirm by remember { mutableStateOf("") }
    var pinSetupStep by remember { mutableStateOf(0) } // 0=hidden, 1=enter, 2=confirm
    var patternDraft by remember { mutableStateOf<List<Int>>(emptyList()) }
    var patternSetupStep by remember { mutableStateOf(0) } // 0=hidden, 1=draw, 2=confirm
    var lockFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    var confirmDisableMode by remember { mutableStateOf<String?>(null) } // "PIN" | "PATTERN" | null
    var disablePinInput by remember { mutableStateOf("") }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        border = BorderStroke(1.dp, if (appLock.enabled) SafeGreen.copy(alpha = 0.55f) else BorderSubtle)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "App & MT5/MT4 Lock (PIN & Pattern)",
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Status: ${if (appLock.enabled) "ON (${appLock.method.label})" else "OFF"}  |  PIN: ${if (appLock.hasPin) "Set" else "Not set"}  |  Pattern: ${if (appLock.hasPattern) "Set" else "Not set"}",
                color = if (appLock.enabled) SafeGreen else TextSecondary,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = "Protects The Protector app and MetaTrader 5 / MetaTrader 4 with your PIN and Pattern. Unlocking grants access only — active session, drawdown, deposit, and 24h Guard locks still stay enforced.",
                color = TextSecondary,
                fontSize = 11.sp
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Enable App Lock", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Switch(
                    checked = appLock.enabled,
                    onCheckedChange = { turnOn ->
                        if (turnOn) {
                            onSetAppLockEnabled(true) { ok, msg -> lockFeedback = ok to msg }
                        } else if (appLock.hasPin || appLock.hasPattern) {
                            confirmDisableMode = if (appLock.hasPin) "PIN" else "PATTERN"
                            disablePinInput = ""
                            lockFeedback = true to "Verify your current ${if (appLock.hasPin) "PIN" else "Pattern"} to turn OFF App Lock."
                        } else {
                            onSetAppLockEnabled(false) { ok, msg -> lockFeedback = ok to msg }
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = SafeGreen
                    )
                )
            }

            if (confirmDisableMode != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF1F1616), RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (confirmDisableMode == "PIN") "Enter current PIN to disable App Lock" else "Draw current Pattern to disable App Lock",
                        color = DangerRed,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (confirmDisableMode == "PIN") {
                        RuleField("Current PIN", disablePinInput, { disablePinInput = it.filter { ch -> ch in '0'..'9' }.take(6) }, KeyboardType.NumberPassword, true, Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val (ok, msg) = onVerifyCurrentPin(disablePinInput)
                                    if (ok) {
                                        confirmDisableMode = null
                                        disablePinInput = ""
                                        onSetAppLockEnabled(false) { sOk, sMsg -> lockFeedback = sOk to sMsg }
                                    } else {
                                        lockFeedback = false to msg
                                    }
                                },
                                modifier = Modifier.weight(1f).height(38.dp),
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = DangerRed)
                            ) { Text("CONFIRM OFF", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                            OutlinedButton(
                                onClick = { confirmDisableMode = null; disablePinInput = "" },
                                modifier = Modifier.weight(1f).height(38.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) { Text("CANCEL", color = TextSecondary, fontSize = 11.sp) }
                        }
                    } else {
                        PatternLockPad(onPatternCompleted = { dots ->
                            val (ok, msg) = onVerifyCurrentPattern(dots)
                            if (ok) {
                                confirmDisableMode = null
                                onSetAppLockEnabled(false) { sOk, sMsg -> lockFeedback = sOk to sMsg }
                            } else {
                                lockFeedback = false to msg
                            }
                        })
                        OutlinedButton(
                            onClick = { confirmDisableMode = null },
                            modifier = Modifier.fillMaxWidth().height(36.dp),
                            shape = RoundedCornerShape(8.dp)
                        ) { Text("CANCEL", color = TextSecondary, fontSize = 11.sp) }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Require Lock on MT5 & MT4", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Switch(
                    checked = appLock.lockMt5Enabled,
                    onCheckedChange = { checked ->
                        onSetAppLockMt5Enabled(checked) { ok, msg -> lockFeedback = ok to msg }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = FlameOrange
                    )
                )
            }

            Text("Unlock Requirement", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AppLockMethod.entries.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { method ->
                            val selected = appLock.method == method
                            OutlinedButton(
                                onClick = {
                                    onSetAppLockMethod(method) { ok, msg -> lockFeedback = ok to msg }
                                },
                                modifier = Modifier.weight(1f).height(38.dp),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (selected) FlameOrange else BorderSubtle)
                            ) {
                                Text(
                                    text = method.label,
                                    color = if (selected) FlameOrange else TextSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        patternSetupStep = 0
                        pinSetupStep = 1
                        pinDraft = ""
                        pinConfirm = ""
                        lockFeedback = null
                    },
                    modifier = Modifier.weight(1f).height(40.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FlameOrange)
                ) {
                    Text(if (appLock.hasPin) "CHANGE PIN" else "SET PIN", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = {
                        pinSetupStep = 0
                        patternSetupStep = 1
                        patternDraft = emptyList()
                        lockFeedback = null
                    },
                    modifier = Modifier.weight(1f).height(40.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FlameOrange)
                ) {
                    Text(if (appLock.hasPattern) "CHANGE PATTERN" else "SET PATTERN", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            if (pinSetupStep > 0) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0C0E12), RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (pinSetupStep == 1) "Enter new PIN (4–6 digits)" else "Confirm new PIN",
                        color = EmberAmber,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    PinKeypadPad(
                        pin = if (pinSetupStep == 1) pinDraft else pinConfirm,
                        submitLabel = if (pinSetupStep == 1) "NEXT" else "SAVE PIN",
                        onPinChange = { next ->
                            if (pinSetupStep == 1) pinDraft = next else pinConfirm = next
                        },
                        onSubmit = {
                            if (pinSetupStep == 1) {
                                if (!AppLockCrypto.isValidPin(pinDraft)) {
                                    lockFeedback = false to "PIN must be 4 to 6 digits."
                                } else {
                                    pinSetupStep = 2
                                    pinConfirm = ""
                                }
                            } else {
                                if (pinDraft != pinConfirm) {
                                    lockFeedback = false to "PINs do not match. Try again."
                                    pinConfirm = ""
                                } else {
                                    val chosen = pinDraft
                                    pinSetupStep = 0
                                    pinDraft = ""
                                    pinConfirm = ""
                                    onSetAppLockPin(chosen) { ok, msg -> lockFeedback = ok to msg }
                                }
                            }
                        }
                    )
                    OutlinedButton(
                        onClick = { pinSetupStep = 0; pinDraft = ""; pinConfirm = "" },
                        modifier = Modifier.fillMaxWidth().height(36.dp),
                        shape = RoundedCornerShape(8.dp)
                    ) { Text("CANCEL", color = TextSecondary, fontSize = 11.sp) }
                }
            }

            if (patternSetupStep > 0) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0C0E12), RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (patternSetupStep == 1) "Draw new Pattern (at least 4 dots)" else "Draw Pattern again to confirm",
                        color = EmberAmber,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    PatternLockPad(onPatternCompleted = { dots ->
                        if (patternSetupStep == 1) {
                            if (!AppLockCrypto.isValidPattern(dots)) {
                                lockFeedback = false to "Pattern must connect at least 4 dots."
                            } else {
                                patternDraft = dots
                                patternSetupStep = 2
                                lockFeedback = true to "Pattern captured. Draw again to confirm."
                            }
                        } else {
                            if (dots != patternDraft) {
                                lockFeedback = false to "Patterns do not match. Draw again."
                            } else {
                                patternSetupStep = 0
                                patternDraft = emptyList()
                                onSetAppLockPattern(dots) { ok, msg -> lockFeedback = ok to msg }
                            }
                        }
                    })
                    OutlinedButton(
                        onClick = { patternSetupStep = 0; patternDraft = emptyList() },
                        modifier = Modifier.fillMaxWidth().height(36.dp),
                        shape = RoundedCornerShape(8.dp)
                    ) { Text("CANCEL", color = TextSecondary, fontSize = 11.sp) }
                }
            }

            lockFeedback?.let { (ok, msg) ->
                Text(
                    text = msg,
                    color = if (ok) SafeGreen else DangerRed,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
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
