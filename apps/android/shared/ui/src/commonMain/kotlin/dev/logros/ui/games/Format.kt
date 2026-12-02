package dev.logros.ui.games

import dev.logros.core.metrics.Progress
import dev.logros.core.metrics.Rarity
import dev.logros.core.metrics.formatDurationEs
import dev.logros.core.metrics.rarity
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.UNKNOWN_UNLOCK_TIME
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

private const val UNKNOWN_DATE_TEXT = "Fecha desconocida"

/** 18611 -> "18.611". */
fun formatThousands(n: Int): String {
    val digits = n.toString().trimStart('-')
    val grouped = digits.reversed().chunked(3).joinToString(".").reversed()
    return if (n < 0) "-$grouped" else grouped
}

/** "26/7/2026"; fecha desconocida si [at] es [UNKNOWN_UNLOCK_TIME]. */
fun formatDate(at: Instant, zone: TimeZone): String {
    if (at == UNKNOWN_UNLOCK_TIME) return UNKNOWN_DATE_TEXT
    val d = at.toLocalDateTime(zone)
    return "${d.day}/${d.month.number}/${d.year}"
}

private val MONTHS_SHORT_ES = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")

/** Etiqueta breve para ejes de gráfica: "26 jul" o "26 jul 25" si [includeYear] es true. */
fun formatAxisDate(at: Instant, zone: TimeZone, includeYear: Boolean = false): String {
    if (at == UNKNOWN_UNLOCK_TIME) return "—"
    val d = at.toLocalDateTime(zone)
    val month = MONTHS_SHORT_ES[d.month.number - 1]
    return if (includeYear) "${d.day} $month ${d.year % 100}" else "${d.day} $month"
}

/** Mes breve para ejes de estadísticas: "ago 26". */
fun formatYearMonthShort(year: Int, month: Int): String =
    "${MONTHS_SHORT_ES[(month - 1).coerceIn(0, 11)]} ${year % 100}"

/** Un decimal con coma: 3.24 -> "3,2". */
fun formatOneDecimal(value: Double): String {
    val tenths = (value.coerceAtLeast(0.0) * 10.0 + 0.5).toLong()
    return "${tenths / 10},${tenths % 10}"
}

/** "17/8/2026 · 12:38 p. m."; fecha desconocida si [at] es [UNKNOWN_UNLOCK_TIME]. */
fun formatUnlockTime(at: Instant, zone: TimeZone): String {
    if (at == UNKNOWN_UNLOCK_TIME) return UNKNOWN_DATE_TEXT
    val d = at.toLocalDateTime(zone)
    val hour12 = if (d.hour % 12 == 0) 12 else d.hour % 12
    val suffix = if (d.hour < 12) "a. m." else "p. m."
    val minute = d.minute.toString().padStart(2, '0')
    return "${d.day}/${d.month.number}/${d.year} · $hour12:$minute $suffix"
}

fun rarityName(r: Rarity): String = when (r) {
    Rarity.ULTRA_RARE -> "Ultra raro"
    Rarity.VERY_RARE -> "Muy raro"
    Rarity.RARE -> "Raro"
    Rarity.UNCOMMON -> "Poco común"
    Rarity.COMMON -> "Común"
}

/** "4,1% · Ultra raro"; "—" sin porcentaje. Un decimal, redondeo hacia arriba en la mitad. */
fun rarityLabel(percent: Double?): String {
    if (percent == null) return "—"
    val tenths = (percent * 10 + 0.5).toLong().let { if (percent < 0) 0L else it }
    return "${tenths / 10},${tenths % 10}% · ${rarityName(rarity(percent))}"
}

fun platformBadge(p: Platform): String = when (p) {
    Platform.PSN -> "PS"
    Platform.STEAM -> "ST"
    Platform.RETROACHIEVEMENTS -> "RA"
    Platform.XBOX -> "XB"
}

fun pointsLabel(p: Platform, points: Progress): String? = when (p) {
    Platform.XBOX -> "${formatThousands(points.earned)}/${formatThousands(points.total)} G"
    Platform.RETROACHIEVEMENTS -> "${formatThousands(points.earned)}/${formatThousands(points.total)} pts"
    else -> null
}

enum class CompletionKind { PLATINUM, FULL, RA_COMPLETED, RA_MASTERED }

data class Completion(val kind: CompletionKind, val firstAt: Instant, val doneAt: Instant)

fun completion(
    base: Progress,
    platinumAt: Instant?,
    raAward: RaGameAward?,
    firstUnlockAt: Instant?,
    lastBaseUnlockAt: Instant?,
): Completion? {
    if (firstUnlockAt == null) return null
    val (kind, doneAt) = if (raAward != null) {
        when (raAward.kind) {
            RaAwardKind.COMPLETED -> CompletionKind.RA_COMPLETED to raAward.at
            RaAwardKind.MASTERED -> CompletionKind.RA_MASTERED to raAward.at
            else -> return null
        }
    } else if (platinumAt != null) {
        CompletionKind.PLATINUM to platinumAt
    } else if (base.total > 0 && base.earned == base.total && lastBaseUnlockAt != null) {
        CompletionKind.FULL to lastBaseUnlockAt
    } else {
        return null
    }
    if (doneAt < firstUnlockAt) return null
    return Completion(kind, firstUnlockAt, doneAt)
}

fun completionText(c: Completion): String {
    val label = when (c.kind) {
        CompletionKind.PLATINUM -> "Platino"
        CompletionKind.FULL -> "100%"
        CompletionKind.RA_COMPLETED -> "Completado"
        CompletionKind.RA_MASTERED -> "Masterizado"
    }
    return "$label en ${formatDurationEs(c.doneAt - c.firstAt)}"
}
