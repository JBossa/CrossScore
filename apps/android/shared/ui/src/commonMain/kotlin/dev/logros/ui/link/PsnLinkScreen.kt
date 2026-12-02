package dev.logros.ui.link

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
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
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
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
    InitialFocus(first)
    LinkCard(Platform.PSN, "Vincular PlayStation") {
        val p = Logros.palette
        val t = Logros.type
        if (psnWebLoginAvailable) {
            PadButton(
                "Iniciar sesión con PlayStation", { webLogin = true }, active = !busy,
                modifier = Modifier.focusRequester(first),
            )
            Text("O bien, con el código NPSSO:", style = t.label, color = p.textMuted)
        }
        Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("1. Inicia sesión en playstation.com con tu navegador.", style = t.label, color = p.textMuted)
            PadButton(
                "Abrir playstation.com", { runCatching { uriHandler.openUri(PSN_WEB_LOGIN) } },
                style = PadButtonStyle.OUTLINED,
                modifier = if (psnWebLoginAvailable) Modifier else Modifier.focusRequester(first),
            )
            Text("2. Abre la página del código.", style = t.label, color = p.textMuted)
            PadButton(
                "Abrir página del código", { runCatching { uriHandler.openUri(PSN_NPSSO_PAGE) } },
                style = PadButtonStyle.OUTLINED,
            )
            Text("3. Copia el valor de npsso y pégalo aquí.", style = t.label, color = p.textMuted)
        }
        OutlinedTextField(
            value = npsso, onValueChange = { npsso = it }, label = { Text("Código NPSSO") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().fieldFocusHalo(),
            colors = fieldColors(),
        )
        Text("4. Pulsa Vincular.", style = t.label, color = p.textMuted)
        error?.let { Text(it, style = t.body, color = p.danger) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Mientras valida, los botones siguen enfocables pero no hacen nada (PadButton): el foco no se pierde.
            PadButton("Volver", onBack, active = !busy, style = PadButtonStyle.TEXT)
            PadButton("Vincular", { run { viewModel.linkWithNpsso(npsso) } }, active = !busy)
        }
    }
}
