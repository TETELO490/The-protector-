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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
fun FomoScreen(
    state: ProtectorUiState,
    onSetFomoProtection: (Boolean, (Boolean, String) -> Unit) -> Unit,
    onCancelPendingFomoOff: () -> Unit,
    onSaveTier2Setting: (Tier2FieldKey, String, (Boolean, String) -> Unit) -> Unit,
    onCancelPendingTier2Setting: (Tier2FieldKey) -> Unit
) {
    val active = state.activeRules
    val pending = state.pendingTier2Items
    val londonLabel = active.londonStart.ifBlank { "08:50" }

    var ratioFirst by remember(active.ratioFirstPct, pending[Tier2FieldKey.RATIO]?.encodedValue) {
        mutableStateOf(pending[Tier2FieldKey.RATIO]?.encodedValue ?: active.ratioFirstPct.toString())
    }
    var openingPrice by remember(active.openingPrice, pending[Tier2FieldKey.OPENING_PRICE]?.encodedValue) {
        mutableStateOf(pending[Tier2FieldKey.OPENING_PRICE]?.encodedValue ?: active.openingPrice?.toString().orEmpty())
    }
    var riskDistance by remember(active.riskDistance, pending[Tier2FieldKey.RISK_DISTANCE]?.encodedValue) {
        mutableStateOf(pending[Tier2FieldKey.RISK_DISTANCE]?.encodedValue ?: active.riskDistance?.toString().orEmpty())
    }
    var setupsPerSession by remember(active.setupsPerSession, pending[Tier2FieldKey.SETUPS_PER_SESSION]?.encodedValue) {
        mutableStateOf(pending[Tier2FieldKey.SETUPS_PER_SESSION]?.encodedValue ?: active.setupsPerSession.toString())
    }

    var toggleFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var ratioFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var openingFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var distFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var setupsFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    val parsedRatioFirst = ratioFirst.toIntOrNull()?.coerceIn(0, 100) ?: active.ratioFirstPct
    val derivedRatioSecond = 100 - parsedRatioFirst

    val statusColor = when {
        state.fomoPendingOff -> EmberAmber
        state.fomoProtectionEnabled -> SafeGreen
        else -> TextSecondary
    }
    val toggleCardBorder = when {
        state.fomoPendingOff -> EmberAmber.copy(alpha = 0.65f)
        state.fomoProtectionEnabled -> SafeGreen.copy(alpha = 0.55f)
        else -> BorderSubtle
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
            text = "FOMO (Fear Of Missing Out)",
            color = TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Edit any entry rule anytime and press Save. Turning FOMO ON applies immediately. Turning OFF and all entry rule edits are Tier 2 and apply automatically at the next London start ($londonLabel SAST) — no confirmation step, never at NY, never mid-session.",
            color = TextSecondary,
            fontSize = 13.sp
        )

        // Big FOMO Protection Toggle Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, toggleCardBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("FOMO PROTECTION", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "Active: ${if (state.fomoProtectionEnabled) "ON" else "OFF"}",
                    color = statusColor,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                if (state.fomoPendingOff) {
                    Text(
                        text = "Active: ON | Pending: OFF | Applies: ${state.fomoPendingOffLabelSast} (${SessionClock.formatCountdown(state.fomoPendingRemainingSeconds)} left)",
                        color = EmberAmber,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = "Applies automatically at next London start. All FOMO entry rules stay fully enforced until then.",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                } else {
                    Text(
                        text = if (state.fomoProtectionEnabled) {
                            "All FOMO entry location rules are fully enforced."
                        } else {
                            "Default is OFF. Turn ON anytime to re-enable immediately."
                        },
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }

                Button(
                    onClick = {
                        if (!state.fomoProtectionEnabled) {
                            onSetFomoProtection(true) { ok, msg -> toggleFeedback = ok to msg }
                        } else {
                            onSetFomoProtection(false) { ok, msg -> toggleFeedback = ok to msg }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (!state.fomoProtectionEnabled) SafeGreen else DangerRed
                    )
                ) {
                    Text(
                        text = when {
                            !state.fomoProtectionEnabled -> "TURN FOMO ON (NOW)"
                            state.fomoPendingOff -> "RESTART PENDING OFF"
                            else -> "SAVE FOMO OFF (NEXT LONDON)"
                        },
                        color = if (!state.fomoProtectionEnabled) Color.Black else Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }

                if (state.fomoPendingOff) {
                    OutlinedButton(
                        onClick = {
                            onCancelPendingFomoOff()
                            toggleFeedback = true to "Pending OFF cancelled — Active stays ON."
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, SafeGreen)
                    ) {
                        Text("CANCEL PENDING", color = SafeGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }

                toggleFeedback?.let { (ok, msg) ->
                    Text(
                        text = msg,
                        color = if (ok) EmberAmber else DangerRed,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Individual Entry Rule Cards (per-setting Save / Restart / Cancel Pending)
        FomoRuleCard(
            title = "Ratio (Split)",
            activeValue = "${active.ratioFirstPct}/${active.ratioSecondPct}",
            pendingItem = pending[Tier2FieldKey.RATIO],
            trustedNowMs = state.lastTrustedEpochMs,
            feedback = ratioFeedback,
            onCancel = { onCancelPendingTier2Setting(Tier2FieldKey.RATIO) },
            onSave = {
                val rFirst = ratioFirst.toIntOrNull()
                if (rFirst == null || rFirst !in 0..100) {
                    ratioFeedback = false to "Ratio first % must be between 0 and 100."
                } else {
                    onSaveTier2Setting(Tier2FieldKey.RATIO, rFirst.toString()) { ok, msg ->
                        ratioFeedback = ok to msg
                    }
                }
            }
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FomoRuleField(
                    label = "Ratio First % (0-100)",
                    value = ratioFirst,
                    onChange = { ratioFirst = it },
                    keyboardType = KeyboardType.Number,
                    enabled = true,
                    modifier = Modifier.weight(1f)
                )
                FomoRuleField(
                    label = "Ratio Second % (auto)",
                    value = derivedRatioSecond.toString(),
                    onChange = {},
                    keyboardType = KeyboardType.Number,
                    enabled = false,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        FomoRuleCard(
            title = "Opening Price",
            activeValue = active.openingPrice?.toString() ?: "Not set",
            pendingItem = pending[Tier2FieldKey.OPENING_PRICE],
            trustedNowMs = state.lastTrustedEpochMs,
            feedback = openingFeedback,
            onCancel = { onCancelPendingTier2Setting(Tier2FieldKey.OPENING_PRICE) },
            onSave = {
                val t = openingPrice.trim()
                val v = if (t.isEmpty()) null else t.toDoubleOrNull()
                if (t.isNotEmpty() && (v == null || v < 0.0)) {
                    openingFeedback = false to "Opening price must be 0 or greater."
                } else {
                    onSaveTier2Setting(Tier2FieldKey.OPENING_PRICE, t) { ok, msg ->
                        openingFeedback = ok to msg
                    }
                }
            }
        ) {
            FomoRuleField(
                label = "Opening Price (blank = Not set)",
                value = openingPrice,
                onChange = { openingPrice = it },
                keyboardType = KeyboardType.Decimal,
                enabled = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        FomoRuleCard(
            title = "Entry Zone Distance (from Opening Price)",
            activeValue = active.riskDistance?.toString() ?: "Not set",
            pendingItem = pending[Tier2FieldKey.RISK_DISTANCE],
            trustedNowMs = state.lastTrustedEpochMs,
            feedback = distFeedback,
            onCancel = { onCancelPendingTier2Setting(Tier2FieldKey.RISK_DISTANCE) },
            onSave = {
                val t = riskDistance.trim()
                val v = if (t.isEmpty()) null else t.toDoubleOrNull()
                if (t.isNotEmpty() && (v == null || v < 0.0)) {
                    distFeedback = false to "Entry zone distance must be 0 or greater."
                } else {
                    onSaveTier2Setting(Tier2FieldKey.RISK_DISTANCE, t) { ok, msg ->
                        distFeedback = ok to msg
                    }
                }
            }
        ) {
            FomoRuleField(
                label = "Entry Zone Distance (blank = Not set)",
                value = riskDistance,
                onChange = { riskDistance = it },
                keyboardType = KeyboardType.Decimal,
                enabled = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        FomoRuleCard(
            title = "Max Trades / Setups per Session",
            activeValue = active.setupsPerSession.toString(),
            pendingItem = pending[Tier2FieldKey.SETUPS_PER_SESSION],
            trustedNowMs = state.lastTrustedEpochMs,
            feedback = setupsFeedback,
            onCancel = { onCancelPendingTier2Setting(Tier2FieldKey.SETUPS_PER_SESSION) },
            onSave = {
                val s = setupsPerSession.toIntOrNull()
                if (s == null || s !in 1..10) {
                    setupsFeedback = false to "Max trades per session must be between 1 and 10."
                } else {
                    onSaveTier2Setting(Tier2FieldKey.SETUPS_PER_SESSION, s.toString()) { ok, msg ->
                        setupsFeedback = ok to msg
                    }
                }
            }
        ) {
            FomoRuleField(
                label = "Max Trades / Setups (1-10)",
                value = setupsPerSession,
                onChange = { setupsPerSession = it },
                keyboardType = KeyboardType.Number,
                enabled = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
private fun FomoRuleCard(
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
private fun FomoRuleField(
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
