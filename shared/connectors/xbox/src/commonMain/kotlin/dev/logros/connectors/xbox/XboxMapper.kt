package dev.logros.connectors.xbox

import dev.logros.core.connector.ConnectorError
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
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Instant

internal fun buildXboxAccount(user: XboxProfileUserDto, xuid: String?): Account {
    fun setting(id: String): String? =
        user.settings.firstOrNull { it.id == id }?.value
            ?.let { it as? JsonPrimitive }?.content?.takeIf { it.isNotBlank() }

    val externalId = xuid?.takeIf { it.isNotBlank() } ?: user.id?.takeIf { it.isNotBlank() }
        ?: throw ConnectorError.Unexpected("Respuesta inesperada de $XBOX_SERVICE")
    val gamertag = setting("Gamertag") ?: throw ConnectorError.Unexpected("Respuesta inesperada de $XBOX_SERVICE")
    val stats = setting("Gamerscore")?.let { mapOf("gamerscore" to it) } ?: emptyMap()
    return Account(Platform.XBOX, externalId, gamertag, setting("GameDisplayPicRaw"), stats)
}

/** Juego ya mapeado y si es de Xbox 360 (contrato 1). */
internal class XboxTitleInfo(val game: Game, val is360: Boolean)

private val DEVICE_NAMES = mapOf(
    "XboxSeries" to "Xbox Series X|S",
    "XboxOne" to "Xbox One",
    "PC" to "PC",
    "Win32" to "PC",
    "Xbox360" to "Xbox 360",
    "Mobile" to "M\u00f3vil",
    "iOS" to "M\u00f3vil",
    "Android" to "M\u00f3vil",
)

internal fun xboxDeviceNames(devices: List<String>): String? =
    devices.mapNotNull { DEVICE_NAMES[it] ?: it.takeIf { d -> d.isNotBlank() } }.distinct()
        .joinToString(", ").takeIf { it.isNotEmpty() }

/** Fecha ISO con hasta 7 decimales; nula si vacia o ilegible. */
private fun parseXboxInstant(s: String?): Instant? =
    s?.takeIf { it.isNotBlank() }?.let {
        try {
            Instant.parse(it)
        } catch (e: IllegalArgumentException) {
            null
        }
    }

/** Fecha de desbloqueo de un logro ganado: `0001-01-01...`, vacia o ilegible = desconocida. */
private fun unlockTime(s: String?): Instant {
    if (s == null || s.startsWith("0001-")) return UNKNOWN_UNLOCK_TIME
    return parseXboxInstant(s) ?: UNKNOWN_UNLOCK_TIME
}

/** Juegos con logros: type Game, sourceVersion 1 o 2 y algun indicio de logros (titlehub da total 0 si ya hay ganados). */
private fun XboxTitleDto.isSyncable(): Boolean {
    if (type != "Game" || titleId.isNullOrBlank()) return false
    val a = achievement ?: return false
    if (a.sourceVersion != 1 && a.sourceVersion != 2) return false
    return (a.totalAchievements ?: 0) > 0 || (a.currentAchievements ?: 0) > 0 || (a.totalGamerscore ?: 0) > 0
}

internal fun mapXboxGames(titles: List<XboxTitleDto>): List<Pair<GameSummary, XboxTitleInfo>> =
    titles.filter { it.isSyncable() }.map { t ->
        val id = t.titleId!!
        val last = parseXboxInstant(t.titleHistory?.lastTimePlayed)
        val game = Game(
            key = GameKey(Platform.XBOX, id),
            title = t.name?.takeIf { it.isNotBlank() } ?: id,
            coverUrl = t.displayImage,
            iconUrl = t.displayImage,
            subPlatform = xboxDeviceNames(t.devices),
            lastPlayedAt = last,
            playtimeMinutes = null,
        )
        val total = t.achievement?.totalAchievements ?: 0
        // R7: titlehub da total 0 si ya hay logros ganados: earned (currentAchievements, fiable) con total
        // desconocido; el motor pide el detalle si earned cambia aunque lastTimePlayed no avance.
        val summary = GameSummary(
            game = game,
            earned = t.achievement?.currentAchievements ?: if (total > 0) 0 else null,
            total = total.takeIf { it > 0 },
            lastActivityAt = last,
            raAward = null,
        )
        summary to XboxTitleInfo(game, t.achievement?.sourceVersion == 1)
    }

private fun baseGroup(key: GameKey) = AchievementGroup(key, BASE_GROUP_ID, "Logros", isBase = true)

internal fun buildModernDetail(info: XboxTitleInfo, list: List<XboxModernAchievementDto>): GameDetail {
    val key = info.game.key
    val achievements = mutableListOf<Achievement>()
    val unlocks = mutableListOf<Unlock>()
    list.forEachIndexed { index, d ->
        val id = d.id?.takeIf { it.isNotBlank() } ?: return@forEachIndexed
        val aKey = AchievementKey(key, id)
        achievements += Achievement(
            key = aKey,
            groupId = BASE_GROUP_ID,
            name = d.name.orEmpty(),
            description = d.description?.takeIf { it.isNotBlank() } ?: d.lockedDescription.orEmpty(),
            iconUrl = d.mediaAssets.firstOrNull { it.type == "Icon" && !it.url.isNullOrBlank() }?.url,
            tier = null,
            points = d.rewards.firstOrNull { it.type == "Gamerscore" }?.value?.toIntOrNull(),
            globalRarityPercent = d.rarity?.currentPercentage,
            hidden = d.isSecret,
            displayOrder = index,
        )
        if (d.progressState == "Achieved") unlocks += Unlock(aKey, unlockTime(d.progression?.timeUnlocked), null)
    }
    return GameDetail(info.game, listOf(baseGroup(key)), achievements, unlocks)
}

internal fun build360Detail(
    info: XboxTitleInfo,
    all: List<Xbox360AchievementDto>,
    earned: List<Xbox360AchievementDto>,
): GameDetail {
    val key = info.game.key
    val earnedById = earned.mapNotNull { e -> e.id?.let { it to e } }.toMap()
    val achievements = mutableListOf<Achievement>()
    val unlocks = mutableListOf<Unlock>()
    all.forEachIndexed { index, d ->
        val id = d.id ?: return@forEachIndexed
        val aKey = AchievementKey(key, id.toString())
        achievements += Achievement(
            key = aKey,
            groupId = BASE_GROUP_ID,
            name = d.name.orEmpty(),
            description = d.description?.takeIf { it.isNotBlank() } ?: d.lockedDescription.orEmpty(),
            iconUrl = null,
            tier = null,
            points = d.gamerscore,
            globalRarityPercent = null,
            hidden = d.isSecret,
            displayOrder = index,
        )
        // La lista "todos" trae timeUnlocked aun en bloqueados: el estado sale solo de la lista de ganados.
        earnedById[id]?.let { unlocks += Unlock(aKey, unlockTime(it.timeUnlocked), null) }
    }
    return GameDetail(info.game, listOf(baseGroup(key)), achievements, unlocks)
}
