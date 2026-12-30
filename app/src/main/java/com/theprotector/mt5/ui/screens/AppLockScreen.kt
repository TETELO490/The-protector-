package com.theprotector.mt5.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theprotector.mt5.R
import com.theprotector.mt5.data.model.AppLockMethod
import com.theprotector.mt5.data.model.AppLockState
import com.theprotector.mt5.security.AppLockCrypto
import com.theprotector.mt5.ui.theme.BorderSubtle
import com.theprotector.mt5.ui.theme.DangerRed
import com.theprotector.mt5.ui.theme.EmberAmber
import com.theprotector.mt5.ui.theme.FlameOrange
import com.theprotector.mt5.ui.theme.SafeGreen
import com.theprotector.mt5.ui.theme.SurfaceCard
import com.theprotector.mt5.ui.theme.TextPrimary
import com.theprotector.mt5.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlin.math.hypot

@Composable
fun AppLockScreen(
    appLock: AppLockState,
    title: String = "Unlock The Protector",
    onVerifyPin: (String) -> Pair<Boolean, String>,
    onVerifyPattern: (List<Int>) -> Pair<Boolean, String>,
    getLockoutRemainingSec: () -> Long,
    onUnlocked: () -> Unit
) {
    val effectiveMethod = when {
        appLock.method == AppLockMethod.BOTH && appLock.hasPin && appLock.hasPattern -> AppLockMethod.BOTH
        appLock.method == AppLockMethod.EITHER && appLock.hasPin && appLock.hasPattern -> AppLockMethod.EITHER
        appLock.method == AppLockMethod.PIN_ONLY && appLock.hasPin -> AppLockMethod.PIN_ONLY
        appLock.method == AppLockMethod.PATTERN_ONLY && appLock.hasPattern -> AppLockMethod.PATTERN_ONLY
        appLock.hasPin -> AppLockMethod.PIN_ONLY
        else -> AppLockMethod.PATTERN_ONLY
    }

    var pinPassed by remember(effectiveMethod) { mutableStateOf(false) }
    var activeTab by remember(effectiveMethod) {
        mutableStateOf(
            if (effectiveMethod == AppLockMethod.PATTERN_ONLY) "PATTERN" else "PIN"
        )
    }
    var enteredPin by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var lockoutSec by remember { mutableStateOf(getLockoutRemainingSec()) }

    LaunchedEffect(lockoutSec) {
        if (lockoutSec > 0L) {
            delay(1000L)
            lockoutSec = getLockoutRemainingSec()
        }
    }

    val showingMode = when (effectiveMethod) {
        AppLockMethod.BOTH -> if (!pinPassed) "PIN" else "PATTERN"
        AppLockMethod.PIN_ONLY -> "PIN"
        AppLockMethod.PATTERN_ONLY -> "PATTERN"
        AppLockMethod.EITHER -> activeTab
    }

    val subtitle = when (effectiveMethod) {
        AppLockMethod.BOTH -> if (!pinPassed) "Step 1 of 2 — Enter your PIN" else "Step 2 of 2 — Draw your Pattern"
        AppLockMethod.EITHER -> "Enter your PIN or draw your Pattern"
        AppLockMethod.PIN_ONLY -> "Enter your PIN to continue"
        AppLockMethod.PATTERN_ONLY -> "Draw your Pattern to continue"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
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
                        colors = listOf(Color(0xCC050608), Color(0x99050608), Color(0xE6050608))
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard.copy(alpha = 0.94f)),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = title,
                        color = TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = subtitle,
                        color = if (effectiveMethod == AppLockMethod.BOTH && pinPassed) SafeGreen else TextSecondary,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )

                    if (effectiveMethod == AppLockMethod.EITHER) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    activeTab = "PIN"
                                    feedback = null
                                },
                                modifier = Modifier.weight(1f).height(40.dp),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (activeTab == "PIN") FlameOrange else BorderSubtle)
                            ) {
                                Text("PIN", color = if (activeTab == "PIN") FlameOrange else TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = {
                                    activeTab = "PATTERN"
                                    feedback = null
                                },
                                modifier = Modifier.weight(1f).height(40.dp),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (activeTab == "PATTERN") FlameOrange else BorderSubtle)
                            ) {
                                Text("PATTERN", color = if (activeTab == "PATTERN") FlameOrange else TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (lockoutSec > 0L) {
                        Text(
                            text = "Locked for ${lockoutSec}s due to repeated wrong attempts.",
                            color = DangerRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                    } else {
                        feedback?.let { (ok, msg) ->
                            Text(
                                text = msg,
                                color = if (ok) SafeGreen else DangerRed,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    if (showingMode == "PIN") {
                        PinKeypadPad(
                            pin = enteredPin,
                            enabled = lockoutSec == 0L,
                            onPinChange = { next ->
                                enteredPin = next
                                if (feedback?.first == false) feedback = null
                            },
                            onSubmit = {
                                if (enteredPin.length < AppLockCrypto.MIN_PIN_LENGTH) {
                                    feedback = false to "Enter ${AppLockCrypto.MIN_PIN_LENGTH}–${AppLockCrypto.MAX_PIN_LENGTH} digits."
                                    return@PinKeypadPad
                                }
                                val (ok, msg) = onVerifyPin(enteredPin)
                                enteredPin = ""
                                if (ok) {
                                    if (effectiveMethod == AppLockMethod.BOTH) {
                                        pinPassed = true
                                        feedback = true to "PIN accepted. Now draw your Pattern."
                                    } else {
                                        onUnlocked()
                                    }
                                } else {
                                    lockoutSec = getLockoutRemainingSec()
                                    feedback = false to msg
                                }
                            }
                        )
                    } else {
                        PatternLockPad(
                            enabled = lockoutSec == 0L,
                            onPatternCompleted = { dots ->
                                val (ok, msg) = onVerifyPattern(dots)
                                if (ok) {
                                    onUnlocked()
                                } else {
                                    lockoutSec = getLockoutRemainingSec()
                                    feedback = false to msg
                                }
                            }
                        )
                    }

                    Text(
                        text = "Unlocking does not override active session, drawdown, deposit, or 24h Guard locks.",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
fun PinKeypadPad(
    pin: String,
    enabled: Boolean = true,
    submitLabel: String = "UNLOCK",
    onPinChange: (String) -> Unit,
    onSubmit: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = 4.dp)
        ) {
            repeat(AppLockCrypto.MAX_PIN_LENGTH) { idx ->
                val filled = idx < pin.length
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(if (filled) FlameOrange else Color(0xFF1B202B))
                        .border(1.dp, if (filled) FlameOrange else BorderSubtle, CircleShape)
                )
            }
        }

        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("C", "0", "DEL")
        )
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            rows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    row.forEach { key ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF12161E))
                                .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                                .clickable(enabled = enabled) {
                                    when (key) {
                                        "C" -> onPinChange("")
                                        "DEL" -> if (pin.isNotEmpty()) onPinChange(pin.dropLast(1))
                                        else -> if (pin.length < AppLockCrypto.MAX_PIN_LENGTH) onPinChange(pin + key)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = key,
                                color = if (key == "C" || key == "DEL") TextSecondary else TextPrimary,
                                fontSize = if (key.length > 1) 13.sp else 20.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }

        Button(
            onClick = onSubmit,
            enabled = enabled && pin.length >= AppLockCrypto.MIN_PIN_LENGTH,
            modifier = Modifier.fillMaxWidth().height(46.dp),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = FlameOrange)
        ) {
            Text(submitLabel, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun PatternLockPad(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onPatternCompleted: (List<Int>) -> Unit
) {
    val selectedDots = remember { mutableStateListOf<Int>() }
    var dragPos by remember { mutableStateOf<Offset?>(null) }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.82f)
                .aspectRatio(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF0C0E12))
                .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp))
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput

                    fun dotCenter(index: Int): Offset {
                        val col = index % 3
                        val row = index / 3
                        val cellW = size.width / 3f
                        val cellH = size.height / 3f
                        return Offset(cellW * (col + 0.5f), cellH * (row + 0.5f))
                    }

                    fun hitDot(pos: Offset): Int? {
                        val threshold = (size.width / 6f) * 0.78f
                        for (i in 0..8) {
                            val c = dotCenter(i)
                            if (hypot(pos.x - c.x, pos.y - c.y) <= threshold) return i
                        }
                        return null
                    }

                    detectDragGestures(
                        onDragStart = { start ->
                            selectedDots.clear()
                            dragPos = start
                            hitDot(start)?.let { selectedDots.add(it) }
                        },
                        onDrag = { change, _ ->
                            val p = change.position
                            dragPos = p
                            val hit = hitDot(p)
                            if (hit != null && hit !in selectedDots) {
                                selectedDots.add(hit)
                            }
                            change.consume()
                        },
                        onDragEnd = {
                            dragPos = null
                            val result = selectedDots.toList()
                            selectedDots.clear()
                            if (result.isNotEmpty()) {
                                onPatternCompleted(result)
                            }
                        },
                        onDragCancel = {
                            dragPos = null
                            selectedDots.clear()
                        }
                    )
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cellW = size.width / 3f
                val cellH = size.height / 3f
                fun centerOf(index: Int): Offset {
                    val col = index % 3
                    val row = index / 3
                    return Offset(cellW * (col + 0.5f), cellH * (row + 0.5f))
                }

                // Draw connecting lines
                if (selectedDots.size >= 2) {
                    for (i in 0 until selectedDots.size - 1) {
                        drawLine(
                            color = FlameOrange,
                            start = centerOf(selectedDots[i]),
                            end = centerOf(selectedDots[i + 1]),
                            strokeWidth = 10f,
                            cap = StrokeCap.Round
                        )
                    }
                }
                val lastDrag = dragPos
                if (selectedDots.isNotEmpty() && lastDrag != null) {
                    drawLine(
                        color = EmberAmber.copy(alpha = 0.7f),
                        start = centerOf(selectedDots.last()),
                        end = lastDrag,
                        strokeWidth = 7f,
                        cap = StrokeCap.Round
                    )
                }

                // Draw 9 dots
                for (i in 0..8) {
                    val c = centerOf(i)
                    val active = i in selectedDots
                    drawCircle(
                        color = if (active) FlameOrange.copy(alpha = 0.25f) else Color(0xFF1A202C),
                        radius = if (active) 34f else 26f,
                        center = c
                    )
                    drawCircle(
                        color = if (active) EmberAmber else Color(0xFF64748B),
                        radius = if (active) 14f else 10f,
                        center = c
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "Drag across at least 4 dots",
            color = TextSecondary,
            fontSize = 11.sp
        )
    }
}
