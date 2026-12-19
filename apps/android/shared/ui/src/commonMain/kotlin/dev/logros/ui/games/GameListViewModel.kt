package dev.logros.ui.games

import dev.logros.core.art.GameArt
import dev.logros.core.metrics.isCompleted
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.art.GameArtRepository
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.GameListEntry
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

/** Filas de la lista junto con la consulta con la que se calcularon y, en la Vitrina, su podio. */
data class GameListing(val query: GameListQuery, val rows: List<GameRowUi>, val podio: PodioUi? = null)

/** Lista de juegos: combina lo guardado en el repositorio con plataforma, filtro y orden elegidos. */
@OptIn(FlowPreview::class)
class GameListViewModel private constructor(
    private val entries: Flow<List<GameListEntry>>,
    internal val art: Flow<Map<GameKey, GameArt>>,
    private val covers: Flow<Map<GameKey, String>>,
    scope: CoroutineScope,
    hallOfFame: Boolean,
) {
    constructor(
        repo: AchievementRepository,
        artRepo: GameArtRepository?,
        scope: CoroutineScope,
        artDebounce: Duration = 150.milliseconds,
        catalog: GameCatalogLoader? = null,
    ) : this(
        entries = repo.observeGameList(includeGroupProgress = true).shareIn(scope, SharingStarted.Eagerly, replay = 1),
        art = observeLibraryArt(artRepo, artDebounce).shareIn(scope, SharingStarted.Eagerly, replay = 1),
        covers = catalog?.coverUrls?.debounce(150.milliseconds)?.shareIn(scope, SharingStarted.Eagerly, replay = 1)
            ?: flowOf(emptyMap()),
        scope = scope,
        hallOfFame = false,
    ) {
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

    internal fun forHallOfFame(scope: CoroutineScope): GameListViewModel =
        GameListViewModel(entries, art, covers, scope, hallOfFame = true)

    private val _query = MutableStateFlow(GameListQuery(hallOfFame = hallOfFame))

    /** Lo pedido (se actualiza al momento); [listing] lo sigue en cuanto se recalculan las filas. */
    val query: StateFlow<GameListQuery> = _query.asStateFlow()

    internal val sortOptions = if (hallOfFame) listOf(GameSort.RECENT, GameSort.ALPHA) else GameSort.entries

    /**
     * Null hasta la primera lectura del repositorio. Cada consulta nueva da una lista nueva aunque sus filas no cambien:
     * así la pantalla sabe cuándo las filas ya son las de lo pedido.
     */
    val listing: StateFlow<GameListing?> =
        combine(entries, art, _query, covers) { rows, artMap, q, coverMap ->
            GameListing(q, applyQuery(rows, q).map {
                toRowUi(it, artMap[it.game.key], coverMap[it.game.key], q.usesGlobalProgress)
            }, if (q.hallOfFame) podio(rows) else null)
        }
            .stateIn(scope, SharingStarted.Eagerly, null)

    val rows: StateFlow<List<GameRowUi>> =
        listing.map { it?.rows.orEmpty() }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** La galería usa la misma biblioteca sin filtros y el criterio de completado base del core. */
    internal fun completedPreviews(keys: Set<GameKey>): Flow<Set<GameKey>> = entries.map { rows ->
        rows.asSequence().filter { it.game.key in keys && isCompleted(it.base, it.platinumAt != null, it.raAward?.kind) }
            .map { it.game.key }.toSet()
    }.distinctUntilChanged()

    /** Biblioteca completa para añadir juegos, incluso si están ocultos por los filtros de Juegos. */
    internal fun libraryGames() = entries.map { rows -> rows.map { it.game } }.distinctUntilChanged()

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
    fun cycleSort() = _query.update { q ->
        q.copy(sort = sortOptions[(sortOptions.indexOf(q.sort) + 1) % sortOptions.size])
    }
}

// La primera emisión entra al instante; las descargas masivas de arte se agrupan.
@OptIn(FlowPreview::class)
private fun observeLibraryArt(artRepo: GameArtRepository?, delay: Duration): Flow<Map<GameKey, GameArt>> {
    val art = artRepo?.observeArt()?.distinctUntilChanged() ?: return flowOf(emptyMap())
    if (delay <= Duration.ZERO) return art

    var emittedFirst = false
    return art.debounce {
        if (emittedFirst) delay.inWholeMilliseconds else {
            emittedFirst = true
            0L
        }
    }
}
