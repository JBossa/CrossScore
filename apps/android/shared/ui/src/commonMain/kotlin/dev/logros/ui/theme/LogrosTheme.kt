package dev.logros.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.compositeOver

@Composable
fun LogrosTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    accent: AccentColor = DefaultAccent,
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
fun LogrosTheme(dark: Boolean, accent: AccentColor = DefaultAccent, content: @Composable () -> Unit) {
    val p = remember(dark, accent) { paletteFor(dark, accent) }
    val type = rememberLogrosType()
    // `primary` es el relleno del acento: sobre fondo oscuro no llega a 4,5:1 como texto. Los botones sin relleno y
    // los campos usan el trazo del acento (`padButtonColors`, `fieldColors`).
    val fill = if (dark) p.accentLine else p.accentFill
    val onFill = if (dark) p.background else p.onAccent
    val container = p.accentSoft.compositeOver(p.surface)
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = fill, onPrimary = onFill,
        secondary = p.accentLine,
        primaryContainer = container, onPrimaryContainer = p.text,
        secondaryContainer = container, onSecondaryContainer = p.text,
        background = p.background, onBackground = p.text,
        surface = p.surface, onSurface = p.text, surfaceTint = p.surface,
        surfaceContainerLowest = p.background, surfaceContainerLow = p.surface,
        surfaceContainer = p.surface, surfaceContainerHigh = p.surfaceRaised, surfaceContainerHighest = p.track,
        surfaceVariant = p.track, onSurfaceVariant = p.textMuted,
        outline = p.outline, outlineVariant = p.outline, error = p.danger,
    )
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
        MaterialTheme(
            colorScheme = scheme,
            typography = typography,
            shapes = Shapes(extraSmall = PillShape, small = PillShape, medium = TileShape, large = PanelShape),
            content = content,
        )
    }
}
