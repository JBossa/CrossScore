package dev.logros.ui.link

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.logros.connectors.psn.PSN_NPSSO_PAGE
import dev.logros.connectors.psn.PSN_WEB_LOGIN
import dev.logros.core.model.Platform
import dev.logros.data.link.LinkResult
import dev.logros.ui.components.InitialFocus
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.components.fieldColors
import dev.logros.ui.components.fieldFocusHalo
import dev.logros.ui.theme.Logros
import kotlinx.coroutines.launch

@Composable
fun PsnLinkScreen(viewModel: PsnLinkViewModel, onBack: () -> Unit) {
    var npsso by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var webLogin by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(!psnWebLoginAvailable) }
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val keyboard = LocalSoftwareKeyboardController.current
    val first = remember { FocusRequester() }

    fun run(block: suspend () -> LinkResult) {
        busy = true
        error = null
        scope.launch {
            try {
                val r = block()
                if (r is LinkResult.Error) error = r.message
            } finally {
                busy = false
            }
        }
    }

    fun submitCode() {
        if (busy) return
        keyboard?.hide()
        run { viewModel.linkWithNpsso(npsso) }
    }

    if (webLogin) {
        PsnWebLogin(
            onCode = { code ->
                webLogin = false
                run { viewModel.linkWithCode(code) }
            },
            onCancel = { webLogin = false },
            onError = { message ->
                webLogin = false
                error = message
            },
        )
        return
    }

    // También al volver del inicio de sesión web (el formulario vuelve a componerse).
    InitialFocus(first, manual)
    LinkCard(Platform.PSN, "Vincular PlayStation") {
        val p = Logros.palette
        val t = Logros.type
        if (!manual) {
            PadButton(
                "Iniciar sesión con PlayStation", { webLogin = true }, active = !busy,
                modifier = Modifier.focusRequester(first),
            )
            PadButton("Usar código NPSSO", { manual = true }, active = !busy, style = PadButtonStyle.OUTLINED)
            error?.let { Text(it, style = t.body, color = p.danger) }
            PadButton("Volver", onBack, active = !busy, style = PadButtonStyle.TEXT)
            return@LinkCard
        }
        Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Inicia sesión en PlayStation, abre la página del código y copia el valor de npsso.",
                style = t.body, color = p.textMuted,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PadButton(
                    "Abrir playstation.com", { runCatching { uriHandler.openUri(PSN_WEB_LOGIN) } },
                    style = PadButtonStyle.OUTLINED,
                    modifier = Modifier.focusRequester(first),
                )
                PadButton(
                    "Abrir página del código", { runCatching { uriHandler.openUri(PSN_NPSSO_PAGE) } },
                    style = PadButtonStyle.OUTLINED,
                )
            }
        }
        OutlinedTextField(
            value = npsso, onValueChange = { npsso = it }, label = { Text("Código NPSSO") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Go,
            ),
            keyboardActions = KeyboardActions(onGo = { submitCode() }),
            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().fieldFocusHalo(),
            colors = fieldColors(),
        )
        error?.let { Text(it, style = t.body, color = p.danger) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Mientras valida, los botones siguen enfocables pero no hacen nada (PadButton): el foco no se pierde.
            PadButton("Volver", { if (psnWebLoginAvailable) manual = false else onBack() }, active = !busy, style = PadButtonStyle.TEXT)
            PadButton("Vincular", ::submitCode, active = !busy)
        }
    }
}
