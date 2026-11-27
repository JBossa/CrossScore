package dev.logros.ui.link

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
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
import dev.logros.ui.components.InitialFocus
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.components.fieldColors
import dev.logros.ui.components.fieldFocusHalo
import kotlinx.coroutines.launch

const val RA_SETTINGS_URL = "https://retroachievements.org/settings"

@Composable
fun RaLinkScreen(viewModel: RaLinkViewModel, onBack: () -> Unit = {}) {
    var username by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val first = remember { FocusRequester() }
    InitialFocus(first)

    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Vincular RetroAchievements", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            value = username, onValueChange = { username = it }, label = { Text("Usuario") },
            singleLine = true, modifier = Modifier.widthIn(max = 420.dp).focusRequester(first).fieldFocusHalo(),
            colors = fieldColors(),
        )
        OutlinedTextField(
            value = apiKey, onValueChange = { apiKey = it }, label = { Text("Clave web") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            modifier = Modifier.widthIn(max = 420.dp).fieldFocusHalo(),
            colors = fieldColors(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Tu clave web está en Configuración → Keys", style = MaterialTheme.typography.bodySmall)
            PadButton("Abrir configuración", { runCatching { uriHandler.openUri(RA_SETTINGS_URL) } }, style = PadButtonStyle.TEXT)
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        // Mientras valida, los botones siguen enfocables pero no hacen nada (PadButton): el foco no se pierde.
        PadButton("Volver", onBack, active = !busy, style = PadButtonStyle.TEXT)
        PadButton(
            text = "Vincular",
            active = !busy,
            onClick = {
                busy = true
                error = null
                scope.launch {
                    try {
                        val r = viewModel.link(username, apiKey)
                        if (r is LinkResult.Error) error = r.message
                    } finally {
                        busy = false
                    }
                }
            },
        )
    }
}
