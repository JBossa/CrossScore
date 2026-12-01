package dev.logros.ui.profile

import dev.logros.core.art.GameArt
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.art.GameArtRepository
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.settings.UserPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.TimeZone

/** Perfil de una plataforma; el estado es null mientras no haya cuenta vinculada. */
class ProfileViewModel(
    repo: AchievementRepository,
    platform: Platform,
    scope: CoroutineScope,
    zone: TimeZone = TimeZone.currentSystemDefault(),
    artRepo: GameArtRepository? = null,
    prefs: UserPreferencesRepository? = null,
) {
    val state: StateFlow<ProfileUi?> =
        combine(
            repo.observeAccounts(),
            repo.observeGameList(),
            artRepo?.observeArt() ?: flowOf(emptyMap<GameKey, GameArt>()),
            if (platform == Platform.STEAM) prefs?.steamShowcaseGameIds ?: flowOf(emptyList()) else flowOf(emptyList()),
        ) { accounts, games, art, showcaseIds ->
            accounts.firstOrNull { it.platform == platform }?.let { account ->
                buildProfileUi(
                    account,
                    games.filter { it.game.key.platform == platform },
                    zone,
                    art,
                    preferredShowcaseIds = showcaseIds,
                )
            }
        }.stateIn(scope, SharingStarted.Eagerly, null)
}
