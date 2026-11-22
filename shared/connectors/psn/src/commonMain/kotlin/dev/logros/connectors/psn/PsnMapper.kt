package dev.logros.connectors.psn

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
import dev.logros.core.model.Tier
import dev.logros.core.model.UNKNOWN_UNLOCK_TIME
import dev.logros.core.model.Unlock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Instant

private val AVATAR_ORDER = listOf("s", "m", "l", "xl")

/** El avatar de mayor tamaño conocido (s < m < l < xl; los tamaños desconocidos valen menos). */
internal fun PsnProfileDto.bestAvatar(): String? =
    avatars.filter { !it.url.isNullOrBlank() }
        .maxByOrNull { AVATAR_ORDER.indexOf(it.size?.lowercase()) }
        ?.url

internal fun buildPsnAccount(summary: PsnTrophySummaryDto, accountId: String, profile: PsnProfileDto?): Account {
    val stats = linkedMapOf<String, String>()
    summary.trophyLevel?.let { stats["level"] = it.toString() }
    summary.progress?.let { stats["levelProgress"] = it.toString() }
    summary.tier?.let { stats["tier"] = it.toString() }
    val earned = summary.earnedTrophies
    stats["platinum"] = (earned?.platinum ?: 0L).toString()
    stats["gold"] = (earned?.gold ?: 0L).toString()
    stats["silver"] = (earned?.silver ?: 0L).toString()
    stats["bronze"] = (earned?.bronze ?: 0L).toString()
    return Account(
        platform = Platform.PSN,
        externalId = accountId,
        username = profile?.onlineId?.takeIf { it.isNotBlank() } ?: accountId,
        avatarUrl = profile?.bestAvatar(),
        nativeStats = stats,
    )
}

private fun parseInstant(s: String?): Instant? =
    s?.takeIf { it.isNotBlank() }?.let {
        try {
            Instant.parse(it)
        } catch (e: IllegalArgumentException) {
            null
        }
    }

private fun PsnEarnedDto?.sum(): Int? = this?.let {
    ((it.bronze ?: 0L) + (it.silver ?: 0L) + (it.gold ?: 0L) + (it.platinum ?: 0L))
        .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
}

/** Null si el título no trae npCommunicationId. */
internal fun PsnTitleDto.toSummary(): GameSummary? {
    val id = npCommunicationId?.takeIf { it.isNotBlank() } ?: return null
    val updated = parseInstant(lastUpdatedDateTime)
    val icon = trophyTitleIconUrl?.takeIf { it.isNotBlank() }
    return GameSummary(
        game = Game(
            key = GameKey(Platform.PSN, id),
            title = trophyTitleName?.takeIf { it.isNotBlank() } ?: id,
            coverUrl = icon,
            iconUrl = icon,
            subPlatform = trophyTitlePlatform?.takeIf { it.isNotBlank() },
            lastPlayedAt = updated,
            playtimeMinutes = null,
        ),
        earned = earnedTrophies.sum(),
        total = definedTrophies.sum(),
        lastActivityAt = updated,
        raAward = null,
    )
}

private fun tierOf(type: String?): Tier? = when (type?.lowercase()) {
    "platinum" -> Tier.PLATINUM
    "gold" -> Tier.GOLD
    "silver" -> Tier.SILVER
    "bronze" -> Tier.BRONZE
    else -> null
}

private fun mapGroupId(id: String?): String = id?.takeIf { it.isNotBlank() && it != "default" } ?: BASE_GROUP_ID

private fun rateOf(e: JsonElement?): Double? =
    (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.replace(',', '.')?.toDoubleOrNull()

internal fun buildPsnDetail(
    key: GameKey,
    title: String,
    groups: List<PsnGroupDto>,
    definitions: List<PsnTrophyDto>,
    earned: List<PsnTrophyDto>,
): GameDetail {
    val groupList = mutableListOf<AchievementGroup>()
    for (g in groups) {
        val id = mapGroupId(g.trophyGroupId)
        if (groupList.any { it.groupId == id }) continue
        val isBase = id == BASE_GROUP_ID
        val name = if (isBase) "Juego base" else g.trophyGroupName?.takeIf { it.isNotBlank() } ?: "DLC $id"
        groupList += AchievementGroup(key, id, name, isBase)
    }
    if (groupList.none { it.isBase }) groupList.add(0, AchievementGroup(key, BASE_GROUP_ID, "Juego base", true))
    val earnedById = earned.mapNotNull { e -> e.trophyId?.let { it to e } }.toMap()
    val achievements = mutableListOf<Achievement>()
    val seen = mutableSetOf<Long>()
    val ids = mutableMapOf<Long, AchievementKey>()
    for (d in definitions) {
        val id = d.trophyId ?: continue
        if (!seen.add(id)) continue
        val groupId = if (groups.isEmpty()) BASE_GROUP_ID else mapGroupId(d.trophyGroupId)
        if (groupList.none { it.groupId == groupId }) groupList += AchievementGroup(key, groupId, "DLC $groupId", false)
        val e = earnedById[id]
        val achievementKey = AchievementKey(key, id.toString())
        ids[id] = achievementKey
        achievements += Achievement(
            key = achievementKey,
            groupId = groupId,
            name = d.trophyName?.takeIf { it.isNotBlank() } ?: id.toString(),
            description = d.trophyDetail.orEmpty(),
            iconUrl = d.trophyIconUrl?.takeIf { it.isNotBlank() },
            tier = tierOf(d.trophyType ?: e?.trophyType),
            points = null,
            globalRarityPercent = rateOf(e?.trophyEarnedRate),
            hidden = d.trophyHidden == true,
            displayOrder = id.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
        )
    }
    val unlocks = ids.mapNotNull { (id, achievementKey) ->
        val e = earnedById[id]
        if (e?.earned == true) Unlock(achievementKey, parseInstant(e.earnedDateTime) ?: UNKNOWN_UNLOCK_TIME, null) else null
    }
    return GameDetail(
        game = Game(key, title, null, null, null, null, null),
        groups = groupList,
        achievements = achievements,
        unlocks = unlocks,
    )
}
