package dev.logros.core.metrics

import kotlin.time.Duration

private class DurationUnit(val amount: Long, val singular: String, val plural: String) {
    fun format(): String = "$amount ${if (amount == 1L) singular else plural}"
}

/**
 * Formatea una duración en español usando las dos unidades mayores no nulas
 * (mes de 30 días, semana, día, hora). Menos de una hora: "menos de 1 hora".
 */
fun formatDurationEs(d: Duration): String {
    val totalHours = d.inWholeHours
    if (totalHours < 1) return "menos de 1 hora"

    val totalDays = d.inWholeDays
    val months = totalDays / 30
    val afterMonths = totalDays % 30
    val weeks = afterMonths / 7
    val days = afterMonths % 7
    val hours = totalHours % 24

    val units = listOf(
        DurationUnit(months, "mes", "meses"),
        DurationUnit(weeks, "semana", "semanas"),
        DurationUnit(days, "día", "días"),
        DurationUnit(hours, "hora", "horas"),
    ).filter { it.amount > 0 }

    return units.take(2).joinToString(", ") { it.format() }
}
