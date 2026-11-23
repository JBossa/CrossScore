package dev.logros.ui.games

import dev.logros.core.metrics.Rank
import dev.logros.core.metrics.isCompleted
import dev.logros.core.metrics.rank
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.data.repo.GameListEntry

enum class GameSort {
    RECENT, PERCENT, ALPHA;

    fun next(): GameSort = entries[(ordinal + 1) % entries.size]
}

enum class GameFilter { ALL, IN_PROGRESS, COMPLETED, NOT_STARTED }

data class GameListQuery(
    val platform: Platform? = null,
    val sort: GameSort = GameSort.RECENT,
    val filter: GameFilter = GameFilter.ALL,
)

data class GameRowUi(
    val key: GameKey,
    val title: String,
    val coverUrl: String?,
    val platform: Platform,
    val subPlatform: String?,
    val percent: Double?,
    val progressText: String,
    val earnedByTier: Map<Tier, Int>,
    val pointsText: String?,
    val rank: Rank?,
    val completionText: String?,
    val dlcText: String?,
)

private fun GameListEntry.isDone(): Boolean =
    isCompleted(base, platinumAt != null, raAward?.kind)

fun applyQuery(entries: List<GameListEntry>, q: GameListQuery): List<GameListEntry> {
    val byPlatform = if (q.platform == null) entries else entries.filter { it.game.key.platform == q.platform }
    val filtered = when (q.filter) {
        GameFilter.ALL -> byPlatform
        GameFilter.COMPLETED -> byPlatform.filter { it.isDone() }
        GameFilter.NOT_STARTED -> byPlatform.filter { !it.isDone() && it.base.earned + it.dlc.earned == 0 }
        GameFilter.IN_PROGRESS -> byPlatform.filter { !it.isDone() && it.base.earned + it.dlc.earned > 0 }
    }
    return when (q.sort) {
        GameSort.RECENT -> filtered
        GameSort.PERCENT -> filtered.sortedWith(
            compareByDescending<GameListEntry> { it.base.percent ?: Double.NEGATIVE_INFINITY }
                .thenBy { it.game.title.lowercase() },
        )
        GameSort.ALPHA -> filtered.sortedBy { it.game.title.lowercase() }
    }
}

fun toRowUi(e: GameListEntry): GameRowUi {
    val percent = e.base.percent
    val comp = completion(e.base, e.platinumAt, e.raAward, e.firstUnlockAt, e.lastBaseUnlockAt)
    return GameRowUi(
        key = e.game.key,
        title = e.game.title,
        coverUrl = e.game.coverUrl,
        platform = e.game.key.platform,
        subPlatform = e.game.subPlatform,
        percent = percent,
        progressText = if (e.base.total == 0) "—" else "${e.base.earned}/${e.base.total}",
        earnedByTier = e.earnedByTier,
        pointsText = e.points?.let { pointsLabel(e.game.key.platform, it) },
        rank = if (e.base.total > 0 && percent != null) rank(percent) else null,
        completionText = comp?.let { completionText(it) },
        dlcText = if (e.dlcGroups > 0) "${e.dlcGroups} DLC · ${e.dlc.earned}/${e.dlc.total}" else null,
    )
}
