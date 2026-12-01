package dev.logros.core.metrics

import dev.logros.core.model.AchievementKey
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.Tier
import dev.logros.core.model.UNKNOWN_UNLOCK_TIME
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class StatsTest {
    private val zone = TimeZone.UTC
    private val now = Instant.parse("2026-03-15T12:00:00Z")

    private fun game(
        id: String,
        platform: Platform = Platform.STEAM,
        title: String = "Game $id",
        subPlatform: String? = null,
        base: Progress = Progress(0, 10),
        dlc: Progress = Progress(0, 0),
        platinumAt: Instant? = null,
        firstUnlockAt: Instant? = null,
        lastBaseUnlockAt: Instant? = null,
        raAward: RaGameAward? = null,
    ) = StatGameInput(
        key = GameKey(platform, id),
        title = title,
        subPlatform = subPlatform,
        base = base,
        dlc = dlc,
        platinumAt = platinumAt,
        firstUnlockAt = firstUnlockAt,
        lastBaseUnlockAt = lastBaseUnlockAt,
        raAward = raAward,
    )

    private fun unlock(
        gameId: String,
        achId: String,
        platform: Platform = Platform.STEAM,
        gameTitle: String = "Game $gameId",
        achName: String = "Ach $achId",
        tier: Tier? = null,
        points: Int? = null,
        rarity: Double? = null,
        at: Instant = now,
        hardcoreAt: Instant? = null,
    ) = StatUnlockInput(
        key = AchievementKey(GameKey(platform, gameId), achId),
        gameTitle = gameTitle,
        achievementName = achName,
        tier = tier,
        points = points,
        globalRarityPercent = rarity,
        unlockedAt = at,
        hardcoreAt = hardcoreAt,
    )

    @Test
    fun emptyLibraryProducesEmptyListsAndNulls() {
        val r = buildStatsReport(null, emptyList(), emptyList(), now, zone)
        assertNull(r.filter)
        assertEquals(0, r.highlights.totalGames)
        assertEquals(0, r.highlights.startedGames)
        assertEquals(0, r.highlights.completedGames)
        assertEquals(0, r.highlights.platinumOrFullGames)
        assertEquals(0, r.highlights.raBeatenGames)
        assertEquals(0, r.highlights.totalUnlocks)
        assertEquals(0, r.highlights.datedUnlocks)
        assertEquals(0, r.highlights.undatedUnlocks)
        assertNull(r.highlights.meanCompletion)
        assertNull(r.highlights.bestMonth)
        assertEquals(0, r.highlights.longestStreakDays)
        assertNull(r.highlights.fastestCompletion)
        assertNull(r.highlights.slowestCompletion)
        assertEquals(emptyList(), r.highlights.rarestUnlocks)
        assertEquals(emptyList(), r.gamesByCategory)
        assertEquals(emptyList(), r.unlocksByPlatform)
        assertEquals(RarityBreakdown(emptyList(), 0), r.rarity)
        assertEquals(emptyList(), r.completionBuckets)
        assertEquals(emptyList(), r.ranks)
        assertEquals(emptyList(), r.monthlyActivity)
        assertEquals(emptyList(), r.cumulativeProgression)
        assertNull(r.psnLevelTimeline)
    }

    @Test
    fun rarityBreakdownSeparatesFiveTiersAndCountsUnknownWithoutInflatingCommon() {
        val unlocks = listOf(
            unlock("1", "u1", rarity = 1.2),
            unlock("1", "u2", rarity = 4.99),
            unlock("1", "vr", rarity = 5.0),
            unlock("1", "r", rarity = 15.0),
            unlock("1", "unc", rarity = 49.9),
            unlock("1", "com", rarity = 50.0),
            unlock("1", "unk1", rarity = null),
            unlock("1", "unk2", rarity = null),
        )
        val report = buildStatsReport(null, emptyList(), unlocks, now, zone)
        assertEquals(2, report.rarity.unknownCount)
        assertEquals(Rarity.entries, report.rarity.slices.map { it.key })
        val byRarity = report.rarity.slices.associate { it.key to it.count }
        assertEquals(
            mapOf(
                Rarity.ULTRA_RARE to 2,
                Rarity.VERY_RARE to 1,
                Rarity.RARE to 1,
                Rarity.UNCOMMON to 1,
                Rarity.COMMON to 1,
            ),
            byRarity,
        )
        assertEquals(1.0, report.rarity.slices.sumOf { it.fraction }, 1e-9)
        assertEquals(listOf("u1", "u2", "vr", "r", "unc"), report.highlights.rarestUnlocks.map { it.key.externalId })
    }

    @Test
    fun completionBucketsAndRanksExcludeZeroTotalGamesAndHandleBoundaries() {
        val games = listOf(
            game("no-ach", base = Progress(0, 0)),
            game("zero", base = Progress(0, 100)),
            game("low", base = Progress(1, 100)),
            game("midlow", base = Progress(25, 100)),
            game("midhigh", base = Progress(50, 100)),
            game("nearfull", base = Progress(75, 100)),
            game("complete", base = Progress(100, 100)),
        )
        val report = buildStatsReport(null, games, emptyList(), now, zone)

        val buckets = report.completionBuckets.associate { it.key to it.count }
        assertEquals(
            mapOf(
                CompletionBucket.ZERO to 1,
                CompletionBucket.LOW to 1,
                CompletionBucket.MID_LOW to 1,
                CompletionBucket.MID_HIGH to 1,
                CompletionBucket.NEAR_FULL to 1,
                CompletionBucket.COMPLETE to 1,
            ),
            buckets,
        )
        assertEquals(1.0, report.completionBuckets.sumOf { it.fraction }, 1e-9)

        val ranks = report.ranks.associate { it.key to it.count }
        assertEquals(
            mapOf(
                Rank.S to 1, // 100
                Rank.A to 0,
                Rank.B to 1, // 75
                Rank.C to 1, // 50
                Rank.D to 1, // 25
                Rank.E to 1, // 1
                Rank.F to 1, // 0
            ),
            ranks,
        )
        assertEquals(1.0, report.ranks.sumOf { it.fraction }, 1e-9)
    }

    @Test
    fun monthlyActivityFillsEmptyMonthsAcrossYearBoundaryIgnoresUnknownAndMatchesCumulative() {
        val dec = Instant.parse("2025-12-10T10:00:00Z")
        val feb1 = Instant.parse("2026-02-05T10:00:00Z")
        val feb2 = Instant.parse("2026-02-20T10:00:00Z")

        val games = listOf(
            game("1", Platform.PSN, base = Progress(10, 10), platinumAt = feb2, firstUnlockAt = dec),
            game("2", Platform.RETROACHIEVEMENTS, base = Progress(5, 10), raAward = RaGameAward(RaAwardKind.BEATEN_HARDCORE, feb1)),
        )
        val unlocks = listOf(
            unlock("1", "a", Platform.PSN, at = dec),
            unlock("1", "b", Platform.PSN, at = feb1),
            unlock("1", "c", Platform.PSN, at = feb2),
            unlock("1", "undated", Platform.PSN, at = UNKNOWN_UNLOCK_TIME),
        )
        val report = buildStatsReport(null, games, unlocks, now = Instant.parse("2026-03-10T00:00:00Z"), zone = zone)

        assertEquals(
            listOf(
                MonthlyActivityPoint(YearMonth(2025, 12), unlocks = 1, completions = 0),
                MonthlyActivityPoint(YearMonth(2026, 1), unlocks = 0, completions = 0),
                MonthlyActivityPoint(YearMonth(2026, 2), unlocks = 2, completions = 1),
                MonthlyActivityPoint(YearMonth(2026, 3), unlocks = 0, completions = 0),
            ),
            report.monthlyActivity,
        )
        assertEquals(
            listOf(
                CumulativePoint(YearMonth(2025, 12), 1),
                CumulativePoint(YearMonth(2026, 1), 1),
                CumulativePoint(YearMonth(2026, 2), 3),
                CumulativePoint(YearMonth(2026, 3), 3),
            ),
            report.cumulativeProgression,
        )
        assertEquals(report.highlights.datedUnlocks, report.cumulativeProgression.last().totalUnlocks)
        assertEquals(4, report.highlights.totalUnlocks)
        assertEquals(3, report.highlights.datedUnlocks)
        assertEquals(1, report.highlights.undatedUnlocks)
        assertEquals(YearMonth(2026, 2), report.highlights.bestMonth?.month)
    }

    @Test
    fun longestStreakDeduplicatesSameDayCrossesYearAndHandlesGaps() {
        val unlocks = listOf(
            // Racha de 3 días cruzando año (con varios logros el mismo día)
            unlock("1", "1", at = Instant.parse("2025-12-30T08:00:00Z")),
            unlock("1", "2", at = Instant.parse("2025-12-30T22:00:00Z")),
            unlock("1", "3", at = Instant.parse("2025-12-31T12:00:00Z")),
            unlock("1", "4", at = Instant.parse("2026-01-01T00:01:00Z")),
            // Hueco de 2 días (01-02 vacío) -> nueva racha de 2 días
            unlock("1", "5", at = Instant.parse("2026-01-03T10:00:00Z")),
            unlock("1", "6", at = Instant.parse("2026-01-04T10:00:00Z")),
            // Sin fecha: ignorado
            unlock("1", "7", at = UNKNOWN_UNLOCK_TIME),
        )
        val report = buildStatsReport(null, emptyList(), unlocks, now, zone)
        assertEquals(3, report.highlights.longestStreakDays)
    }

    @Test
    fun fastestAndSlowestCompletionIgnoreIncompleteUnknownAndInvertedDates() {
        val t0 = Instant.parse("2026-01-01T00:00:00Z")
        val games = listOf(
            game("fast", title = "Fast", base = Progress(10, 10), firstUnlockAt = t0, lastBaseUnlockAt = t0 + 3.hours),
            game("slow", title = "Slow", platform = Platform.PSN, base = Progress(10, 10), firstUnlockAt = t0, platinumAt = t0 + 10.days),
            game("incomplete", title = "Inc", base = Progress(5, 10), firstUnlockAt = t0, lastBaseUnlockAt = t0 + 1.hours),
            game("unknown", title = "Unk", base = Progress(10, 10), firstUnlockAt = UNKNOWN_UNLOCK_TIME, lastBaseUnlockAt = t0 + 1.hours),
            game("inverted", title = "Inv", base = Progress(10, 10), firstUnlockAt = t0 + 5.hours, lastBaseUnlockAt = t0 + 1.hours),
            game("beaten", title = "Beaten", platform = Platform.RETROACHIEVEMENTS, base = Progress(8, 10), firstUnlockAt = t0, raAward = RaGameAward(RaAwardKind.BEATEN_HARDCORE, t0 + 2.hours)),
        )
        val report = buildStatsReport(null, games, emptyList(), now, zone)
        assertEquals(CompletionRecord(GameKey(Platform.STEAM, "fast"), "Fast", 3.hours), report.highlights.fastestCompletion)
        assertEquals(CompletionRecord(GameKey(Platform.PSN, "slow"), "Slow", 10.days), report.highlights.slowestCompletion)
    }

    @Test
    fun psnLevelTimelineMatchesPsnLevelHistoryAndTracksUndated() {
        val t1 = Instant.parse("2026-01-01T10:00:00Z")
        val t2 = Instant.parse("2026-01-02T10:00:00Z")
        val unlocks = listOf(
            unlock("g1", "p1", Platform.PSN, gameTitle = "Astro", achName = "Platino 1", tier = Tier.PLATINUM, at = t1),
            unlock("g1", "p2", Platform.PSN, gameTitle = "Astro", achName = "Platino 2", tier = Tier.PLATINUM, at = t2),
            unlock("g2", "p3", Platform.PSN, gameTitle = "Viejo", achName = "Sin fecha", tier = Tier.PLATINUM, at = UNKNOWN_UNLOCK_TIME),
        )
        val report = buildStatsReport(Platform.PSN, emptyList(), unlocks, now, zone)
        val timeline = assertNotNull(report.psnLevelTimeline)

        val expectedHistory = psnLevelHistory(unlocks.map { Triple(it.key, it.tier!!, it.unlockedAt) })
        assertEquals(expectedHistory.map { it.level }, timeline.milestones.map { it.level })
        assertEquals("Platino 1", timeline.milestones.first().trophyName)
        assertEquals("Astro", timeline.milestones.first().gameTitle)
        assertEquals(1, timeline.undatedTrophies)
        assertEquals(psnLevel(600L), timeline.currentFromDated)
        assertEquals(psnLevel(900L), timeline.currentFromAll)
        assertTrue(timeline.currentFromAll.level > timeline.currentFromDated.level)

        // Al filtrar por Steam, psnLevelTimeline es null.
        assertNull(buildStatsReport(Platform.STEAM, emptyList(), unlocks, now, zone).psnLevelTimeline)
    }

    @Test
    fun platformSpecificBreakdownCountsPsnRaHardcoreSoftcoreAwardsAndXboxGamerscore() {
        val games = listOf(
            game("r1", Platform.RETROACHIEVEMENTS, base = Progress(10, 10), raAward = RaGameAward(RaAwardKind.MASTERED, now)),
            game("r2", Platform.RETROACHIEVEMENTS, base = Progress(10, 10), raAward = RaGameAward(RaAwardKind.COMPLETED, now)),
            game("r3", Platform.RETROACHIEVEMENTS, base = Progress(6, 10), raAward = RaGameAward(RaAwardKind.BEATEN_HARDCORE, now)),
            game("r4", Platform.RETROACHIEVEMENTS, base = Progress(5, 10), raAward = RaGameAward(RaAwardKind.BEATEN_SOFTCORE, now)),
        )
        val unlocks = listOf(
            unlock("p1", "1", Platform.PSN, tier = Tier.PLATINUM),
            unlock("p1", "2", Platform.PSN, tier = Tier.GOLD),
            unlock("p1", "3", Platform.PSN, tier = Tier.BRONZE),
            unlock("r1", "1", Platform.RETROACHIEVEMENTS, points = 25, hardcoreAt = now),
            unlock("r1", "2", Platform.RETROACHIEVEMENTS, points = 10, hardcoreAt = now),
            unlock("r2", "1", Platform.RETROACHIEVEMENTS, points = 15, hardcoreAt = null),
            unlock("x1", "1", Platform.XBOX, points = 50),
            unlock("x1", "2", Platform.XBOX, points = 100),
        )
        val report = buildStatsReport(null, games, unlocks, now, zone)
        val b = report.platformBreakdown

        assertEquals(mapOf(Tier.PLATINUM to 1, Tier.GOLD to 1, Tier.BRONZE to 1), b.psnTrophies)
        assertEquals(300L + 90L + 15L, b.psnPoints)
        assertEquals(2, b.raHardcoreUnlocks)
        assertEquals(1, b.raSoftcoreOnlyUnlocks)
        assertEquals(35L, b.raHardcorePoints)
        assertEquals(15L, b.raSoftcorePoints)
        assertEquals(
            mapOf(
                RaAwardKind.MASTERED to 1,
                RaAwardKind.COMPLETED to 1,
                RaAwardKind.BEATEN_HARDCORE to 1,
                RaAwardKind.BEATEN_SOFTCORE to 1,
            ),
            b.raAwards,
        )
        assertEquals(150L, b.xboxGamerscoreEarned)
        assertEquals(2, report.highlights.completedGames)
        assertEquals(2, report.highlights.platinumOrFullGames)
        assertEquals(2, report.highlights.raBeatenGames)
    }

    @Test
    fun gamesByCategoryGroupsByPlatformWhenUnfilteredAndBySubPlatformWhenFiltered() {
        val games = listOf(
            game("p1", Platform.PSN, subPlatform = "PS5"),
            game("p2", Platform.PSN, subPlatform = "PS5"),
            game("p3", Platform.PSN, subPlatform = "PS4"),
            game("p4", Platform.PSN, subPlatform = null),
            game("s1", Platform.STEAM, subPlatform = null),
        )

        val all = buildStatsReport(null, games, emptyList(), now, zone)
        assertEquals(
            listOf(
                DistributionSlice("PSN", 4, 0.8),
                DistributionSlice("STEAM", 1, 0.2),
            ),
            all.gamesByCategory,
        )

        val psn = buildStatsReport(Platform.PSN, games, emptyList(), now, zone)
        assertEquals(
            listOf(
                DistributionSlice("PS5", 2, 0.5),
                DistributionSlice("Otras", 1, 0.25),
                DistributionSlice("PS4", 1, 0.25),
            ),
            psn.gamesByCategory,
        )
    }
}
