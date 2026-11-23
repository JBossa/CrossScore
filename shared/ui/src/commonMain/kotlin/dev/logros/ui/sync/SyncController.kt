package dev.logros.ui.sync

import dev.logros.data.repo.AchievementRepository
import dev.logros.data.sync.SyncEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Sincronización global (Y / F5) en AppScope; [status] = texto para la barra inferior. */
class SyncController(
    private val engine: SyncEngine,
    private val repo: AchievementRepository,
    private val scope: CoroutineScope,
) {
    private val running = MutableStateFlow(false)
    private val _status = MutableStateFlow<String?>(null)

    /** [syncProgressText] mientras sincroniza; luego [syncStatus] o el primer mensaje de error. */
    val status: StateFlow<String?> = _status

    /**
     * No hace nada si ya está sincronizando, también si la sincronización la lanzó otro (el botón de Cuentas, la
     * primera tras vincular o el worker): si no, quedaría encolada otra completa (llamadas de más a las API).
     */
    fun syncNow() {
        if (engine.isSyncing.value) return
        if (!running.compareAndSet(false, true)) return
        _status.value = syncProgressText(engine.progress.value)
        scope.launch {
            try {
                val progressJob: Job = launch { engine.progress.collect { _status.value = syncProgressText(it) } }
                val results = try {
                    engine.syncAll()
                } finally {
                    progressJob.cancelAndJoin()
                }
                _status.value = syncStatus(results, repo.observeGames(null).first().size)
                    ?: syncMessages(results).firstOrNull()
            } finally {
                running.value = false
            }
        }
    }
}
