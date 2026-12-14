package dev.logros.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

enum class ThemeMode { SYSTEM, LIGHT, DARK }

fun themeModeLabel(m: ThemeMode): String = when (m) {
    ThemeMode.SYSTEM -> "Sistema"
    ThemeMode.LIGHT -> "Claro"
    ThemeMode.DARK -> "Oscuro"
}

/** Acento elegible: [fill] sirve de relleno (y de trazo en claro); [bright] de trazo sobre fondo oscuro. */
@Immutable
enum class AccentColor(val label: String, val fill: Color, val bright: Color) {
    MORADO("Morado", Color(0xFF7C3AED), Color(0xFFA78BFA)),
    AZUL("Azul", Color(0xFF2563EB), Color(0xFF60A5FA)),
    CIAN("Cian", Color(0xFF0E7490), Color(0xFF22D3EE)),
    VERDE("Verde", Color(0xFF15803D), Color(0xFF4ADE80)),
    AMBAR("Ámbar", Color(0xFFB45309), Color(0xFFFBBF24)),
    ROSA("Rosa", Color(0xFFBE185D), Color(0xFFF472B6)),
    ROJO("Rojo", Color(0xFFB91C1C), Color(0xFFF87171)),
}

val DefaultAccent = AccentColor.CIAN
