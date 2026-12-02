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
