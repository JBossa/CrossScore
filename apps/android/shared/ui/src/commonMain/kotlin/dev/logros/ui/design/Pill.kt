package dev.logros.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape

enum class PillEmphasis { GLASS, ACCENT, MUTED }

@Composable
fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    emphasis: PillEmphasis = PillEmphasis.GLASS,
    leading: (@Composable () -> Unit)? = null,
) {
    val p = Logros.palette
    val surface = when (emphasis) {
        PillEmphasis.GLASS -> Modifier.glass(PillShape)
        PillEmphasis.ACCENT -> Modifier.background(SolidColor(p.accentFill), PillShape)
        PillEmphasis.MUTED -> Modifier.background(p.track, PillShape)
    }
    val color = when (emphasis) {
        PillEmphasis.ACCENT -> p.onAccent
        PillEmphasis.GLASS -> p.text
        PillEmphasis.MUTED -> p.textMuted
    }
    Row(
        modifier.then(surface).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        leading?.invoke()
        Text(text, style = Logros.type.label, color = color)
    }
}

/** Pastilla con la etiqueta en tono apagado y el valor en una pastilla interior. */
@Composable
fun DataChip(label: String, value: String, modifier: Modifier = Modifier, leading: (@Composable () -> Unit)? = null) {
    val p = Logros.palette
    Row(
        modifier.glass(PillShape).padding(start = 12.dp, top = 4.dp, end = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        leading?.invoke()
        Text(label, style = Logros.type.label, color = p.textMuted)
        Text(
            value,
            style = Logros.type.label,
            color = p.text,
            modifier = Modifier.background(p.track, PillShape).padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}
