package dev.logros.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import dev.logros.ui.components.InitialFocus
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.components.fieldColors
import dev.logros.ui.components.fieldFocusHalo
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.games.catalog.IgdbCatalog
import dev.logros.ui.theme.Logros
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun IgdbSettings(catalog: IgdbCatalog, requester: FocusRequester) {
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val clientField = remember { FocusRequester() }
    var configured by remember(catalog) { mutableStateOf<Boolean?>(null) }
    var editing by remember(catalog) { mutableStateOf(false) }
    var busy by remember(catalog) { mutableStateOf(false) }
    var clientId by remember(catalog) { mutableStateOf("") }
    var clientSecret by remember(catalog) { mutableStateOf("") }
    var error by remember(catalog) { mutableStateOf<String?>(null) }

    LaunchedEffect(catalog) {
        try {
            configured = catalog.isConfigured()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            configured = false
            error = "No se pudo leer la conexión de IGDB."
        }
    }

    fun closeEditor() {
        editing = false
        clientId = ""
        clientSecret = ""
        error = null
    }

    fun update(connect: Boolean) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                if (connect) catalog.connect(clientId.trim(), clientSecret.trim()) else catalog.disconnect()
                configured = connect
                closeEditor()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = if (connect) "No se pudo conectar. Revisa las credenciales de Twitch y tu conexión."
                else "No se pudo desconectar IGDB."
            } finally {
                busy = false
            }
        }
    }

    SettingsCard("IGDB", LogrosIcons.Key) {
        Text(
            "Busca juegos para el backlog y completa sus fichas con información de IGDB.",
            color = Logros.palette.textMuted,
            style = Logros.type.body,
        )
        Text(
            when (configured) {
                true -> "Conectado"
                false -> "Sin conectar"
                null -> "Comprobando conexión…"
            },
            color = Logros.palette.text,
        )
        if (editing) {
            InitialFocus(clientField)
            OutlinedTextField(
                value = clientId,
                onValueChange = { clientId = it },
                label = { Text("Client ID de Twitch") },
                singleLine = true,
                enabled = !busy,
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().focusRequester(clientField).fieldFocusHalo(),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                colors = fieldColors(),
            )
            OutlinedTextField(
                value = clientSecret,
                onValueChange = { clientSecret = it },
                label = { Text("Secreto de la aplicación") },
                singleLine = true,
                enabled = !busy,
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().fieldFocusHalo(),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                colors = fieldColors(),
            )
        }
        error?.let { Text(it, color = Logros.palette.danger, style = Logros.type.body) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (editing) {
                PadButton(
                    text = if (busy) "Conectando…" else "Conectar",
                    onClick = { update(true) },
                    active = !busy && clientId.isNotBlank() && clientSecret.isNotBlank(),
                )
                PadButton("Cancelar", onClick = ::closeEditor, active = !busy, style = PadButtonStyle.OUTLINED)
                PadButton("Consola de Twitch", style = PadButtonStyle.OUTLINED, onClick = {
                    runCatching { uriHandler.openUri("https://dev.twitch.tv/console/apps") }
                })
            } else {
                PadButton(
                    text = if (configured == true) "Editar conexión" else "Configurar",
                    onClick = { error = null; editing = true },
                    active = configured != null && !busy,
                    modifier = Modifier.focusRequester(requester),
                )
                if (configured == true) {
                    PadButton("Desconectar", onClick = { update(false) }, active = !busy, style = PadButtonStyle.OUTLINED)
                }
            }
        }
    }
}
