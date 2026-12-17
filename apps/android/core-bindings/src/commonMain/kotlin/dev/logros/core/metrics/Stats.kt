package dev.logros.core.metrics

import dev.logros.core.ffi.buildStatsReport as ffiBuildStatsReport
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.Tier
import dev.logros.core.rust.toDomain
import dev.logros.core.rust.toFfi
import kotlinx.datetime.TimeZone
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
    /** Premios de los subsets de RA: solo cuentan en el desglose de premios, como en la web de RA. */
    val subsetRaAwards: List<RaGameAward> = emptyList(),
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

data class CumulativeUnlockPoint(
    val at: Instant,
    val totalUnlocks: Int,
)

enum class DayPeriod {
    EARLY_MORNING, // 00:00 – 05:59
    MORNING,       // 06:00 – 11:59
    AFTERNOON,     // 12:00 – 17:59
    NIGHT,         // 18:00 – 23:59
}

data class HourlyActivityPoint(
    val hour: Int,
    val unlocks: Int,
)

data class TimeOfDayActivity(
    val hours: List<HourlyActivityPoint> = emptyList(),
    val periods: List<DistributionSlice<DayPeriod>> = emptyList(),
    val peakHour: HourlyActivityPoint? = null,
    val peakPeriod: DistributionSlice<DayPeriod>? = null,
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
    val cumulativeTimeline: List<CumulativeUnlockPoint> = emptyList(),
    val timeOfDay: TimeOfDayActivity = TimeOfDayActivity(),
)

/** Calcula el informe estadístico completo delegando en el core en Rust. */
fun buildStatsReport(
    filter: Platform?,
    games: List<StatGameInput>,
    unlocks: List<StatUnlockInput>,
    now: Instant,
    zone: TimeZone,
): StatsReport = ffiBuildStatsReport(
    filter = filter?.toFfi(),
    games = games.map { it.toFfi() },
    unlocks = unlocks.map { it.toFfi() },
    nowMs = now.toEpochMilliseconds(),
    zoneId = zone.id,
).toDomain()
