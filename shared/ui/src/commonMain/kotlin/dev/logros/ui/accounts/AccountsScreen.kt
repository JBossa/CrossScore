package dev.logros.ui.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import dev.logros.core.model.Account
import dev.logros.core.model.Platform
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.SyncError
import dev.logros.data.repo.SyncErrorKind
import dev.logros.data.secrets.SecretKeys
import dev.logros.data.secrets.SecretStore
import dev.logros.data.sync.SyncEngine
import dev.logros.ui.components.InitialFocus
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.sync.syncMessages as syncResultMessages
import dev.logros.ui.sync.syncProgressText
import dev.logros.ui.sync.syncStatus
import dev.logros.ui.link.AccountLinker
import dev.logros.ui.link.LinkResult
import dev.logros.ui.link.NETWORK_ERROR_MESSAGE
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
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
fun AccountsScreen(
    repo: AchievementRepository,
    engine: SyncEngine,
    secrets: SecretStore,
    linker: AccountLinker,
    appScope: CoroutineScope,
    onLinkRa: () -> Unit,
    onLinkSteam: () -> Unit,
    onLinkPsn: () -> Unit,
    onLinkXbox: () -> Unit,
    /** Plataforma cuyo botón "Vincular" recibe el foco al entrar (la de la pantalla de vincular de la que se vuelve). */
    focusPlatform: Platform? = null,
) {
    val accounts by remember(repo) { repo.observeAccounts() }.collectAsState(emptyList<Account>())
    val errors by remember(repo) { repo.observeSyncErrors() }.collectAsState(emptyMap())
    val syncing by engine.isSyncing.collectAsState()
    val progress by engine.progress.collectAsState()
    // Plataformas vinculadas (secretos presentes); se relee tras desvincular.
    var linked by remember { mutableStateOf<Set<Platform>>(emptySet()) }
    var reload by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var syncMessages by remember { mutableStateOf<List<String>>(emptyList()) }
    var syncStatusText by remember { mutableStateOf<String?>(null) }
    val linkRequesters = remember { rows.associate { it.platform to FocusRequester() } }
    InitialFocus(linkRequesters.getValue(focusPlatform ?: rows.first().platform))

    LaunchedEffect(reload) {
        linked = rows.filter { row -> row.secretKeys.all { !secrets.get(it).isNullOrBlank() } }.map { it.platform }.toSet()
    }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Cuentas", style = MaterialTheme.typography.headlineSmall)
        rows.forEach { row ->
            val isLinked = row.platform in linked
            val username = accounts.firstOrNull { it.platform == row.platform }?.username
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(row.label, style = MaterialTheme.typography.titleMedium)
                    val error = errors[row.platform]
                    Text(
                        accountStatusText(isLinked, username, error),
                        color = if (isLinked && error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                }
                // Vincular y desvincular esperan a la sincronización (el motor además la detiene, ver runExclusive).
                // Sin disponibilidad los botones siguen enfocables (PadButton): con mando, deshabilitar el enfocado
                // dejaría la pantalla sin foco.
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
                        appScope.launch { // AppScope: salir de la pantalla no interrumpe el desvinculado
                            try {
                                val r = linker.unlink(row.platform, row.secretKeys)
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
        if (syncing) Text(WAITING_FOR_SYNC_MESSAGE, style = MaterialTheme.typography.bodySmall)
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        syncStatusText?.let { Text(it) }
        syncMessages.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            PadButton(
                text = "Sincronizar",
                active = !syncing,
                onClick = {
                    syncStatusText = null
                    syncMessages = emptyList()
                    appScope.launch { // AppScope: salir de la pantalla no cancela la sincronización
                        val results = engine.syncAll()
                        syncMessages = syncResultMessages(results)
                        syncStatusText = syncStatus(results, repo.observeGames(null).first().size)
                    }
                },
            )
            if (syncing) Text(syncProgressText(progress))
        }
    }
}
