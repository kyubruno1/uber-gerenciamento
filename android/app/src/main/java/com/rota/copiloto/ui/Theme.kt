package com.rota.copiloto.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object RotaColors {
    val Bg = Color(0xFF0B1215)
    val Surface = Color(0xFF131F24)
    val SurfaceAlt = Color(0xFF1A2930)
    val Border = Color(0xFF263A43)
    val TextPrimary = Color(0xFFF3F4F6)
    val TextSecondary = Color(0xFF9CA3AF)
    val Green = Color(0xFF16A34A)
    val GreenSoft = Color(0xFF123222)
    val Yellow = Color(0xFFD97706)
    val YellowSoft = Color(0xFF33250E)
    val Red = Color(0xFFDC2626)
    val RedSoft = Color(0xFF361515)
}

private val RotaDarkScheme = darkColorScheme(
    primary = RotaColors.Green,
    onPrimary = Color.White,
    secondary = Color(0xFF38BDF8),
    background = RotaColors.Bg,
    onBackground = RotaColors.TextPrimary,
    surface = RotaColors.Surface,
    onSurface = RotaColors.TextPrimary,
    surfaceVariant = RotaColors.SurfaceAlt,
    onSurfaceVariant = RotaColors.TextSecondary,
    error = RotaColors.Red
)

@Composable
fun RotaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = RotaDarkScheme,
        content = content
    )
}
