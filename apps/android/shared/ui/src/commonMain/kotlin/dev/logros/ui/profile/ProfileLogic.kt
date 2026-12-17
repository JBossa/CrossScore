package dev.logros.ui.profile

import dev.logros.core.art.GameArt
import dev.logros.core.metrics.StatsReport
import dev.logros.core.metrics.meanCompletion
import dev.logros.core.model.Account
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.Tier
import dev.logros.data.repo.GameListEntry
import dev.logros.ui.games.formatUnlockTime
import dev.logros.ui.games.formatThousands
import dev.logros.ui.games.toRowUi
import dev.logros.ui.games.GameProgressSegment
import dev.logros.ui.games.progressSegments
import dev.logros.ui.home.isFullyCompleted
import dev.logros.ui.home.raAwardCount
import dev.logros.ui.home.totalProgress
import dev.logros.ui.sync.percentLabel
import dev.logros.ui.sync.platformLabel
import kotlinx.datetime.TimeZone

data class StatUi(val value: String, val label: String)

data class ShowcaseUi(
    val key: GameKey,
    val title: String,
    val coverUrl: String?,
    val caption: String,
    val coverArtUrl: String? = null,
    val percent: Double? = 100.0,
)

data class ActivityRowUi(
    val key: GameKey,
    val title: String,
    val coverUrl: String?,
    val detail: String,
    val progress: String,
    val extra: String?,
    val coverArtUrl: String? = null,
    val percent: Double? = null,
    val segments: List<GameProgressSegment> = emptyList(),
    val baseCompleted: Boolean = false,
    val subPlatform: String? = null,
    val playtimeText: String? = null,
) {
    val hasBreakdown: Boolean get() = segments.isNotEmpty()
}

sealed interface ProfileUi {
    val platform: Platform
    val username: String
    val avatarUrl: String?
    val primaryStat: StatUi?
    val stats: List<StatUi>
    val recent: List<ActivityRowUi>
    val recentAll: List<ActivityRowUi>
    val allGames: List<ActivityRowUi>
    val metrics: StatsReport?

    data class Steam(
        override val username: String,
        override val avatarUrl: String?,
        override val stats: List<StatUi>,
        override val recent: List<ActivityRowUi>,
        val level: Int?,
        val xpText: String?,
        val badgesText: String?,
        val videoUrl: String?,
        val imageUrl: String?,
        val showcase: List<ShowcaseUi>,
        override val allGames: List<ActivityRowUi> = emptyList(),
        override val metrics: StatsReport? = null,
        override val recentAll: List<ActivityRowUi> = recent,
    ) : ProfileUi {
        override val platform: Platform get() = Platform.STEAM
        override val primaryStat: StatUi? get() = level?.let { StatUi("$it", "Nivel de Steam") }
    }

    data class Psn(
        override val username: String,
        override val avatarUrl: String?,
        override val stats: List<StatUi>,
        override val recent: List<ActivityRowUi>,
        val level: Int?,
        val levelProgress: Int?,
        val progressText: String?,
        val trophies: Map<Tier, Int>,
        override val allGames: List<ActivityRowUi> = emptyList(),
        override val metrics: StatsReport? = null,
        override val recentAll: List<ActivityRowUi> = recent,
    ) : ProfileUi {
        override val platform: Platform get() = Platform.PSN
        override val primaryStat: StatUi? get() = level?.let { StatUi("$it", "Nivel de trofeos") }
    }

    data class Ra(
        override val username: String,
        override val avatarUrl: String?,
        override val stats: List<StatUi>,
        override val recent: List<ActivityRowUi>,
        val beatenText: String,
        override val allGames: List<ActivityRowUi> = emptyList(),
        override val metrics: StatsReport? = null,
        override val recentAll: List<ActivityRowUi> = recent,
    ) : ProfileUi {
        override val platform: Platform get() = Platform.RETROACHIEVEMENTS
        override val primaryStat: StatUi? get() = stats.firstOrNull()
    }

    data class Xbox(
        override val username: String,
        override val avatarUrl: String?,
        override val stats: List<StatUi>,
        override val recent: List<ActivityRowUi>,
        override val allGames: List<ActivityRowUi> = emptyList(),
        override val metrics: StatsReport? = null,
        override val recentAll: List<ActivityRowUi> = recent,
    ) : ProfileUi {
        override val platform: Platform get() = Platform.XBOX
        override val primaryStat: StatUi? get() = stats.firstOrNull()
    }
}

private const val DASH = "—"
private const val RECENT_LIMIT = 8
private const val SHOWCASE_LIMIT = 4

/** Horas con un decimal y coma (la mitad sube): 1914 min -> "31,9". */
private fun hoursText(minutes: Int): String {
    val tenths = (minutes.coerceAtLeast(0) * 10 + 30) / 60
    return "${tenths / 10},${tenths % 10}"
}

private fun GameListEntry.baseComplete(): Boolean = base.total > 0 && base.earned == base.total

private fun Account.intStat(key: String): Int? = nativeStats[key]?.toIntOrNull()

private fun recentGamesAll(games: List<GameListEntry>): List<GameListEntry> =
    games.filter { it.lastActivityAt != null }
        .sortedByDescending { it.lastActivityAt }

/** Limita la lista de actividad reciente según la página seleccionada (null = todos). */
fun takeRecent(items: List<ActivityRowUi>, limit: Int?): List<ActivityRowUi> =
    if (limit != null && limit > 0 && limit < items.size) items.take(limit) else items

/** "1 raro" / "<n> raros". */
private fun raresText(n: Int): String = if (n == 1) "1 raro" else "$n raros"

private fun GameArt?.portraitArt(): String? = this?.portraitThumbUrl ?: this?.portraitUrl

private fun steamActivity(e: GameListEntry, zone: TimeZone, art: GameArt?): ActivityRowUi {
    val parts = listOfNotNull(
        e.game.playtimeMinutes?.let { "${hoursText(it)} h" },
        e.game.lastPlayedAt?.let { "última sesión ${formatUnlockTime(it, zone)}" },
    )
    val all = e.totalProgress()
    return ActivityRowUi(
        key = e.game.key,
        title = e.game.title,
        coverUrl = e.game.coverUrl,
        detail = parts.joinToString(" · "),
        progress = "${all.earned}/${all.total} logros",
        extra = if (e.rareEarned > 0) raresText(e.rareEarned) else null,
        coverArtUrl = art.portraitArt(),
        percent = all.percent,
        segments = e.progressSegments(),
    )
}

private fun genericActivity(e: GameListEntry, art: GameArt?): ActivityRowUi {
    val row = toRowUi(e, art)
    val progress = e.totalProgress()
    return ActivityRowUi(
        key = e.game.key,
        title = e.game.title,
        coverUrl = e.game.coverUrl,
        detail = e.game.subPlatform ?: platformLabel(e.game.key.platform),
        progress = if (progress.total > 0) "${progress.earned}/${progress.total}" else DASH,
        extra = row.completionText,
        coverArtUrl = row.coverArtUrl,
        percent = progress.percent,
        segments = row.progressSegments,
        playtimeText = row.playtimeText,
    )
}

/** Juegos de Steam completados en base (elegibles para el expositor), ordenados por rareza media ascendente. */
fun eligibleSteamShowcaseGames(games: List<GameListEntry>): List<GameListEntry> =
    games.filter { it.game.key.platform == Platform.STEAM && it.baseComplete() }
        .sortedWith(
            compareBy<GameListEntry> { it.meanRarity == null }
                .thenBy { it.meanRarity ?: 0.0 }
                .thenBy { it.game.title }
                .thenBy { it.game.key.externalId },
        )

private fun showcase(
    games: List<GameListEntry>,
    artByGame: Map<GameKey, GameArt>,
    preferredShowcaseIds: List<String>,
): List<ShowcaseUi> {
    val eligible = eligibleSteamShowcaseGames(games)
    val selected = if (preferredShowcaseIds.isNotEmpty()) {
        val byId = eligible.associateBy { it.game.key.externalId }
        preferredShowcaseIds.mapNotNull { byId[it] }.distinctBy { it.game.key }.take(SHOWCASE_LIMIT)
            .ifEmpty { eligible.take(SHOWCASE_LIMIT) }
    } else {
        eligible.take(SHOWCASE_LIMIT)
    }
    return selected.map { e ->
        val earned = e.totalProgress().earned
        val caption = if (e.rareEarned > 0) "$earned logros · ${raresText(e.rareEarned)}" else "$earned logros"
        ShowcaseUi(
            key = e.game.key,
            title = e.game.title,
            coverUrl = e.game.coverUrl,
            caption = caption,
            coverArtUrl = artByGame[e.game.key].portraitArt(),
            percent = 100.0,
        )
    }
}

private fun orderedAllGames(games: List<GameListEntry>): List<GameListEntry> =
    games.sortedWith(
        compareBy<GameListEntry> { it.lastActivityAt == null }
            .thenByDescending { it.lastActivityAt }
            .thenBy { it.game.title.lowercase() },
    )

fun buildProfileUi(
    account: Account,
    games: List<GameListEntry>,
    zone: TimeZone,
    artByGame: Map<GameKey, GameArt> = emptyMap(),
    preferredShowcaseIds: List<String> = emptyList(),
    metrics: StatsReport? = null,
): ProfileUi {
    val allOrdered = orderedAllGames(games).map { game ->
        val art = artByGame[game.game.key]
        val row = if (account.platform == Platform.STEAM) steamActivity(game, zone, art) else genericActivity(game, art)
        row.copy(
            baseCompleted = row.segments.any { it.isBase && it.completed } || game.baseComplete() ||
                (account.platform == Platform.PSN && (game.platinumAt != null || (game.earnedByTier[Tier.PLATINUM] ?: 0) > 0)) ||
                (account.platform == Platform.RETROACHIEVEMENTS &&
                    (game.raAward?.kind == RaAwardKind.COMPLETED || game.raAward?.kind == RaAwardKind.MASTERED)),
            subPlatform = game.game.subPlatform,
        )
    }
    val rowsByKey = allOrdered.associateBy { it.key }
    val recentAll = recentGamesAll(games).map { rowsByKey.getValue(it.game.key) }
    val recent = recentAll.take(RECENT_LIMIT)
    return when (account.platform) {
        Platform.STEAM -> {
            val level = account.intStat("level")
            val xpNeeded = account.intStat("xpNeeded")
            val minutes = account.intStat("playtime2WeeksMinutes")
            ProfileUi.Steam(
                username = account.username,
                avatarUrl = account.avatarUrl,
                stats = listOf(
                    StatUi(formatThousands(games.size), "Juegos"),
                    StatUi(formatThousands(games.count { it.isFullyCompleted() }), "Al 100%"),
                    StatUi(percentLabel(meanCompletion(games.map { it.base })), "Media de obtención"),
                    StatUi(minutes?.let { "${hoursText(it)} h" } ?: DASH, "Últimas 2 semanas"),
                ),
                recent = recent,
                level = level,
                xpText = if (level != null && xpNeeded != null) "$xpNeeded XP para el ${level + 1}" else null,
                badgesText = account.intStat("badgeCount")?.let { "Insignias · $it" },
                videoUrl = account.nativeStats["backgroundMp4"],
                imageUrl = account.nativeStats["backgroundImage"],
                showcase = showcase(games, artByGame, preferredShowcaseIds),
                allGames = allOrdered,
                metrics = metrics,
                recentAll = recentAll,
            )
        }
        Platform.PSN -> {
            val level = account.intStat("level")
            val maxLevel = level != null && level >= 999
            val progress = if (maxLevel) 100 else account.intStat("levelProgress")
            val platinums = account.intStat("platinum") ?: games.count { it.platinumAt != null }
            val trophiesMap = listOf(
                Tier.PLATINUM to "platinum", Tier.GOLD to "gold", Tier.SILVER to "silver", Tier.BRONZE to "bronze",
            ).mapNotNull { (tier, key) -> account.intStat(key)?.let { tier to it } }.toMap()
            val totalTrophies = trophiesMap.values.sum().takeIf { trophiesMap.isNotEmpty() }
                ?: games.sumOf { it.base.earned + it.dlc.earned }
            ProfileUi.Psn(
                username = account.username,
                avatarUrl = account.avatarUrl,
                stats = listOf(
                    StatUi(formatThousands(games.size), "Juegos"),
                    StatUi(formatThousands(platinums), "Platinos"),
                    StatUi(formatThousands(totalTrophies), "Trofeos totales"),
                    StatUi(percentLabel(meanCompletion(games.map { it.base })), "Media de obtención"),
                ),
                recent = recent,
                level = level,
                levelProgress = progress,
                progressText = when {
                    maxLevel -> "Nivel máximo"
                    level != null && progress != null -> "$progress% para el ${level + 1}"
                    else -> null
                },
                trophies = trophiesMap,
                allGames = allOrdered,
                metrics = metrics,
                recentAll = recentAll,
            )
        }
        Platform.RETROACHIEVEMENTS -> {
            fun points(key: String) = account.intStat(key)?.let { formatThousands(it) } ?: DASH
            // Como `GetUserProgressionStatusCountsAction` de la web de RA: masterizados y completados suman
            // también los subsets; los subsets no se pueden «superar», así que beaten es solo del base.
            val ra = games.filter { it.game.key.platform == Platform.RETROACHIEVEMENTS }
            fun count(vararg kinds: RaAwardKind) = ra.raAwardCount(*kinds)
            fun countBase(vararg kinds: RaAwardKind) = ra.raAwardCount(*kinds, includeSubsets = false)
            ProfileUi.Ra(
                username = account.username,
                avatarUrl = account.avatarUrl,
                stats = listOf(
                    StatUi(points("TotalPoints"), "Puntos (hardcore)"),
                    StatUi(points("TotalSoftcorePoints"), "Puntos (softcore)"),
                    StatUi(formatThousands(count(RaAwardKind.MASTERED)), "Masterizados"),
                    StatUi(formatThousands(count(RaAwardKind.COMPLETED)), "Completados"),
                ),
                recent = recent,
                beatenText = "Terminados (beaten): ${countBase(RaAwardKind.BEATEN_SOFTCORE, RaAwardKind.BEATEN_HARDCORE)}",
                allGames = allOrdered,
                metrics = metrics,
                recentAll = recentAll,
            )
        }
        Platform.XBOX -> ProfileUi.Xbox(
            username = account.username,
            avatarUrl = account.avatarUrl,
            stats = listOf(
                StatUi(account.intStat("gamerscore")?.let { formatThousands(it) } ?: DASH, "Gamerscore"),
                StatUi(formatThousands(games.count { it.isFullyCompleted() }), "Juegos completados"),
                StatUi(formatThousands(games.size), "Juegos"),
                StatUi(percentLabel(meanCompletion(games.map { it.base })), "Media de obtención"),
            ),
            recent = recent,
            allGames = allOrdered,
            metrics = metrics,
            recentAll = recentAll,
        )
    }
}
