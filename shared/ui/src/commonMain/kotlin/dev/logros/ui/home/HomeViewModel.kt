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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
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

private class Extras(val art: Map<GameKey, GameArt>, val unlocks: List<RecentUnlock>, val weekly: List<Int>)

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
) {
    private val now: Flow<Instant> = flow {
        while (true) {
            emit(clock.now())
            delay(tick)
        }
    }

    // La cota de la gráfica solo cambia al empezar una semana: no se vuelve a suscribir en cada tick. El conteo se
    // hace fuera del hilo principal y solo emite si el resultado cambia (la consulta re-emite con cada escritura).
    private val weekly: Flow<List<Int>> = now.map { weeklySince(it, zone) }.distinctUntilChanged().flatMapLatest { since ->
        repo.observeUnlockTimes(since).combine(now) { times, at -> weeklyCounts(times, at, zone) }
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    private val extras: Flow<Extras> = combine(
        artRepo?.observeArt() ?: flowOf(emptyMap()),
        repo.observeRecentUnlocks(ACTIVITY_LIMIT),
        weekly,
    ) { art, unlocks, counts -> Extras(art, unlocks, counts) }

    val state: StateFlow<HomeUi?> =
        combine(
            combine(
                repo.observeAccounts(), repo.observeGameList(), repo.observeSyncStates(), repo.observeSyncErrors(), now,
                ::Core,
            ),
            extras,
        ) { c, x -> buildHomeUi(c.accounts, c.games, c.states, c.errors, c.now, x.art, x.unlocks, x.weekly) as HomeUi? }
            .stateIn(scope, SharingStarted.Eagerly, null)

    private val _featuredIndex = MutableStateFlow(0)

    /** Posición del destacado que se ve en [HomeUi.featured]; quien lo pinta la acota a la lista que tenga. */
    val featuredIndex: StateFlow<Int> = _featuredIndex.asStateFlow()

    /**
     * L1/R1: el destacado anterior ([by] = -1) o el siguiente (+1), sin dar la vuelta. Si la lista encogió, se cuenta
     * desde el último que queda.
     */
    fun stepFeatured(by: Int) {
        val count = state.value?.featured?.size ?: 0
        if (count == 0) return
        _featuredIndex.update { (it.coerceIn(0, count - 1) + by).coerceIn(0, count - 1) }
    }

    /** Vuelve al primer destacado (el Inicio empieza de nuevo). */
    fun resetFeatured() {
        _featuredIndex.value = 0
    }
}
