package dev.logros.ui.home

import dev.logros.core.art.GameArt
import dev.logros.core.model.Account
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.art.GameArtRepository
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.GameListEntry
import dev.logros.data.repo.RecentUnlock
import dev.logros.data.repo.SyncError
import dev.logros.data.settings.UserPreferencesRepository
import dev.logros.ui.games.lectorDeDetalle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.TimeZone
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

private class Core(
    val accounts: List<Account>,
    val games: List<GameListEntry>,
    val states: Map<Platform, Instant>,
    val errors: Map<Platform, SyncError>,
    val now: Instant,
)

private class Extras(
    val art: Map<GameKey, GameArt>,
    val unlocks: List<RecentUnlock>,
    val activity: Activity,
    val preferredPrimary: Platform?,
)

private data class Activity(val weekly: List<Int>, val daily: List<HomeActivityDay>)

/**
 * Estado del Inicio: combina cuentas, lista de juegos, sincronizaciones, errores, arte y actividad del repositorio.
 * Un ticker vuelve a calcular el "hace X" cada [tick] aunque los datos no cambien. Sin [artRepo], el arte queda vacío.
 *
 * También guarda qué destacado se ve ([featuredIndex], L1/R1): el ViewModel vive en `AppContent`, así que al volver de
 * un juego el Inicio sigue en el mismo.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    repo: AchievementRepository,
    artRepo: GameArtRepository?,
    scope: CoroutineScope,
    clock: Clock = Clock.System,
    tick: Duration = 1.minutes,
    zone: TimeZone = TimeZone.currentSystemDefault(),
    prefs: UserPreferencesRepository? = null,
) {
    internal val leerDetalle = lectorDeDetalle(repo, artRepo)

    // Un solo ticker compartido: el estado, la gráfica y su cota lo leen sin crear cada uno el suyo.
    private val now: Flow<Instant> = flow {
        while (true) {
            emit(clock.now())
            delay(tick)
        }
    }.shareIn(scope, SharingStarted.Eagerly, 1)

    // La cota de la gráfica solo cambia al empezar una semana: no se vuelve a suscribir en cada tick. El conteo se
    // hace fuera del hilo principal y solo emite si el resultado cambia (la consulta re-emite con cada escritura).
    private val activity: Flow<Activity> = now.map { weeklySince(it, zone) }.distinctUntilChanged().flatMapLatest { since ->
        repo.observeUnlockTimes(since).combine(now) { times, at ->
            Activity(weeklyCounts(times, at, zone), dailyCounts(times, at, zone))
        }
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    private val extras: Flow<Extras> = combine(
        artRepo?.observeArt() ?: flowOf(emptyMap()),
        repo.observeRecentUnlocks(ACTIVITY_LIMIT),
        activity,
        prefs?.primaryPlatform ?: flowOf(null),
        ) { art, unlocks, counts, primary -> Extras(art, unlocks, counts, primary) }

    // Qué juego se ve de destacado (null = el primero de la lista). Se guarda el juego y no la posición: una
    // sincronización que reordene la actividad no cambia el destacado bajo los dedos.
    private val selectedFeaturedKey = MutableStateFlow<GameKey?>(null)

    val state: StateFlow<HomeUi?> = run {
        var lastIndex = 0
        combine(
            combine(
                repo.observeAccounts(), repo.observeGameList(), repo.observeSyncStates(), repo.observeSyncErrors(), now,
                ::Core,
            ),
            extras,
            selectedFeaturedKey,
        ) { c, x, selectedKey ->
            val base = buildHomeUi(
                c.accounts, c.games, c.states, c.errors, c.now,
                x.art, x.unlocks, x.activity.weekly, x.preferredPrimary, x.activity.daily,
            )
            val list = base.featured
            val at = selectedKey?.let { k -> list.indexOfFirst { it.key == k }.takeIf { it >= 0 } }
            val index = (at ?: if (selectedKey == null) 0 else lastIndex).coerceIn(0, list.lastIndex.coerceAtLeast(0))
            lastIndex = index
            base.copy(
                featuredIndex = index,
                featuredKey = list.getOrNull(index)?.key,
            ) as HomeUi?
        }.stateIn(scope, SharingStarted.Eagerly, null)
    }

    /**
     * Posición del destacado que se ve en [HomeUi.featured], derivada atómicamente de [state].
     */
    val featuredIndex: StateFlow<Int> = state
        .map { it?.featuredIndex ?: 0 }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, 0)

    /**
     * L1/R1: el destacado anterior ([by] = -1) o el siguiente (+1), sin dar la vuelta. Si la lista encogió, se cuenta
     * desde el último que queda.
     */
    fun stepFeatured(by: Int) {
        val ui = state.value ?: return
        val list = ui.featured
        if (list.isEmpty()) return
        val current = selectedFeaturedKey.value?.let { k -> list.indexOfFirst { it.key == k }.takeIf { it >= 0 } }
            ?: ui.featuredIndex.coerceIn(0, list.lastIndex)
        selectFeatured(list[(current + by).coerceIn(0, list.lastIndex)].key)
    }

    fun selectFeatured(key: GameKey) {
        selectedFeaturedKey.value = key
    }

    /** Vuelve al primer destacado (el Inicio empieza de nuevo). */
    fun resetFeatured() {
        selectedFeaturedKey.value = null
    }
}
