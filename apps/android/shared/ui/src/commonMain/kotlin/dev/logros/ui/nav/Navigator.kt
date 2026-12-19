package dev.logros.ui.nav

import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

sealed interface Dest {
    data object Home : Dest
    data class Profile(val platform: Platform) : Dest
    data object Games : Dest
    data object HallOfFame : Dest
    data class Backlog(val catalogQuery: String? = null) : Dest
    data object TierLists : Dest
    data class TierListEditor(val id: Long) : Dest
    data object Stats : Dest
    data object Settings : Dest
    data class GameDetail(val key: GameKey) : Dest
    data object LinkRa : Dest
    data object LinkSteam : Dest
    data object LinkPsn : Dest
    data object LinkXbox : Dest
}

enum class Section { HOME, GAMES, HALL_OF_FAME, BACKLOG, TIER_LISTS, STATS, PROFILES, SETTINGS }

fun sectionOf(root: Dest): Section = when (root) {
    Dest.Home -> Section.HOME
    Dest.Games, is Dest.GameDetail -> Section.GAMES
    Dest.HallOfFame -> Section.HALL_OF_FAME
    is Dest.Backlog -> Section.BACKLOG
    Dest.TierLists, is Dest.TierListEditor -> Section.TIER_LISTS
    Dest.Stats -> Section.STATS
    is Dest.Profile -> Section.PROFILES
    Dest.Settings, Dest.LinkRa, Dest.LinkSteam, Dest.LinkPsn, Dest.LinkXbox -> Section.SETTINGS
}

val Dest.isLink: Boolean
    get() = this == Dest.LinkRa || this == Dest.LinkSteam || this == Dest.LinkPsn || this == Dest.LinkXbox

/** Una pila de pantallas por sección; [current] es el tope de la pila de la sección actual. */
class Navigator(start: Dest = Dest.Home) {
    private val stacks = mutableMapOf<Section, ArrayDeque<Dest>>()
    private var currentSection = sectionOf(start)
    private val _section = MutableStateFlow(currentSection)
    private val _current = MutableStateFlow(start)

    init {
        stacks[currentSection] = ArrayDeque<Dest>().apply { addLast(start) }
    }

    val current: StateFlow<Dest> = _current
    val section: StateFlow<Section> = _section

    private val stack: ArrayDeque<Dest> get() = stacks.getValue(currentSection)

    val canGoBack: Boolean get() = stack.size > 1

    private fun publish() {
        _section.value = currentSection
        _current.value = stack.last()
    }

    fun push(d: Dest) {
        stack.addLast(d)
        publish()
    }

    /** Quita el tope; false si ya está en la raíz. */
    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack.removeLast()
        publish()
        return true
    }

    /** Sustituye el tope por [d] sin apilar (L1/R1 entre perfiles: B vuelve a donde se estaba antes). */
    fun replaceTop(d: Dest) {
        stack.removeLast()
        stack.addLast(d)
        publish()
    }

    /**
     * Deja la pila de la sección de [top] en [top] y pasa a ella. De la pila que se deja se descartan los pasos de
     * vinculación (como en [selectSection]); las demás no se tocan.
     */
    fun switchTo(top: Dest) {
        val target = sectionOf(top)
        if (target != currentSection) dropLinkFlow()
        currentSection = target
        stacks[currentSection] = ArrayDeque<Dest>().apply { addLast(top) }
        publish()
    }

    private fun dropLinkFlow() {
        while (stack.size > 1 && stack.last().isLink) stack.removeLast()
    }

    /**
     * Cambia a la sección [s], restaurando su pila o creándola con [root]. Descarta los pasos de
     * vinculación de la pila que se deja. False si no cambia nada.
     */
    fun selectSection(s: Section, root: () -> Dest?): Boolean {
        if (s == currentSection) return false
        val existing = stacks[s]
        val newStack = existing ?: root()?.let { ArrayDeque<Dest>().apply { addLast(it) } } ?: return false
        dropLinkFlow()
        stacks[s] = newStack
        currentSection = s
        publish()
        return true
    }

    /**
     * Quita de todas las pilas las pantallas para las que [stale] es true (p. ej., de una plataforma desvinculada).
     * La raíz de la sección actual se conserva siempre (si caduca, la propia pantalla se encarga de salir); una sección
     * que no es la actual y cuya raíz caduca se olvida, y se recrea con su raíz al volver a ella.
     */
    fun prune(stale: (Dest) -> Boolean) {
        for (s in stacks.keys.toList()) {
            val st = stacks.getValue(s)
            if (s != currentSection && stale(st.first())) {
                stacks.remove(s)
                continue
            }
            val kept = st.filterIndexed { i, d -> i == 0 || !stale(d) }
            if (kept.size != st.size) stacks[s] = ArrayDeque(kept)
        }
        if (_current.value != stack.last()) publish()
    }

    /** Olvida la pila de [s]. */
    fun resetSection(s: Section) {
        if (s != currentSection) stacks.remove(s)
    }

    fun stackOf(s: Section): List<Dest> = stacks[s]?.toList().orEmpty()
}
