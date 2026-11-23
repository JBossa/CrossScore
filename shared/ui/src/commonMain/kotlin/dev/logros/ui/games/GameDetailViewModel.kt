package dev.logros.ui.games

import dev.logros.core.model.AchievementKey
import dev.logros.core.model.GameKey
import dev.logros.data.repo.AchievementRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.datetime.TimeZone

/** Detalle de un juego: los datos guardados más las opciones de pantalla, que sobreviven a las resincronizaciones. */
class GameDetailViewModel(
    repo: AchievementRepository,
    key: GameKey,
    scope: CoroutineScope,
    zone: TimeZone = TimeZone.currentSystemDefault(),
    gamepad: Boolean,
) {
    private val options = MutableStateFlow(DetailOptions())

    /** Null mientras carga o si el juego no existe. */
    val state: StateFlow<DetailUi?> =
        combine(repo.observeGameDetail(key), options) { data, o -> data?.let { buildDetailUi(it, o, zone, gamepad) } }
            .stateIn(scope, SharingStarted.Eagerly, null)

    fun nextTab() = moveTab(+1)
    fun prevTab() = moveTab(-1)

    /** Sin dar la vuelta; parte de la pestaña que se está mostrando, que es la ya recortada. */
    private fun moveTab(delta: Int) {
        val s = state.value ?: return
        val target = s.selectedTab + delta
        if (target !in 0 until s.tabs.size) return
        options.update { it.copy(tab = target) }
    }

    /** Salta a una pestaña (clic en su chip); fuera de rango no hace nada. */
    fun selectTab(index: Int) {
        val s = state.value ?: return
        if (index !in 0 until s.tabs.size) return
        options.update { it.copy(tab = index) }
    }

    fun cycleSort() = options.update { it.copy(sort = it.sort.next()) }
    fun toggleHideEarned() = options.update { it.copy(hideEarned = !it.hideEarned) }
    fun toggleReveal(key: AchievementKey) =
        options.update { it.copy(revealed = if (key in it.revealed) it.revealed - key else it.revealed + key) }
}
