package dev.logros.core.metrics

/** Progreso hacia el siguiente nivel; 0.0 en el nivel máximo (999). */
data class PsnLevel(val level: Int, val progressPercent: Double)
