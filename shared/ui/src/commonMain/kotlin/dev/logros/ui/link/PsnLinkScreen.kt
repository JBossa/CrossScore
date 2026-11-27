package dev.logros.ui.link

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.logros.connectors.psn.PSN_NPSSO_PAGE
import dev.logros.connectors.psn.PSN_WEB_LOGIN
import dev.logros.ui.components.InitialFocus
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.components.fieldColors
import dev.logros.ui.components.fieldFocusHalo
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
    Column(
        Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Vincular PlayStation", style = MaterialTheme.typography.headlineSmall)
        if (psnWebLoginAvailable) {
            PadButton(
                "Iniciar sesión con PlayStation", { webLogin = true }, active = !busy,
                modifier = Modifier.focusRequester(first),
            )
            Text("O bien, con el código NPSSO:", style = MaterialTheme.typography.bodySmall)
        }
        Column(Modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("1. Inicia sesión en playstation.com con tu navegador.", style = MaterialTheme.typography.bodySmall)
            PadButton(
                "Abrir playstation.com", { runCatching { uriHandler.openUri(PSN_WEB_LOGIN) } },
                style = PadButtonStyle.OUTLINED,
                modifier = if (psnWebLoginAvailable) Modifier else Modifier.focusRequester(first),
            )
            Text("2. Abre la página del código.", style = MaterialTheme.typography.bodySmall)
            PadButton(
                "Abrir página del código", { runCatching { uriHandler.openUri(PSN_NPSSO_PAGE) } },
                style = PadButtonStyle.OUTLINED,
            )
            Text("3. Copia el valor de npsso y pégalo aquí.", style = MaterialTheme.typography.bodySmall)
        }
        OutlinedTextField(
            value = npsso, onValueChange = { npsso = it }, label = { Text("Código NPSSO") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            modifier = Modifier.widthIn(max = 420.dp).fieldFocusHalo(),
            colors = fieldColors(),
        )
        Text("4. Pulsa Vincular.", style = MaterialTheme.typography.bodySmall)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Mientras valida, los botones siguen enfocables pero no hacen nada (PadButton): el foco no se pierde.
            PadButton("Volver", onBack, active = !busy, style = PadButtonStyle.TEXT)
            PadButton("Vincular", { run { viewModel.linkWithNpsso(npsso) } }, active = !busy)
        }
    }
}
