package dev.logros.core.model

import kotlin.time.Instant

/** Identificador del grupo base de logros de un juego (el conjunto principal). */
const val BASE_GROUP_ID = "base"

/** Desbloqueo cuya fecha la plataforma no conoce. La UI y las estadisticas no lo ubican en el tiempo. */
val UNKNOWN_UNLOCK_TIME: Instant = Instant.fromEpochSeconds(0)

enum class Platform { PSN, STEAM, RETROACHIEVEMENTS, XBOX }

enum class Tier { PLATINUM, GOLD, SILVER, BRONZE }

enum class RaAwardKind { BEATEN_SOFTCORE, BEATEN_HARDCORE, COMPLETED, MASTERED }

data class GameKey(val platform: Platform, val externalId: String)

data class AchievementKey(val game: GameKey, val externalId: String)

data class Account(
    val platform: Platform,
    val externalId: String,
    val username: String,
    val avatarUrl: String?,
    val nativeStats: Map<String, String>,
)

data class Game(
    val key: GameKey,
    val title: String,
    val coverUrl: String?,
    val iconUrl: String?,
    val subPlatform: String?,
    val lastPlayedAt: Instant?,
    val playtimeMinutes: Int?,
)

data class AchievementGroup(
    val game: GameKey,
    val groupId: String,
    val name: String,
    val isBase: Boolean,
)

data class Achievement(
    val key: AchievementKey,
    val groupId: String,
    val name: String,
    val description: String,
    val iconUrl: String?,
    val tier: Tier?,
    val points: Int?,
    val globalRarityPercent: Double?,
    val hidden: Boolean,
    val displayOrder: Int,
)

data class Unlock(
    val achievement: AchievementKey,
    val unlockedAt: Instant,
    val hardcoreAt: Instant?,
)

data class RaGameAward(val kind: RaAwardKind, val at: Instant)
