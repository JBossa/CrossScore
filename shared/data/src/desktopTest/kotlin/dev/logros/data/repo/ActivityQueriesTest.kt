package dev.logros.data.repo

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.BASE_GROUP_ID
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.core.model.UNKNOWN_UNLOCK_TIME
import dev.logros.core.model.Unlock
import dev.logros.data.db.LogrosDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class ActivityQueriesTest {
    private fun newRepo(): SqlAchievementRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        LogrosDatabase.Schema.create(driver)
        return SqlAchievementRepository(LogrosDatabase(driver))
    }

    private val t1 = Instant.fromEpochMilliseconds(1_000_000)
    private val t2 = Instant.fromEpochMilliseconds(2_000_000)
    private val t3 = Instant.fromEpochMilliseconds(3_000_000)

    private suspend fun SqlAchievementRepository.seed(p: Platform, id: String, title: String, unlocks: List<Pair<String, Instant>>) {
        val g = GameKey(p, id)
        val achs = unlocks.map {
            Achievement(AchievementKey(g, it.first), BASE_GROUP_ID, "Logro ${it.first}", "d", "icon-${it.first}", Tier.GOLD, 25, null, false, 0)
        }
        saveGameDetail(
            Game(g, title, null, null, null, null, null),
            listOf(AchievementGroup(g, BASE_GROUP_ID, "Base", true)),
            achs, unlocks.map { Unlock(AchievementKey(g, it.first), it.second, null) }, t3, t3,
        )
    }

    @Test
    fun recentUnlocksAreNewestFirstAcrossPlatforms() = runTest {
        val repo = newRepo()
        repo.seed(Platform.STEAM, "1", "Hades", listOf("a" to t1, "b" to t3))
        repo.seed(Platform.PSN, "2", "Astro", listOf("c" to t2))
        val r = repo.observeRecentUnlocks(10).first()
        assertEquals(listOf("Logro b", "Logro c", "Logro a"), r.map { it.name })
        assertEquals(listOf("Hades", "Astro", "Hades"), r.map { it.gameTitle })
        assertEquals(listOf(t3, t2, t1), r.map { it.at })
        assertEquals(GameKey(Platform.PSN, "2"), r[1].game)
        assertEquals(Tier.GOLD, r[0].tier)
        assertEquals(25, r[0].points)
        assertEquals("icon-b", r[0].iconUrl)
        assertEquals(2, repo.observeRecentUnlocks(2).first().size)
    }

    @Test
    fun unknownTimesAreExcluded() = runTest {
        val repo = newRepo()
        repo.seed(Platform.STEAM, "1", "Hades", listOf("a" to UNKNOWN_UNLOCK_TIME, "b" to t2))
        assertEquals(listOf("Logro b"), repo.observeRecentUnlocks(10).first().map { it.name })
        assertEquals(listOf(t2), repo.observeUnlockTimes(UNKNOWN_UNLOCK_TIME).first())
    }

    @Test
    fun unlockTimesSinceFilters() = runTest {
        val repo = newRepo()
        repo.seed(Platform.STEAM, "1", "Hades", listOf("a" to t1, "b" to t2, "c" to t3))
        assertEquals(listOf(t3), repo.observeUnlockTimes(t2).first())
        assertEquals(setOf(t2, t3), repo.observeUnlockTimes(t1).first().toSet())
    }
}
