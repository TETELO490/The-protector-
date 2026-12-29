package com.theprotector.mt5.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgDark = Color(0xFF000000)
val SurfaceDark = Color(0xB0090B0F)
val SurfaceCard = Color(0x940D1016)
val BorderSubtle = Color(0xFF332D22)
val FlameOrange = Color(0xFFFF5722)
val EmberAmber = Color(0xFFFFAB40)
val SafeGreen = Color(0xFF2ECC71)
val DangerRed = Color(0xFFFF4D4F)
val LiveBlue = Color(0xFF2196F3)
val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)

private val ProtectorColorScheme = darkColorScheme(
    primary = FlameOrange,
    onPrimary = Color.White,
    secondary = EmberAmber,
    onSecondary = BgDark,
    background = BgDark,
    onBackground = TextPrimary,
    surface = SurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceCard,
    onSurfaceVariant = TextSecondary,
    error = DangerRed,
    outline = BorderSubtle
)

@Composable
fun TheProtectorTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ProtectorColorScheme,
        content = content
    )
}
