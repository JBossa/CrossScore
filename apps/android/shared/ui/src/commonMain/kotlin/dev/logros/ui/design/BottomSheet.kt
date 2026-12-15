package dev.logros.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.logros.ui.input.PadAction
import dev.logros.ui.input.PlatformBackHandler
import dev.logros.ui.input.onPadAction
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.theme.Logros

private val SheetShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)

/**
 * Hoja inferior modal: ocupa como mucho el 70 % de la altura, pegada al borde inferior, con velo detrás que descarta
 * al tocar sin dejar pasar el toque al fondo. Al abrirse enfoca «Cerrar»; B o Esc la cierran.
 */
@Composable
fun BottomSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!visible) return
    val p = Logros.palette
    val closeFocus = remember { FocusRequester() }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        PlatformBackHandler(enabled = true, onBack = onDismiss)
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .onPadAction { action ->
                    if (action == PadAction.BACK) onDismiss()
                    true
                },
        ) {
            LaunchedEffect(Unit) { runCatching { closeFocus.requestFocus() } }
            // Velo que cubre toda la ventana y descarta al tocar fuera de la hoja.
            Box(
                Modifier
                    .matchParentSize()
                    .background(p.background.copy(alpha = 0.6f))
                    .clickable(interactionSource = null, indication = null, onClick = onDismiss),
            )
            Column(
                modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .heightIn(max = maxHeight * 0.70f)
                    .semantics { paneTitle = title }
                    .clip(SheetShape)
                    .background(p.surface, SheetShape)
                    .border(1.dp, p.border, SheetShape)
                    .pointerInput(Unit) { detectTapGestures { /* absorbe toques dentro de la hoja */ } }
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, style = Logros.type.title, color = p.text)
                    PadButton(
                        "Cerrar",
                        onDismiss,
                        Modifier.focusRequester(closeFocus),
                        style = PadButtonStyle.TEXT,
                    )
                }
                Column(
                    Modifier.fillMaxWidth().then(if (footer != null) Modifier.weight(1f, fill = false) else Modifier)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    content = content,
                )
                footer?.invoke()
            }
        }
    }
}
