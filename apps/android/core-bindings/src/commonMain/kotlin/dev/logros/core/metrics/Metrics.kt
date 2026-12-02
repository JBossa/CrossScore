package dev.logros.core.metrics

import dev.logros.core.ffi.isCompleted as ffiIsCompleted
import dev.logros.core.ffi.meanCompletion as ffiMeanCompletion
import dev.logros.core.ffi.rank as ffiRank
import dev.logros.core.ffi.rarity as ffiRarity
import dev.logros.core.model.RaAwardKind
import dev.logros.core.rust.toDomain
import dev.logros.core.rust.toFfi

data class Progress(val earned: Int, val total: Int) {
    /** Porcentaje ganado, o null si el conjunto no tiene logros. */
    val percent: Double?
        get() = if (total == 0) null else earned * 100.0 / total
}

/** Promedio de completado de los juegos con al menos un logro ganado y con logros. Null si no queda ninguno. */
fun meanCompletion(progresses: List<Progress>): Double? =
    ffiMeanCompletion(progresses.map { it.toFfi() })

/**
 * Si hay premio de RetroAchievements, solo ese decide: completed y mastered cuentan, beaten no.
 * Si no lo hay, decide el platino o tener todos los logros del juego.
 */
fun isCompleted(base: Progress, platinumEarned: Boolean, raAward: RaAwardKind?): Boolean =
    ffiIsCompleted(base.toFfi(), platinumEarned, raAward?.toFfi())

enum class Rank { S, A, B, C, D, E, F }

fun rank(basePercent: Double): Rank = ffiRank(basePercent).toDomain()

enum class Rarity { ULTRA_RARE, VERY_RARE, RARE, UNCOMMON, COMMON }

fun rarity(globalPercent: Double): Rarity = ffiRarity(globalPercent).toDomain()
