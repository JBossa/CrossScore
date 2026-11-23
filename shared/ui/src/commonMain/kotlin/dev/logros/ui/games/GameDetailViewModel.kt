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

    /** Pestañas de los últimos datos leídos (0 mientras carga o sin detalle); se actualiza antes de emitir [state]. */
    @Volatile private var tabCount = 0

    /** Null mientras carga o si el juego no existe. */
    val state: StateFlow<DetailUi?> =
        combine(repo.observeGameDetail(key), options) { data, o ->
            data?.let { buildDetailUi(it, o, zone, gamepad) }.also { tabCount = it?.tabs?.size ?: 0 }
        }.stateIn(scope, SharingStarted.Eagerly, null)

    /** Pestaña a la que se pasó, o null si no se movió (ya estaba en el borde o no hay pestañas). */
    fun nextTab(): Int? = moveTab(+1)
    fun prevTab(): Int? = moveTab(-1)

    /**
     * Sin dar la vuelta. Parte de la última pestaña pedida (recortada a las pestañas actuales), no de [state]: con
     * L1/R1 en autorrepetición [state] puede ir atrasado y dos pulsaciones seguidas deben avanzar dos pestañas.
     */
    private fun moveTab(delta: Int): Int? = changeTab { current -> current + delta }

    /** Salta a una pestaña (clic en su chip); devuelve la pestaña, o null si está fuera de rango o ya era esa. */
    fun selectTab(index: Int): Int? = changeTab { index }

    private fun changeTab(target: (current: Int) -> Int): Int? {
        while (true) {
            val count = tabCount
            if (count == 0) return null
            val o = options.value
            val current = o.tab.coerceIn(0, count - 1)
            val t = target(current)
            if (t !in 0 until count || t == current) return null
            if (options.compareAndSet(o, o.copy(tab = t))) return t
        }
    }

    fun cycleSort() = options.update { it.copy(sort = it.sort.next()) }
    fun toggleHideEarned() = options.update { it.copy(hideEarned = !it.hideEarned) }
    fun toggleReveal(key: AchievementKey) =
        options.update { it.copy(revealed = if (key in it.revealed) it.revealed - key else it.revealed + key) }
}
