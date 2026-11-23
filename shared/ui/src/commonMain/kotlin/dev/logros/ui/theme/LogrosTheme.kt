package dev.logros.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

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
fun LogrosTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = LogrosColors.Accent,
        background = LogrosColors.Background,
        surface = LogrosColors.Card,
        surfaceVariant = LogrosColors.Track,
        onBackground = LogrosColors.Text,
        onSurface = LogrosColors.Text,
        onSurfaceVariant = LogrosColors.TextMuted,
        outline = LogrosColors.Border,
    )
    MaterialTheme(colorScheme = scheme, content = content)
}
