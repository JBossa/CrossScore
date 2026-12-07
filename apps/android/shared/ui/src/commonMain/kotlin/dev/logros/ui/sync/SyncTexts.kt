package dev.logros.ui.sync

import dev.logros.core.connector.ConnectorError
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.data.sync.ArtRunProgress
import dev.logros.data.sync.PlatformRunProgress
import dev.logros.data.sync.PlatformSyncResult
import dev.logros.data.sync.SyncPhase
import dev.logros.data.sync.SyncProgress
import dev.logros.ui.link.NETWORK_ERROR_MESSAGE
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

fun percentLabel(percent: Double?): String {
    if (percent == null) return "—"
    val rounded = percent.roundToInt()
    return "${if (percent < 100) rounded.coerceAtMost(99) else rounded}%"
}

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

/** Etiqueta auxiliar del estado detallado de una plataforma durante o tras una sincronización. */
fun platformRunProgressText(progress: PlatformRunProgress): String = when (progress.phase) {
    SyncPhase.PENDING -> "En espera"
    SyncPhase.PROFILE -> "Perfil…"
    SyncPhase.GAMES -> "Lista de juegos…"
    SyncPhase.DETAILS -> if (progress.total > 0) "Detalles ${progress.done}/${progress.total}" else "Detalles…"
    SyncPhase.DONE -> when {
        progress.skipped > 0 -> "Completado (${progress.skipped} omitidos)"
        progress.gamesUpdated == 1 -> "1 juego actualizado"
        progress.gamesUpdated > 1 -> "${progress.gamesUpdated} juegos actualizados"
        else -> "Al día"
    }
    SyncPhase.FAILED -> progress.error?.let(::syncErrorMessage) ?: "Error al sincronizar"
    SyncPhase.STOPPED -> "Detenida"
}

/** Etiqueta auxiliar de la fase de descarga de arte. */
fun artRunProgressText(art: ArtRunProgress): String? = when {
    !art.active -> null
    art.total > 0 -> "Arte ${art.done}/${art.total}"
    else -> "Buscando arte…"
}
