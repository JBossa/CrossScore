package dev.logros.ui.link

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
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
import kotlinx.coroutines.launch

const val STEAM_API_KEY_URL = "https://steamcommunity.com/dev/apikey"

@Composable
fun SteamLinkScreen(viewModel: SteamLinkViewModel, onBack: () -> Unit) {
    var profile by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current

    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Vincular Steam", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            value = profile, onValueChange = { profile = it }, label = { Text("Perfil de Steam (URL o usuario)") },
            singleLine = true, modifier = Modifier.widthIn(max = 420.dp),
        )
        OutlinedTextField(
            value = apiKey, onValueChange = { apiKey = it }, label = { Text("Clave de Steam Web API") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            modifier = Modifier.widthIn(max = 420.dp),
        )
        Text(
            "Registra la clave con cualquier nombre de dominio, por ejemplo localhost. " +
                "Además, los detalles de juego de tu perfil deben ser públicos.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.widthIn(max = 420.dp),
        )
        TextButton(onClick = { runCatching { uriHandler.openUri(STEAM_API_KEY_URL) } }) {
            Text("Obtener clave: $STEAM_API_KEY_URL")
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(enabled = !busy, onClick = onBack) { Text("Volver") }
            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            val r = viewModel.link(profile, apiKey)
                            if (r is LinkResult.Error) error = r.message
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text("Vincular") }
        }
    }
}
