package dev.logros.ui.home

import dev.logros.data.repo.AchievementRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * Estado del Inicio: combina cuentas, lista de juegos, sincronizaciones y errores del repositorio.
 * Un ticker vuelve a calcular el "hace X" cada [tick] aunque los datos no cambien.
 */
class HomeViewModel(
    repo: AchievementRepository,
    scope: CoroutineScope,
    clock: Clock = Clock.System,
    tick: Duration = 1.minutes,
) {
    private val now: Flow<Instant> = flow {
        while (true) {
            emit(clock.now())
            delay(tick)
        }
    }

    val state: StateFlow<HomeUi?> =
        combine(
            repo.observeAccounts(), repo.observeGameList(), repo.observeSyncStates(), repo.observeSyncErrors(), now,
        ) { accounts, games, states, errors, at -> buildHomeUi(accounts, games, states, errors, at) as HomeUi? }
            .stateIn(scope, SharingStarted.Eagerly, null)
}
