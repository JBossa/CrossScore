package dev.logros.ui.profile

import dev.logros.core.model.Platform
import dev.logros.data.repo.AchievementRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.TimeZone

/** Perfil de una plataforma; el estado es null mientras no haya cuenta vinculada. */
class ProfileViewModel(
    repo: AchievementRepository,
    platform: Platform,
    scope: CoroutineScope,
    zone: TimeZone = TimeZone.currentSystemDefault(),
) {
    val state: StateFlow<ProfileUi?> =
        combine(repo.observeAccounts(), repo.observeGameList()) { accounts, games ->
            accounts.firstOrNull { it.platform == platform }?.let { account ->
                buildProfileUi(account, games.filter { it.game.key.platform == platform }, zone)
            }
        }.stateIn(scope, SharingStarted.Eagerly, null)
}
