package dev.logros.core.metrics

import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.RaAwardKind
import kotlin.time.Duration
import kotlin.time.Instant

data class Progress(val earned: Int, val total: Int) {
    /** Porcentaje ganado, o null si el conjunto no tiene logros. */
    val percent: Double?
        get() = if (total == 0) null else earned * 100.0 / total
}

fun groupProgress(achievements: List<Achievement>, unlocked: Set<AchievementKey>): Progress =
    Progress(
        earned = achievements.count { it.key in unlocked },
        total = achievements.size,
    )

/** Promedio de completado de los juegos con al menos un logro ganado y con logros. Null si no queda ninguno. */
fun meanCompletion(progresses: List<Progress>): Double? {
    val percents = progresses
        .filter { it.earned >= 1 && it.total > 0 }
        .mapNotNull { it.percent }
    if (percents.isEmpty()) return null
    return percents.sum() / percents.size
}

/**
 * Si hay premio de RetroAchievements, solo ese decide: completed y mastered cuentan, beaten no.
 * Si no lo hay, decide el platino o tener todos los logros del juego.
 */
fun isCompleted(base: Progress, platinumEarned: Boolean, raAward: RaAwardKind?): Boolean {
    if (raAward != null) {
        return raAward == RaAwardKind.COMPLETED || raAward == RaAwardKind.MASTERED
    }
    return platinumEarned || (base.earned == base.total && base.total > 0)
}

enum class Rank { S, A, B, C, D, E, F }

fun rank(basePercent: Double): Rank = when {
    basePercent >= 100.0 -> Rank.S
    basePercent >= 80.0 -> Rank.A
    basePercent >= 60.0 -> Rank.B
    basePercent >= 40.0 -> Rank.C
    basePercent >= 20.0 -> Rank.D
    basePercent > 0.0 -> Rank.E
    else -> Rank.F
}

enum class Rarity { ULTRA_RARE, VERY_RARE, RARE, UNCOMMON, COMMON }

fun rarity(globalPercent: Double): Rarity = when {
    globalPercent < 5.0 -> Rarity.ULTRA_RARE
    globalPercent < 10.0 -> Rarity.VERY_RARE
    globalPercent < 20.0 -> Rarity.RARE
    globalPercent < 50.0 -> Rarity.UNCOMMON
    else -> Rarity.COMMON
}

fun timeToCompletion(firstUnlock: Instant, completedAt: Instant): Duration = completedAt - firstUnlock
