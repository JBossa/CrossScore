package dev.logros.ui.stats

import dev.logros.core.metrics.CumulativeUnlockPoint
import dev.logros.core.metrics.DayPeriod
import dev.logros.core.metrics.HourlyActivityPoint
import dev.logros.core.model.Account
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.BASE_GROUP_ID
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.Tier
import dev.logros.core.model.Unlock
import dev.logros.core.rust.testing.openTestCore
import dev.logros.data.repo.AchievementRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class StatsViewModelTest {
    private val now = Instant.parse("2026-03-10T12:00:00Z")
    private val t1 = Instant.parse("2026-01-10T12:00:00Z")
    private val t2 = Instant.parse("2026-02-15T12:00:00Z")

    private val fixedClock = object : Clock {
        override fun now(): Instant = now
    }

    private suspend fun <T> StateFlow<T>.await(cond: (T) -> Boolean): T =
        withContext(Dispatchers.Default.limitedParallelism(1)) { withTimeout(10_000) { first(cond) } }

    private suspend fun seedThreePlatforms(repo: AchievementRepository) {
        repo.upsertAccount(Account(Platform.PSN, "p", "psn-user", null, emptyMap()))
        repo.upsertAccount(Account(Platform.STEAM, "s", "steam-user", null, emptyMap()))
        repo.upsertAccount(Account(Platform.RETROACHIEVEMENTS, "r", "ra-user", null, emptyMap()))

        val psnGame = GameKey(Platform.PSN, "psn-1")
        val psnA1 = Achievement(AchievementKey(psnGame, "t1"), BASE_GROUP_ID, "Platino", "d", "https://img.test/plat.png", Tier.PLATINUM, null, 2.5, false, 1)
        val psnA2 = Achievement(AchievementKey(psnGame, "t2"), BASE_GROUP_ID, "Oro", "d", "https://img.test/oro.png", Tier.GOLD, null, 15.0, false, 2)
        repo.saveGameDetail(
            Game(psnGame, "Astro", "https://img.test/astro.png", null, "PS5", null, null),
            listOf(AchievementGroup(psnGame, BASE_GROUP_ID, "Base", true)),
            listOf(psnA1, psnA2),
            listOf(Unlock(psnA1.key, t2, null), Unlock(psnA2.key, t1, null)),
            t2,
            t2,
        )

        val steamGame = GameKey(Platform.STEAM, "steam-1")
        val steamA1 = Achievement(AchievementKey(steamGame, "a1"), BASE_GROUP_ID, "Primero", "d", null, null, null, 35.0, false, 1)
        val steamA2 = Achievement(AchievementKey(steamGame, "a2"), BASE_GROUP_ID, "Segundo", "d", null, null, null, 60.0, false, 2)
        repo.saveGameDetail(
            Game(steamGame, "Hades", null, null, null, null, null),
            listOf(AchievementGroup(steamGame, BASE_GROUP_ID, "Base", true)),
            listOf(steamA1, steamA2),
            listOf(Unlock(steamA1.key, t1 + 2.hours, null)),
            t2,
            t1 + 2.hours,
        )

        val raGame = GameKey(Platform.RETROACHIEVEMENTS, "ra-1")
        val raA1 = Achievement(AchievementKey(raGame, "r1"), BASE_GROUP_ID, "Maestro", "d", null, null, 50, 8.0, false, 1)
        repo.saveGameSummary(Game(raGame, "Metroid", null, null, "SNES", null, null), RaGameAward(RaAwardKind.MASTERED, t2), t2)
        repo.saveGameDetail(
            Game(raGame, "Metroid", null, null, "SNES", null, null),
            listOf(AchievementGroup(raGame, BASE_GROUP_ID, "Base", true)),
            listOf(raA1),
            listOf(Unlock(raA1.key, t2, t2)),
            t2,
            t2,
        )
    }

    @Test
    fun initialReportAggregatesAllPlatforms() = openTestCore().use { core ->
        runTest {
            val repo = core.achievements
            seedThreePlatforms(repo)
            val vm = StatsViewModel(repo, backgroundScope, fixedClock, TimeZone.UTC)

            assertEquals(
                listOf(Platform.PSN, Platform.STEAM, Platform.RETROACHIEVEMENTS),
                vm.availablePlatforms.await { it.size == 3 },
            )
            val report = vm.report.await { it != null && it.highlights.totalGames == 3 }!!
            assertNull(report.filter)
            assertEquals(4, report.highlights.totalUnlocks)
            assertEquals(2, report.highlights.completedGames)
            assertEquals(50L, report.platformBreakdown.raHardcorePoints)
            assertEquals(390L, report.platformBreakdown.psnPoints)
            assertNotNull(report.psnLevelTimeline)
            assertEquals("https://img.test/plat.png", report.highlights.rarestUnlocks.first().iconUrl)
            assertEquals("https://img.test/astro.png", report.highlights.slowestCompletion?.coverUrl)
            assertEquals(
                listOf(
                    CumulativeUnlockPoint(t1, 1),
                    CumulativeUnlockPoint(t1 + 2.hours, 2),
                    CumulativeUnlockPoint(t2, 4),
                ),
                report.cumulativeTimeline,
            )
            assertEquals(HourlyActivityPoint(12, 3), report.timeOfDay.peakHour)
            assertEquals(DayPeriod.AFTERNOON, report.timeOfDay.peakPeriod?.key)
        }
    }

    @Test
    fun setPlatformFiltersToPsnAndPopulatesPsnTimeline() = openTestCore().use { core ->
        runTest {
            val repo = core.achievements
            seedThreePlatforms(repo)
            val vm = StatsViewModel(repo, backgroundScope, fixedClock, TimeZone.UTC)
            vm.availablePlatforms.await { it.size == 3 }

            vm.setPlatform(Platform.PSN)
            assertEquals(Platform.PSN, vm.selectedPlatform.value)
            val psnReport = vm.report.await { it?.filter == Platform.PSN }!!
            assertEquals(1, psnReport.highlights.totalGames)
            assertEquals(2, psnReport.highlights.totalUnlocks)
            assertEquals(listOf("PS5"), psnReport.gamesByCategory.map { it.key })
            val timeline = assertNotNull(psnReport.psnLevelTimeline)
            assertEquals(7, timeline.currentFromAll.level)
            assertEquals(0L, psnReport.platformBreakdown.raHardcorePoints)
        }
    }

    @Test
    fun unlinkingFilteredPlatformResetsFilterToAll() = openTestCore().use { core ->
        runTest {
            val repo = core.achievements
            seedThreePlatforms(repo)
            val vm = StatsViewModel(repo, backgroundScope, fixedClock, TimeZone.UTC)
            vm.availablePlatforms.await { it.size == 3 }

            vm.setPlatform(Platform.PSN)
            vm.report.await { it?.filter == Platform.PSN }

            repo.clearPlatform(Platform.PSN)

            assertNull(vm.selectedPlatform.await { it == null })
            assertEquals(listOf(Platform.STEAM, Platform.RETROACHIEVEMENTS), vm.availablePlatforms.await { it.size == 2 })
            val allReport = vm.report.await { it != null && it.filter == null && it.highlights.totalGames == 2 }!!
            assertEquals(2, allReport.highlights.totalUnlocks)
            assertNull(allReport.psnLevelTimeline)
        }
    }

    @Test
    fun timeOfDayUsesLocalTimeZone() = openTestCore().use { core ->
        runTest {
            val repo = core.achievements
            val bogota = TimeZone.of("America/Bogota")
            val steamGame = GameKey(Platform.STEAM, "steam-tz")
            val ach = Achievement(AchievementKey(steamGame, "a1"), BASE_GROUP_ID, "Nocturno", "d", null, null, null, 20.0, false, 1)
            val atUtc = Instant.parse("2026-01-01T02:00:00Z") // 21:00 en America/Bogota
            repo.upsertAccount(Account(Platform.STEAM, "s", "steam-user", null, emptyMap()))
            repo.saveGameDetail(
                Game(steamGame, "Juego", null, null, null, null, null),
                listOf(AchievementGroup(steamGame, BASE_GROUP_ID, "Base", true)),
                listOf(ach),
                listOf(Unlock(ach.key, atUtc, null)),
                atUtc,
                atUtc,
            )
            val vm = StatsViewModel(repo, backgroundScope, fixedClock, bogota)
            val report = vm.report.await { it != null && it.highlights.totalUnlocks == 1 }!!
            assertEquals(listOf(CumulativeUnlockPoint(atUtc, 1)), report.cumulativeTimeline)
            assertEquals(HourlyActivityPoint(21, 1), report.timeOfDay.peakHour)
            assertEquals(DayPeriod.NIGHT, report.timeOfDay.peakPeriod?.key)
        }
    }
}
