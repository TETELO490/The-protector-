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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theprotector.mt5.data.model.ProtectorUiState
import com.theprotector.mt5.data.model.RulesConfig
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
    onSavePendingRules: (RulesConfig) -> Unit
) {
    val seed = state.pendingRules ?: state.activeRules
    var propRisk by remember(seed) { mutableStateOf(String.format("%.0f", seed.propRiskUsd)) }
    var countdownMins by remember(seed) { mutableStateOf(seed.countdownMinutes.toString()) }
    var londonStart by remember(seed) { mutableStateOf(seed.londonStart) }
    var londonEnd by remember(seed) { mutableStateOf(seed.londonEnd) }
    var nyStart by remember(seed) { mutableStateOf(seed.newYorkStart) }
    var nyEnd by remember(seed) { mutableStateOf(seed.newYorkEnd) }
    var setupsPerSession by remember(seed) { mutableStateOf(seed.setupsPerSession.toString()) }
    var liveDeposits by remember(seed) { mutableStateOf(seed.liveDepositsPerSession.toString()) }

    var feedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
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
            text = "Today's rules are locked. Any change you save today shows \"Pending - Applies Tomorrow\" and only activates on the next SAST day.",
            color = TextSecondary,
            fontSize = 13.sp
        )

        // Read-only Today's active rules
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, BorderSubtle)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("ACTIVE TODAY (${state.currentSastDate}) — CANNOT CHANGE", color = SafeGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                InfoRow("Prop Risk Limit", "$${String.format("%.2f", state.activeRules.propRiskUsd)}")
                InfoRow("Countdown Minutes", "${state.activeRules.countdownMinutes} min")
                InfoRow("London (SAST)", "${state.activeRules.londonStart} – ${state.activeRules.londonEnd}")
                InfoRow("New York (SAST)", "${state.activeRules.newYorkStart} – ${state.activeRules.newYorkEnd}")
                InfoRow("Setups / Session", "${state.activeRules.setupsPerSession}")
                InfoRow("Live Deposits / Session", "${state.activeRules.liveDepositsPerSession}")
            }
        }

        // Pending banner if already queued
        if (state.pendingRules != null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                colors = CardDefaults.cardColors(containerColor = EmberAmber.copy(alpha = 0.14f)),
                border = BorderStroke(1.dp, EmberAmber.copy(alpha = 0.6f))
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "Pending - Applies Tomorrow (${state.pendingRules.effectiveDateSast} SAST)",
                        color = EmberAmber,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Text(
                        text = "Risk $${String.format("%.0f", state.pendingRules.propRiskUsd)} • ${state.pendingRules.countdownMinutes}m timer • London ${state.pendingRules.londonStart}-${state.pendingRules.londonEnd} • NY ${state.pendingRules.newYorkStart}-${state.pendingRules.newYorkEnd}",
                        color = TextPrimary,
                        fontSize = 12.sp
                    )
                }
            }
        }

        // Editor for Tomorrow
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, BorderSubtle)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("EDIT FOR TOMORROW (PENDING)", color = EmberAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RuleField(
                        label = "Prop Risk ($)",
                        value = propRisk,
                        onChange = { propRisk = it },
                        keyboardType = KeyboardType.Decimal,
                        modifier = Modifier.weight(1f)
                    )
                    RuleField(
                        label = "Countdown (min)",
                        value = countdownMins,
                        onChange = { countdownMins = it },
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RuleField(
                        label = "London Start (HH:mm)",
                        value = londonStart,
                        onChange = { londonStart = it },
                        keyboardType = KeyboardType.Text,
                        modifier = Modifier.weight(1f)
                    )
                    RuleField(
                        label = "London End (HH:mm)",
                        value = londonEnd,
                        onChange = { londonEnd = it },
                        keyboardType = KeyboardType.Text,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RuleField(
                        label = "NY Start (HH:mm)",
                        value = nyStart,
                        onChange = { nyStart = it },
                        keyboardType = KeyboardType.Text,
                        modifier = Modifier.weight(1f)
                    )
                    RuleField(
                        label = "NY End (HH:mm)",
                        value = nyEnd,
                        onChange = { nyEnd = it },
                        keyboardType = KeyboardType.Text,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RuleField(
                        label = "Setups / Session",
                        value = setupsPerSession,
                        onChange = { setupsPerSession = it },
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1f)
                    )
                    RuleField(
                        label = "Live Deposits / Sess.",
                        value = liveDeposits,
                        onChange = { liveDeposits = it },
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1f)
                    )
                }

                feedback?.let { (ok, msg) ->
                    Text(
                        text = msg,
                        color = if (ok) EmberAmber else DangerRed,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                Button(
                    onClick = {
                        val risk = propRisk.toDoubleOrNull()
                        val mins = countdownMins.toIntOrNull()
                        val setups = setupsPerSession.toIntOrNull()
                        val deposits = liveDeposits.toIntOrNull()

                        when {
                            risk == null || risk < 1.0 -> feedback = false to "Prop risk must be at least $1."
                            mins == null || mins !in 1..60 -> feedback = false to "Countdown minutes must be between 1 and 60."
                            setups == null || setups !in 1..10 -> feedback = false to "Setups per session must be between 1 and 10."
                            deposits == null || deposits !in 1..10 -> feedback = false to "Live deposits must be between 1 and 10."
                            !SessionClock.isValidTimeFormat(londonStart) || !SessionClock.isValidTimeFormat(londonEnd) ||
                                !SessionClock.isValidTimeFormat(nyStart) || !SessionClock.isValidTimeFormat(nyEnd) ->
                                feedback = false to "Times must use HH:mm format (e.g. 08:50, 11:00)."
                            else -> {
                                onSavePendingRules(
                                    RulesConfig(
                                        propRiskUsd = risk,
                                        countdownMinutes = mins,
                                        londonStart = londonStart.trim(),
                                        londonEnd = londonEnd.trim(),
                                        newYorkStart = nyStart.trim(),
                                        newYorkEnd = nyEnd.trim(),
                                        setupsPerSession = setups,
                                        liveDepositsPerSession = deposits
                                    )
                                )
                                feedback = true to "Pending - Applies Tomorrow"
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FlameOrange)
                ) {
                    Text(
                        text = "SAVE PENDING RULES FOR TOMORROW",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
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
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, fontSize = 11.sp) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary,
            focusedBorderColor = FlameOrange,
            unfocusedBorderColor = BorderSubtle,
            focusedLabelColor = FlameOrange,
            unfocusedLabelColor = TextSecondary
        ),
        modifier = modifier
    )
}
