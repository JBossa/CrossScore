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
    val weekly: List<Int>,
    val preferredPrimary: Platform?,
)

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
    // Un solo ticker compartido: el estado, la gráfica y su cota lo leen sin crear cada uno el suyo.
    private val now: Flow<Instant> = flow {
        while (true) {
            emit(clock.now())
            delay(tick)
        }
    }.shareIn(scope, SharingStarted.Eagerly, 1)

    // La cota de la gráfica solo cambia al empezar una semana: no se vuelve a suscribir en cada tick. El conteo se
    // hace fuera del hilo principal y solo emite si el resultado cambia (la consulta re-emite con cada escritura).
    private val weekly: Flow<List<Int>> = now.map { weeklySince(it, zone) }.distinctUntilChanged().flatMapLatest { since ->
        repo.observeUnlockTimes(since).combine(now) { times, at -> weeklyCounts(times, at, zone) }
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    private val extras: Flow<Extras> = combine(
        artRepo?.observeArt() ?: flowOf(emptyMap()),
        repo.observeRecentUnlocks(ACTIVITY_LIMIT),
        weekly,
        prefs?.primaryPlatform ?: flowOf(null),
    ) { art, unlocks, counts, primary -> Extras(art, unlocks, counts, primary) }

    val state: StateFlow<HomeUi?> =
        combine(
            combine(
                repo.observeAccounts(), repo.observeGameList(), repo.observeSyncStates(), repo.observeSyncErrors(), now,
                ::Core,
            ),
            extras,
        ) { c, x ->
            buildHomeUi(
                c.accounts, c.games, c.states, c.errors, c.now,
                x.art, x.unlocks, x.weekly, x.preferredPrimary,
            ) as HomeUi?
        }
            .stateIn(scope, SharingStarted.Eagerly, null)

    // Qué juego se ve de destacado (null = el primero de la lista). Se guarda el juego y no la posición: una
    // sincronización que reordene la actividad no cambia el destacado bajo los dedos.
    private val featuredKey = MutableStateFlow<GameKey?>(null)

    /**
     * Posición del destacado que se ve en [HomeUi.featured], derivada del juego elegido. Si ese juego desaparece de la
     * lista, se queda en la última posición que tenía, acotada a la lista nueva.
     */
    val featuredIndex: StateFlow<Int> = run {
        var last = 0
        combine(state, featuredKey) { ui, key ->
            val list = ui?.featured.orEmpty()
            val at = key?.let { k -> list.indexOfFirst { it.key == k }.takeIf { it >= 0 } }
            val index = (at ?: if (key == null) 0 else last).coerceIn(0, list.lastIndex.coerceAtLeast(0))
            last = index
            index
        }.stateIn(scope, SharingStarted.Eagerly, 0)
    }

    /**
     * L1/R1: el destacado anterior ([by] = -1) o el siguiente (+1), sin dar la vuelta. Si la lista encogió, se cuenta
     * desde el último que queda.
     */
    fun stepFeatured(by: Int) {
        val list = state.value?.featured.orEmpty()
        if (list.isEmpty()) return
        val current = featuredKey.value?.let { k -> list.indexOfFirst { it.key == k }.takeIf { it >= 0 } }
            ?: (if (featuredKey.value == null) 0 else featuredIndex.value).coerceIn(0, list.lastIndex)
        featuredKey.value = list[(current + by).coerceIn(0, list.lastIndex)].key
    }

    /** Vuelve al primer destacado (el Inicio empieza de nuevo). */
    fun resetFeatured() {
        featuredKey.value = null
    }
}
