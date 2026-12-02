package dev.logros.ui.link

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.core.model.Platform
import dev.logros.data.link.LinkResult
import dev.logros.data.link.XboxLinkStep
import dev.logros.ui.components.InitialFocus
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.theme.Logros
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun XboxLinkScreen(viewModel: XboxLinkViewModel, onBack: () -> Unit) {
    var code by remember { mutableStateOf<XboxLinkStep.ShowCode?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var starting by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    @Suppress("DEPRECATION") // LocalClipboard (suspend, ClipEntry por plataforma) no aporta nada para copiar texto.
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    // Foco inicial en la acción principal de cada paso: el botón del paso anterior desaparece al cambiar.
    val startRequester = remember { FocusRequester() }
    val openRequester = remember { FocusRequester() }

    fun reset() {
        job?.cancel()
        job = null
        code = null
        starting = false
        copied = false
    }

    fun begin() {
        error = null
        copied = false
        starting = true
        job = scope.launch {
            try {
                when (val step = viewModel.start()) {
                    is XboxLinkStep.Error -> {
                        error = step.message
                        starting = false
                        return@launch
                    }
                    is XboxLinkStep.ShowCode -> code = step
                }
                starting = false
                // Si se vincula, el onLinked del ViewModel vuelve a Cuentas.
                val r = viewModel.finish()
                if (r is LinkResult.Error) error = r.message
                code = null
            } catch (e: CancellationException) {
                throw e
            } finally {
                starting = false
            }
        }
    }

    LinkCard(Platform.XBOX, "Vincular Xbox") {
        val p = Logros.palette
        val t = Logros.type
        val shown = code
        InitialFocus(if (shown == null) startRequester else openRequester, key = shown == null)
        if (shown == null) {
            PadButton(
                "Iniciar sesión con Microsoft", { begin() }, active = !starting,
                modifier = Modifier.focusRequester(startRequester),
            )
            if (starting) Text("Pidiendo el código…", style = t.label, color = p.textMuted)
        } else {
            // Seleccionable para poder copiarlo a mano; además hay botón de copiar.
            SelectionContainer {
                Text(
                    shown.userCode,
                    style = t.display.copy(fontSize = 36.sp, fontFamily = FontFamily.Monospace),
                    color = p.text,
                )
            }
            Text(
                "Abre la página de Microsoft con el código ya puesto, o entra en microsoft.com/link desde tu móvil y escribe este código",
                style = t.body,
                color = p.textMuted,
                textAlign = TextAlign.Center,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PadButton(
                    "Abrir microsoft.com/link (con el código ya puesto)",
                    { runCatching { uriHandler.openUri(shown.prefilledUri) } },
                    modifier = Modifier.focusRequester(openRequester),
                )
                PadButton(
                    if (copied) "Código copiado" else "Copiar código",
                    {
                        runCatching { clipboard.setText(AnnotatedString(shown.userCode)) }
                        copied = true
                    },
                    style = PadButtonStyle.OUTLINED,
                )
            }
            Text("Esperando confirmación…", style = t.label, color = p.textMuted)
        }
        error?.let { Text(it, style = t.body, color = p.danger) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (shown == null) {
                PadButton("Volver", onBack, active = !starting, style = PadButtonStyle.TEXT)
            } else {
                PadButton("Cancelar", { reset() }, style = PadButtonStyle.TEXT)
            }
        }
    }
}
