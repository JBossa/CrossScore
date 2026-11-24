package dev.logros.connectors.steam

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
import dev.logros.core.model.UNKNOWN_UNLOCK_TIME
import dev.logros.core.model.Unlock
import kotlin.time.Instant

private fun String?.asset(): String? = this?.takeIf { it.isNotBlank() }?.let {
    if (it.startsWith("http")) it else STEAM_ASSETS_BASE + it.trimStart('/')
}

private fun secondsOrNull(seconds: Long?): Instant? =
    seconds?.takeIf { it > 0 }?.let { Instant.fromEpochSeconds(it) }

internal fun steamCoverUrl(appId: String) = "https://cdn.cloudflare.steamstatic.com/steam/apps/$appId/library_600x900.jpg"

internal fun steamIconUrl(appId: String, hash: String?): String? =
    hash?.takeIf { it.isNotBlank() }
        ?.let { "https://media.steampowered.com/steamcommunity/public/images/apps/$appId/$it.jpg" }

/** Null si el juego no trae appid. */
internal fun SteamOwnedGameDto.toSummary(): GameSummary? {
    val id = appid?.toString() ?: return null
    val played = secondsOrNull(rtimeLastPlayed)
    return GameSummary(
        game = Game(
            key = GameKey(Platform.STEAM, id),
            title = name?.takeIf { it.isNotBlank() } ?: id,
            coverUrl = steamCoverUrl(id),
            iconUrl = steamIconUrl(id, imgIconUrl),
            subPlatform = null,
            lastPlayedAt = played,
            playtimeMinutes = playtimeForever?.coerceIn(0L, Int.MAX_VALUE.toLong())?.toInt(),
        ),
        earned = null,
        total = null,
        lastActivityAt = played,
        raAward = null,
    )
}

internal fun buildSteamDetail(
    key: GameKey,
    title: String,
    schema: SteamSchemaGameDto,
    stats: SteamPlayerStatsDto?,
    percents: List<SteamPercentDto>,
): GameDetail {
    val rarity = percents.mapNotNull { p -> p.name?.let { it to p.percent } }.toMap()
    val achievements = mutableListOf<Achievement>()
    for (dto in schema.availableGameStats?.achievements.orEmpty()) {
        val id = dto.name?.takeIf { it.isNotBlank() } ?: continue
        achievements += Achievement(
            key = AchievementKey(key, id),
            groupId = BASE_GROUP_ID,
            name = dto.displayName?.takeIf { it.isNotBlank() } ?: id,
            description = dto.description.orEmpty(),
            iconUrl = dto.icon?.takeIf { it.isNotBlank() },
            tier = null,
            points = null,
            globalRarityPercent = rarity[id],
            hidden = dto.hidden == 1L,
            displayOrder = achievements.size,
        )
    }
    val known = achievements.map { it.key.externalId }.toSet()
    val unlocks = stats?.achievements.orEmpty()
        .filter { it.achieved == 1L && it.apiname in known }
        .map { Unlock(AchievementKey(key, it.apiname!!), secondsOrNull(it.unlocktime) ?: UNKNOWN_UNLOCK_TIME, null) }
    return GameDetail(
        game = Game(
            key = key,
            title = title,
            coverUrl = steamCoverUrl(key.externalId),
            iconUrl = null,
            subPlatform = null,
            lastPlayedAt = null,
            playtimeMinutes = null,
        ),
        groups = listOf(AchievementGroup(key, BASE_GROUP_ID, "Logros", isBase = true)),
        achievements = achievements,
        unlocks = unlocks,
    )
}

internal fun SteamPlayerDto.toAccount(
    fallbackId: String,
    badges: SteamBadgesDto?,
    items: SteamItemsDto?,
    recent: List<SteamRecentGameDto>? = null,
): Account {
    val stats = linkedMapOf<String, String>()
    if (badges != null) {
        badges.playerLevel?.let { stats["level"] = it.toString() }
        badges.playerXp?.let { stats["xp"] = it.toString() }
        badges.xpNeededToLevelUp?.let { stats["xpNeeded"] = it.toString() }
        stats["badgeCount"] = badges.badges.size.toString()
    }
    // Minutos jugados en las últimas 2 semanas; sin llamada o sin juegos no se guarda nada.
    if (!recent.isNullOrEmpty()) {
        stats["playtime2WeeksMinutes"] = recent.sumOf { (it.playtime2Weeks ?: 0L).coerceAtLeast(0L) }.toString()
    }
    val bg = items?.profileBackground
    bg?.imageLarge.asset()?.let { stats["backgroundImage"] = it }
    bg?.movieWebm.asset()?.let { stats["backgroundWebm"] = it }
    bg?.movieMp4.asset()?.let { stats["backgroundMp4"] = it }
    return Account(
        platform = Platform.STEAM,
        externalId = steamid?.takeIf { it.isNotBlank() } ?: fallbackId,
        username = personaname?.takeIf { it.isNotBlank() } ?: fallbackId,
        avatarUrl = avatarfull?.takeIf { it.isNotBlank() },
        nativeStats = stats,
    )
}
