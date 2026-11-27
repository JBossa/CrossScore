package dev.logros.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color

/** Heredado: se elimina cuando la última pantalla use `Logros.palette`. */
object LogrosColors {
    val Background = Color(0xFF14151A)
    val Rail = Color(0xFF0F1014)
    val Card = Color(0xFF1E2027)
    val Border = Color(0xFF22242B)
    val Track = Color(0xFF2A2C33)
    val Text = Color(0xFFE9EAEE)
    val TextMuted = Color(0xFF9AA0AD)
    val Accent = Color(0xFF4DA3FF)
    val FocusRing = Color.White
    val FocusHalo = Color(0xFF4DA3FF).copy(alpha = 0.35f)

    val Platinum = Color(0xFF9FD3FF)
    val Gold = Color(0xFFE8B84A)
    val Silver = Color(0xFFC0C4CC)
    val Bronze = Color(0xFFD08A5A)

    val PsnBg = Color(0xFF0B3B8C)
    val SteamBg = Color(0xFF1B2838)
    val SteamFg = Color(0xFF66C0F4)
    val RaBg = Color(0xFF4A2A00)
    val RaFg = Color(0xFFFFB347)
    val XboxBg = Color(0xFF107C10)
}

@Composable
fun LogrosTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    accent: AccentColor = AccentColor.MORADO,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    LogrosTheme(dark = dark, accent = accent, content = content)
}

@Composable
fun LogrosTheme(dark: Boolean, accent: AccentColor = AccentColor.MORADO, content: @Composable () -> Unit) {
    val p = remember(dark, accent) { paletteFor(dark, accent) }
    val type = rememberLogrosType()
    // `primary` es el relleno del acento: sobre fondo oscuro no llega a 4,5:1 como texto. Los botones sin relleno y
    // los campos usan el trazo del acento (`padButtonColors`, `fieldColors`).
    val scheme = if (dark) {
        darkColorScheme(
            primary = p.accentFill, onPrimary = p.onAccent,
            background = p.background, onBackground = p.text,
            surface = p.background, onSurface = p.text,
            surfaceVariant = p.track, onSurfaceVariant = p.textMuted,
            outline = p.outline, outlineVariant = p.outline, error = p.danger,
        )
    } else {
        lightColorScheme(
            primary = p.accentFill, onPrimary = p.onAccent,
            background = p.background, onBackground = p.text,
            surface = p.background, onSurface = p.text,
            surfaceVariant = p.track, onSurfaceVariant = p.textMuted,
            outline = p.outline, outlineVariant = p.outline, error = p.danger,
        )
    }
    val typography = Typography(
        titleLarge = type.display,
        titleMedium = type.title,
        titleSmall = type.title,
        bodyLarge = type.body,
        bodyMedium = type.body,
        labelLarge = type.label,
        labelMedium = type.label,
    )
    // Color de contenido: el texto de la paleta (sin él, el texto y los iconos sin color propio salen negros).
    CompositionLocalProvider(LocalPalette provides p, LocalType provides type, LocalContentColor provides p.text) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}
