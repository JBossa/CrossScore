package dev.logros.connectors.psn

import dev.logros.core.model.Account
import dev.logros.core.model.Platform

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
