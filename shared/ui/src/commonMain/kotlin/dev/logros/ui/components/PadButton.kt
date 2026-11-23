package dev.logros.ui.components

import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp

enum class PadButtonStyle { FILLED, OUTLINED, TEXT }

/**
 * Botón de Material con el foco visible del mando ([focusHalo]) que sigue enfocable aunque no esté disponible:
 * con mando, deshabilitar el botón enfocado deja la pantalla sin foco (y sin teclas). Sin [active] se atenúa,
 * se marca deshabilitado para accesibilidad y pulsarlo no hace nada.
 */
@Composable
fun PadButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    style: PadButtonStyle = PadButtonStyle.FILLED,
) {
    val shape = when (style) {
        PadButtonStyle.FILLED -> ButtonDefaults.shape
        PadButtonStyle.OUTLINED -> ButtonDefaults.outlinedShape
        PadButtonStyle.TEXT -> ButtonDefaults.textShape
    }
    // Halo antes que la opacidad: el foco se ve entero aunque el botón esté atenuado.
    val m = modifier
        .focusHalo(shape)
        .alpha(if (active) 1f else 0.38f)
        .then(if (active) Modifier else Modifier.semantics { disabled() })
    val click = { if (active) onClick() }
    // Sin el margen táctil mínimo: el halo queda pegado al botón visible.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        when (style) {
            PadButtonStyle.FILLED -> Button(onClick = click, modifier = m) { Text(text) }
            PadButtonStyle.OUTLINED -> OutlinedButton(onClick = click, modifier = m) { Text(text) }
            PadButtonStyle.TEXT -> TextButton(onClick = click, modifier = m) { Text(text) }
        }
    }
}

/** Foco visible para los campos de texto ([focusHalo] con la forma del campo con borde). */
@Composable
fun Modifier.fieldFocusHalo(): Modifier = focusHalo(OutlinedTextFieldDefaults.shape)
