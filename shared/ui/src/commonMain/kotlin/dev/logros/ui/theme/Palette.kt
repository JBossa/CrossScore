package dev.logros.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import dev.logros.core.model.Platform

@Immutable
data class LogrosPalette(
    val isDark: Boolean,
    val background: Color,
    val dots: Color,
    val glass: Color,
    val glassBorder: Color,
    val shadow: Color,
    val text: Color,
    val textMuted: Color,
    val onAccent: Color,
    val accentStart: Color,
    val accentEnd: Color,
    val focusHalo: Color,
    val track: Color,
    val danger: Color,
    val earnedRim: Color,
    val platinum: Color,
    val gold: Color,
    val silver: Color,
    val bronze: Color,
    val psn: Color,
    val steam: Color,
    val ra: Color,
    val xbox: Color,
)

val LightPalette = LogrosPalette(
    isDark = false,
    background = Color(0xFFEEEFF3),
    dots = Color(0xFFD9DBE3),
    glass = Color.White.copy(alpha = 0.72f),
    glassBorder = Color.White.copy(alpha = 0.90f),
    shadow = Color(0xFF1A1D2B).copy(alpha = 0.10f),
    text = Color(0xFF2B2E38),
    textMuted = Color(0xFF5C6172),
    // Tinta casi negra: el blanco solo da 1,6:1 sobre el menta del degradado (y 3,9:1 sobre el azul).
    onAccent = Color(0xFF101116),
    accentStart = Color(0xFF3EE6B0),
    accentEnd = Color(0xFF3A7BFF),
    focusHalo = Color(0xFF3A7BFF).copy(alpha = 0.30f),
    track = Color(0xFFDCDFE7),
    danger = Color(0xFFE5484D),
    earnedRim = Color(0xFFFFF6E5),
    platinum = Color(0xFF9FD3FF),
    gold = Color(0xFFE8B84A),
    silver = Color(0xFFC0C4CC),
    bronze = Color(0xFFD08A5A),
    psn = Color(0xFF2D64E6),
    steam = Color(0xFF2A475E),
    ra = Color(0xFFF2A33A),
    xbox = Color(0xFF1E9E3A),
)

val DarkPalette = LightPalette.copy(
    isDark = true,
    background = Color(0xFF15161C),
    dots = Color(0xFF23252E),
    glass = Color(0xFF1E2029).copy(alpha = 0.85f),
    glassBorder = Color.White.copy(alpha = 0.10f),
    shadow = Color.Black.copy(alpha = 0.40f),
    text = Color(0xFFECEDF2),
    textMuted = Color(0xFF9BA1B0),
    focusHalo = Color(0xFF3A7BFF).copy(alpha = 0.40f),
    track = Color(0xFF2C2F3A),
    danger = Color(0xFFFF6369),
    earnedRim = Color(0xFFFFF1D6),
)

fun LogrosPalette.frameOf(p: Platform): Color = when (p) {
    Platform.PSN -> psn
    Platform.STEAM -> steam
    Platform.RETROACHIEVEMENTS -> ra
    Platform.XBOX -> xbox
}

/**
 * Tinta legible sobre el marco de la plataforma: la de mayor contraste entre el blanco y la tinta oscura de [onAccent]
 * (LightPalette.text solo da 3,9:1 sobre el verde de Xbox).
 */
fun LogrosPalette.onFrameOf(p: Platform): Color {
    val frame = frameOf(p)
    return if (contrastRatio(onAccent, frame) > contrastRatio(Color.White, frame)) onAccent else Color.White
}

val LocalPalette = staticCompositionLocalOf { LightPalette }
