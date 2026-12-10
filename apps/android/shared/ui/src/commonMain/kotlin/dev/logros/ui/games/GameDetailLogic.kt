package dev.logros.ui.games

import dev.logros.core.art.GameArt
import dev.logros.core.metrics.Progress
import dev.logros.core.metrics.Rank
import dev.logros.core.metrics.Rarity
import dev.logros.core.metrics.formatDurationEs
import dev.logros.core.metrics.rank
import dev.logros.core.metrics.rarity
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.Tier
import dev.logros.core.model.UNKNOWN_UNLOCK_TIME
import dev.logros.core.model.Unlock
import dev.logros.data.repo.GameDetailData
import dev.logros.ui.games.catalog.GameCatalogInfo
import dev.logros.ui.games.catalog.combineCatalogInfo
import dev.logros.ui.sync.awardLabel
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

enum class AchievementSort {
    DATE, RARITY, TYPE;

    fun next(): AchievementSort = entries[(ordinal + 1) % entries.size]
}

data class DetailOptions(
    val tab: Int = 0,
    val sort: AchievementSort = AchievementSort.DATE,
    val hideEarned: Boolean = false,
    val revealed: Set<AchievementKey> = emptySet(),
    /** Logro con el foco, para recuperarlo al volver al detalle. */
    val focused: AchievementKey? = null,
)

/**
 * Chip de pestaña, p. ej. "Juego base 41/41". [raAward] es el premio de RA del grupo (el del juego en el
 * base, el del subset en los demás): un conjunto masterizado o completado cuenta como completado aunque
 * una revisión posterior haya añadido logros que faltan.
 */
data class DetailTab(
    val groupId: String,
    val title: String,
    val progress: Progress,
    val hardcoreEarned: Int? = null,
    val raAward: RaGameAward? = null,
) {
    val completed: Boolean get() =
        raAward?.kind.let { it == RaAwardKind.MASTERED || it == RaAwardKind.COMPLETED } ||
            (progress.total > 0 && progress.earned >= progress.total)
    val remaining: Int get() = (progress.total - progress.earned).coerceAtLeast(0)
}

data class AchievementRowUi(
    val key: AchievementKey,
    val name: String,
    val description: String,
    val iconUrl: String?,
    val tier: Tier?,
    val pointsText: String?,
    val earned: Boolean,
    val hardcore: Boolean,
    /** Null si no está ganado. */
    val timeText: String?,
    val rarityText: String,
    /** Oculto, sin ganar y sin revelar. */
    val masked: Boolean,
    val rarityPercent: Double? = null,
    /** Marcado como secreto por la plataforma (conservado aunque se revele manualmente para poder volver a ocultarlo). */
    val hidden: Boolean = false,
    val groupId: String = "",
)

/** Conteo de ganados/totales para una banda de rareza en el juego. */
data class RarityCount(val rarity: Rarity, val earned: Int, val total: Int)

/** Conteo de ganados/totales para un tipo de trofeo PSN en el juego. */
data class TierCount(val tier: Tier, val earned: Int, val total: Int)

/** Resumen analítico del juego para la hoja «Métricas». */
data class GameMetricsSummary(
    val totalEarned: Int = 0,
    val totalAchievements: Int = 0,
    val datedUnlocks: Int = 0,
    val undatedUnlocks: Int = 0,
    val lastUnlockText: String? = null,
    val activeSpanText: String? = null,
    val paceText: String? = null,
    val rarityBreakdown: List<RarityCount> = emptyList(),
    val unknownRarityEarned: Int = 0,
    val unknownRarityTotal: Int = 0,
    val tierBreakdown: List<TierCount> = emptyList(),
    val chartStartLabel: String? = null,
    val chartMidLabel: String? = null,
    val chartEndLabel: String? = null,
    val chartMaxY: Int = 1,
)

/** Hito de completado para la hoja Detalles (Platino, Masterizado, Completado o 100% base). */
data class DetailMilestone(val label: String, val dateText: String)

data class DetailHeader(
    val title: String,
    val platform: Platform,
    val subtitle: String,
    val coverUrl: String?,
    val heroUrl: String?,
    val logoUrl: String?,
    /** Porcentaje de todos los grupos; null sin total. */
    val percent: Double?,
    /** Grupo base; sin detalle, los contadores del resumen (los mismos que muestra la fila de la lista). */
    val base: Progress,
    /** "Disponibles": `—` si el total es 0 o desconocido, como en la lista. */
    val totalText: String,
    val earnedByTier: Map<Tier, Int>,
    val pointsText: String?,
    val completionText: String?,
    val datesText: String?,
    val rank: Rank?,
    val firstUnlockText: String? = null,
    val milestone: DetailMilestone? = null,
    val total: Progress = base,
    val coverArtUrl: String? = null,
    val lastPlayedText: String? = null,
    val playtimeText: String? = null,
    val hardcore: Progress? = null,
    val secondaryCompletionText: String? = null,
    val subPlatform: String? = null,
    val completion: Completion? = null,
    val secondaryCompletion: Completion? = null,
)

data class ChartPoint(val at: Instant, val cumulative: Int)

data class DetailUi(
    val header: DetailHeader,
    val hasDetail: Boolean,
    val tabs: List<DetailTab>,
    val selectedTab: Int,
    val sort: AchievementSort,
    val hideEarned: Boolean,
    val rows: List<AchievementRowUi>,
    val rarestEarned: AchievementRowUi?,
    val chart: List<ChartPoint>,
    val unearnedHiddenKeys: List<AchievementKey> = emptyList(),
    val allHiddenRevealed: Boolean = false,
    val metrics: GameMetricsSummary = GameMetricsSummary(),
    val catalog: GameCatalogInfo = GameCatalogInfo(),
    val bannerOverride: String? = null,
    val recentUnlocks: List<AchievementRowUi> = emptyList(),
    val pendingPreview: List<AchievementRowUi> = emptyList(),
)

private const val BASE_TAB_TITLE = "Juego base"
private const val HIDDEN_NAME = "Logro oculto"

private fun tierOrder(t: Tier?): Int = when (t) {
    Tier.PLATINUM -> 0
    Tier.GOLD -> 1
    Tier.SILVER -> 2
    Tier.BRONZE -> 3
    null -> 4
}

private fun achievementPointsText(platform: Platform, points: Int?): String? {
    if (points == null) return null
    return when (platform) {
        Platform.XBOX -> "${formatThousands(points)} G"
        Platform.RETROACHIEVEMENTS -> "${formatThousands(points)} pts"
        else -> null
    }
}

private fun knownTime(u: Unlock?): Instant? = u?.unlockedAt?.takeIf { it != UNKNOWN_UNLOCK_TIME }

internal fun detailPaceText(data: GameDetailData): String? {
    val groupIds = data.groups.map { it.groupId }.toSet()
    val knownTimes = data.achievements
        .filter { it.groupId in groupIds }
        .mapNotNull { knownTime(data.unlocks[it.key]) }
        .sorted()
    val first = knownTimes.firstOrNull() ?: return null
    val last = knownTimes.lastOrNull() ?: return null
    return paceText(knownTimes.size, (last - first).takeIf { last > first })
}

fun buildDetailUi(data: GameDetailData, options: DetailOptions, zone: TimeZone, gamepad: Boolean, art: GameArt? = null): DetailUi {
    val game = data.game
    val platform = game.key.platform
    val groupIds = data.groups.map { it.groupId }.toSet()
    val achievements = data.achievements.filter { it.groupId in groupIds }
    val unlocks = data.unlocks
    fun isEarned(a: Achievement) = a.key in unlocks

    val revealHint = if (gamepad) "Pulsa A para revelarlo" else "Pulsa Enter para revelarlo"
    fun row(a: Achievement): AchievementRowUi {
        val unlock = unlocks[a.key]
        val earned = unlock != null
        val masked = a.hidden && !earned && a.key !in options.revealed
        return AchievementRowUi(
            key = a.key,
            name = if (masked) HIDDEN_NAME else a.name,
            description = if (masked) revealHint else a.description,
            iconUrl = a.iconUrl,
            tier = a.tier,
            pointsText = achievementPointsText(platform, a.points),
            earned = earned,
            hardcore = unlock?.hardcoreAt != null,
            timeText = unlock?.let { formatUnlockTime(it.unlockedAt, zone) },
            rarityText = rarityLabel(a.globalRarityPercent),
            masked = masked,
            rarityPercent = a.globalRarityPercent,
            hidden = a.hidden,
            groupId = a.groupId,
        )
    }

    val byGroup = achievements.groupBy { it.groupId }
    val tabs = if (!data.hasDetail) emptyList() else data.groups.map { g ->
        val list = byGroup[g.groupId].orEmpty()
        DetailTab(
            g.groupId,
            if (g.isBase) BASE_TAB_TITLE else g.name,
            Progress(list.count(::isEarned), list.size),
            if (platform == Platform.RETROACHIEVEMENTS) list.count { unlocks[it.key]?.hardcoreAt != null } else null,
            if (platform != Platform.RETROACHIEVEMENTS) null
            else if (g.isBase) data.raAward
            else data.groupAwards[g.groupId],
        )
    }
    val selectedTab = if (tabs.isEmpty()) 0 else options.tab.coerceIn(0, tabs.lastIndex)

    val rows = if (tabs.isEmpty()) emptyList() else {
        val selected = byGroup[tabs[selectedTab].groupId].orEmpty()
        val inTab = if (options.hideEarned) selected.filterNot(::isEarned) else selected
        val sorted = when (options.sort) {
            AchievementSort.DATE -> {
                fun bucket(a: Achievement): Int {
                    val u = unlocks[a.key] ?: return 2
                    return if (u.unlockedAt == UNKNOWN_UNLOCK_TIME) 1 else 0
                }
                inTab.sortedWith(
                    compareBy<Achievement> { bucket(it) }
                        .thenByDescending { if (bucket(it) == 0) unlocks[it.key]?.unlockedAt else null }
                        .thenBy { it.displayOrder },
                )
            }
            AchievementSort.RARITY -> inTab.sortedWith(
                compareBy<Achievement> { it.globalRarityPercent == null }
                    .thenBy { it.globalRarityPercent ?: 0.0 }
                    .thenBy { it.displayOrder },
            )
            AchievementSort.TYPE -> inTab.sortedWith(
                compareBy<Achievement> { tierOrder(it.tier) }
                    .thenByDescending { it.points ?: Int.MIN_VALUE }
                    .thenBy { it.displayOrder },
            )
        }
        sorted.map(::row)
    }

    val rarestEarned = achievements
        .filter { isEarned(it) && it.globalRarityPercent != null }
        .minWithOrNull(compareBy<Achievement> { it.globalRarityPercent!! }.thenBy { it.displayOrder })
        ?.let(::row)

    val knownTimes = achievements.mapNotNull { knownTime(unlocks[it.key]) }.sorted()
    val chart = knownTimes.mapIndexed { i, at -> ChartPoint(at, i + 1) }

    val baseGroup = data.groups.firstOrNull { it.isBase }
    val baseList = baseGroup?.let { byGroup[it.groupId].orEmpty() }.orEmpty()
    val baseEarned = baseList.filter(::isEarned)
    val base = if (data.hasDetail) Progress(baseEarned.size, baseList.size) else data.summary ?: Progress(0, 0)
    val earned = achievements.filter(::isEarned)
    val total = if (data.hasDetail) Progress(earned.size, achievements.size) else base
    val dlc = Progress(total.earned - base.earned, total.total - base.total)
    val earnedByTier = earned.mapNotNull { it.tier }.groupingBy { it }.eachCount()
    val withPoints = baseList.filter { it.points != null }
    val pointsText = if (withPoints.isEmpty()) null else pointsLabel(
        platform,
        Progress(withPoints.filter(::isEarned).sumOf { it.points!! }, withPoints.sumOf { it.points!! }),
    )
    val firstUnlockAt = knownTimes.firstOrNull()
    val hasAnyUnlock = achievements.any(::isEarned)
    val firstUnlockText = when {
        firstUnlockAt != null -> formatDate(firstUnlockAt, zone)
        hasAnyUnlock -> formatDate(UNKNOWN_UNLOCK_TIME, zone)
        else -> null
    }
    val lastBaseUnlockAt = baseEarned.mapNotNull { knownTime(unlocks[it.key]) }.maxOrNull()
    val lastUnlockAt = knownTimes.lastOrNull()
    val earnedPlatinums = achievements.filter { it.tier == Tier.PLATINUM && isEarned(it) }
    val platinumAt = earnedPlatinums
        .mapNotNull { knownTime(unlocks[it.key]) }
        .minOrNull()
    fun hito(tipo: CompletionKind, fecha: Instant?) =
        DetailMilestone(completionLabel(tipo), formatDate(fecha ?: UNKNOWN_UNLOCK_TIME, zone))
    val premio = data.raAward
    val completados = completions(platform, base, dlc, platinumAt, premio, firstUnlockAt, lastBaseUnlockAt, lastUnlockAt)
    val completado = completados.primaryCompletion
    val milestone = when {
        completado?.kind == CompletionKind.ALL -> hito(completado.kind, completado.doneAt)
        premio != null -> when (premio.kind) {
            RaAwardKind.MASTERED, RaAwardKind.COMPLETED -> DetailMilestone(awardLabel(premio.kind), formatDate(premio.at, zone))
            else -> null
        }
        earnedPlatinums.isNotEmpty() -> hito(CompletionKind.PLATINUM, platinumAt)
        base.total > 0 && base.earned == base.total -> hito(CompletionKind.FULL, lastBaseUnlockAt)
        else -> null
    }
    val datesText = firstUnlockAt?.let { first ->
        val firstTerm = (if (platform == Platform.PSN) "Primer trofeo " else "Primer logro ") + formatDate(first, zone)
        if (completado == null) {
            firstTerm
        } else {
            "$firstTerm · ${completionLabel(completado.kind)} ${formatDate(completado.doneAt, zone)}"
        }
    }

    val header = DetailHeader(
        title = game.title,
        platform = platform,
        subtitle = listOfNotNull(game.subPlatform, data.accountName).joinToString(" · "),
        coverUrl = game.coverUrl,
        heroUrl = art?.heroUrl,
        logoUrl = art?.logoUrl,
        percent = total.percent,
        base = base,
        totalText = if (total.total == 0) "—" else total.total.toString(),
        earnedByTier = earnedByTier,
        pointsText = pointsText,
        completionText = completados.primary ?: "Platino obtenido".takeIf { earnedPlatinums.isNotEmpty() },
        datesText = datesText,
        rank = total.percent?.let(::rank),
        firstUnlockText = firstUnlockText,
        milestone = milestone,
        total = total,
        coverArtUrl = art?.portraitThumbUrl ?: art?.portraitUrl,
        lastPlayedText = game.lastPlayedAt?.takeIf { platform == Platform.STEAM || platform == Platform.XBOX }
            ?.let { formatDate(it, zone) },
        playtimeText = playtimeDurationText(game.playtimeMinutes),
        hardcore = if (platform == Platform.RETROACHIEVEMENTS && data.hasDetail) {
            Progress(tabs.sumOf { it.hardcoreEarned ?: 0 }, total.total)
        } else null,
        secondaryCompletionText = completados.secondary,
        subPlatform = game.subPlatform,
        completion = completados.primaryCompletion,
        secondaryCompletion = completados.secondaryCompletion,
    )
    val unearnedHiddenKeys = achievements.filter { it.hidden && !isEarned(it) }.map { it.key }
    val allHiddenRevealed = unearnedHiddenKeys.isNotEmpty() && unearnedHiddenKeys.all { it in options.revealed }

    val totalEarnedAll = earned.size
    val totalAchievementsAll = achievements.size
    val datedCount = knownTimes.size
    val undatedCount = (totalEarnedAll - datedCount).coerceAtLeast(0)
    val activeSpan = if (firstUnlockAt != null && lastUnlockAt != null && lastUnlockAt > firstUnlockAt) {
        lastUnlockAt - firstUnlockAt
    } else {
        null
    }
    val paceText = paceText(datedCount, activeSpan)
    val rarityBreakdown = Rarity.entries.mapNotNull { r ->
        val matching = achievements.filter { it.globalRarityPercent != null && rarity(it.globalRarityPercent!!) == r }
        if (matching.isEmpty()) null else RarityCount(r, matching.count(::isEarned), matching.size)
    }
    val unknownRarity = achievements.filter { it.globalRarityPercent == null }
    val tierBreakdown = listOf(Tier.PLATINUM, Tier.GOLD, Tier.SILVER, Tier.BRONZE).mapNotNull { tier ->
        val matching = achievements.filter { it.tier == tier }
        if (matching.isEmpty()) null else TierCount(tier, matching.count(::isEarned), matching.size)
    }
    val spansMultipleYears = firstUnlockAt != null && lastUnlockAt != null &&
        firstUnlockAt.toLocalDateTime(zone).year != lastUnlockAt.toLocalDateTime(zone).year
    val chartStartLabel = firstUnlockAt?.let { formatAxisDate(it, zone, spansMultipleYears) }
    val chartEndLabel = if (knownTimes.size >= 2) lastUnlockAt?.let { formatAxisDate(it, zone, spansMultipleYears) } else null
    val chartMidLabel = if (knownTimes.size >= 3 && firstUnlockAt != null && lastUnlockAt != null) {
        val midMs = firstUnlockAt.toEpochMilliseconds() + (lastUnlockAt.toEpochMilliseconds() - firstUnlockAt.toEpochMilliseconds()) / 2
        formatAxisDate(Instant.fromEpochMilliseconds(midMs), zone, spansMultipleYears)
    } else {
        null
    }
    val metrics = GameMetricsSummary(
        totalEarned = totalEarnedAll,
        totalAchievements = totalAchievementsAll,
        datedUnlocks = datedCount,
        undatedUnlocks = undatedCount,
        lastUnlockText = lastUnlockAt?.let { formatDate(it, zone) },
        activeSpanText = activeSpan?.let(::formatDurationEs),
        paceText = paceText,
        rarityBreakdown = rarityBreakdown,
        unknownRarityEarned = unknownRarity.count(::isEarned),
        unknownRarityTotal = unknownRarity.size,
        tierBreakdown = tierBreakdown,
        chartStartLabel = chartStartLabel,
        chartMidLabel = chartMidLabel,
        chartEndLabel = chartEndLabel,
        chartMaxY = totalAchievementsAll.coerceAtLeast(datedCount).coerceAtLeast(1),
    )

    return DetailUi(
        header = header,
        hasDetail = data.hasDetail,
        tabs = tabs,
        selectedTab = selectedTab,
        sort = options.sort,
        hideEarned = options.hideEarned,
        rows = rows,
        rarestEarned = rarestEarned,
        chart = chart,
        unearnedHiddenKeys = unearnedHiddenKeys,
        allHiddenRevealed = allHiddenRevealed,
        metrics = metrics,
        catalog = combineCatalogInfo(data.nativeMetadata, data.igdbMetadata),
        recentUnlocks = achievements.mapNotNull { a -> knownTime(unlocks[a.key])?.let { a to it } }
            .sortedWith(compareByDescending<Pair<Achievement, Instant>> { it.second }.thenBy { it.first.displayOrder })
            .take(3).map { row(it.first) },
        pendingPreview = achievements.filterNot(::isEarned)
            .sortedWith(compareBy<Achievement> { it.hidden }.thenBy { it.displayOrder }).take(3).map(::row),
    )
}
