package dev.logros.ui.stats

import dev.logros.core.art.GameArt
import dev.logros.core.metrics.StatGameInput
import dev.logros.core.metrics.StatUnlockInput
import dev.logros.core.metrics.StatsReport
import dev.logros.core.metrics.buildStatsReport
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.art.GameArtRepository
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.GameListEntry
import dev.logros.data.repo.UnlockStatRow
import dev.logros.ui.games.lectorDeDetalle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlin.time.Clock

private val PLATFORM_ORDER = listOf(Platform.PSN, Platform.STEAM, Platform.RETROACHIEVEMENTS, Platform.XBOX)

/**
 * Capa de estado reactivo para la pantalla de Estadísticas.
 *
 * Calcula [StatsReport] en `Dispatchers.Default` a partir del repositorio local y solo lee de SQLite los
 * desbloqueos de la plataforma filtrada cuando hay un filtro activo.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModel(
    repo: AchievementRepository,
    scope: CoroutineScope,
    clock: Clock = Clock.System,
    zone: TimeZone = TimeZone.currentSystemDefault(),
    artRepo: GameArtRepository? = null,
) {
    internal val leerDetalle = lectorDeDetalle(repo, artRepo)

    private val _selectedPlatform = MutableStateFlow<Platform?>(null)
    val selectedPlatform: StateFlow<Platform?> = _selectedPlatform.asStateFlow()

    val availablePlatforms: StateFlow<List<Platform>> = repo.observeAccounts()
        .map { accounts ->
            val linked = accounts.mapTo(HashSet()) { it.platform }
            PLATFORM_ORDER.filter { it in linked }
        }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    init {
        // Si la plataforma actualmente filtrada se desvincula, el filtro vuelve automáticamente a Todas (null).
        scope.launch {
            repo.observeAccounts()
                .map { accounts -> accounts.mapTo(HashSet()) { it.platform } }
                .distinctUntilChanged()
                .collect { linked ->
                    val current = _selectedPlatform.value
                    if (current != null && current !in linked) {
                        _selectedPlatform.value = null
                    }
                }
        }
    }

    val report: StateFlow<StatsReport?> = _selectedPlatform
        .flatMapLatest { platform ->
            combine(
                repo.observeGameList(),
                repo.observeUnlockStats(platform),
                artRepo?.observeArt() ?: flowOf(emptyMap<GameKey, GameArt>()),
            ) { games, unlocks, art ->
                buildStatsReport(
                    filter = platform,
                    games = games.map { toStatGameInput(it, art[it.game.key]) },
                    unlocks = unlocks.map(::toStatUnlockInput),
                    now = clock.now(),
                    zone = zone,
                )
            }
        }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, null)

    fun setPlatform(platform: Platform?) {
        _selectedPlatform.value = platform
    }
}

internal fun toStatGameInput(e: GameListEntry, art: GameArt? = null): StatGameInput = StatGameInput(
    key = e.game.key,
    title = e.game.title,
    subPlatform = e.game.subPlatform,
    base = e.base,
    dlc = e.dlc,
    platinumAt = e.platinumAt,
    firstUnlockAt = e.firstUnlockAt,
    lastBaseUnlockAt = e.lastBaseUnlockAt,
    raAward = e.raAward,
    subsetRaAwards = e.subsetRaAwards,
    coverUrl = art?.portraitThumbUrl ?: art?.portraitUrl ?: e.game.coverUrl,
)

internal fun toStatUnlockInput(r: UnlockStatRow): StatUnlockInput = StatUnlockInput(
    key = r.key,
    gameTitle = r.gameTitle,
    achievementName = r.achievementName,
    tier = r.tier,
    points = r.points,
    globalRarityPercent = r.globalRarityPercent,
    unlockedAt = r.unlockedAt,
    hardcoreAt = r.hardcoreAt,
    iconUrl = r.iconUrl,
)
