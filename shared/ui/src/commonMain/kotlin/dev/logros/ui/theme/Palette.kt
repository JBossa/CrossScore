package dev.logros.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import dev.logros.core.model.Platform

@Immutable
data class LogrosPalette(
    val isDark: Boolean,
    val accent: AccentColor,
    val background: Color,
    val backgroundGlow: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val border: Color,
    /** Borde de controles (campos, botones con borde): ≥ 3:1 sobre fondo y superficie; [border] es solo decorativo. */
    val outline: Color,
    val shadow: Color,
    val text: Color,
    val textMuted: Color,
    val accentFill: Color,
    val accentLine: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val focusHalo: Color,
    val track: Color,
    val danger: Color,
    val success: Color,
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

private val InkDark = Color(0xFF101116)

/** Tinta legible sobre [bg]: la de mayor contraste entre el blanco y la tinta oscura. */
private fun inkOn(bg: Color): Color =
    if (contrastRatio(InkDark, bg) > contrastRatio(Color.White, bg)) InkDark else Color.White

fun paletteFor(dark: Boolean, accent: AccentColor): LogrosPalette {
    val line = if (dark) accent.bright else accent.fill
    val muted = if (dark) Color(0xFFA39EB8) else Color(0xFF5B5670)
    return LogrosPalette(
        isDark = dark,
        accent = accent,
        background = if (dark) Color(0xFF0D0B14) else Color(0xFFF5F4FA),
        backgroundGlow = accent.fill.copy(alpha = 0.18f),
        surface = if (dark) Color(0xFF171425).copy(alpha = 0.88f) else Color.White.copy(alpha = 0.92f),
        surfaceRaised = if (dark) Color(0xFF1F1B31) else Color(0xFFFFFFFF),
        border = line.copy(alpha = if (dark) 0.22f else 0.18f),
        // Al 60 % el claro queda en 2,75:1 sobre la superficie; al 70 %, por encima de 3:1 en los dos modos.
        outline = muted.copy(alpha = 0.7f),
        shadow = if (dark) Color.Black.copy(alpha = 0.40f) else Color(0xFF1A1D2B).copy(alpha = 0.10f),
        text = if (dark) Color(0xFFEEECF6) else Color(0xFF1C1930),
        textMuted = muted,
        accentFill = accent.fill,
        accentLine = line,
        onAccent = inkOn(accent.fill),
        accentSoft = accent.fill.copy(alpha = if (dark) 0.22f else 0.12f),
        focusHalo = line.copy(alpha = 0.40f),
        track = if (dark) Color(0xFF2A2640) else Color(0xFFE4E1EE),
        danger = if (dark) Color(0xFFFF6369) else Color(0xFFD92D20),
        success = if (dark) Color(0xFF34D399) else Color(0xFF12B76A),
        earnedRim = if (dark) Color(0xFFFFF1D6) else Color(0xFFFFF6E5),
        platinum = Color(0xFF9FD3FF),
        gold = Color(0xFFE8B84A),
        silver = Color(0xFFC0C4CC),
        bronze = Color(0xFFD08A5A),
        psn = Color(0xFF2D64E6),
        steam = Color(0xFF2A475E),
        ra = Color(0xFFF2A33A),
        xbox = Color(0xFF1E9E3A),
    )
}

fun LogrosPalette.frameOf(p: Platform): Color = when (p) {
    Platform.PSN -> psn
    Platform.STEAM -> steam
    Platform.RETROACHIEVEMENTS -> ra
    Platform.XBOX -> xbox
}

/**
 * Trazo del color de la plataforma (barras, líneas): ≥ 3:1 sobre el fondo y el vidrio. En oscuro, tonos más vivos que
 * el marco (el azul marino de Steam apenas se ve sobre el vidrio oscuro); en claro, tonos más hondos.
 */
fun LogrosPalette.lineOf(p: Platform): Color = when (p) {
    Platform.PSN -> if (isDark) Color(0xFF4F86F7) else psn
    Platform.STEAM -> if (isDark) Color(0xFF66C0F4) else steam
    Platform.RETROACHIEVEMENTS -> if (isDark) ra else Color(0xFFB86300)
    Platform.XBOX -> if (isDark) xbox else Color(0xFF188A35)
}

/**
 * Tinta legible sobre el marco de la plataforma: la de mayor contraste entre el blanco y la tinta oscura de [onAccent]
 * (la tinta de texto claro solo da 3,9:1 sobre el verde de Xbox).
 */
fun LogrosPalette.onFrameOf(p: Platform): Color {
    val frame = frameOf(p)
    return if (contrastRatio(InkDark, frame) > contrastRatio(Color.White, frame)) InkDark else Color.White
}

val LocalPalette = staticCompositionLocalOf { paletteFor(dark = true, accent = AccentColor.MORADO) }
