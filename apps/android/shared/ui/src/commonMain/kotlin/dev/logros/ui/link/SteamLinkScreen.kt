package dev.logros.ui.link

import androidx.compose.foundation.layout.Arrangement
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
import dev.logros.core.model.Platform
import dev.logros.data.link.LinkResult
import dev.logros.ui.components.InitialFocus
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.components.fieldColors
import dev.logros.ui.components.fieldFocusHalo
import dev.logros.ui.theme.Logros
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
    val first = remember { FocusRequester() }
    InitialFocus(first)

    LinkCard(Platform.STEAM, "Vincular Steam") {
        OutlinedTextField(
            value = profile, onValueChange = { profile = it }, label = { Text("Perfil de Steam (URL o usuario)") },
            singleLine = true, modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().focusRequester(first).fieldFocusHalo(),
            colors = fieldColors(),
        )
        OutlinedTextField(
            value = apiKey, onValueChange = { apiKey = it }, label = { Text("Clave de Steam Web API") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().fieldFocusHalo(),
            colors = fieldColors(),
        )
        Text(
            "Registra la clave con cualquier nombre de dominio, por ejemplo localhost. " +
                "Además, los detalles de juego de tu perfil deben ser públicos.",
            style = Logros.type.label,
            color = Logros.palette.textMuted,
            modifier = Modifier.widthIn(max = 420.dp),
        )
        PadButton(
            "Obtener clave: $STEAM_API_KEY_URL", { runCatching { uriHandler.openUri(STEAM_API_KEY_URL) } },
            style = PadButtonStyle.TEXT,
        )
        error?.let { Text(it, style = Logros.type.body, color = Logros.palette.danger) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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
                            val r = viewModel.link(profile, apiKey)
                            if (r is LinkResult.Error) error = r.message
                        } finally {
                            busy = false
                        }
                    }
                },
            )
        }
    }
}
