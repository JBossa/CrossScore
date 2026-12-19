package dev.logros.ui.tierlists

import dev.logros.core.model.GameKey
import dev.logros.data.repo.TierDraft
import dev.logros.data.repo.TierListGame
import dev.logros.data.repo.TierListRepository
import dev.logros.data.repo.TierListView
import dev.logros.ui.games.catalog.foldGameTitle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EditorTier(val id: Long, val name: String, val color: String, val games: List<TierListGame>) {
    val usesDarkText = TierListTexts.usesDarkText(color)
}

data class TierListEditorState(
    val view: TierListView? = null,
    val loaded: Boolean = false,
    val unrankedFilter: String = "",
    val message: String? = null,
) {
    val missing get() = loaded && view == null
    val title get() = view?.name.orEmpty()
    val tiers = view?.tiers.orEmpty().map { EditorTier(it.id, it.name, it.color, it.games) }
    val unranked: List<TierListGame> = view?.unranked.orEmpty().let { games ->
        val query = foldGameTitle(unrankedFilter.trim())
        if (query.isEmpty()) games else games.filter { query in foldGameTitle(it.game.title) }
    }
}

class TierListEditorViewModel(val id: Long, repo: TierListRepository, scope: CoroutineScope) : TierListActions(repo) {
    private val mutableState = MutableStateFlow(TierListEditorState())
    val state: StateFlow<TierListEditorState> = mutableState.asStateFlow()

    init {
        scope.launch {
            val loadError = "No se pudo cargar la tier list."
            repo.observeList(id).collect { result ->
                result.onFailure { reportFailure(loadError, it) }.onSuccess { view ->
                    mutableState.update { state ->
                        state.copy(view = view, loaded = true, message = state.message.takeUnless { it == loadError })
                    }
                }
            }
        }
    }

    override fun showMessage(message: String?) {
        mutableState.update { it.copy(message = message) }
    }

    fun setUnrankedFilter(value: String) {
        mutableState.update { it.copy(unrankedFilter = value) }
    }

    suspend fun move(key: GameKey, tierId: Long?, index: Int) =
        attempt { repo.place(id, key, tierId, index) } != null

    suspend fun add(key: GameKey) = attempt { repo.add(id, key) } != null

    suspend fun remove(key: GameKey) = attempt { repo.remove(id, key) } != null

    suspend fun saveTiers(tiers: List<TierDraft>) = attempt { repo.setTiers(id, tiers) } != null
}
