package dev.logros.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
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
import dev.logros.data.settings.SyncInterval
import dev.logros.data.settings.UserPreferences
import dev.logros.data.sync.ArtRunProgress
import dev.logros.data.sync.SyncPhase
import dev.logros.data.sync.SyncRunSnapshot
import dev.logros.ui.components.InitialFocus
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.components.fieldColors
import dev.logros.ui.components.fieldFocusHalo
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.Pill
import dev.logros.ui.design.PillEmphasis
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.catalog.IgdbCatalog
import dev.logros.ui.sync.platformLabel
import dev.logros.ui.sync.platformRunProgressText
import dev.logros.ui.theme.AccentColor
import dev.logros.ui.theme.Logros
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.secondary.CompanionSettings
import dev.logros.ui.theme.PanelShape
import dev.logros.ui.theme.PillShape
import dev.logros.ui.theme.ThemeMode
import dev.logros.ui.theme.themeModeLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

enum class SettingsPart { APPEARANCE, ACCOUNTS, STEAMGRIDDB, IGDB, SYNC }

const val SGDB_API_KEY_URL = "https://www.steamgriddb.com/profile/preferences/api"

fun settingsModeTag(m: ThemeMode): String = "settings.mode.${m.name}"
fun settingsAccentTag(a: AccentColor): String = "settings.accent.${a.name}"
fun settingsSyncIntervalTag(i: SyncInterval): String = "settings.sync.interval.${i.name}"
const val SETTINGS_SGDB_FIELD_TAG = "settings.sgdb.field"
const val SETTINGS_SGDB_SAVE_TAG = "settings.sgdb.save"
const val SETTINGS_SGDB_EDIT_TAG = "settings.sgdb.edit"
const val SETTINGS_SGDB_REMOVE_TAG = "settings.sgdb.remove"
const val SETTINGS_SGDB_LINK_TAG = "settings.sgdb.link"
const val SETTINGS_SGDB_DOWNLOAD_TAG = "settings.sgdb.download"
const val SETTINGS_SYNC_NOW_TAG = "settings.sync.now"
const val SETTINGS_LOG_VERBOSE_TAG = "settings.log.verbose"
const val SETTINGS_LOG_SHARE_TAG = "settings.log.share"

private val SwatchSize = 36.dp
private val SwatchRingGap = 3.dp
private val SwatchRingWidth = 2.dp

fun syncIntervalLabel(interval: SyncInterval): String = when (interval) {
    SyncInterval.MINUTES_30 -> "30 min"
    SyncInterval.HOURS_1 -> "1 h"
    SyncInterval.HOURS_2 -> "2 h"
    SyncInterval.HOURS_6 -> "6 h"
    SyncInterval.HOURS_12 -> "12 h"
    SyncInterval.MANUAL -> "Manual"
}

/**
 * Ajustes de la app en una columna desplazable.
 */
@OptIn(ExperimentalLayoutApi::class)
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
    onDownloadArt: () -> Unit = {},
    preferences: UserPreferences = UserPreferences(),
    onSyncInterval: (SyncInterval) -> Unit = {},
    runSnapshot: SyncRunSnapshot = SyncRunSnapshot(),
    verboseLogging: Boolean = false,
    onVerboseLoggingChange: (Boolean) -> Unit = {},
    onShareLogs: () -> Unit = {},
    igdbCatalog: IgdbCatalog? = null,
    onPinWidget: ((HomeWidget) -> Boolean)? = null,
    companionSettings: CompanionSettings? = null,
) {
    val modeRequesters = remember { ThemeMode.entries.associateWith { FocusRequester() } }
    val accountsRequester = remember { FocusRequester() }
    val sgdbRequester = remember { FocusRequester() }
    val igdbRequester = remember { FocusRequester() }
    val syncRequester = remember { FocusRequester() }
    // El modo elegido al entrar, una sola vez: elegir otro (con el ratón) no vuelve a pedir el foco.
    val initialMode = remember { appearance.mode }

    when (focusPart) {
        null, SettingsPart.APPEARANCE -> InitialFocus(modeRequesters.getValue(initialMode))
        SettingsPart.STEAMGRIDDB -> InitialFocus(sgdbRequester)
        SettingsPart.IGDB -> InitialFocus(if (igdbCatalog != null) igdbRequester else sgdbRequester)
        SettingsPart.SYNC -> InitialFocus(syncRequester)
        SettingsPart.ACCOUNTS -> InitialFocus(accountsRequester)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Ajustes", style = Logros.type.display, color = Logros.palette.text, modifier = Modifier.padding(horizontal = 10.dp))
        SettingsCard("Apariencia", LogrosIcons.Palette) {
            SectionLabel("Modo")
            FlowRow(
                Modifier.background(Logros.palette.track, PillShape).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ThemeMode.entries.forEach { m ->
                    ModeSegment(m, selected = m == appearance.mode, onClick = { onMode(m) }, requester = modeRequesters.getValue(m))
                }
            }
            SectionLabel("Acento")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AccentColor.entries.forEach { a ->
                    AccentSwatch(a, selected = a == appearance.accent, onClick = { onAccent(a) })
                }
            }
        }
        if (companionSettings != null) {
            SettingsCard("Pantalla secundaria", LogrosIcons.Widgets) {
                Row(
                    Modifier.fillMaxWidth().focusGlow(PanelShape, grow = false).toggleable(
                        value = companionSettings.enabled,
                        role = Role.Switch,
                        onValueChange = companionSettings.onEnabledChange,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Mostrar panel auxiliar", style = Logros.type.body, color = Logros.palette.text)
                        Text(
                            when {
                                companionSettings.showing -> "Pantalla secundaria activa"
                                !companionSettings.available -> "Sin pantalla secundaria compatible"
                                companionSettings.enabled -> "Pantalla secundaria no disponible"
                                else -> "Panel auxiliar desactivado"
                            },
                            style = Logros.type.label,
                            color = Logros.palette.textMuted,
                        )
                    }
                    Switch(checked = companionSettings.enabled, onCheckedChange = null)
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
            SteamGridDbPart(
                secrets = secrets,
                appScope = appScope,
                requester = sgdbRequester,
                status = sgdbStatus,
                artProgress = runSnapshot.art,
                syncing = runSnapshot.running,
                onKeyChanged = onSgdbKeyChanged,
                onDownloadArt = onDownloadArt,
            )
        }
        if (igdbCatalog != null) IgdbSettings(igdbCatalog, igdbRequester)
        if (onPinWidget != null) {
            SettingsCard("Widgets de inicio", LogrosIcons.Widgets) {
                var pinHelp by remember { mutableStateOf(false) }
                Text("Agrega un widget a la pantalla de inicio de Android.", style = Logros.type.body, color = Logros.palette.textMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HomeWidget.entries.forEach { widget ->
                        PadButton(widget.title, style = PadButtonStyle.OUTLINED, onClick = { pinHelp = !onPinWidget(widget) })
                    }
                }
                if (pinHelp) Text(
                    "Mantén pulsado un espacio vacío en la pantalla de inicio y busca CrossScore en Widgets.",
                    style = Logros.type.body,
                    color = Logros.palette.textMuted,
                )
            }
        }
        SettingsCard("Sincronización", LogrosIcons.Sync) {
            SectionLabel("Frecuencia automática")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SyncInterval.entries.forEach { interval ->
                    val selected = preferences.syncInterval == interval
                    SelectableChip(
                        text = syncIntervalLabel(interval),
                        selected = selected,
                        tag = settingsSyncIntervalTag(interval),
                        onClick = { onSyncInterval(interval) },
                    )
                }
            }
            Text(lastSyncText, style = Logros.type.body, color = Logros.palette.textMuted)
            syncNotice?.let { Text(it, style = Logros.type.body, color = Logros.palette.text) }
            if (runSnapshot.platforms.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    runSnapshot.platforms.values.forEach { progress ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PlatformTag(progress.platform, size = 20.dp)
                            Text(
                                "${platformLabel(progress.platform)} · ${platformRunProgressText(progress)}",
                                style = Logros.type.label,
                                color = if (progress.phase == SyncPhase.FAILED) Logros.palette.danger else Logros.palette.textMuted,
                            )
                        }
                    }
                }
            }
            PadButton(
                text = "Sincronizar ahora",
                onClick = onSyncNow,
                active = !runSnapshot.running,
                modifier = Modifier.testTag(SETTINGS_SYNC_NOW_TAG).focusRequester(syncRequester),
            )
        }
        SettingsCard("Registros", LogrosIcons.Logs) {
            val p = Logros.palette
            Row(
                Modifier
                    .fillMaxWidth()
                    .testTag(SETTINGS_LOG_VERBOSE_TAG)
                    .focusGlow(PanelShape, grow = false)
                    .toggleable(
                        value = verboseLogging,
                        role = Role.Switch,
                        onValueChange = onVerboseLoggingChange,
                    )
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Registro detallado", style = Logros.type.body, color = p.text)
                    Text(
                        "Guarda más detalles para diagnosticar problemas. Ocupa más espacio.",
                        style = Logros.type.label,
                        color = p.textMuted,
                    )
                }
                Switch(
                    checked = verboseLogging,
                    onCheckedChange = null,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = p.onAccent,
                        checkedTrackColor = p.accentFill,
                        uncheckedThumbColor = p.textMuted,
                        uncheckedTrackColor = p.track,
                        uncheckedBorderColor = p.outline,
                    ),
                )
            }
            PadButton(
                text = "Compartir registros",
                style = PadButtonStyle.OUTLINED,
                onClick = onShareLogs,
                modifier = Modifier.testTag(SETTINGS_LOG_SHARE_TAG),
            )
        }
    }
}

/** Tarjeta de vidrio con título e icono de acento. */
@Composable
fun SettingsCard(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    val p = Logros.palette
    GlassPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(icon, contentDescription = null, tint = p.accentLine, modifier = Modifier.size(20.dp))
                Text(title, style = Logros.type.title, color = p.text)
            }
            content()
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = Logros.type.label, color = Logros.palette.textMuted)
}

@Composable
private fun SelectableChip(text: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    Pill(
        text = text,
        emphasis = if (selected) PillEmphasis.ACCENT else PillEmphasis.GLASS,
        modifier = Modifier
            .testTag(tag)
            .focusGlow(PillShape, grow = false)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    )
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SteamGridDbPart(
    secrets: SecretStore,
    appScope: CoroutineScope,
    requester: FocusRequester,
    status: ArtStatus?,
    artProgress: ArtRunProgress,
    syncing: Boolean,
    onKeyChanged: () -> Unit,
    onDownloadArt: () -> Unit,
) {
    val p = Logros.palette
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val fieldRequester = remember { FocusRequester() }
    var value by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf<Boolean?>(null) }
    var editing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(secrets) {
        try {
            saved = !secrets.get(SecretKeys.SGDB_API_KEY).isNullOrBlank()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            saved = false
            error = "No se pudo leer la conexión de SteamGridDB."
        }
    }

    fun closeEditor() {
        value = ""
        editing = false
        error = null
    }

    fun save(key: String?) {
        if (busy) return
        busy = true
        error = null
        val operation = appScope.async {
            try {
                if (key == null) secrets.remove(SecretKeys.SGDB_API_KEY)
                else secrets.put(SecretKeys.SGDB_API_KEY, key)
                onKeyChanged()
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        }
        scope.launch {
            try {
                if (operation.await()) {
                    saved = key != null
                    closeEditor()
                } else {
                    error = "No se pudo actualizar la conexión de SteamGridDB."
                }
            } finally {
                busy = false
            }
        }
    }

    Text(
        "Descarga carátulas, fondos y logos para tus juegos.",
        style = Logros.type.body,
        color = p.textMuted,
    )
    Text(
        when {
            saved == null -> "Comprobando conexión…"
            saved == false -> "Sin conectar"
            status == ArtStatus.INVALID_KEY -> "Clave no válida"
            else -> "Conectado"
        },
        style = Logros.type.body,
        color = if (saved == true && status == ArtStatus.INVALID_KEY) p.danger else p.text,
    )
    if (editing) {
        InitialFocus(fieldRequester)
        OutlinedTextField(
            value = value,
            onValueChange = { value = it },
            label = { Text("Clave de SteamGridDB") },
            singleLine = true,
            enabled = !busy,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            modifier = Modifier.widthIn(max = 420.dp).testTag(SETTINGS_SGDB_FIELD_TAG).focusRequester(fieldRequester).fieldFocusHalo(),
            colors = fieldColors(),
        )
    }
    error?.let { Text(it, style = Logros.type.body, color = p.danger) }
    if (artProgress.active) {
        val label = if (artProgress.total > 0) "Descargando carátulas ${artProgress.done}/${artProgress.total}…"
        else "Buscando carátulas…"
        Text(label, style = Logros.type.label, color = p.accentLine)
        if (artProgress.total > 0) {
            ProgressBar(
                fraction = (artProgress.done.toFloat() / artProgress.total).coerceIn(0f, 1f),
                color = p.accentLine,
                height = 5.dp,
                trackColor = p.track,
            )
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (editing) {
            PadButton(
                text = if (busy) "Guardando…" else "Guardar",
                active = !busy && value.isNotBlank(),
                modifier = Modifier.testTag(SETTINGS_SGDB_SAVE_TAG),
                onClick = { save(value.trim()) },
            )
            PadButton("Cancelar", style = PadButtonStyle.OUTLINED, active = !busy, onClick = ::closeEditor)
        } else {
            PadButton(
                text = if (saved == true) "Editar conexión" else "Configurar",
                style = PadButtonStyle.OUTLINED,
                active = saved != null && !busy,
                modifier = Modifier.testTag(SETTINGS_SGDB_EDIT_TAG).focusRequester(requester),
                onClick = {
                    error = null
                    editing = true
                },
            )
            if (saved == true) {
                PadButton(
                    text = "Descargar carátulas ahora",
                    active = !busy && !syncing && status != ArtStatus.INVALID_KEY,
                    modifier = Modifier.testTag(SETTINGS_SGDB_DOWNLOAD_TAG),
                    onClick = onDownloadArt,
                )
                PadButton(
                    text = "Desconectar",
                    style = PadButtonStyle.OUTLINED,
                    active = !busy && !syncing,
                    modifier = Modifier.testTag(SETTINGS_SGDB_REMOVE_TAG),
                    onClick = { save(null) },
                )
            }
        }
        PadButton(
            text = "Obtener clave de API en SteamGridDB",
            style = PadButtonStyle.TEXT,
            modifier = Modifier.testTag(SETTINGS_SGDB_LINK_TAG),
            onClick = { runCatching { uriHandler.openUri(SGDB_API_KEY_URL) } },
        )
    }
}
