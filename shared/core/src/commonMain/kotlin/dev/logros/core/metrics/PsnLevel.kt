package dev.logros.core.metrics

import dev.logros.core.model.AchievementKey
import dev.logros.core.model.Tier
import dev.logros.core.model.UNKNOWN_UNLOCK_TIME
import kotlin.time.Instant

private const val PSN_MAX_LEVEL = 999

/** Puntos por trofeo en el sistema de nivel de 2020. */
fun psnTrophyPoints(tier: Tier): Int = when (tier) {
    Tier.BRONZE -> 15
    Tier.SILVER -> 30
    Tier.GOLD -> 90
    Tier.PLATINUM -> 300
}

/** Progreso hacia el siguiente nivel; 0.0 en el nivel máximo (999). */
data class PsnLevel(val level: Int, val progressPercent: Double)

/** Rango de niveles [from, to] cuyo paso al siguiente cuesta [cost] puntos. */
private class Band(val from: Int, val to: Int, val cost: Int)

private val BANDS = listOf(
    Band(1, 99, 60),
    Band(100, 199, 90),
    Band(200, 299, 450),
    Band(300, 399, 900),
    Band(400, 499, 1350),
    Band(500, 599, 1800),
    Band(600, 699, 2250),
    Band(700, 799, 2700),
    Band(800, 899, 3150),
    Band(900, 998, 3600),
)

/** Puntos acumulados para alcanzar [level] (1 -> 0, 999 -> 1_631_340). */
fun psnPointsForLevel(level: Int): Long {
    val target = level.coerceIn(1, PSN_MAX_LEVEL)
    var total = 0L
    for (band in BANDS) {
        if (target <= band.from) break
        val steps = minOf(target, band.to + 1) - band.from
        total += steps.toLong() * band.cost
    }
    return total
}

fun psnLevel(points: Long): PsnLevel {
    val p = points.coerceAtLeast(0L)
    var base = 0L
    for (band in BANDS) {
        val bandSpan = (band.to - band.from + 1).toLong() * band.cost
        if (p < base + bandSpan) {
            val into = p - base
            val steps = (into / band.cost).toInt()
            val remainder = into % band.cost
            return PsnLevel(band.from + steps, remainder * 100.0 / band.cost)
        }
        base += bandSpan
    }
    return PsnLevel(PSN_MAX_LEVEL, 0.0)
}

data class PsnLevelUp(val level: Int, val at: Instant, val trophy: AchievementKey)

/**
 * Recorre los trofeos ganados en orden de fecha (empates por clave) y devuelve cada nivel alcanzado
 * con el trofeo que lo subió; un trofeo que sube varios niveles genera una entrada por nivel.
 *
 * Los trofeos con fecha [UNKNOWN_UNLOCK_TIME] se excluyen del recorrido por completo: no generan
 * entradas ni suman puntos dentro del historial. Por eso el último nivel del historial puede ser
 * menor que el nivel calculado con el total de puntos de todos los trofeos.
 */
fun psnLevelHistory(unlocks: List<Triple<AchievementKey, Tier, Instant>>): List<PsnLevelUp> {
    val ordered = unlocks
        .filter { it.third != UNKNOWN_UNLOCK_TIME }
        .sortedWith(
            compareBy<Triple<AchievementKey, Tier, Instant>> { it.third }
                .thenBy { it.first.game.platform.ordinal }
                .thenBy { it.first.game.externalId }
                .thenBy { it.first.externalId },
        )
    val history = mutableListOf<PsnLevelUp>()
    var points = 0L
    var level = 1
    for ((key, tier, at) in ordered) {
        points += psnTrophyPoints(tier)
        val reached = psnLevel(points).level
        while (level < reached) {
            level++
            history += PsnLevelUp(level, at, key)
        }
    }
    return history
}
