package dev.logros.connectors.steam

import dev.logros.core.model.Account
import dev.logros.core.model.Platform

private fun String?.asset(): String? = this?.takeIf { it.isNotBlank() }?.let {
    if (it.startsWith("http")) it else STEAM_ASSETS_BASE + it.trimStart('/')
}

internal fun SteamPlayerDto.toAccount(
    fallbackId: String,
    badges: SteamBadgesDto?,
    items: SteamItemsDto?,
): Account {
    val stats = linkedMapOf<String, String>()
    if (badges != null) {
        badges.playerLevel?.let { stats["level"] = it.toString() }
        badges.playerXp?.let { stats["xp"] = it.toString() }
        badges.xpNeededToLevelUp?.let { stats["xpNeeded"] = it.toString() }
        stats["badgeCount"] = badges.badges.size.toString()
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
