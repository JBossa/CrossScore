package dev.logros.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.logros.core.model.Platform
import dev.logros.data.art.ArtStatus
import dev.logros.data.repo.DatabaseStats
import dev.logros.data.repo.GameListEntry
import dev.logros.data.secrets.SecretKeys
import dev.logros.data.secrets.SecretStore
import dev.logros.data.settings.MAX_STEAM_SHOWCASE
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
import dev.logros.ui.design.DataChip
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.Pill
import dev.logros.ui.design.PillEmphasis
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.focusGlow
import dev.logros.ui.design.glass
import dev.logros.ui.games.formatThousands
import dev.logros.ui.sync.platformLabel
import dev.logros.ui.sync.platformRunProgressText
import dev.logros.ui.theme.AccentColor
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape
import dev.logros.ui.theme.PillShape
import dev.logros.ui.theme.ThemeMode
import dev.logros.ui.theme.themeModeLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

enum class SettingsPart { APPEARANCE, ACCOUNTS, STEAMGRIDDB, SYNC }

const val SGDB_API_KEY_URL = "https://www.steamgriddb.com/profile/preferences/api"

fun settingsModeTag(m: ThemeMode): String = "settings.mode.${m.name}"
fun settingsAccentTag(a: AccentColor): String = "settings.accent.${a.name}"
fun settingsSyncIntervalTag(i: SyncInterval): String = "settings.sync.interval.${i.name}"
fun settingsPrimaryPlatformTag(p: Platform?): String = "settings.profile.primary.${p?.name ?: "AUTO"}"
fun settingsSteamShowcaseTag(gameId: String): String = "settings.profile.showcase.$gameId"
const val SETTINGS_SGDB_FIELD_TAG = "settings.sgdb.field"
const val SETTINGS_SGDB_SAVE_TAG = "settings.sgdb.save"
const val SETTINGS_SGDB_EDIT_TAG = "settings.sgdb.edit"
const val SETTINGS_SGDB_REMOVE_TAG = "settings.sgdb.remove"
const val SETTINGS_SGDB_LINK_TAG = "settings.sgdb.link"
const val SETTINGS_SGDB_DOWNLOAD_TAG = "settings.sgdb.download"
const val SETTINGS_SYNC_NOW_TAG = "settings.sync.now"

private val SwatchSize = 36.dp
private val SwatchRingGap = 3.dp
private val SwatchRingWidth = 2.dp
private const val SHOWCASE_PICKER_LIMIT = 12

fun syncIntervalLabel(interval: SyncInterval): String = when (interval) {
    SyncInterval.MINUTES_30 -> "30 min"
    SyncInterval.HOURS_1 -> "1 h"
    SyncInterval.HOURS_2 -> "2 h"
    SyncInterval.HOURS_6 -> "6 h"
    SyncInterval.HOURS_12 -> "12 h"
    SyncInterval.MANUAL -> "Manual"
}

/**
 * Ajustes: columna desplazable de tarjetas de vidrio (Apariencia, Cuentas, Preferencias de perfil,
 * SteamGridDB, Sincronización y Base de datos local).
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
    linkedPlatforms: List<Platform> = emptyList(),
    onPrimaryPlatform: (Platform?) -> Unit = {},
    eligibleSteamGames: List<GameListEntry> = emptyList(),
    onSteamShowcase: (List<String>) -> Unit = {},
    runSnapshot: SyncRunSnapshot = SyncRunSnapshot(),
    dbStats: DatabaseStats? = null,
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
        if (linkedPlatforms.isNotEmpty()) {
            SettingsCard("Preferencias de perfil", LogrosIcons.Tune) {
                ProfilePreferencesPart(
                    preferences = preferences,
                    linkedPlatforms = linkedPlatforms,
                    onPrimaryPlatform = onPrimaryPlatform,
                    eligibleSteamGames = eligibleSteamGames,
                    onSteamShowcase = onSteamShowcase,
                )
            }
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
        if (dbStats != null) {
            SettingsCard("Base de datos local", LogrosIcons.Storage) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DataChip("Cuentas", formatThousands(dbStats.accounts))
                    DataChip("Juegos", "${formatThousands(dbStats.gamesWithDetail)}/${formatThousands(dbStats.gamesTotal)} detalle")
                    DataChip("Carátulas", formatThousands(dbStats.gamesWithArt))
                    DataChip("Logros", formatThousands(dbStats.achievementsTotal))
                    DataChip("Desbloqueos", formatThousands(dbStats.unlocksTotal))
                    if (dbStats.unlocksUndated > 0) {
                        DataChip("Sin fecha", formatThousands(dbStats.unlocksUndated))
                    }
                }
            }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfilePreferencesPart(
    preferences: UserPreferences,
    linkedPlatforms: List<Platform>,
    onPrimaryPlatform: (Platform?) -> Unit,
    eligibleSteamGames: List<GameListEntry>,
    onSteamShowcase: (List<String>) -> Unit,
) {
    SectionLabel("Cuenta principal (saludo y perfil inicial)")
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SelectableChip(
            text = "Automático",
            selected = preferences.primaryPlatform == null,
            tag = settingsPrimaryPlatformTag(null),
            onClick = { onPrimaryPlatform(null) },
        )
        linkedPlatforms.forEach { platform ->
            SelectableChip(
                text = platformLabel(platform),
                selected = preferences.primaryPlatform == platform,
                tag = settingsPrimaryPlatformTag(platform),
                onClick = { onPrimaryPlatform(platform) },
            )
        }
    }

    if (Platform.STEAM in linkedPlatforms && eligibleSteamGames.isNotEmpty()) {
        SectionLabel("Expositor de completista de Steam (máx. $MAX_STEAM_SHOWCASE juegos)")
        Text(
            "Elige hasta $MAX_STEAM_SHOWCASE juegos al 100% para fijar el orden; si queda vacío se eligen automáticamente por rareza.",
            style = Logros.type.label,
            color = Logros.palette.textMuted,
        )
        val current = preferences.steamShowcaseGameIds
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SelectableChip(
                text = "Automático",
                selected = current.isEmpty(),
                tag = settingsSteamShowcaseTag("AUTO"),
                onClick = { onSteamShowcase(emptyList()) },
            )
            eligibleSteamGames.take(SHOWCASE_PICKER_LIMIT).forEach { entry ->
                val id = entry.game.key.externalId
                val order = current.indexOf(id)
                val selected = order >= 0
                val label = if (selected) "${order + 1}. ${entry.game.title}" else entry.game.title
                Pill(
                    text = label,
                    emphasis = if (selected) PillEmphasis.ACCENT else PillEmphasis.GLASS,
                    modifier = Modifier
                        .testTag(settingsSteamShowcaseTag(id))
                        .focusGlow(PillShape, grow = false)
                        .selectable(
                            selected = selected,
                            role = Role.Checkbox,
                            onClick = {
                                val next = if (selected) {
                                    current - id
                                } else if (current.size < MAX_STEAM_SHOWCASE) {
                                    current + id
                                } else {
                                    current.drop(1) + id
                                }
                                onSteamShowcase(next)
                            },
                        ),
                )
            }
        }
    }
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
    var value by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }

    LaunchedEffect(secrets) {
        val key = secrets.get(SecretKeys.SGDB_API_KEY)
        if (!key.isNullOrBlank()) {
            saved = true
            // Si el usuario ya empezó a escribir mientras cargaba el almacén, mantener el campo abierto.
            if (value.isNotEmpty()) editing = true
        }
    }

    Text(
        "Clave de API para descargar carátulas, portadas y logos en alta resolución desde SteamGridDB.",
        style = Logros.type.body,
        color = p.textMuted,
    )
    Row(
        Modifier
            .testTag(SETTINGS_SGDB_LINK_TAG)
            .focusGlow(PillShape, grow = false)
            .background(p.accentSoft, PillShape)
            .clickable(role = Role.Button) { runCatching { uriHandler.openUri(SGDB_API_KEY_URL) } }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(LogrosIcons.OpenInNew, contentDescription = null, tint = p.accentLine, modifier = Modifier.size(16.dp))
        Text(
            "Obtener clave de API en SteamGridDB",
            style = Logros.type.label,
            color = p.accentLine,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }

    if (saved && !editing) {
        // Estado colapsado (igual que las cuentas vinculadas): nunca deja el token expuesto en pantalla.
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (status == ArtStatus.INVALID_KEY) "Clave no válida" else "Clave guardada",
                    style = Logros.type.body,
                    color = if (status == ArtStatus.INVALID_KEY) p.danger else p.text,
                )
                Text(
                    if (status == ArtStatus.INVALID_KEY) {
                        "SteamGridDB rechazó la clave; cámbiala para descargar carátulas."
                    } else {
                        "Token protegido en el almacén seguro del dispositivo."
                    },
                    style = Logros.type.label,
                    color = p.textMuted,
                )
            }
        }
        if (artProgress.active) {
            val label = if (artProgress.total > 0) {
                "Descargando carátulas ${artProgress.done}/${artProgress.total}…"
            } else {
                "Buscando carátulas…"
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PadButton(
                text = if (artProgress.active) "Descargando carátulas…" else "Descargar carátulas ahora",
                active = !syncing && status != ArtStatus.INVALID_KEY,
                modifier = Modifier.testTag(SETTINGS_SGDB_DOWNLOAD_TAG).focusRequester(requester),
                onClick = onDownloadArt,
            )
            PadButton(
                text = "Cambiar clave",
                style = PadButtonStyle.OUTLINED,
                active = !syncing,
                modifier = Modifier.testTag(SETTINGS_SGDB_EDIT_TAG),
                onClick = {
                    value = ""
                    editing = true
                },
            )
            PadButton(
                text = "Quitar",
                style = PadButtonStyle.OUTLINED,
                active = !syncing,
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
                        editing = false
                    }
                },
            )
        }
    } else {
        OutlinedTextField(
            value = value,
            onValueChange = { value = it },
            label = { Text("Clave de SteamGridDB") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            modifier = Modifier.widthIn(max = 420.dp).testTag(SETTINGS_SGDB_FIELD_TAG).focusRequester(requester).fieldFocusHalo(),
            colors = fieldColors(),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PadButton(
                text = "Guardar",
                active = value.isNotBlank(),
                modifier = Modifier.testTag(SETTINGS_SGDB_SAVE_TAG),
                onClick = {
                    val key = value.trim()
                    val done = appScope.launch {
                        secrets.put(SecretKeys.SGDB_API_KEY, key)
                        onKeyChanged()
                    }
                    scope.launch {
                        done.join()
                        value = ""
                        saved = true
                        editing = false
                    }
                },
            )
            if (editing) {
                PadButton(
                    text = "Cancelar",
                    style = PadButtonStyle.OUTLINED,
                    onClick = {
                        value = ""
                        editing = false
                    },
                )
            } else {
                PadButton(
                    text = "Quitar",
                    style = PadButtonStyle.OUTLINED,
                    active = false,
                    modifier = Modifier.testTag(SETTINGS_SGDB_REMOVE_TAG),
                    onClick = {},
                )
            }
        }
    }
    Text("Arte: SteamGridDB", style = Logros.type.label, color = p.textMuted)
}
