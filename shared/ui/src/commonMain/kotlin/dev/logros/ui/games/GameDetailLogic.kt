package dev.logros.ui.games

import dev.logros.core.art.GameArt
import dev.logros.core.metrics.Progress
import dev.logros.core.metrics.Rank
import dev.logros.core.metrics.rank
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.Tier
import dev.logros.core.model.UNKNOWN_UNLOCK_TIME
import dev.logros.core.model.Unlock
import dev.logros.data.repo.GameDetailData
import kotlinx.datetime.TimeZone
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

/** Chip de pestaña, p. ej. "Juego base 41/41". */
data class DetailTab(val groupId: String, val title: String, val progress: Progress)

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
)

/** Hito de completado para la hoja Detalles (Platino, Masterizado, Completado o 100%). */
data class DetailMilestone(val label: String, val dateText: String)

data class DetailHeader(
    val title: String,
    val platform: Platform,
    val subtitle: String,
    val coverUrl: String?,
    val heroUrl: String?,
    val logoUrl: String?,
    /** Porcentaje del grupo base; null sin total. */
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
        )
    }

    val byGroup = achievements.groupBy { it.groupId }
    val tabs = if (!data.hasDetail) emptyList() else data.groups.map { g ->
        val list = byGroup[g.groupId].orEmpty()
        DetailTab(g.groupId, if (g.isBase) BASE_TAB_TITLE else g.name, Progress(list.count(::isEarned), list.size))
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

    // Encabezado: todo sale del grupo base.
    val baseGroup = data.groups.firstOrNull { it.isBase }
    val baseList = baseGroup?.let { byGroup[it.groupId].orEmpty() }.orEmpty()
    val baseEarned = baseList.filter(::isEarned)
    val base = if (data.hasDetail) Progress(baseEarned.size, baseList.size) else data.summary ?: Progress(0, 0)
    val earnedByTier = baseEarned.mapNotNull { it.tier }.groupingBy { it }.eachCount()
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
    val earnedPlatinums = achievements.filter { it.tier == Tier.PLATINUM && isEarned(it) }
    val platinumAt = earnedPlatinums
        .mapNotNull { knownTime(unlocks[it.key]) }
        .minOrNull()
    val milestone = when {
        data.raAward != null -> when (data.raAward!!.kind) {
            RaAwardKind.MASTERED -> DetailMilestone("Masterizado", formatDate(data.raAward!!.at, zone))
            RaAwardKind.COMPLETED -> DetailMilestone("Completado", formatDate(data.raAward!!.at, zone))
            else -> null
        }
        earnedPlatinums.isNotEmpty() -> DetailMilestone("Platino", formatDate(platinumAt ?: UNKNOWN_UNLOCK_TIME, zone))
        base.total > 0 && base.earned == base.total ->
            DetailMilestone("100%", formatDate(lastBaseUnlockAt ?: UNKNOWN_UNLOCK_TIME, zone))
        else -> null
    }
    val comp = completion(base, platinumAt, data.raAward, firstUnlockAt, lastBaseUnlockAt)
    val datesText = firstUnlockAt?.let { first ->
        val firstTerm = (if (platform == Platform.PSN) "Primer trofeo " else "Primer logro ") + formatDate(first, zone)
        if (comp == null) {
            firstTerm
        } else {
            val label = when (comp.kind) {
                CompletionKind.PLATINUM -> "Platino"
                CompletionKind.FULL -> "100%"
                CompletionKind.RA_COMPLETED -> "Completado"
                CompletionKind.RA_MASTERED -> "Masterizado"
            }
            "$firstTerm · $label ${formatDate(comp.doneAt, zone)}"
        }
    }

    val header = DetailHeader(
        title = game.title,
        platform = platform,
        subtitle = listOfNotNull(game.subPlatform, data.accountName).joinToString(" · "),
        coverUrl = game.coverUrl,
        heroUrl = art?.heroUrl,
        logoUrl = art?.logoUrl,
        percent = base.percent,
        base = base,
        totalText = if (base.total == 0) "—" else base.total.toString(),
        earnedByTier = earnedByTier,
        pointsText = pointsText,
        completionText = comp?.let(::completionText),
        datesText = datesText,
        rank = base.percent?.let(::rank),
        firstUnlockText = firstUnlockText,
        milestone = milestone,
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
    )
}
