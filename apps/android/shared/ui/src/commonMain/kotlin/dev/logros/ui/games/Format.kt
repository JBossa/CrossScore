package dev.logros.ui.games

import dev.logros.core.metrics.Progress
import dev.logros.core.metrics.Rarity
import dev.logros.core.metrics.formatDurationEs
import dev.logros.core.metrics.rarity
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.UNKNOWN_UNLOCK_TIME
import dev.logros.ui.sync.awardLabel
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration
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

fun playtimeText(minutes: Int?): String? =
    playtimeDurationText(minutes)?.let { duración ->
        val sufijo = if (minutes != null && minutes < 60) "jugados" else "jugadas"
        "$duración $sufijo"
    }

internal fun playtimeDurationText(minutes: Int?): String? = when {
    minutes == null || minutes <= 0 -> null
    minutes < 60 -> "$minutes min"
    else -> "${formatOneDecimal(minutes / 60.0)} h"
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

enum class CompletionKind { PLATINUM, FULL, RA_COMPLETED, RA_MASTERED, ALL }

data class Completion(val kind: CompletionKind, val firstAt: Instant, val doneAt: Instant)

data class CompletionTexts(
    val row: String?,
    val primary: String?,
    val secondary: String?,
    val primaryCompletion: Completion?,
    val secondaryCompletion: Completion? = null,
)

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

fun completionText(c: Completion): String =
    "${completionLabel(c.kind)} en ${formatDurationEs(c.doneAt - c.firstAt)}"

fun fullCompletion(
    platform: Platform,
    base: Progress,
    dlc: Progress,
    raAward: RaGameAward?,
    firstUnlockAt: Instant?,
    lastUnlockAt: Instant?,
): Completion? {
    if (platform == Platform.RETROACHIEVEMENTS || raAward != null ||
        base.total == 0 || base.earned != base.total || dlc.earned != dlc.total ||
        firstUnlockAt == null || lastUnlockAt == null || lastUnlockAt < firstUnlockAt
    ) return null

    return Completion(CompletionKind.ALL, firstUnlockAt, lastUnlockAt)
}

fun completions(
    platform: Platform,
    base: Progress,
    dlc: Progress,
    platinumAt: Instant?,
    raAward: RaGameAward?,
    firstUnlockAt: Instant?,
    lastBaseUnlockAt: Instant?,
    lastUnlockAt: Instant?,
): CompletionTexts {
    val completadoBase = completion(base, platinumAt, raAward, firstUnlockAt, lastBaseUnlockAt)
    val completadoTotal = fullCompletion(platform, base, dlc, raAward, firstUnlockAt, lastUnlockAt)
    if (completadoTotal != null && (dlc.total > 0 || completadoBase?.kind != CompletionKind.PLATINUM)) {
        val textoTotal = completionText(completadoTotal)
        val platino = completadoBase?.takeIf { it.kind == CompletionKind.PLATINUM }
        return CompletionTexts(textoTotal, textoTotal, platino?.let(::completionText), completadoTotal, platino)
    }

    val textoBase = completadoBase?.let(::completionText)
    return CompletionTexts(textoBase.takeUnless { completadoBase?.kind == CompletionKind.FULL }, textoBase, null, completadoBase)
}

internal fun completionLabel(kind: CompletionKind): String = when (kind) {
    CompletionKind.PLATINUM -> "Platino"
    CompletionKind.FULL -> "100% base"
    CompletionKind.RA_COMPLETED -> awardLabel(RaAwardKind.COMPLETED)
    CompletionKind.RA_MASTERED -> awardLabel(RaAwardKind.MASTERED)
    CompletionKind.ALL -> "Completado"
}

internal fun paceText(datedCount: Int, activeSpan: Duration?): String? {
    if (datedCount < 2 || activeSpan == null || activeSpan <= Duration.ZERO) return null
    val spanDays = (activeSpan.inWholeMilliseconds / 86_400_000.0).coerceAtLeast(1.0)
    val perDay = datedCount / spanDays
    return if (perDay >= 1.0) "${formatOneDecimal(perDay)} / día" else "${formatOneDecimal(perDay * 7.0)} / sem."
}

internal fun activeSpanForDisplay(activeSpanText: String?, primaryCompletion: Completion?): String? =
    activeSpanText?.takeUnless { span ->
        primaryCompletion?.let { completion ->
            completion.kind == CompletionKind.ALL || formatDurationEs(completion.doneAt - completion.firstAt) == span
        } == true
    }
