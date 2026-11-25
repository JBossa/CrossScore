package dev.logros.ui.shell

import dev.logros.ui.nav.Section

/** Rótulo del dock (y título de la sección). */
fun sectionLabel(s: Section): String = when (s) {
    Section.HOME -> "Inicio"
    Section.GAMES -> "Juegos"
    Section.PROFILES -> "Perfiles"
    Section.ACCOUNTS -> "Cuentas"
}

/**
 * Sección vecina para L2/R2 en el orden Inicio, Juegos, Perfiles, Cuentas: salta las que no están en [enabled] y no da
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

/** Etiqueta de prueba del botón del dock de [s]. */
fun dockTag(s: Section): String = "dock-${s.name}"
