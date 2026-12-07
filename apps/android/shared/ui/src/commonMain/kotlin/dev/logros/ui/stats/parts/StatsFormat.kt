package dev.logros.ui.stats.parts

import androidx.compose.ui.graphics.Color
import dev.logros.core.metrics.CompletionBucket
import dev.logros.core.metrics.Rank
import dev.logros.core.metrics.Rarity
import dev.logros.core.metrics.YearMonth
import dev.logros.core.model.Platform
import dev.logros.ui.theme.LogrosPalette

private val MONTHS_SHORT = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")
private val MONTHS_FULL = listOf(
    "Enero", "Febrero", "Marzo", "Abril", "Mayo", "Junio",
    "Julio", "Agosto", "Septiembre", "Octubre", "Noviembre", "Diciembre",
)

fun yearMonthShortLabel(ym: YearMonth): String =
    "${MONTHS_SHORT[(ym.month - 1).coerceIn(0, 11)]} ${(ym.year % 100).toString().padStart(2, '0')}"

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
    Rarity.ULTRA_RARE -> gold(p)
    Rarity.VERY_RARE -> p.accentLine
    Rarity.RARE -> platinum(p)
    Rarity.UNCOMMON -> success(p)
    Rarity.COMMON -> p.textMuted
}

fun rankColor(rank: Rank, p: LogrosPalette): Color = when (rank) {
    Rank.S -> gold(p)
    Rank.A -> platinum(p)
    Rank.B -> p.accentLine
    Rank.C -> success(p)
    Rank.D -> silver(p)
    Rank.E, Rank.F -> p.textMuted
}

internal fun completionColor(bucket: CompletionBucket, p: LogrosPalette): Color = when (bucket) {
    CompletionBucket.COMPLETE -> gold(p)
    CompletionBucket.NEAR_FULL -> p.accentLine
    CompletionBucket.MID_HIGH -> platinum(p)
    CompletionBucket.MID_LOW -> success(p)
    CompletionBucket.LOW -> silver(p)
    CompletionBucket.ZERO -> p.textMuted
}

internal fun statsPlatformColor(platform: Platform, p: LogrosPalette): Color = when (platform) {
    Platform.PSN -> if (p.isDark) Color(0xFF72ACFF) else Color(0xFF245AB5)
    Platform.STEAM -> if (p.isDark) Color(0xFF7BCBEE) else Color(0xFF176582)
    Platform.RETROACHIEVEMENTS -> if (p.isDark) Color(0xFFF5B95A) else Color(0xFF875000)
    Platform.XBOX -> if (p.isDark) Color(0xFF78CF73) else Color(0xFF216B2B)
}

private fun gold(p: LogrosPalette) = if (p.isDark) p.gold else Color(0xFF8A5A00)
private fun platinum(p: LogrosPalette) = if (p.isDark) p.platinum else Color(0xFF28648C)
private fun silver(p: LogrosPalette) = if (p.isDark) p.silver else Color(0xFF566274)
private fun success(p: LogrosPalette) = if (p.isDark) p.success else Color(0xFF16704B)

fun formatLongThousands(n: Long): String {
    val digits = n.toString().trimStart('-')
    val grouped = digits.reversed().chunked(3).joinToString(".").reversed()
    return if (n < 0) "-$grouped" else grouped
}
