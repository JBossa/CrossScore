package dev.logros.connectors.ra

import dev.logros.core.connector.GameDetail
import dev.logros.core.connector.GameSummary
import dev.logros.core.model.Account
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.BASE_GROUP_ID
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.Unlock
import kotlin.time.Instant

/**
 * Acepta ISO-8601 con zona ("2024-01-15T18:23:12+00:00") y "yyyy-MM-dd HH:mm:ss",
 * que RA entrega sin zona y es UTC.
 */
internal fun parseRaDate(raw: String?): Instant? {
    val s = raw?.trim().orEmpty()
    if (s.isEmpty()) return null
    return try {
        if ('T' in s) Instant.parse(s) else Instant.parse(s.replace(' ', 'T') + "Z")
    } catch (e: IllegalArgumentException) {
        null
    }
}

internal fun mapAwardKind(raw: String?): RaAwardKind? = when (raw) {
    "beaten-softcore" -> RaAwardKind.BEATEN_SOFTCORE
    "beaten-hardcore" -> RaAwardKind.BEATEN_HARDCORE
    "completed" -> RaAwardKind.COMPLETED
    "mastered" -> RaAwardKind.MASTERED
    else -> null
}

internal fun raMediaUrl(path: String?): String? {
    if (path.isNullOrBlank()) return null
    return RA_MEDIA_BASE + if (path.startsWith("/")) path else "/$path"
}

internal fun RaProfileDto.toAccount(fallbackUser: String): Account {
    val name = user ?: fallbackUser
    val stats = buildMap {
        totalPoints?.let { put("TotalPoints", it.toString()) }
        totalSoftcorePoints?.let { put("TotalSoftcorePoints", it.toString()) }
    }
    return Account(Platform.RETROACHIEVEMENTS, ulid?.takeIf { it.isNotBlank() } ?: name, name, raMediaUrl(userPic), stats)
}

internal fun RaCompletionEntryDto.toSummary(): GameSummary {
    val lastActivity = parseRaDate(mostRecentAwardedDate)
    val kind = mapAwardKind(highestAwardKind)
    val awardAt = parseRaDate(highestAwardDate)
    return GameSummary(
        game = Game(
            key = GameKey(Platform.RETROACHIEVEMENTS, gameId.toString()),
            title = title,
            coverUrl = null,
            iconUrl = raMediaUrl(imageIcon),
            subPlatform = consoleName,
            lastPlayedAt = lastActivity,
            playtimeMinutes = null,
        ),
        earned = numAwarded,
        total = maxPossible,
        lastActivityAt = lastActivity,
        raAward = if (kind != null && awardAt != null) RaGameAward(kind, awardAt) else null,
    )
}

internal fun RaRecentGameDto.toSummary(): GameSummary {
    val played = parseRaDate(lastPlayed)
    return GameSummary(
        game = Game(
            key = GameKey(Platform.RETROACHIEVEMENTS, gameId.toString()),
            title = title,
            coverUrl = null,
            iconUrl = raMediaUrl(imageIcon),
            subPlatform = consoleName,
            lastPlayedAt = played,
            playtimeMinutes = null,
        ),
        earned = numAchieved,
        total = numPossibleAchievements,
        lastActivityAt = played,
        raAward = null,
    )
}

/** La actividad es lo más reciente entre el último logro y la última vez que se jugó. */
internal fun GameSummary.withLastPlayed(played: Instant?): GameSummary {
    val latest = listOfNotNull(lastActivityAt, played).maxOrNull() ?: return this
    return copy(lastActivityAt = latest, game = game.copy(lastPlayedAt = latest))
}

internal fun RaGameProgressDto.toDetail(key: GameKey): GameDetail {
    val game = Game(
        key = key,
        title = title,
        coverUrl = raMediaUrl(imageBoxArt),
        iconUrl = raMediaUrl(imageIcon),
        subPlatform = consoleName,
        lastPlayedAt = null,
        playtimeMinutes = null,
    )
    val achievements = mutableListOf<Achievement>()
    val unlocks = mutableListOf<Unlock>()
    for (dto in orderedAchievements()) {
        val aKey = AchievementKey(key, dto.id.toString())
        achievements += Achievement(
            key = aKey,
            groupId = BASE_GROUP_ID,
            name = dto.title,
            description = dto.description,
            iconUrl = dto.badgeName?.takeIf { it.isNotBlank() }?.let { "$RA_MEDIA_BASE/Badge/$it.png" },
            tier = null,
            points = dto.points,
            globalRarityPercent = if (numDistinctPlayers > 0) {
                dto.numAwarded.toDouble() / numDistinctPlayers * 100.0
            } else {
                null
            },
            hidden = false,
            displayOrder = dto.displayOrder,
        )
        val soft = parseRaDate(dto.dateEarned)
        val hard = parseRaDate(dto.dateEarnedHardcore)
        val earliest = listOfNotNull(soft, hard).minOrNull()
        if (earliest != null) unlocks += Unlock(aKey, earliest, hard)
    }
    return GameDetail(
        game = game,
        groups = listOf(AchievementGroup(key, BASE_GROUP_ID, "Logros", isBase = true)),
        achievements = achievements,
        unlocks = unlocks,
    )
}

private fun RaGameProgressDto.orderedAchievements(): List<RaAchievementDto> =
    achievements.values.sortedBy { it.displayOrder }
