package dev.logros.ui.games

import dev.logros.core.art.GameArt
import dev.logros.core.metrics.Progress
import dev.logros.core.metrics.Rank
import dev.logros.core.metrics.formatDurationEs
import dev.logros.core.metrics.isCompleted
import dev.logros.core.metrics.rank
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.Tier
import dev.logros.data.repo.GameListEntry
import dev.logros.ui.games.catalog.foldGameTitle
import dev.logros.ui.sync.percentLabel
import dev.logros.ui.sync.platformLabel
import kotlinx.datetime.TimeZone

enum class GameSort {
    RECENT, PERCENT, ALPHA;

    fun next(): GameSort = entries[(ordinal + 1) % entries.size]
}

enum class GameFilter { ALL, IN_PROGRESS, COMPLETED, NOT_STARTED }

data class GameListQuery(
    val platform: Platform? = null,
    val sort: GameSort = GameSort.RECENT,
    val filter: GameFilter = GameFilter.ALL,
    val search: String = "",
    val hallOfFame: Boolean = false,
) {
    internal val usesGlobalProgress: Boolean get() = hallOfFame
}

data class GameProgressSegment(
    val name: String,
    val isBase: Boolean,
    val progress: Progress,
    val raAward: RaGameAward? = null,
) {
    val completionAward: RaAwardKind? get() = raAward?.kind?.takeIf {
        it == RaAwardKind.MASTERED || it == RaAwardKind.COMPLETED
    }
    val completed: Boolean get() = completionAward != null ||
        (progress.total > 0 && progress.earned >= progress.total)
}

data class GameRowUi(
    val key: GameKey,
    val title: String,
    val coverUrl: String?,
    /** Retrato de SteamGridDB (miniatura, si hay, o el retrato); null sin arte. */
    val coverArtUrl: String?,
    val platform: Platform,
    val subPlatform: String?,
    val percent: Double?,
    val progressText: String,
    val earnedByTier: Map<Tier, Int>,
    val pointsText: String?,
    val rank: Rank?,
    val completionText: String?,
    val dlcText: String?,
    /** `<plataforma> · <p>%`, o solo la plataforma sin total. */
    val platformCaption: String,
    val progressSegments: List<GameProgressSegment> = emptyList(),
    val igdbCoverUrl: String? = null,
    val playtimeText: String? = null,
    val heroUrl: String? = null,
    /** Aplica el sello y el acabado de foil de completado. */
    val completed: Boolean = false,
) {
    private fun subsetsCompletados() = progressSegments.filter { !it.isBase && it.completed }

    internal fun descripcionVitrina(): String {
        val descripcion = "$title · Completado en ${platformLabel(platform)}"
        val subsets = subsetsCompletados().joinToString(", ") { it.name }
        return if (subsets.isEmpty()) descripcion else "$descripcion · Subsets completados: $subsets"
    }

    internal fun sellosDeVitrina(espacios: Int): SellosVitrina {
        if (espacios <= 0) return SellosVitrina(emptyList(), 0)
        val subsets = subsetsCompletados()
        return if (subsets.size <= espacios) SellosVitrina(subsets, 0)
        else SellosVitrina(subsets.take(espacios - 1), subsets.size - espacios + 1)
    }
}

internal data class SellosVitrina(val visibles: List<GameProgressSegment>, val restantes: Int)

data class GameLibraryEdition(val key: GameKey, val console: String?, val playtimeText: String?)

data class GameTimeBreakdown(
    val primaryCompletion: Completion? = null,
    val secondaryCompletion: Completion? = null,
    val activeSpanText: String? = null,
    val paceText: String? = null,
    val firstUnlockText: String? = null,
    val lastUnlockText: String? = null,
    val lastPlayedText: String? = null,
) {
    val hasDetails: Boolean
        get() = primaryCompletion != null || secondaryCompletion != null ||
            activeSpanText != null || paceText != null ||
            firstUnlockText != null || lastUnlockText != null || lastPlayedText != null
}

internal fun libraryTimeBreakdown(
    entry: GameListEntry,
    zone: TimeZone,
    paceText: String? = null,
): GameTimeBreakdown {
    val platform = entry.game.key.platform
    val completados = completions(
        platform, entry.base, entry.dlc, entry.platinumAt, entry.raAward,
        entry.firstUnlockAt, entry.lastBaseUnlockAt, entry.lastUnlockAt,
    )
    val firstUnlockAt = entry.firstUnlockAt
    val lastUnlockAt = entry.lastUnlockAt ?: entry.lastBaseUnlockAt
    val rawActiveSpan = if (firstUnlockAt != null && lastUnlockAt != null && lastUnlockAt > firstUnlockAt) {
        formatDurationEs(lastUnlockAt - firstUnlockAt)
    } else null
    return GameTimeBreakdown(
        primaryCompletion = completados.primaryCompletion,
        secondaryCompletion = completados.secondaryCompletion,
        activeSpanText = activeSpanForDisplay(rawActiveSpan, completados.primaryCompletion),
        paceText = paceText,
        firstUnlockText = firstUnlockAt?.let { formatUnlockTime(it, zone) },
        lastUnlockText = lastUnlockAt?.let { formatUnlockTime(it, zone) },
        lastPlayedText = entry.game.lastPlayedAt
            ?.takeIf { platform == Platform.STEAM || platform == Platform.XBOX }
            ?.let { formatUnlockTime(it, zone) },
    )
}

internal fun libraryEditions(
    selected: GameKey,
    entries: List<GameListEntry>,
    art: Map<GameKey, GameArt>,
): List<GameLibraryEdition> {
    val selectedArt = art[selected]?.sgdbId
    return entries.asSequence().filter { entry ->
        entry.game.key == selected || (selectedArt != null && art[entry.game.key]?.sgdbId == selectedArt)
    }.map { entry ->
        GameLibraryEdition(entry.game.key, entry.game.subPlatform, playtimeText(entry.game.playtimeMinutes))
    }.sortedByDescending { it.key == selected }.toList()
}

/** Como `is_fully_completed` del core: en RA un base masterizado/completado no depende de sus subsets. */
internal fun GameListEntry.isDone(): Boolean =
    ((raAward != null && game.key.platform == Platform.RETROACHIEVEMENTS) || dlc.earned >= dlc.total) &&
        isCompleted(base, platinumAt != null, raAward?.kind)

private fun GameListEntry.totalProgress() = Progress(base.earned + dlc.earned, base.total + dlc.total)

/** El resumen de RA puede omitir los subsets que el jugador todavía no ha empezado. */
private fun GameListEntry.globalProgress(): Progress =
    if (game.key.platform == Platform.RETROACHIEVEMENTS && !hasDetail) Progress(0, 0) else totalProgress()

private fun GameListEntry.hasAllAchievements(): Boolean =
    globalProgress().let { it.total > 0 && it.earned == it.total }

/**
 * Los dos escalones del podio de la Vitrina, sumando todas las plataformas: [juegos] con todos sus logros (los que se
 * ven en la Vitrina sin filtrar) y [subsets] completados, aunque a su juego todavía le falte algo.
 */
data class PodioUi(val juegos: Int, val subsets: Int) {
    val vacio: Boolean get() = juegos == 0 && subsets == 0
}

internal fun podio(entries: List<GameListEntry>) = PodioUi(
    juegos = entries.count { it.hasAllAchievements() },
    subsets = entries.sumOf { juego ->
        juego.groupProgress.count { !it.isBase && GameProgressSegment(it.name, false, it.progress, it.raAward).completed }
    },
)

fun applyQuery(entries: List<GameListEntry>, q: GameListQuery): List<GameListEntry> {
    val byPlatform = if (q.platform == null) entries else entries.filter { it.game.key.platform == q.platform }
    val completed = if (q.usesGlobalProgress) GameListEntry::hasAllAchievements else GameListEntry::isDone
    val filtered = if (q.hallOfFame) byPlatform.filter { it.hasAllAchievements() } else when (q.filter) {
        GameFilter.ALL -> byPlatform
        GameFilter.COMPLETED -> byPlatform.filter(completed)
        GameFilter.NOT_STARTED -> byPlatform.filter { !completed(it) && it.base.earned + it.dlc.earned == 0 }
        GameFilter.IN_PROGRESS -> byPlatform.filter { !completed(it) && it.base.earned + it.dlc.earned > 0 }
    }
    val words = foldGameTitle(q.search).split(Regex("\\s+")).filter(String::isNotEmpty)
    val matches = if (words.isEmpty()) filtered else filtered.filter { entry ->
        val title = foldGameTitle(entry.game.title)
        words.all { it in title }
    }
    return when (q.sort) {
        GameSort.RECENT -> matches
        GameSort.PERCENT -> matches.sortedWith(compareByDescending<GameListEntry> {
            it.totalProgress().percent ?: Double.NEGATIVE_INFINITY
        }.thenBy { it.game.title.lowercase() })
        GameSort.ALPHA -> matches.sortedBy { it.game.title.lowercase() }
    }
}

/** `null` (Todas) y las plataformas vinculadas, en el orden PSN, Steam, RA, Xbox. */
fun linkedPlatformChips(linked: List<Platform>): List<Platform?> =
    listOf<Platform?>(null) + Platform.entries.filter { it in linked }

private fun GameListEntry.extraGroupLabel(): String = when {
    game.key.platform != Platform.RETROACHIEVEMENTS -> "DLC"
    dlcGroups == 1 -> "subset"
    else -> "subsets"
}

internal fun GameListEntry.progressSegments(): List<GameProgressSegment> {
    val label = extraGroupLabel()
    return groupProgress.filter { it.progress.total > 0 }.sortedByDescending { it.isBase }.map {
        GameProgressSegment(if (it.isBase) "Juego base" else it.name, it.isBase, it.progress, it.raAward)
    }.ifEmpty {
        listOf(
            GameProgressSegment("Juego base", true, base, raAward),
            GameProgressSegment(if (dlcGroups > 0) "$dlcGroups $label" else label, false, dlc),
        ).filter { it.progress.total > 0 }
    }
}

fun toRowUi(
    e: GameListEntry,
    art: GameArt? = null,
    igdbCoverUrl: String? = null,
    useGlobalProgress: Boolean = false,
): GameRowUi {
    val progress = if (useGlobalProgress) e.globalProgress() else e.totalProgress()
    val percent = progress.percent
    val subsetLabel = e.extraGroupLabel()
    val completados = completions(e.game.key.platform, e.base, e.dlc, e.platinumAt, e.raAward,
        e.firstUnlockAt, e.lastBaseUnlockAt, e.lastUnlockAt)
    return GameRowUi(
        key = e.game.key,
        title = e.game.title,
        coverUrl = e.game.coverUrl,
        coverArtUrl = art?.let { it.portraitThumbUrl ?: it.portraitUrl },
        platform = e.game.key.platform,
        subPlatform = e.game.subPlatform,
        percent = percent,
        progressText = if (progress.total == 0) "—" else "${progress.earned}/${progress.total}",
        earnedByTier = e.earnedByTier,
        pointsText = e.points?.let { pointsLabel(e.game.key.platform, it) },
        rank = percent?.let(::rank),
        completionText = completados.row,
        dlcText = if (e.dlcGroups > 0) "${e.dlcGroups} $subsetLabel · ${e.dlc.earned}/${e.dlc.total}" else null,
        platformCaption = platformLabel(e.game.key.platform) + (percent?.let { " · ${percentLabel(it)}" } ?: ""),
        progressSegments = if (useGlobalProgress && progress.total == 0) emptyList() else e.progressSegments(),
        igdbCoverUrl = igdbCoverUrl,
        playtimeText = playtimeText(e.game.playtimeMinutes),
        heroUrl = art?.heroUrl,
        completed = if (useGlobalProgress) e.hasAllAchievements() else e.isDone(),
    )
}
