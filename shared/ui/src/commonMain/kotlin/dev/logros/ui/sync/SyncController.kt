package dev.logros.ui.sync

import dev.logros.data.repo.AchievementRepository
import dev.logros.data.sync.SyncEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Aviso de la sincronización para la barra lateral; un error ([isError]) no caduca. */
data class SyncNotice(val text: String, val isError: Boolean = false)

/** Sincronización global (Y / F5) en AppScope; [status] = texto para la barra lateral. */
class SyncController(
    private val engine: SyncEngine,
    private val repo: AchievementRepository,
    private val scope: CoroutineScope,
) {
    private val running = MutableStateFlow(false)
    private val _status = MutableStateFlow<SyncNotice?>(null)

    /**
     * `true` desde [syncNow] hasta que acaba del todo, aviso final incluido: un rato más que `SyncEngine.isSyncing`.
     * Mientras tanto otro [syncNow] no hace nada; quien quiera sincronizar otra vez después espera a que los dos estén
     * en `false`.
     */
    val busy: StateFlow<Boolean> = running.asStateFlow()

    /** [syncProgressText] mientras sincroniza; luego [syncStatus] o, como error, el primer mensaje de error. */
    val status: StateFlow<SyncNotice?> = _status

    /**
     * No hace nada si ya está sincronizando, también si la sincronización la lanzó otro (el botón de Cuentas, la
     * primera tras vincular o el worker): si no, quedaría encolada otra completa (llamadas de más a las API).
     */
    fun syncNow() {
        if (engine.isSyncing.value) return
        if (!running.compareAndSet(false, true)) return
        _status.value = SyncNotice(syncProgressText(engine.progress.value))
        scope.launch {
            try {
                val progressJob: Job = launch { engine.progress.collect { _status.value = SyncNotice(syncProgressText(it)) } }
                val results = try {
                    engine.syncAll()
                } finally {
                    progressJob.cancelAndJoin()
                }
                val ok = syncStatus(results, repo.observeGames(null).first().size)
                _status.value = ok?.let(::SyncNotice)
                    ?: syncMessages(results).firstOrNull()?.let { SyncNotice(it, isError = true) }
            } finally {
                running.value = false
            }
        }
    }

    /** Descarga solo el arte pendiente de SteamGridDB sin volver a consultar las plataformas. */
    fun syncArtNow() {
        if (engine.isSyncing.value) return
        if (!running.compareAndSet(false, true)) return
        _status.value = SyncNotice("Buscando carátulas…")
        scope.launch {
            try {
                val progressJob: Job = launch {
                    engine.runSnapshot.collect { snap ->
                        artRunProgressText(snap.art)?.let { _status.value = SyncNotice(it) }
                    }
                }
                try {
                    engine.syncArtOnly()
                } finally {
                    progressJob.cancelAndJoin()
                }
                val art = engine.runSnapshot.value.art
                _status.value = SyncNotice(
                    when {
                        art.total == 0 -> "Todas las carátulas están al día."
                        art.done == 1 -> "Carátula actualizada (1/1)"
                        else -> "Carátulas actualizadas (${art.done}/${art.total})"
                    },
                )
            } finally {
                running.value = false
            }
        }
    }
}
