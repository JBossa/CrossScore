package dev.logros.ui.tierlists

import dev.logros.core.log.AppLog
import dev.logros.data.repo.CoreInputException
import dev.logros.data.repo.TierListImport
import dev.logros.data.repo.TierListRepository
import dev.logros.data.repo.TierListSource
import dev.logros.data.repo.TierListSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TierListsState(
    val items: List<TierListSummary> = emptyList(),
    val loaded: Boolean = false,
    val message: String? = null,
) {
    val isEmpty get() = items.isEmpty()
}

/** Acciones compartidas por la galería y el editor, sin observar dos veces la biblioteca. */
abstract class TierListActions(protected val repo: TierListRepository) {
    abstract fun showMessage(message: String?)

    internal fun reportFailure(message: String, cause: Throwable) {
        when (cause) {
            is CancellationException -> throw cause
            is CoreInputException -> showMessage(cause.message)
            else -> {
                AppLog.error("tierlists", message, cause)
                showMessage(message)
            }
        }
    }

    suspend fun update(id: Long, name: String, source: TierListSource): Boolean =
        attempt { repo.update(id, name.trim(), source) } != null

    suspend fun delete(id: Long) = attempt { repo.delete(id) } != null

    suspend fun export(id: Long): String? = attempt { repo.export(id) }

    suspend fun import(json: String): TierListImport? = attempt {
        repo.import(json).also { result ->
            if (result.skipped > 0) showMessage(TierListTexts.skippedMessage(result.skipped))
        }
    }

    protected suspend fun <T> attempt(action: suspend () -> T): T? {
        showMessage(null)
        return try {
            action()
        } catch (e: Exception) {
            reportFailure("No se pudo completar la operación con la tier list.", e)
            null
        }
    }
}

class TierListsViewModel(repo: TierListRepository, scope: CoroutineScope) : TierListActions(repo) {
    private val mutableState = MutableStateFlow(TierListsState())
    val state: StateFlow<TierListsState> = mutableState.asStateFlow()

    init {
        scope.launch {
            val loadError = "No se pudieron cargar las tier lists."
            repo.observeLists().collect { result ->
                result.onFailure { reportFailure(loadError, it) }.onSuccess { lists ->
                    mutableState.update { state ->
                        state.copy(items = lists, loaded = true, message = state.message.takeUnless { it == loadError })
                    }
                }
            }
        }
    }

    override fun showMessage(message: String?) {
        mutableState.update { it.copy(message = message) }
    }

    suspend fun create(name: String, source: TierListSource): Long? = attempt { repo.create(name.trim(), source) }
}
