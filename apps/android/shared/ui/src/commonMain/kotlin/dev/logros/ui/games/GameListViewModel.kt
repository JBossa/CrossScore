package dev.logros.ui.games

import dev.logros.core.art.GameArt
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.art.GameArtRepository
import dev.logros.data.repo.AchievementRepository
import dev.logros.ui.games.catalog.GameCatalogLoader
import dev.logros.ui.games.catalog.catalogAttempt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** Filas de la lista junto con la consulta con la que se calcularon. */
data class GameListing(val query: GameListQuery, val rows: List<GameRowUi>)

/** Lista de juegos: combina lo guardado en el repositorio con plataforma, filtro y orden elegidos. */
@OptIn(FlowPreview::class)
class GameListViewModel(
    repo: AchievementRepository,
    artRepo: GameArtRepository?,
    scope: CoroutineScope,
    artDebounce: Duration = 150.milliseconds,
    catalog: GameCatalogLoader? = null,
) {
    private val _query = MutableStateFlow(GameListQuery())

    /** Lo pedido (se actualiza al momento); [listing] lo sigue en cuanto se recalculan las filas. */
    val query: StateFlow<GameListQuery> = _query.asStateFlow()
    private val entries = repo.observeGameList(includeGroupProgress = true).shareIn(scope, SharingStarted.Eagerly, replay = 1)

    init {
        if (catalog != null) scope.launch {
            combine(
                entries.map { rows -> rows.map { Triple(it.game.key, it.game.title, it.game.subPlatform) } }
                    .distinctUntilChanged(),
                catalog.configurationChanges,
            ) { games, _ -> games }.collectLatest { games ->
                catalog.removeUnownedCovers(games.map { it.first }.toSet())
                for ((key, title, subPlatform) in games) {
                    if (catalogAttempt { catalog.load(key, title, subPlatform) }.isFailure) break
                }
            }
        }
    }

    // La primera emisión del arte entra al instante; ráfagas posteriores (descarga masiva de SteamGridDB)
    // se agrupan con [artDebounce] para evitar decenas de reordenamientos por segundo.
    private val art: Flow<Map<GameKey, GameArt>> = if (artRepo == null) {
        flowOf(emptyMap())
    } else {
        var emittedFirst = false
        artRepo.observeArt()
            .distinctUntilChanged()
            .let { flow ->
                if (artDebounce > Duration.ZERO) {
                    flow.debounce {
                        if (!emittedFirst) {
                            emittedFirst = true
                            0L
                        } else {
                            artDebounce.inWholeMilliseconds
                        }
                    }
                } else {
                    flow
                }
            }
    }

    /**
     * Null hasta la primera lectura del repositorio. Cada consulta nueva da una lista nueva aunque sus filas no cambien:
     * así la pantalla sabe cuándo las filas ya son las de lo pedido.
     */
    val listing: StateFlow<GameListing?> =
        combine(
            entries,
            art,
            _query,
            catalog?.coverUrls?.debounce(150.milliseconds) ?: flowOf(emptyMap()),
        ) { rows, artMap, q, covers ->
            GameListing(q, applyQuery(rows, q).map { toRowUi(it, artMap[it.game.key], covers[it.game.key]) })
        }
            .stateIn(scope, SharingStarted.Eagerly, null)

    val rows: StateFlow<List<GameRowUi>> =
        listing.map { it?.rows.orEmpty() }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    internal fun companionEditions(key: GameKey): Flow<List<GameLibraryEdition>> =
        combine(entries, art) { rows, assets -> libraryEditions(key, rows, assets) }.distinctUntilChanged()

    internal fun companionTime(
        key: GameKey,
        zone: TimeZone = TimeZone.currentSystemDefault(),
    ): Flow<GameTimeBreakdown> = entries.map { rows ->
        rows.firstOrNull { it.game.key == key }?.let { libraryTimeBreakdown(it, zone) } ?: GameTimeBreakdown()
    }.distinctUntilChanged()

    fun setPlatform(p: Platform?) = _query.update { it.copy(platform = p) }
    fun setFilter(f: GameFilter) = _query.update { it.copy(filter = f) }
    fun setSort(sort: GameSort) = _query.update { it.copy(sort = sort) }
    fun setSearch(search: String) = _query.update { it.copy(search = search) }
    fun cycleSort() = _query.update { it.copy(sort = it.sort.next()) }
}
