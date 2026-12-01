package dev.logros.ui.games

import dev.logros.core.model.Platform
import dev.logros.core.art.GameArt
import dev.logros.core.model.GameKey
import dev.logros.data.art.GameArtRepository
import dev.logros.data.repo.AchievementRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/** Lista de juegos: combina lo guardado en el repositorio con plataforma, filtro y orden elegidos. */
class GameListViewModel(repo: AchievementRepository, artRepo: GameArtRepository?, scope: CoroutineScope) {
    private val _query = MutableStateFlow(GameListQuery())
    val query: StateFlow<GameListQuery> = _query.asStateFlow()

    val rows: StateFlow<List<GameRowUi>> =
        combine(
            repo.observeGameList(),
            artRepo?.observeArt() ?: flowOf(emptyMap<GameKey, GameArt>()),
            _query,
        ) { entries, art, q -> applyQuery(entries, q).map { toRowUi(it, art[it.game.key]) } }
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    fun setPlatform(p: Platform?) = _query.update { it.copy(platform = p) }
    fun setFilter(f: GameFilter) = _query.update { it.copy(filter = f) }
    fun cycleSort() = _query.update { it.copy(sort = it.sort.next()) }
}
