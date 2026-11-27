package dev.logros.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.logros.data.art.ArtStatus
import dev.logros.data.secrets.SecretKeys
import dev.logros.data.secrets.SecretStore
import dev.logros.ui.components.InitialFocus
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.components.fieldColors
import dev.logros.ui.components.fieldFocusHalo
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.focusGlow
import dev.logros.ui.design.glass
import dev.logros.ui.theme.AccentColor
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape
import dev.logros.ui.theme.PillShape
import dev.logros.ui.theme.ThemeMode
import dev.logros.ui.theme.themeModeLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

enum class SettingsPart { APPEARANCE, ACCOUNTS, STEAMGRIDDB, SYNC }

fun settingsModeTag(m: ThemeMode): String = "settings.mode.${m.name}"
fun settingsAccentTag(a: AccentColor): String = "settings.accent.${a.name}"
const val SETTINGS_SGDB_FIELD_TAG = "settings.sgdb.field"
const val SETTINGS_SGDB_SAVE_TAG = "settings.sgdb.save"
const val SETTINGS_SGDB_REMOVE_TAG = "settings.sgdb.remove"
const val SETTINGS_SYNC_NOW_TAG = "settings.sync.now"

private val SwatchSize = 36.dp
private val SwatchRingGap = 3.dp
private val SwatchRingWidth = 2.dp

/**
 * Ajustes: una columna desplazable de tarjetas de vidrio (Apariencia, Cuentas, SteamGridDB, Sincronización).
 * Foco inicial: el primer elemento de [focusPart]; sin él, el modo elegido. Guardar o quitar la clave de SteamGridDB
 * corre en [appScope], y después [onSgdbKeyChanged], también en [appScope] (que puede no ser el hilo de la UI): salir
 * de Ajustes enseguida no cancela ninguno de los dos.
 */
@Composable
fun SettingsScreen(
    appearance: Appearance,
    onMode: (ThemeMode) -> Unit,
    onAccent: (AccentColor) -> Unit,
    secrets: SecretStore,
    appScope: CoroutineScope,
    lastSyncText: String,
    syncNotice: String? = null,
    onSyncNow: () -> Unit,
    accounts: @Composable () -> Unit,
    focusPart: SettingsPart? = null,
    sgdbStatus: ArtStatus? = null,
    onSgdbKeyChanged: () -> Unit = {},
) {
    val modeRequesters = remember { ThemeMode.entries.associateWith { FocusRequester() } }
    val accountsRequester = remember { FocusRequester() }
    val sgdbRequester = remember { FocusRequester() }
    val syncRequester = remember { FocusRequester() }
    // El modo elegido al entrar, una sola vez: elegir otro (con el ratón) no vuelve a pedir el foco.
    val initialMode = remember { appearance.mode }

    when (focusPart) {
        null, SettingsPart.APPEARANCE -> InitialFocus(modeRequesters.getValue(initialMode))
        SettingsPart.STEAMGRIDDB -> InitialFocus(sgdbRequester)
        SettingsPart.SYNC -> InitialFocus(syncRequester)
        SettingsPart.ACCOUNTS -> InitialFocus(accountsRequester)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SettingsCard("Apariencia", LogrosIcons.Palette) {
            SectionLabel("Modo")
            Row(
                Modifier.background(Logros.palette.track, PillShape).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ThemeMode.entries.forEach { m ->
                    ModeSegment(m, selected = m == appearance.mode, onClick = { onMode(m) }, requester = modeRequesters.getValue(m))
                }
            }
            SectionLabel("Acento")
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                AccentColor.entries.forEach { a ->
                    AccentSwatch(a, selected = a == appearance.accent, onClick = { onAccent(a) })
                }
            }
        }
        SettingsCard("Cuentas", LogrosIcons.Profiles) {
            Box(
                Modifier.fillMaxWidth()
                    .focusRequester(accountsRequester)
                    .focusGroup(),
            ) { accounts() }
        }
        SettingsCard("SteamGridDB (opcional)", LogrosIcons.Key) {
            SteamGridDbPart(secrets, appScope, sgdbRequester, sgdbStatus, onSgdbKeyChanged)
        }
        SettingsCard("Sincronización", LogrosIcons.Sync) {
            Text(lastSyncText, style = Logros.type.body, color = Logros.palette.textMuted)
            syncNotice?.let { Text(it, style = Logros.type.body, color = Logros.palette.text) }
            PadButton(
                text = "Sincronizar ahora",
                onClick = onSyncNow,
                modifier = Modifier.testTag(SETTINGS_SYNC_NOW_TAG).focusRequester(syncRequester),
            )
        }
    }
}

/** Tarjeta de vidrio con título e icono de acento. */
@Composable
fun SettingsCard(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    val p = Logros.palette
    Column(
        Modifier.fillMaxWidth().glass(PanelShape).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, contentDescription = null, tint = p.accentLine, modifier = Modifier.size(22.dp))
            Text(title, style = Logros.type.title, color = p.text)
        }
        content()
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = Logros.type.label, color = Logros.palette.textMuted)
}

@Composable
private fun ModeSegment(mode: ThemeMode, selected: Boolean, onClick: () -> Unit, requester: FocusRequester) {
    val p = Logros.palette
    Box(
        Modifier
            .testTag(settingsModeTag(mode))
            .focusRequester(requester)
            .focusGlow(PillShape, grow = false)
            .then(if (selected) Modifier.background(p.accentFill, PillShape) else Modifier)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(themeModeLabel(mode), style = Logros.type.label, color = if (selected) p.onAccent else p.text)
    }
}

@Composable
private fun AccentSwatch(accent: AccentColor, selected: Boolean, onClick: () -> Unit) {
    val p = Logros.palette
    Box(
        Modifier
            .size(SwatchSize)
            .testTag(settingsAccentTag(accent))
            .semantics { contentDescription = accent.label }
            .focusGlow(CircleShape)
            // Elegido: anillo fuera de la muestra, separado de ella y en el color del texto (en claro el trazo del
            // acento es el mismo relleno de la muestra: un borde encima no se vería). Va bajo el halo de foco.
            .then(
                if (selected) {
                    Modifier.drawBehind {
                        val width = SwatchRingWidth.toPx()
                        val radius = size.minDimension / 2 + SwatchRingGap.toPx() + width / 2
                        drawCircle(p.text, radius = radius, style = Stroke(width))
                    }
                } else {
                    Modifier
                },
            )
            .background(accent.fill, CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(LogrosIcons.Check, contentDescription = null, tint = p.onAccent, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun SteamGridDbPart(
    secrets: SecretStore,
    appScope: CoroutineScope,
    requester: FocusRequester,
    status: ArtStatus?,
    onKeyChanged: () -> Unit,
) {
    val p = Logros.palette
    val scope = rememberCoroutineScope()
    var value by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(false) }
    LaunchedEffect(secrets) {
        val key = secrets.get(SecretKeys.SGDB_API_KEY)
        if (!key.isNullOrBlank() && value.isEmpty()) {
            value = key
            saved = true
        }
    }
    Text("Clave de API para descargar carátulas y fondos de SteamGridDB.", style = Logros.type.body, color = p.textMuted)
    OutlinedTextField(
        value = value, onValueChange = { value = it }, label = { Text("Clave de SteamGridDB") },
        singleLine = true, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        modifier = Modifier.widthIn(max = 420.dp).testTag(SETTINGS_SGDB_FIELD_TAG).focusRequester(requester).fieldFocusHalo(),
        colors = fieldColors(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PadButton(
            text = "Guardar",
            active = value.isNotBlank(),
            modifier = Modifier.testTag(SETTINGS_SGDB_SAVE_TAG),
            onClick = {
                val key = value.trim()
                // Guardar y avisar en el ámbito de la app (salir de Ajustes no lo cancela); la pantalla solo se entera
                // al acabar.
                val done = appScope.launch {
                    secrets.put(SecretKeys.SGDB_API_KEY, key)
                    onKeyChanged()
                }
                scope.launch {
                    done.join()
                    saved = true
                }
            },
        )
        PadButton(
            text = "Quitar",
            style = PadButtonStyle.OUTLINED,
            active = saved,
            modifier = Modifier.testTag(SETTINGS_SGDB_REMOVE_TAG),
            onClick = {
                val done = appScope.launch {
                    secrets.remove(SecretKeys.SGDB_API_KEY)
                    onKeyChanged()
                }
                scope.launch {
                    done.join()
                    value = ""
                    saved = false
                }
            },
        )
    }
    if (saved && status == ArtStatus.INVALID_KEY) {
        Text("Clave no válida", style = Logros.type.body, color = p.danger)
    } else if (saved) {
        Text("Clave guardada", style = Logros.type.body, color = p.textMuted)
    }
    Text("Arte: SteamGridDB", style = Logros.type.label, color = p.textMuted)
}
