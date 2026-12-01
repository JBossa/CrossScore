package dev.logros.ui.stats.parts

import androidx.compose.ui.graphics.Color
import dev.logros.core.metrics.CompletionBucket
import dev.logros.core.metrics.Rank
import dev.logros.core.metrics.Rarity
import dev.logros.core.metrics.YearMonth
import dev.logros.ui.theme.LogrosPalette

private val MONTHS_SHORT = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")
private val MONTHS_FULL = listOf(
    "Enero", "Febrero", "Marzo", "Abril", "Mayo", "Junio",
    "Julio", "Agosto", "Septiembre", "Octubre", "Noviembre", "Diciembre",
)

fun yearMonthShortLabel(ym: YearMonth): String =
    "${MONTHS_SHORT[(ym.month - 1).coerceIn(0, 11)]} ${ym.year % 100}"

fun yearMonthFullLabel(ym: YearMonth): String =
    "${MONTHS_FULL[(ym.month - 1).coerceIn(0, 11)]} ${ym.year}"

fun completionBucketLabel(bucket: CompletionBucket): String = when (bucket) {
    CompletionBucket.ZERO -> "0%"
    CompletionBucket.LOW -> "1–24%"
    CompletionBucket.MID_LOW -> "25–49%"
    CompletionBucket.MID_HIGH -> "50–74%"
    CompletionBucket.NEAR_FULL -> "75–99%"
    CompletionBucket.COMPLETE -> "100%"
}

fun rarityColor(rarity: Rarity, p: LogrosPalette): Color = when (rarity) {
    Rarity.ULTRA_RARE -> p.gold
    Rarity.VERY_RARE -> p.accentLine
    Rarity.RARE -> p.platinum
    Rarity.UNCOMMON -> p.success
    Rarity.COMMON -> p.textMuted
}

fun rankColor(rank: Rank, p: LogrosPalette): Color = when (rank) {
    Rank.S -> p.gold
    Rank.A -> p.platinum
    Rank.B -> p.accentLine
    Rank.C -> p.success
    Rank.D -> p.silver
    Rank.E, Rank.F -> p.textMuted
}

fun formatLongThousands(n: Long): String {
    val digits = n.toString().trimStart('-')
    val grouped = digits.reversed().chunked(3).joinToString(".").reversed()
    return if (n < 0) "-$grouped" else grouped
}
