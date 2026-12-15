package dev.logros.ui.components

import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.LogrosPalette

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
    val click = { if (active) onClick() }
    var pulsado by remember { mutableStateOf(false) }
    // Halo antes que la opacidad: el foco se ve entero aunque el botón esté atenuado.
    val m = modifier
        .onFocusChanged { if (!it.isFocused) pulsado = false }
        .onPreviewKeyEvent { evento ->
            // Los diálogos pueden recibir A directamente de su ventana. Solo cuenta si se pulsó estando aquí.
            if (evento.key != Key.ButtonA) return@onPreviewKeyEvent false
            if (evento.type == KeyEventType.KeyDown) pulsado = true
            else if (evento.type == KeyEventType.KeyUp && pulsado) {
                pulsado = false
                click()
            }
            true
        }
        .focusHalo(shape)
        .alpha(if (active) 1f else 0.38f)
        .then(if (active) Modifier else Modifier.semantics { disabled() })
    val colors = padButtonColors(style)
    // Sin el margen táctil mínimo: el halo queda pegado al botón visible.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        when (style) {
            PadButtonStyle.FILLED -> Button(onClick = click, modifier = m, colors = colors) { Text(text) }
            PadButtonStyle.OUTLINED -> OutlinedButton(onClick = click, modifier = m, colors = colors) { Text(text) }
            PadButtonStyle.TEXT -> TextButton(onClick = click, modifier = m, colors = colors) { Text(text) }
        }
    }
}

/**
 * Colores de [PadButton]: con relleno, el del acento y su tinta; sin relleno, el texto va en el trazo del acento
 * (el relleno, `primary` de Material, no llega a 4,5:1 sobre fondo oscuro).
 */
@Composable
internal fun padButtonColors(style: PadButtonStyle): ButtonColors {
    val p = Logros.palette
    return when (style) {
        PadButtonStyle.FILLED -> ButtonDefaults.buttonColors(containerColor = p.accentFill, contentColor = p.onAccent)
        PadButtonStyle.OUTLINED -> ButtonDefaults.outlinedButtonColors(contentColor = p.accentLine)
        PadButtonStyle.TEXT -> ButtonDefaults.textButtonColors(contentColor = p.accentLine)
    }
}

/**
 * Colores de los campos de texto: enfocado, borde, etiqueta y cursor en el trazo del acento; sin foco, borde en
 * [LogrosPalette.outline] (≥ 3:1) y etiqueta atenuada.
 */
@Composable
fun fieldColors(): TextFieldColors {
    val p = Logros.palette
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = p.text,
        unfocusedTextColor = p.text,
        focusedBorderColor = p.accentLine,
        unfocusedBorderColor = p.outline,
        focusedLabelColor = p.accentLine,
        unfocusedLabelColor = p.textMuted,
        cursorColor = p.accentLine,
        selectionColors = TextSelectionColors(handleColor = p.accentLine, backgroundColor = p.accentLine.copy(alpha = 0.4f)),
    )
}

/** Foco visible para los campos de texto ([focusHalo] con la forma del campo con borde). */
@Composable
fun Modifier.fieldFocusHalo(): Modifier = focusHalo(OutlinedTextFieldDefaults.shape)
