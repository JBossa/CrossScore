package dev.logros.ui.profile

import dev.logros.core.art.GameArt
import dev.logros.core.metrics.buildStatsReport
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.art.GameArtRepository
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.settings.UserPreferencesRepository
import dev.logros.ui.stats.toStatGameInput
import dev.logros.ui.stats.toStatUnlockInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.TimeZone
import kotlin.time.Clock

/** Perfil de una plataforma; el estado es null mientras no haya cuenta vinculada. */
class ProfileViewModel(
    repo: AchievementRepository,
    platform: Platform,
    scope: CoroutineScope,
    internal val zone: TimeZone = TimeZone.currentSystemDefault(),
    artRepo: GameArtRepository? = null,
    prefs: UserPreferencesRepository? = null,
    clock: Clock = Clock.System,
) {
    internal val selectedTab = MutableStateFlow(ProfileTab.SUMMARY)
    internal val gamesSort = MutableStateFlow(ProfileGamesSort.RECENT)
    internal val recentLimit = MutableStateFlow<Int?>(10)

    val state: StateFlow<ProfileUi?> =
        combine(
            repo.observeAccounts(),
            repo.observeGameList(includeGroupProgress = true),
            repo.observeUnlockStats(platform),
            artRepo?.observeArt() ?: flowOf(emptyMap<GameKey, GameArt>()),
            if (platform == Platform.STEAM) prefs?.steamShowcaseGameIds ?: flowOf(emptyList()) else flowOf(emptyList()),
        ) { accounts, games, unlocks, art, showcaseIds ->
            accounts.firstOrNull { it.platform == platform }?.let { account ->
                val platformGames = games.filter { it.game.key.platform == platform }
                val metrics = buildStatsReport(
                    filter = platform,
                    games = platformGames.map { toStatGameInput(it, art[it.game.key]) },
                    unlocks = unlocks.map(::toStatUnlockInput),
                    now = clock.now(),
                    zone = zone,
                )
                buildProfileUi(
                    account = account,
                    games = platformGames,
                    zone = zone,
                    artByGame = art,
                    preferredShowcaseIds = showcaseIds,
                    metrics = metrics,
                )
            }
        }
            .flowOn(Dispatchers.Default)
            .stateIn(scope, SharingStarted.Eagerly, null)
}
