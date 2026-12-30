package com.ezystream.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val SlateBg = Color(0xFF0B1120)
val SlateSurface = Color(0xFF151F32)
val SlateCard = Color(0xFF1C2942)
val EmeraldLive = Color(0xFF10B981)
val CrimsonStop = Color(0xFFEF4444)
val AmberRotate = Color(0xFFF59E0B)
val SkyAccent = Color(0xFF38BDF8)
val TextPrimary = Color(0xFFF8FAFC)
val TextMuted = Color(0xFF94A3B8)

private val EzyDarkScheme = darkColorScheme(
    primary = SkyAccent,
    onPrimary = Color(0xFF082F49),
    secondary = EmeraldLive,
    onSecondary = Color(0xFF022C22),
    tertiary = AmberRotate,
    background = SlateBg,
    onBackground = TextPrimary,
    surface = SlateSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateCard,
    onSurfaceVariant = TextMuted,
    error = CrimsonStop,
    onError = Color.White,
)

@Composable
fun EzyStreamTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = EzyDarkScheme,
        content = content,
    )
}
