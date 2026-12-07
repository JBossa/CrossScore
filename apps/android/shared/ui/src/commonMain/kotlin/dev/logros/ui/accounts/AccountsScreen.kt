package dev.logros.ui.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.TileShape
import dev.logros.ui.theme.lineOf
import dev.logros.core.model.Account
import dev.logros.core.model.Platform
import dev.logros.data.link.AccountService
import dev.logros.data.link.LinkResult
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.SyncError
import dev.logros.data.repo.SyncErrorKind
import dev.logros.data.secrets.SecretKeys
import dev.logros.data.secrets.SecretStore
import dev.logros.data.sync.SyncEngine
import dev.logros.ui.components.InitialFocus
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.link.NETWORK_ERROR_MESSAGE
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Texto del estado de una cuenta; el error guardado de la última sincronización tiene prioridad. */
fun accountStatusText(linked: Boolean, username: String?, error: SyncError?): String = when {
    !linked -> "No vinculada"
    error != null -> error.message ?: when (error.kind) {
        SyncErrorKind.NETWORK -> NETWORK_ERROR_MESSAGE
        SyncErrorKind.RATE_LIMITED -> "Demasiadas peticiones; se reintentará en la próxima sincronización."
        SyncErrorKind.UNEXPECTED -> "Error al sincronizar"
        SyncErrorKind.UNAUTHORIZED -> "Vuelve a vincular la cuenta"
    }
    username != null -> "Vinculada como $username"
    else -> "Vinculada"
}

const val WAITING_FOR_SYNC_MESSAGE = "Esperando a que termine la sincronización…"

private class PlatformRow(val platform: Platform, val label: String, val secretKeys: List<String>)

private val rows = listOf(
    PlatformRow(Platform.RETROACHIEVEMENTS, "RetroAchievements", listOf(SecretKeys.RA_USERNAME, SecretKeys.RA_API_KEY)),
    PlatformRow(Platform.STEAM, "Steam", listOf(SecretKeys.STEAM_ID, SecretKeys.STEAM_API_KEY)),
    PlatformRow(Platform.PSN, "PlayStation", listOf(SecretKeys.PSN_TOKENS)),
    PlatformRow(Platform.XBOX, "Xbox", listOf(SecretKeys.XBOX_TOKENS)),
)

@Composable
fun AccountsCard(
    repo: AchievementRepository,
    engine: SyncEngine,
    secrets: SecretStore,
    accountService: AccountService,
    appScope: CoroutineScope,
    onLinkRa: () -> Unit,
    onLinkSteam: () -> Unit,
    onLinkPsn: () -> Unit,
    onLinkXbox: () -> Unit,
    /** Plataforma cuyo botón "Vincular" recibe el foco al entrar (la de la pantalla de vincular de la que se vuelve). */
    focusPlatform: Platform? = null,
    focusFirstAvailable: Boolean = false,
) {
    val accounts by remember(repo) { repo.observeAccounts() }.collectAsState(emptyList<Account>())
    val errors by remember(repo) { repo.observeSyncErrors() }.collectAsState(emptyMap())
    val syncing by engine.isSyncing.collectAsState()
    // Plataformas vinculadas (secretos presentes); se relee tras desvincular.
    var linked by remember { mutableStateOf<Set<Platform>>(emptySet()) }
    var linkedLoaded by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val linkRequesters = remember { rows.associate { it.platform to FocusRequester() } }

    LaunchedEffect(reload) {
        linked = rows.filter { row -> row.secretKeys.all { !secrets.get(it).isNullOrBlank() } }.map { it.platform }.toSet()
        linkedLoaded = true
    }
    val initialFocus = remember(focusPlatform, focusFirstAvailable, linkedLoaded) {
        focusPlatform ?: if (focusFirstAvailable && linkedLoaded) {
            rows.firstOrNull { it.platform !in linked }?.platform ?: rows.first().platform
        } else null
    }
    if (initialFocus != null) InitialFocus(linkRequesters.getValue(initialFocus))

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        rows.forEach { row ->
            val isLinked = row.platform in linked
            val username = accounts.firstOrNull { it.platform == row.platform }?.username
            val error = errors[row.platform]
            val hasError = isLinked && error != null
            val rowMod = if (hasError) {
                Modifier
                    .fillMaxWidth()
                    .background(Logros.palette.danger.copy(alpha = 0.08f), TileShape)
                    .border(1.dp, Logros.palette.danger.copy(alpha = 0.45f), TileShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            } else {
                Modifier.fillMaxWidth()
            }
            val identity: @Composable (Modifier) -> Unit = { modifier ->
                Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PlatformTag(row.platform)
                    Column {
                        Text(row.label, style = Logros.type.body.copy(fontWeight = FontWeight.SemiBold), color = Logros.palette.lineOf(row.platform))
                        Text(
                            accountStatusText(isLinked, username, error),
                            style = Logros.type.label, color = if (hasError) Logros.palette.danger else Logros.palette.textMuted,
                        )
                    }
                }
            }
            val actions: @Composable () -> Unit = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // PadButton conserva el foco del mando mientras termina la sincronización.
                    PadButton(
                        text = if (isLinked) "Volver a vincular" else "Vincular",
                        active = !syncing,
                        modifier = Modifier.focusRequester(linkRequesters.getValue(row.platform)),
                        onClick = when (row.platform) {
                            Platform.RETROACHIEVEMENTS -> onLinkRa
                            Platform.STEAM -> onLinkSteam
                            Platform.PSN -> onLinkPsn
                            Platform.XBOX -> onLinkXbox
                        },
                    )
                    PadButton(
                        text = "Desvincular",
                        style = PadButtonStyle.OUTLINED,
                        active = isLinked && !busy && !syncing,
                        onClick = {
                            busy = true
                            message = null
                            appScope.launch {
                                try {
                                    val r = accountService.unlink(row.platform)
                                    if (r is LinkResult.Error) message = r.message
                                } finally {
                                    reload++
                                    busy = false
                                }
                            }
                        },
                    )
                }
            }
            BoxWithConstraints(rowMod) {
                if (maxWidth >= 530.dp) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        identity(Modifier.weight(1f))
                        actions()
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        identity(Modifier.fillMaxWidth())
                        actions()
                    }
                }
            }
        }
        if (syncing) Text(WAITING_FOR_SYNC_MESSAGE, style = Logros.type.label, color = Logros.palette.textMuted)
        message?.let { Text(it, style = Logros.type.label, color = Logros.palette.danger) }
    }
}
