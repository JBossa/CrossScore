package dev.logros.data.repo

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.core.metrics.Progress
import dev.logros.core.model.*
import dev.logros.data.db.LogrosDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class SqlAchievementRepositoryTest {
    private fun newRepo(): SqlAchievementRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        LogrosDatabase.Schema.create(driver)
        return SqlAchievementRepository(LogrosDatabase(driver))
    }

    private fun key(id: String, p: Platform = Platform.RETROACHIEVEMENTS) = GameKey(p, id)
    private fun game(id: String, p: Platform = Platform.RETROACHIEVEMENTS) =
        Game(key(id, p), "Game $id", null, null, null, null, null)
    private fun game(k: GameKey) = game(k.externalId, k.platform)

    private fun ach(g: GameKey, id: String, tier: Tier? = null, group: String = BASE_GROUP_ID) = Achievement(
        AchievementKey(g, id), group, "A$id", "d", null, tier, null, null, false, id.hashCode(),
    )

    private val t1 = Instant.fromEpochMilliseconds(1_000_000)
    private val t2 = Instant.fromEpochMilliseconds(2_000_000)
    private val t3 = Instant.fromEpochMilliseconds(3_000_000)

    private suspend fun SqlAchievementRepository.seedDetail(g: GameKey, total: Int, earned: Int, activityAt: Instant? = t1) {
        val groups = listOf(AchievementGroup(g, BASE_GROUP_ID, "Base", true))
        val achs = (1..total).map { ach(g, it.toString()) }
        val unlocks = achs.take(earned).map { Unlock(it.key, t1, null) }
        saveGameDetail(game(g), groups, achs, unlocks, t2, activityAt)
    }

    @Test
    fun saveDetailTwiceDoesNotDuplicate() = runTest {
        val repo = newRepo()
        val g = key("1")
        repo.saveGameSummary(game("1"), null, t1)
        repo.seedDetail(g, 3, 2)
        repo.seedDetail(g, 3, 2)
        val games = repo.observeGames(null).first()
        assertEquals(1, games.size)
        assertEquals(Progress(2, 3), games[0].base)
    }

    @Test
    fun progressCountsUnlocks() = runTest {
        val repo = newRepo()
        repo.saveGameSummary(game("1"), null, t1)
        repo.seedDetail(key("1"), 3, 2)
        assertEquals(Progress(2, 3), repo.observeGames(null).first().single().base)
    }

    @Test
    fun gameWithoutDetailHasEmptyProgress() = runTest {
        val repo = newRepo()
        repo.saveGameSummary(game("1"), null, t1)
        val g = repo.observeGames(null).first().single()
        assertEquals(Progress(0, 0), g.base)
        assertFalse(g.platinumEarned)
    }

    @Test
    fun orderedByLastActivity() = runTest {
        val repo = newRepo()
        repo.saveGameSummary(game("a"), null, t1)
        repo.saveGameSummary(game("b"), null, t3)
        repo.saveGameSummary(game("c"), null, t2)
        assertEquals(listOf("b", "c", "a"), repo.observeGames(null).first().map { it.game.key.externalId })
        assertEquals(listOf("b"), repo.observeGames(null, limit = 1).first().map { it.game.key.externalId })
    }

    @Test
    fun filtersByPlatform() = runTest {
        val repo = newRepo()
        repo.saveGameSummary(game("a"), null, t1)
        repo.saveGameSummary(game("b", Platform.STEAM), null, t2)
        val ra = repo.observeGames(Platform.RETROACHIEVEMENTS).first()
        assertEquals(listOf("a"), ra.map { it.game.key.externalId })
        assertEquals(2, repo.observeGames(null).first().size)
    }

    @Test
    fun summaryDoesNotWipeDetail() = runTest {
        val repo = newRepo()
        val g = key("1")
        repo.saveGameSummary(game("1"), null, t1)
        repo.seedDetail(g, 3, 2)
        repo.saveGameSummary(game("1").copy(title = "New"), RaGameAward(RaAwardKind.MASTERED, t3), t3)
        val r = repo.observeGames(null).first().single()
        assertEquals(Progress(2, 3), r.base)
        assertEquals("New", r.game.title)
        assertEquals(RaGameAward(RaAwardKind.MASTERED, t3), r.raAward)
        assertEquals(t3, r.lastActivityAt)
        assertEquals(t2, repo.detailSyncedAt(g))
    }

    @Test
    fun storedLastActivityReflectsDetailSaveNotSummary() = runTest {
        val repo = newRepo()
        val g = key("1")
        repo.saveGameSummary(game("1"), null, t1)
        assertNull(repo.storedLastActivity(g))
        assertNull(repo.detailSyncedAt(g))
        repo.seedDetail(g, 1, 0, activityAt = t1)
        repo.saveGameSummary(game("1"), null, t2)
        assertEquals(t1, repo.storedLastActivity(g))
    }

    @Test
    fun platinumEarnedWhenPlatinumUnlocked() = runTest {
        val repo = newRepo()
        val g = key("1")
        repo.saveGameSummary(game("1"), null, t1)
        val a = ach(g, "1", Tier.PLATINUM)
        repo.saveGameDetail(
            game(g), listOf(AchievementGroup(g, BASE_GROUP_ID, "Base", true)), listOf(a, ach(g, "2", Tier.BRONZE)),
            listOf(Unlock(a.key, t1, t1)), t2, null,
        )
        assertTrue(repo.observeGames(null).first().single().platinumEarned)
    }

    @Test
    fun onlyBaseGroupCountsForBaseProgress() = runTest {
        val repo = newRepo()
        val g = key("1")
        repo.saveGameSummary(game("1"), null, t1)
        val base = ach(g, "1")
        val dlc = ach(g, "2", group = "dlc1")
        repo.saveGameDetail(
            game(g),
            listOf(AchievementGroup(g, BASE_GROUP_ID, "Base", true), AchievementGroup(g, "dlc1", "DLC", false)),
            listOf(base, dlc), listOf(Unlock(dlc.key, t1, null)), t2, null,
        )
        assertEquals(Progress(0, 1), repo.observeGames(null).first().single().base)
    }

    @Test
    fun gameWithoutDetailFallsBackToSummaryCounts() = runTest {
        val repo = newRepo()
        repo.saveGameSummary(game("1"), null, t1, Progress(4, 10))
        assertEquals(Progress(4, 10), repo.observeGames(null).first().single().base)
    }

    @Test
    fun detailCountsWinOnceDetailIsSynced() = runTest {
        val repo = newRepo()
        val g = key("1")
        repo.saveGameSummary(game("1"), null, t1, Progress(2, 3))
        repo.seedDetail(g, 3, 1)
        assertEquals(Progress(1, 3), repo.observeGames(null).first().single().base)
    }

    @Test
    fun storedDetailCountsReflectDetailSaveNotSummary() = runTest {
        val repo = newRepo()
        val g = key("1")
        repo.saveGameSummary(game("1"), null, t1, Progress(1, 3))
        assertNull(repo.storedDetailCounts(g))
        repo.saveGameDetail(game(g), emptyList(), emptyList(), emptyList(), t2, t1, Progress(1, 3))
        repo.saveGameSummary(game("1"), null, t1, Progress(2, 5))
        assertEquals(Progress(1, 3), repo.storedDetailCounts(g))
    }

    @Test
    fun summaryWithoutAwardClearsStoredAward() = runTest {
        val repo = newRepo()
        repo.saveGameSummary(game("1"), RaGameAward(RaAwardKind.MASTERED, t1), t1)
        assertEquals(RaGameAward(RaAwardKind.MASTERED, t1), repo.observeGames(null).first().single().raAward)
        repo.saveGameSummary(game("1"), null, t2)
        assertNull(repo.observeGames(null).first().single().raAward)
    }

    @Test
    fun detailPersistsCoverAndMetadata() = runTest {
        val repo = newRepo()
        val g = key("1")
        repo.saveGameSummary(game("1").copy(iconUrl = "icon"), null, t1)
        repo.saveGameDetail(
            game(g).copy(title = "Detalle", coverUrl = "cover", subPlatform = "SNES"),
            emptyList(), emptyList(), emptyList(), t2, t1,
        )
        val r = repo.observeGames(null).first().single().game
        assertEquals("Detalle", r.title)
        assertEquals("cover", r.coverUrl)
        assertEquals("icon", r.iconUrl)
        assertEquals("SNES", r.subPlatform)
    }

    @Test
    fun summaryNullMetadataDoesNotEraseKnownValues() = runTest {
        val repo = newRepo()
        val g = key("1")
        val full = game(g).copy(
            coverUrl = "cover", iconUrl = "icon", subPlatform = "SNES", lastPlayedAt = t1, playtimeMinutes = 90,
        )
        repo.saveGameSummary(full, null, t1)
        repo.saveGameDetail(full, emptyList(), emptyList(), emptyList(), t2, t1)
        repo.saveGameSummary(game(g).copy(title = "Nuevo"), null, t3)
        val r = repo.observeGames(null).first().single().game
        assertEquals(full.copy(title = "Nuevo"), r)
    }

    @Test
    fun detailWithoutSummaryInsertsGameRow() = runTest {
        val repo = newRepo()
        val g = key("9")
        repo.seedDetail(g, 2, 1)
        val r = repo.observeGames(null).first().single()
        assertEquals("Game 9", r.game.title)
        assertEquals(Progress(1, 2), r.base)
        assertEquals(t2, repo.detailSyncedAt(g))
    }

    @Test
    fun accountsAndSyncState() = runTest {
        val repo = newRepo()
        val acc = Account(Platform.STEAM, "7", "bob", null, mapOf("level" to "10"))
        repo.upsertAccount(acc)
        repo.upsertAccount(acc.copy(username = "bob2"))
        assertEquals(listOf(acc.copy(username = "bob2")), repo.observeAccounts().first())
        assertNull(repo.syncState(Platform.STEAM))
        repo.setSyncState(Platform.STEAM, t1)
        repo.setSyncState(Platform.STEAM, t2)
        assertEquals(t2, repo.syncState(Platform.STEAM))
    }
}
