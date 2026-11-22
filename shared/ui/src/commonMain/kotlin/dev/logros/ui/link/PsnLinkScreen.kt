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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.logros.connectors.psn.PSN_NPSSO_PAGE
import dev.logros.connectors.psn.PSN_WEB_LOGIN
import kotlinx.coroutines.launch

@Composable
fun PsnLinkScreen(viewModel: PsnLinkViewModel, onBack: () -> Unit) {
    var npsso by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var webLogin by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current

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

    Column(
        Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Vincular PlayStation", style = MaterialTheme.typography.headlineSmall)
        if (psnWebLoginAvailable) {
            Button(enabled = !busy, onClick = { webLogin = true }) { Text("Iniciar sesión con PlayStation") }
            Text("O bien, con el código NPSSO:", style = MaterialTheme.typography.bodySmall)
        }
        Column(Modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("1. Inicia sesión en playstation.com con tu navegador.", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { runCatching { uriHandler.openUri(PSN_WEB_LOGIN) } }) { Text("Abrir playstation.com") }
            Text("2. Abre la página del código.", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { runCatching { uriHandler.openUri(PSN_NPSSO_PAGE) } }) { Text("Abrir página del código") }
            Text("3. Copia el valor de npsso y pégalo aquí.", style = MaterialTheme.typography.bodySmall)
        }
        OutlinedTextField(
            value = npsso, onValueChange = { npsso = it }, label = { Text("Código NPSSO") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            modifier = Modifier.widthIn(max = 420.dp),
        )
        Text("4. Pulsa Vincular.", style = MaterialTheme.typography.bodySmall)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(enabled = !busy, onClick = onBack) { Text("Volver") }
            Button(enabled = !busy, onClick = { run { viewModel.linkWithNpsso(npsso) } }) { Text("Vincular") }
        }
    }
}
