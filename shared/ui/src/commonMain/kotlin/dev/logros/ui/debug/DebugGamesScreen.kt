package dev.logros.ui.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.logros.core.connector.ConnectorError
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.GameWithProgress
import dev.logros.data.sync.PlatformSyncResult
import dev.logros.data.sync.SyncEngine
import dev.logros.data.sync.SyncProgress
import dev.logros.ui.link.NETWORK_ERROR_MESSAGE
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

fun awardLabel(kind: RaAwardKind): String = when (kind) {
    RaAwardKind.MASTERED -> "Masterizado"
    RaAwardKind.COMPLETED -> "Completado"
    RaAwardKind.BEATEN_HARDCORE -> "Terminado (hardcore)"
    RaAwardKind.BEATEN_SOFTCORE -> "Terminado (softcore)"
}

fun platformLabel(platform: Platform): String = when (platform) {
    Platform.RETROACHIEVEMENTS -> "RA"
    Platform.STEAM -> "Steam"
    Platform.PSN -> "PSN"
    Platform.XBOX -> "Xbox"
}

fun percentLabel(percent: Double?): String = percent?.let { "${it.roundToInt()}%" } ?: "—"

fun syncErrorMessage(error: ConnectorError): String = when (error) {
    is ConnectorError.Unauthorized -> error.message ?: "Error al sincronizar"
    is ConnectorError.Network -> NETWORK_ERROR_MESSAGE
    else -> "Error al sincronizar"
}

/** Mensajes tras sincronizar: errores por plataforma y juegos omitidos (se reintentan la próxima vez). */
fun syncMessages(results: Map<Platform, PlatformSyncResult>): List<String> =
    results.values.mapNotNull { r ->
        when (r) {
            is PlatformSyncResult.Failed -> syncErrorMessage(r.error)
            is PlatformSyncResult.Ok -> when {
                r.skipped == 1 -> "1 juego omitido"
                r.skipped > 1 -> "${r.skipped} juegos omitidos"
                else -> null
            }
            PlatformSyncResult.Stopped -> null
        }
    }

const val SYNC_STOPPED_MESSAGE = "Sincronización detenida por un cambio de cuenta; se completará en la próxima."

/** Confirmación tras sincronizar; `null` si alguna plataforma falló (los errores ya se muestran). */
fun syncStatus(results: Map<Platform, PlatformSyncResult>, gameCount: Int): String? = when {
    results.isEmpty() -> "No hay cuentas vinculadas para sincronizar."
    results.values.any { it is PlatformSyncResult.Failed } -> null
    results.values.any { it == PlatformSyncResult.Stopped } -> SYNC_STOPPED_MESSAGE
    gameCount == 0 -> "Sincronizado. Aún no hay juegos en tu cuenta."
    gameCount == 1 -> "Sincronizado: 1 juego"
    else -> "Sincronizado: $gameCount juegos"
}

/** Texto mientras se sincroniza; muestra cuántos detalles van si se conoce el total. */
fun syncProgressText(progress: SyncProgress): String =
    if (progress.total > 0) "Sincronizando ${progress.done}/${progress.total}" else "Sincronizando…"

@Composable
fun DebugGamesScreen(repo: AchievementRepository, engine: SyncEngine, appScope: CoroutineScope, onBack: () -> Unit = {}) {
    val games by remember(repo) { repo.observeGames(null) }.collectAsState(emptyList())
    val progress by engine.progress.collectAsState()
    val syncing by engine.isSyncing.collectAsState()
    var errors by remember { mutableStateOf<List<String>>(emptyList()) }
    var status by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onBack) { Text("Cuentas") }
            Button(
                enabled = !syncing,
                onClick = {
                    status = null
                    appScope.launch { // AppScope: salir de la pantalla no cancela la sincronización
                        val results = engine.syncAll()
                        errors = syncMessages(results)
                        status = syncStatus(results, repo.observeGames(null).first().size)
                    }
                },
            ) { Text("Sincronizar") }
            if (syncing) Text(syncProgressText(progress))
        }
        status?.let { Text(it) }
        errors.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(games, key = { it.game.key.toString() }) { GameRow(it) }
        }
    }
}

@Composable
private fun GameRow(g: GameWithProgress) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f)) {
            Text(g.game.title, style = MaterialTheme.typography.bodyLarge)
            Text(
                listOfNotNull(platformLabel(g.game.key.platform), g.game.subPlatform).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Text("${g.base.earned}/${g.base.total}")
        Text(percentLabel(g.base.percent))
        g.raAward?.let { Text(awardLabel(it.kind)) }
    }
}
