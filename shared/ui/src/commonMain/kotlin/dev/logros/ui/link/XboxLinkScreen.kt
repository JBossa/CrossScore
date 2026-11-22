package dev.logros.ui.link

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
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

    fun reset() {
        job?.cancel()
        job = null
        code = null
        starting = false
    }

    fun begin() {
        error = null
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
                // Si se vincula, el onLinked del linker vuelve a Cuentas.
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

    Column(
        Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Vincular Xbox", style = MaterialTheme.typography.headlineSmall)
        val shown = code
        if (shown == null) {
            Button(enabled = !starting, onClick = { begin() }) { Text("Iniciar sesión con Microsoft") }
            if (starting) Text("Pidiendo el código…", style = MaterialTheme.typography.bodySmall)
        } else {
            Text(shown.userCode, style = MaterialTheme.typography.displayLarge, fontFamily = FontFamily.Monospace)
            Text("Entra en microsoft.com/link desde tu móvil o tu PC y escribe este código")
            OutlinedButton(onClick = { runCatching { uriHandler.openUri(shown.uri) } }) { Text("Abrir microsoft.com/link") }
            Text("Esperando confirmación…", style = MaterialTheme.typography.bodySmall)
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (shown == null) {
                TextButton(enabled = !starting, onClick = onBack) { Text("Volver") }
            } else {
                TextButton(onClick = { reset() }) { Text("Cancelar") }
            }
        }
    }
}
