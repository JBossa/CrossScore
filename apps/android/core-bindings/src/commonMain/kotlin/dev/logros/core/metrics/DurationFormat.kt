package dev.logros.core.metrics

import dev.logros.core.ffi.formatDurationEs as ffiFormatDurationEs
import kotlin.time.Duration

/**
 * Formatea una duración en español usando las dos unidades mayores no nulas
 * (mes de 30 días, semana, día, hora). Menos de una hora: "menos de 1 hora".
 */
fun formatDurationEs(d: Duration): String = ffiFormatDurationEs(d.inWholeMilliseconds)
