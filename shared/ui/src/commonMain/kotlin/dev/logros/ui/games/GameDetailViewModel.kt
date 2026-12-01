package dev.logros.ui.games

import dev.logros.core.art.GameArt
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.GameKey
import dev.logros.data.art.GameArtRepository
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.GameDetailData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.plus
import kotlinx.datetime.TimeZone

/**
 * Detalle de un juego: los datos guardados más las opciones de pantalla, que sobreviven a las resincronizaciones.
 * [build] solo lo cambian las pruebas (para contar reconstrucciones); el constructor público usa [buildDetailUi].
 */
class GameDetailViewModel internal constructor(
    repo: AchievementRepository,
    key: GameKey,
    scope: CoroutineScope,
    zone: TimeZone = TimeZone.currentSystemDefault(),
    gamepad: Boolean,
    artRepo: GameArtRepository? = null,
    initial: DetailOptions = DetailOptions(),
    private val build: (GameDetailData, DetailOptions, TimeZone, Boolean, GameArt?) -> DetailUi,
) {
    constructor(
        repo: AchievementRepository,
        key: GameKey,
        scope: CoroutineScope,
        zone: TimeZone = TimeZone.currentSystemDefault(),
        gamepad: Boolean,
        artRepo: GameArtRepository? = null,
        initial: DetailOptions = DetailOptions(),
    ) : this(repo, key, scope, zone, gamepad, artRepo, initial, ::buildDetailUi)

    // El foco va aparte: moverlo (cada paso del D-pad) no debe reconstruir toda la pantalla.
    private val _options = MutableStateFlow(initial.copy(focused = null))
    private val _focused = MutableStateFlow(initial.focused)

    /** Opciones actuales (con el foco), para guardarlas fuera y volver a pasarlas como `initial`. */
    val options: StateFlow<DetailOptions> =
        combine(_options, _focused) { o, f -> o.copy(focused = f) }
            .stateIn(scope + Dispatchers.Unconfined, SharingStarted.Eagerly, initial)

    /** Pestañas de los últimos datos leídos (0 mientras carga o sin detalle); se actualiza antes de emitir [state]. */
    @Volatile private var tabCount = 0

    /** Null mientras carga o si el juego no existe. */
    val state: StateFlow<DetailUi?> =
        combine(
            repo.observeGameDetail(key),
            _options,
            (artRepo?.observeArt() ?: flowOf(emptyMap<GameKey, GameArt>())).map { it[key] }.distinctUntilChanged(),
        ) { data, o, art ->
            data?.let { build(it, o, zone, gamepad, art) }.also { tabCount = it?.tabs?.size ?: 0 }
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
            val o = _options.value
            val current = o.tab.coerceIn(0, count - 1)
            val t = target(current)
            if (t !in 0 until count || t == current) return null
            if (_options.compareAndSet(o, o.copy(tab = t))) return t
        }
    }

    fun cycleSort() = _options.update { it.copy(sort = it.sort.next()) }
    fun toggleHideEarned() = _options.update { it.copy(hideEarned = !it.hideEarned) }
    fun toggleReveal(key: AchievementKey) =
        _options.update { it.copy(revealed = if (key in it.revealed) it.revealed - key else it.revealed + key) }

    /** Revela todos los logros ocultos pendientes o los vuelve a ocultar si ya estaban todos revelados. */
    fun toggleRevealAll(keys: Collection<AchievementKey>) = _options.update { o ->
        if (keys.isNotEmpty() && keys.all { it in o.revealed }) {
            o.copy(revealed = o.revealed - keys.toSet())
        } else {
            o.copy(revealed = o.revealed + keys)
        }
    }

    fun setFocused(key: AchievementKey?) { _focused.value = key }
}
