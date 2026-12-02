package dev.logros.core.metrics

import dev.logros.core.model.AchievementKey
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.Tier
import dev.logros.core.model.UNKNOWN_UNLOCK_TIME
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration
import kotlin.time.Instant

/** Entrada mínima por juego para calcular estadísticas (se mapea trivialmente desde GameListEntry). */
data class StatGameInput(
    val key: GameKey,
    val title: String,
    val subPlatform: String?,
    val base: Progress,
    val dlc: Progress,
    val platinumAt: Instant?,
    val firstUnlockAt: Instant?,
    val lastBaseUnlockAt: Instant?,
    val raAward: RaGameAward?,
    val coverUrl: String? = null,
)

/** Entrada mínima por desbloqueo (se mapea trivialmente desde UnlockStatRow). */
data class StatUnlockInput(
    val key: AchievementKey,
    val gameTitle: String,
    val achievementName: String,
    val tier: Tier?,
    val points: Int?,
    val globalRarityPercent: Double?,
    val unlockedAt: Instant,
    val hardcoreAt: Instant?,
    val iconUrl: String? = null,
)

data class YearMonth(val year: Int, val month: Int) : Comparable<YearMonth> {
    init {
        require(month in 1..12) { "Mes inválido: $month" }
    }

    fun next(): YearMonth = if (month == 12) YearMonth(year + 1, 1) else YearMonth(year, month + 1)

    override fun compareTo(other: YearMonth): Int =
        compareValuesBy(this, other, YearMonth::year, YearMonth::month)
}

data class DistributionSlice<K>(
    val key: K,
    val count: Int,
    /** En 0.0..1.0; 0.0 si el total es 0. */
    val fraction: Double,
)

enum class CompletionBucket {
    ZERO,        // 0 %
    LOW,         // (0, 25)
    MID_LOW,     // [25, 50)
    MID_HIGH,    // [50, 75)
    NEAR_FULL,   // [75, 100)
    COMPLETE,    // 100 %
}

data class RarityBreakdown(
    val slices: List<DistributionSlice<Rarity>>,
    val unknownCount: Int,
)

data class MonthlyActivityPoint(
    val month: YearMonth,
    val unlocks: Int,
    /** Juegos completados/platinados con fecha en ese mes (PSN: platinumAt; RA: COMPLETED/MASTERED; resto: base 100% con lastBaseUnlockAt). */
    val completions: Int,
)

data class CumulativePoint(
    val month: YearMonth,
    val totalUnlocks: Int,
)

data class PsnLevelMilestone(
    val level: Int,
    val at: Instant,
    val trophyKey: AchievementKey,
    val trophyName: String,
    val gameTitle: String,
)

data class PsnLevelTimeline(
    val milestones: List<PsnLevelMilestone>,
    val currentFromDated: PsnLevel,
    val currentFromAll: PsnLevel,
    val undatedTrophies: Int,
)

data class CompletionRecord(
    val game: GameKey,
    val title: String,
    val duration: Duration,
    val coverUrl: String? = null,
)

data class RareUnlockHighlight(
    val key: AchievementKey,
    val achievementName: String,
    val gameTitle: String,
    val rarityPercent: Double,
    val unlockedAt: Instant,
    val iconUrl: String? = null,
)

data class StatsHighlights(
    val totalGames: Int,
    val startedGames: Int,
    /** Juegos al 100 % completo (base + DLC; en RA según COMPLETED/MASTERED, nunca BEATEN_*). */
    val completedGames: Int,
    /** Juegos completados en base (platino, 100 % base o RA COMPLETED/MASTERED). */
    val platinumOrFullGames: Int,
    val raBeatenGames: Int,
    val totalUnlocks: Int,
    val datedUnlocks: Int,
    val undatedUnlocks: Int,
    val meanCompletion: Double?,
    val bestMonth: MonthlyActivityPoint?,
    val longestStreakDays: Int,
    val fastestCompletion: CompletionRecord?,
    val slowestCompletion: CompletionRecord?,
    val rarestUnlocks: List<RareUnlockHighlight>,
)

data class PlatformSpecificBreakdown(
    val psnTrophies: Map<Tier, Int>,
    val psnPoints: Long,
    val raHardcoreUnlocks: Int,
    val raSoftcoreOnlyUnlocks: Int,
    val raHardcorePoints: Long,
    val raSoftcorePoints: Long,
    val raAwards: Map<RaAwardKind, Int>,
    val xboxGamerscoreEarned: Long,
)

data class StatsReport(
    val filter: Platform?,
    val highlights: StatsHighlights,
    /** Si filter == null, claves = Platform.name; si filter != null, subPlatform (fallback "Otras"). */
    val gamesByCategory: List<DistributionSlice<String>>,
    val unlocksByPlatform: List<DistributionSlice<Platform>>,
    val rarity: RarityBreakdown,
    val completionBuckets: List<DistributionSlice<CompletionBucket>>,
    val ranks: List<DistributionSlice<Rank>>,
    val monthlyActivity: List<MonthlyActivityPoint>,
    val cumulativeProgression: List<CumulativePoint>,
    val psnLevelTimeline: PsnLevelTimeline?,
    val platformBreakdown: PlatformSpecificBreakdown,
)

private const val OTHER_CATEGORY = "Otras"
private const val RAREST_LIMIT = 5

/** Calcula el informe estadístico completo de forma pura y determinista. */
fun buildStatsReport(
    filter: Platform?,
    games: List<StatGameInput>,
    unlocks: List<StatUnlockInput>,
    now: Instant,
    zone: TimeZone,
): StatsReport {
    val filteredGames = if (filter == null) games else games.filter { it.key.platform == filter }
    val filteredUnlocks = if (filter == null) unlocks else unlocks.filter { it.key.game.platform == filter }

    val datedUnlocks = filteredUnlocks.filter { it.unlockedAt != UNKNOWN_UNLOCK_TIME }
    val undatedCount = filteredUnlocks.size - datedUnlocks.size

    val monthlyActivity = buildMonthlyActivity(filteredGames, datedUnlocks, now, zone)
    val cumulative = buildCumulativeProgression(monthlyActivity)
    val bestMonth = monthlyActivity.maxWithOrNull(
        compareBy<MonthlyActivityPoint> { it.unlocks }.thenBy { it.month },
    )
    val longestStreak = computeLongestStreakDays(datedUnlocks, zone)

    val completionRecords = filteredGames.mapNotNull { g ->
        val completedAt = completionInstant(g) ?: return@mapNotNull null
        val firstAt = g.firstUnlockAt?.takeIf { it != UNKNOWN_UNLOCK_TIME } ?: return@mapNotNull null
        if (completedAt < firstAt) return@mapNotNull null
        CompletionRecord(g.key, g.title, timeToCompletion(firstAt, completedAt), g.coverUrl)
    }
    val fastest = completionRecords.minWithOrNull(
        compareBy<CompletionRecord> { it.duration }.thenBy { it.title }.thenBy { it.game.externalId },
    )
    val slowest = completionRecords.minWithOrNull(
        compareByDescending<CompletionRecord> { it.duration }.thenBy { it.title }.thenBy { it.game.externalId },
    )

    val rarestUnlocks = filteredUnlocks
        .asSequence()
        .filter { it.globalRarityPercent != null }
        .sortedWith(
            compareBy<StatUnlockInput> { it.globalRarityPercent!! }
                .thenBy { it.unlockedAt }
                .thenBy { it.key.externalId },
        )
        .take(RAREST_LIMIT)
        .map { u ->
            RareUnlockHighlight(
                key = u.key,
                achievementName = u.achievementName,
                gameTitle = u.gameTitle,
                rarityPercent = u.globalRarityPercent!!,
                unlockedAt = u.unlockedAt,
                iconUrl = u.iconUrl,
            )
        }
        .toList()

    val highlights = StatsHighlights(
        totalGames = filteredGames.size,
        startedGames = filteredGames.count { it.base.earned > 0 || it.dlc.earned > 0 },
        completedGames = filteredGames.count { isFullyCompleted(it) },
        platinumOrFullGames = filteredGames.count { isCompleted(it.base, it.platinumAt != null, it.raAward?.kind) },
        raBeatenGames = filteredGames.count {
            it.raAward?.kind == RaAwardKind.BEATEN_SOFTCORE || it.raAward?.kind == RaAwardKind.BEATEN_HARDCORE
        },
        totalUnlocks = filteredUnlocks.size,
        datedUnlocks = datedUnlocks.size,
        undatedUnlocks = undatedCount,
        meanCompletion = meanCompletion(filteredGames.map { it.base }),
        bestMonth = bestMonth,
        longestStreakDays = longestStreak,
        fastestCompletion = fastest,
        slowestCompletion = slowest,
        rarestUnlocks = rarestUnlocks,
    )

    return StatsReport(
        filter = filter,
        highlights = highlights,
        gamesByCategory = buildGamesByCategory(filter, filteredGames),
        unlocksByPlatform = buildUnlocksByPlatform(filteredUnlocks),
        rarity = buildRarityBreakdown(filteredUnlocks),
        completionBuckets = buildCompletionBuckets(filteredGames),
        ranks = buildRanks(filteredGames),
        monthlyActivity = monthlyActivity,
        cumulativeProgression = cumulative,
        psnLevelTimeline = buildPsnLevelTimeline(filter, filteredUnlocks),
        platformBreakdown = buildPlatformBreakdown(filteredGames, filteredUnlocks),
    )
}

private fun isFullyCompleted(g: StatGameInput): Boolean {
    val award = g.raAward?.kind
    if (award != null) {
        return (award == RaAwardKind.COMPLETED || award == RaAwardKind.MASTERED) && g.dlc.earned == g.dlc.total
    }
    return g.base.total > 0 && g.base.earned == g.base.total && g.dlc.earned == g.dlc.total
}

private fun completionInstant(g: StatGameInput): Instant? {
    if (!isCompleted(g.base, g.platinumAt != null, g.raAward?.kind)) return null
    val at = when {
        g.raAward != null -> g.raAward.at.takeIf {
            g.raAward.kind == RaAwardKind.COMPLETED || g.raAward.kind == RaAwardKind.MASTERED
        }
        g.platinumAt != null -> g.platinumAt
        g.base.total > 0 && g.base.earned == g.base.total -> g.lastBaseUnlockAt
        else -> null
    }
    return at?.takeIf { it != UNKNOWN_UNLOCK_TIME }
}

private fun Instant.yearMonthIn(zone: TimeZone): YearMonth {
    val date = toLocalDateTime(zone).date
    return YearMonth(date.year, date.month.number)
}

private fun buildMonthlyActivity(
    games: List<StatGameInput>,
    datedUnlocks: List<StatUnlockInput>,
    now: Instant,
    zone: TimeZone,
): List<MonthlyActivityPoint> {
    if (datedUnlocks.isEmpty()) return emptyList()

    val unlocksByMonth = HashMap<YearMonth, Int>()
    var firstMonth: YearMonth? = null
    var lastMonth: YearMonth? = null
    for (u in datedUnlocks) {
        val ym = u.unlockedAt.yearMonthIn(zone)
        unlocksByMonth[ym] = (unlocksByMonth[ym] ?: 0) + 1
        if (firstMonth == null || ym < firstMonth) firstMonth = ym
        if (lastMonth == null || ym > lastMonth) lastMonth = ym
    }

    val completionsByMonth = HashMap<YearMonth, Int>()
    for (g in games) {
        val at = completionInstant(g) ?: continue
        val ym = at.yearMonthIn(zone)
        completionsByMonth[ym] = (completionsByMonth[ym] ?: 0) + 1
    }

    val start = firstMonth!!
    val end = maxOf(lastMonth!!, now.yearMonthIn(zone))
    val result = ArrayList<MonthlyActivityPoint>()
    var cursor = start
    while (cursor <= end) {
        result += MonthlyActivityPoint(
            month = cursor,
            unlocks = unlocksByMonth[cursor] ?: 0,
            completions = completionsByMonth[cursor] ?: 0,
        )
        cursor = cursor.next()
    }
    return result
}

private fun buildCumulativeProgression(monthly: List<MonthlyActivityPoint>): List<CumulativePoint> {
    if (monthly.isEmpty()) return emptyList()
    var running = 0
    return monthly.map { point ->
        running += point.unlocks
        CumulativePoint(point.month, running)
    }
}

private fun computeLongestStreakDays(datedUnlocks: List<StatUnlockInput>, zone: TimeZone): Int {
    if (datedUnlocks.isEmpty()) return 0
    val days = datedUnlocks.mapTo(HashSet()) { it.unlockedAt.toLocalDateTime(zone).date }.sorted()
    var longest = 1
    var current = 1
    for (i in 1 until days.size) {
        val prev: LocalDate = days[i - 1]
        val curr: LocalDate = days[i]
        if (prev.daysUntil(curr) == 1) {
            current++
            if (current > longest) longest = current
        } else {
            current = 1
        }
    }
    return longest
}

private fun buildGamesByCategory(filter: Platform?, games: List<StatGameInput>): List<DistributionSlice<String>> {
    if (games.isEmpty()) return emptyList()
    val total = games.size.toDouble()
    val counts = games.groupingBy { g ->
        if (filter == null) {
            g.key.platform.name
        } else {
            g.subPlatform?.trim()?.takeIf { it.isNotEmpty() } ?: OTHER_CATEGORY
        }
    }.eachCount()
    return counts.entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .map { (key, count) -> DistributionSlice(key, count, count / total) }
}

private fun buildUnlocksByPlatform(unlocks: List<StatUnlockInput>): List<DistributionSlice<Platform>> {
    if (unlocks.isEmpty()) return emptyList()
    val total = unlocks.size.toDouble()
    val counts = unlocks.groupingBy { it.key.game.platform }.eachCount()
    return counts.entries
        .sortedWith(compareByDescending<Map.Entry<Platform, Int>> { it.value }.thenBy { it.key.ordinal })
        .map { (platform, count) -> DistributionSlice(platform, count, count / total) }
}

private fun buildRarityBreakdown(unlocks: List<StatUnlockInput>): RarityBreakdown {
    var unknown = 0
    val counts = IntArray(Rarity.entries.size)
    var knownTotal = 0
    for (u in unlocks) {
        val pct = u.globalRarityPercent
        if (pct == null) {
            unknown++
        } else {
            counts[rarity(pct).ordinal]++
            knownTotal++
        }
    }
    val slices = if (knownTotal == 0) {
        emptyList()
    } else {
        val total = knownTotal.toDouble()
        Rarity.entries.map { r ->
            val c = counts[r.ordinal]
            DistributionSlice(r, c, c / total)
        }
    }
    return RarityBreakdown(slices = slices, unknownCount = unknown)
}

private fun completionBucket(percent: Double): CompletionBucket = when {
    percent <= 0.0 -> CompletionBucket.ZERO
    percent < 25.0 -> CompletionBucket.LOW
    percent < 50.0 -> CompletionBucket.MID_LOW
    percent < 75.0 -> CompletionBucket.MID_HIGH
    percent < 100.0 -> CompletionBucket.NEAR_FULL
    else -> CompletionBucket.COMPLETE
}

private fun buildCompletionBuckets(games: List<StatGameInput>): List<DistributionSlice<CompletionBucket>> {
    val eligible = games.filter { it.base.total > 0 }
    if (eligible.isEmpty()) return emptyList()
    val counts = IntArray(CompletionBucket.entries.size)
    for (g in eligible) {
        val pct = g.base.percent ?: continue
        counts[completionBucket(pct).ordinal]++
    }
    val total = eligible.size.toDouble()
    return CompletionBucket.entries.map { bucket ->
        val c = counts[bucket.ordinal]
        DistributionSlice(bucket, c, c / total)
    }
}

private fun buildRanks(games: List<StatGameInput>): List<DistributionSlice<Rank>> {
    val eligible = games.filter { it.base.total > 0 }
    if (eligible.isEmpty()) return emptyList()
    val counts = IntArray(Rank.entries.size)
    for (g in eligible) {
        val pct = g.base.percent ?: continue
        counts[rank(pct).ordinal]++
    }
    val total = eligible.size.toDouble()
    return Rank.entries.map { r ->
        val c = counts[r.ordinal]
        DistributionSlice(r, c, c / total)
    }
}

private fun buildPsnLevelTimeline(filter: Platform?, unlocks: List<StatUnlockInput>): PsnLevelTimeline? {
    if (filter != null && filter != Platform.PSN) return null
    val psn = unlocks.filter { it.key.game.platform == Platform.PSN && it.tier != null }
    if (psn.isEmpty()) return null

    var allPoints = 0L
    var datedPoints = 0L
    var undated = 0
    val byKey = HashMap<AchievementKey, StatUnlockInput>(psn.size)
    val historyInput = ArrayList<Triple<AchievementKey, Tier, Instant>>(psn.size)

    for (u in psn) {
        val tier = u.tier!!
        val pts = psnTrophyPoints(tier).toLong()
        allPoints += pts
        if (u.unlockedAt == UNKNOWN_UNLOCK_TIME) {
            undated++
        } else {
            datedPoints += pts
        }
        byKey[u.key] = u
        historyInput += Triple(u.key, tier, u.unlockedAt)
    }

    val milestones = psnLevelHistory(historyInput).map { up ->
        val u = byKey[up.trophy]
        PsnLevelMilestone(
            level = up.level,
            at = up.at,
            trophyKey = up.trophy,
            trophyName = u?.achievementName.orEmpty(),
            gameTitle = u?.gameTitle.orEmpty(),
        )
    }
    return PsnLevelTimeline(
        milestones = milestones,
        currentFromDated = psnLevel(datedPoints),
        currentFromAll = psnLevel(allPoints),
        undatedTrophies = undated,
    )
}

private fun buildPlatformBreakdown(
    games: List<StatGameInput>,
    unlocks: List<StatUnlockInput>,
): PlatformSpecificBreakdown {
    val psnCounts = LinkedHashMap<Tier, Int>()
    var psnPoints = 0L
    var raHardcoreUnlocks = 0
    var raSoftcoreOnlyUnlocks = 0
    var raHardcorePoints = 0L
    var raSoftcorePoints = 0L
    var xboxGamerscore = 0L

    for (u in unlocks) {
        when (u.key.game.platform) {
            Platform.PSN -> {
                val tier = u.tier ?: continue
                psnCounts[tier] = (psnCounts[tier] ?: 0) + 1
                psnPoints += psnTrophyPoints(tier).toLong()
            }
            Platform.RETROACHIEVEMENTS -> {
                val pts = (u.points ?: 0).toLong()
                if (u.hardcoreAt != null) {
                    raHardcoreUnlocks++
                    raHardcorePoints += pts
                } else {
                    raSoftcoreOnlyUnlocks++
                    raSoftcorePoints += pts
                }
            }
            Platform.XBOX -> {
                xboxGamerscore += (u.points ?: 0).toLong()
            }
            Platform.STEAM -> Unit
        }
    }

    val raAwards = games
        .asSequence()
        .filter { it.key.platform == Platform.RETROACHIEVEMENTS }
        .mapNotNull { it.raAward?.kind }
        .groupingBy { it }
        .eachCount()

    return PlatformSpecificBreakdown(
        psnTrophies = psnCounts,
        psnPoints = psnPoints,
        raHardcoreUnlocks = raHardcoreUnlocks,
        raSoftcoreOnlyUnlocks = raSoftcoreOnlyUnlocks,
        raHardcorePoints = raHardcorePoints,
        raSoftcorePoints = raSoftcorePoints,
        raAwards = raAwards,
        xboxGamerscoreEarned = xboxGamerscore,
    )
}
