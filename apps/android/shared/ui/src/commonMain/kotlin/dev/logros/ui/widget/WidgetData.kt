package dev.logros.ui.widget

import dev.logros.core.art.GameArt
import dev.logros.core.metrics.StatsHighlights
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.data.repo.GameListEntry
import dev.logros.data.repo.RecentUnlock
import dev.logros.ui.backlog.BacklogEntry
import dev.logros.ui.backlog.BacklogPlatforms
import dev.logros.ui.games.GameListQuery
import dev.logros.ui.games.applyQuery
import dev.logros.ui.games.formatThousands
import dev.logros.ui.games.isDone
import dev.logros.ui.games.podio
import dev.logros.ui.home.PlatformSummaryUi
import dev.logros.ui.home.syncAgo
import dev.logros.ui.home.totalProgress
import kotlin.math.roundToInt
import kotlin.time.Instant

/** Lo que enseña cada widget de inicio, ya en textos y URLs: el lanzador solo lo dibuja. */
data class ActivityWidgetData(
    val key: GameKey,
    val title: String,
    /** «5 de 51 trofeos» o «Completado». */
    val progressText: String,
    /** 0..1; null si el juego no tiene logros. */
    val fraction: Float?,
    val completed: Boolean,
    val heroUrl: String?,
    val logoUrl: String?,
    /** Imagen del propio juego, para cuando no hay panorámica. */
    val imageUrl: String?,
    val unlocks: List<WidgetUnlock>,
)

data class WidgetUnlock(val key: GameKey, val name: String, val agoText: String, val iconUrl: String?, val tier: Tier?)

data class StatsWidgetData(
    /** 0..100; null si aún no hay ningún juego con logros. */
    val meanPercent: Int?,
    val totalUnlocks: String,
    val completedGames: String,
    val streakDays: String,
    val startedGames: String,
    val totalGames: String,
    val platforms: List<WidgetPlatform>,
)

data class WidgetPlatform(
    val platform: Platform,
    val username: String,
    val avatarUrl: String?,
    val percent: Int,
    /** Datos propios de la plataforma: «Nivel 396», «92 platinos». */
    val lines: List<String>,
)

data class ShowcaseWidgetData(
    val total: Int,
    val totalText: String,
    val subsets: Int,
    val subsetsText: String,
    val games: List<WidgetShowcaseGame>,
    val platforms: List<WidgetShowcasePlatform>,
)

data class WidgetShowcaseGame(
    val key: GameKey,
    val title: String,
    val coverUrl: String?,
    val fallbackCoverUrl: String? = null,
    val heroUrl: String? = null,
) {
    val backdropUrl: String? get() = heroUrl ?: coverUrl ?: fallbackCoverUrl
}

data class WidgetShowcasePlatform(
    val platform: Platform,
    val username: String,
    val avatarUrl: String?,
    val completed: Int,
    val completedText: String,
)

data class BacklogWidgetData(
    val next: WidgetBacklogGame,
    /** Los siguientes, en orden: el primero es el 2. */
    val queue: List<WidgetBacklogGame>,
    /** Todos los que van detrás del primero, quepan o no en [queue]. */
    val waiting: Int,
)

data class WidgetBacklogGame(
    val name: String,
    val coverUrl: String?,
    /** La plataforma elegida para jugarlo o, sin elegir, todas en las que está. */
    val platforms: List<Platform>,
    val trackedKey: GameKey?,
)

const val WIDGET_UNLOCKS = 3
const val WIDGET_QUEUE = 4
const val WIDGET_SHOWCASE_COVERS = 5

/** El último juego con actividad y los últimos logros de cualquier juego; null si aún no hay actividad. */
fun activityWidgetData(
    games: List<GameListEntry>,
    art: Map<GameKey, GameArt>,
    unlocks: List<RecentUnlock>,
    now: Instant,
): ActivityWidgetData? {
    val entry = games.maxByOrNull { it.lastActivityAt ?: Instant.DISTANT_PAST }
        ?.takeIf { it.lastActivityAt != null } ?: return null
    val key = entry.game.key
    val progress = entry.totalProgress()
    val completed = entry.isDone()
    val noun = if (key.platform == Platform.PSN) "trofeo" else "logro"
    val gameArt = art[key]
    return ActivityWidgetData(
        key = key,
        title = entry.game.title,
        progressText = when {
            completed -> "Completado"
            progress.total == 1 -> "${progress.earned} de 1 $noun"
            progress.total > 1 -> "${formatThousands(progress.earned)} de ${formatThousands(progress.total)} ${noun}s"
            progress.earned == 1 -> "1 $noun"
            else -> "${formatThousands(progress.earned)} ${noun}s"
        },
        fraction = when {
            completed -> 1f
            progress.total > 0 -> (progress.earned.toFloat() / progress.total).coerceIn(0f, 1f)
            else -> null
        },
        completed = completed,
        heroUrl = gameArt?.heroUrl,
        logoUrl = gameArt?.logoUrl,
        imageUrl = entry.game.coverUrl ?: gameArt?.portraitUrl ?: gameArt?.portraitThumbUrl,
        unlocks = unlocks.take(WIDGET_UNLOCKS).map {
            WidgetUnlock(it.game, it.name, "Hace ${syncAgo(it.at, now)}", it.iconUrl, it.tier)
        },
    )
}

fun statsWidgetData(platforms: List<PlatformSummaryUi>, stats: StatsHighlights, games: List<GameListEntry>) = StatsWidgetData(
    meanPercent = stats.meanCompletion?.let(::wholePercent),
    totalUnlocks = formatThousands(stats.totalUnlocks),
    completedGames = formatThousands(podio(games).juegos),
    streakDays = formatThousands(stats.longestStreakDays),
    startedGames = formatThousands(stats.startedGames),
    totalGames = formatThousands(stats.totalGames),
    platforms = platforms.map { p ->
        WidgetPlatform(
            p.platform, p.username, p.avatarUrl, wholePercent(p.completion * 100.0),
            p.line.split(" · ").filter(String::isNotBlank).map { part ->
                val platinums = part.removePrefix("◆ ")
                when {
                    platinums == part -> part.replace("100%", "100\u00A0%")
                    platinums == "1" -> "1 platino"
                    else -> "$platinums platinos"
                }
            },
        )
    },
)

fun showcaseWidgetData(
    platforms: List<PlatformSummaryUi>,
    games: List<GameListEntry>,
    art: Map<GameKey, GameArt> = emptyMap(),
): ShowcaseWidgetData {
    val completed = applyQuery(games, GameListQuery(hallOfFame = true))
    val summary = podio(games)
    val byPlatform = completed.groupingBy { it.game.key.platform }.eachCount()
    return ShowcaseWidgetData(
        total = completed.size,
        totalText = formatThousands(completed.size),
        subsets = summary.subsets,
        subsetsText = formatThousands(summary.subsets),
        games = completed.take(WIDGET_SHOWCASE_COVERS).map { entry ->
            val gameArt = art[entry.game.key]
            val portrait = gameArt?.portraitThumbUrl ?: gameArt?.portraitUrl
            val fallback = entry.game.coverUrl
            WidgetShowcaseGame(
                key = entry.game.key,
                title = entry.game.title,
                coverUrl = portrait ?: fallback,
                fallbackCoverUrl = if (portrait != null) fallback else null,
                heroUrl = gameArt?.heroUrl,
            )
        },
        platforms = platforms.map { p ->
            val count = byPlatform[p.platform] ?: 0
            WidgetShowcasePlatform(
                platform = p.platform,
                username = p.username,
                avatarUrl = p.avatarUrl,
                completed = count,
                completedText = formatThousands(count),
            )
        },
    )
}

/** null con el backlog vacío. */
fun backlogWidgetData(entries: List<BacklogEntry>, art: Map<GameKey, GameArt> = emptyMap()): BacklogWidgetData? {
    val games = entries.take(WIDGET_QUEUE + 1).map { entry ->
        val fallback = entry.trackedKey?.let(art::get)
        WidgetBacklogGame(
            name = entry.game.name,
            coverUrl = entry.game.coverUrl?.takeIf(String::isNotBlank) ?: fallback?.portraitUrl ?: fallback?.portraitThumbUrl,
            platforms = entry.appPlatform?.let(::listOf)
                ?: buildSet {
                    entry.game.platforms.mapNotNullTo(this, BacklogPlatforms::resolve)
                    if (entry.game.steamAppId != null) add(Platform.STEAM)
                    entry.trackedKey?.let { add(it.platform) }
                }.sorted(),
            trackedKey = entry.trackedKey,
        )
    }
    return BacklogWidgetData(games.firstOrNull() ?: return null, games.drop(1), entries.size - 1)
}

/** Como `percentLabel`: solo lo completo llega a 100. */
private fun wholePercent(percent: Double): Int =
    percent.roundToInt().coerceIn(0, if (percent < 100) 99 else 100)
