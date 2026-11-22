package dev.logros.core.metrics

import dev.logros.core.model.AchievementKey
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.core.model.UNKNOWN_UNLOCK_TIME
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

class PsnLevelTest {
    private fun key(id: String) = AchievementKey(GameKey(Platform.PSN, "NPWR1"), id)
    private fun at(s: Long) = Instant.fromEpochSeconds(s)

    @Test
    fun pointsPerTier() {
        assertEquals(15, psnTrophyPoints(Tier.BRONZE))
        assertEquals(30, psnTrophyPoints(Tier.SILVER))
        assertEquals(90, psnTrophyPoints(Tier.GOLD))
        assertEquals(300, psnTrophyPoints(Tier.PLATINUM))
    }

    @Test
    fun levelOneStartsAtZero() {
        assertEquals(PsnLevel(1, 0.0), psnLevel(0))
        val l = psnLevel(59)
        assertEquals(1, l.level)
        assertEquals(98.33, l.progressPercent, 0.01)
    }

    @Test
    fun workedExamples() {
        assertEquals(PsnLevel(51, 0.0), psnLevel(3_000))
        val l = psnLevel(20_000)
        assertEquals(211, l.level)
        assertEquals(24.44, l.progressPercent, 0.01)
        assertEquals(100, psnLevel(5_940).level)
        assertEquals(200, psnLevel(14_940).level)
    }

    @Test
    fun maxLevel() {
        assertEquals(1_631_340L, psnPointsForLevel(999))
        assertEquals(PsnLevel(999, 0.0), psnLevel(1_631_340))
        assertEquals(999, psnLevel(9_999_999).level)
    }

    @Test
    fun pointsForLevelMatchesLevel() {
        assertEquals(0L, psnPointsForLevel(1))
        for (n in listOf(1, 2, 99, 100, 101, 199, 200, 300, 600, 900, 998, 999)) {
            assertEquals(n, psnLevel(psnPointsForLevel(n)).level, "level $n")
        }
    }

    @Test
    fun historyListsEachLevelUpWithItsTrophy() {
        val unlocks = listOf(
            Triple(key("p1"), Tier.PLATINUM, at(1_000)),
            Triple(key("p2"), Tier.PLATINUM, at(2_000)),
            Triple(key("p3"), Tier.PLATINUM, at(3_000)),
            Triple(key("p4"), Tier.PLATINUM, at(4_000)),
        )
        val history = psnLevelHistory(unlocks)
        assertEquals(20, history.size)
        assertEquals(21, history.last().level)
        assertEquals((2..6).toList(), history.take(5).map { it.level })
        assertTrue(history.take(5).all { it.trophy == key("p1") && it.at == at(1_000) })
        assertTrue(history.takeLast(5).all { it.trophy == key("p4") && it.at == at(4_000) })
    }

    @Test
    fun historySortsByDateThenKey() {
        val unlocks = listOf(
            Triple(key("b"), Tier.PLATINUM, at(2_000)),
            Triple(key("a"), Tier.PLATINUM, at(2_000)),
            Triple(key("c"), Tier.PLATINUM, at(1_000)),
        )
        val trophies = psnLevelHistory(unlocks).map { it.trophy }.distinct()
        assertEquals(listOf(key("c"), key("a"), key("b")), trophies)
    }

    @Test
    fun historySkipsUnknownDates() {
        val unlocks = listOf(
            Triple(key("x"), Tier.PLATINUM, UNKNOWN_UNLOCK_TIME),
            Triple(key("y"), Tier.PLATINUM, at(1_000)),
        )
        val history = psnLevelHistory(unlocks)
        assertEquals((2..6).toList(), history.map { it.level })
        assertTrue(history.none { it.trophy == key("x") })
    }
}
