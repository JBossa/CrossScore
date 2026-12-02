package dev.logros.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.ui.input.Hint
import dev.logros.ui.input.hintKeys
import dev.logros.ui.input.isGamepadPlatform
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape

/**
 * Línea discreta de pistas de botones: por cada una, sus teclas y su texto (que, si no cabe, se corta con «…»); sin
 * fondo. Nada si no hay pistas.
 */
@Composable
fun HintLine(hints: List<Hint>, modifier: Modifier = Modifier) {
    if (hints.isEmpty()) return
    val p = Logros.palette
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        hints.forEach { hint ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                hintKeys(hint.action, isGamepadPlatform).forEach { KeyCap(it) }
                Text(
                    hint.text, style = Logros.type.label, color = p.textMuted,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Tecla o botón: un carácter en círculo, más de uno en pastilla. */
@Composable
private fun KeyCap(text: String) {
    val p = Logros.palette
    val single = text.length == 1
    val shape = if (single) CircleShape else PillShape
    val size = if (single) Modifier.size(20.dp) else Modifier.height(20.dp).widthIn(min = 20.dp)
    Box(
        size.background(p.track, shape).padding(horizontal = if (single) 0.dp else 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Logros.type.label.copy(fontSize = 10.sp), color = p.text, maxLines = 1, softWrap = false)
    }
}
