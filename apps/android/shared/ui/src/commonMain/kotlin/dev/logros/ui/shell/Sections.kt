package dev.logros.ui.shell

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import dev.logros.ui.input.PadAction
import dev.logros.ui.input.padActionOf
import dev.logros.ui.nav.Section

/** Rótulo de la sección en la barra lateral. */
fun sectionLabel(s: Section): String = when (s) {
    Section.HOME -> "Inicio"
    Section.GAMES -> "Juegos"
    Section.HALL_OF_FAME -> "Vitrina"
    Section.BACKLOG -> "Backlog"
    Section.TIER_LISTS -> "Tier lists"
    Section.STATS -> "Estadísticas"
    Section.PROFILES -> "Perfiles"
    Section.SETTINGS -> "Ajustes"
}

/**
 * Sección vecina para L2/R2: salta las que no están en [enabled] y no da
 * la vuelta. Null si no hay ninguna en esa dirección.
 */
fun stepSection(current: Section, enabled: Set<Section>, step: Int): Section? {
    if (step == 0) return null
    val order = Section.entries
    var i = order.indexOf(current) + step.coerceIn(-1, 1)
    while (i in order.indices) {
        if (order[i] in enabled) return order[i]
        i += step.coerceIn(-1, 1)
    }
    return null
}

/** Etiqueta de prueba del elemento de la barra lateral de [s] (Perfiles no tiene: se llega por sus filas o con L2/R2). */
fun sidebarTag(s: Section): String = "sidebar-${s.name}"

/**
 * Para la sección que sale durante el deslizamiento ([leaving]): se traga toda tecla salvo las de cambiar de sección,
 * que siguen hasta la raíz. Así la pantalla que sale, si aún tiene el foco, no actúa sobre la pila de la nueva (B,
 * L1/R1 o A la cambiarían). El KeyUp de RePág/AvPág pasa siempre: la raíz lo usa para saber que se soltó.
 */
fun Modifier.leavingSection(leaving: Boolean): Modifier = onPreviewKeyEvent { e ->
    if (!leaving) return@onPreviewKeyEvent false
    val action = padActionOf(e.key, ctrl = e.isCtrlPressed || e.type == KeyEventType.KeyUp)
    action != PadAction.PREV_SECTION && action != PadAction.NEXT_SECTION
}
