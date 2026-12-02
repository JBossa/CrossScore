package dev.logros.data.repo

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.core.art.GameArt
import dev.logros.core.metrics.Progress
import dev.logros.core.model.*
import dev.logros.data.art.SqlGameArtRepository
import dev.logros.data.db.LogrosDatabase
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class SqlAchievementRepositoryTest {
    private lateinit var driver: JdbcSqliteDriver

    private fun newRepo(): SqlAchievementRepository {
        driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        LogrosDatabase.Schema.create(driver)
        return SqlAchievementRepository(LogrosDatabase(driver))
    }

    /** Filas de [table] de la plataforma (todas las tablas hijas guardan la plataforma en `platform`). */
    private fun rows(table: String, p: Platform): Long =
        driver.executeQuery(
            null, "SELECT COUNT(*) FROM $table WHERE platform = '${p.name}'",
            { c -> app.cash.sqldelight.db.QueryResult.Value(if (c.next().value) c.getLong(0) else null) }, 0,
        ).value ?: 0L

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
    fun titleWhitespaceIsCleanedOnSave() = runTest {
        // Caso real de PSN: "Overcooked! All You Can Eat" llega con un salto de línea al final.
        val repo = newRepo()
        val k = key("1", Platform.PSN)
        repo.saveGameSummary(game(k).copy(title = "Overcooked! All You Can Eat\n"), null, t1)
        assertEquals("Overcooked! All You Can Eat", repo.observeGames(null).first().single().game.title)
        repo.saveGameDetail(
            game(k).copy(title = "  Mafia:\r\n The\tOld   Country "), emptyList(), emptyList(), emptyList(), t2, t1,
        )
        assertEquals("Mafia: The Old Country", repo.observeGames(null).first().single().game.title)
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

    private fun account(p: Platform, id: String) = Account(p, id, "user-$id", null, emptyMap())

    @Test
    fun summariesBatchSavesAllInOneCall() = runTest {
        val repo = newRepo()
        val rows = (1..500).map { GameSummaryRow(game(it.toString()), null, t1, Progress(1, 2)) }
        repo.saveGameSummaries(rows)
        assertEquals(500, repo.observeGames(null).first().size)
    }

    @Test
    fun detailStatesReturnsStoredDetailInfo() = runTest {
        val repo = newRepo()
        val g = key("1")
        repo.saveGameSummary(game("1"), null, t1, Progress(2, 3))
        repo.saveGameSummary(game("2"), null, t1, Progress(0, 5))
        repo.saveGameDetail(
            game(g), listOf(AchievementGroup(g, BASE_GROUP_ID, "Base", true)), emptyList(), emptyList(),
            t2, t3, Progress(2, 3),
        )
        val states = repo.detailStates(Platform.RETROACHIEVEMENTS)
        assertEquals(DetailState(t2, t3, Progress(2, 3)), states[g])
        assertNull(states[key("2")]?.syncedAt)
        assertEquals(2, states.size)
    }

    @Test
    fun detailEarnedIsStoredWhenSummaryTotalIsUnknown() = runTest {
        // Xbox: titlehub da total 0 con logros ganados -> earned conocido, total desconocido (R7).
        val repo = newRepo()
        val g = key("1", Platform.XBOX)
        repo.saveGameDetail(game(g), emptyList(), emptyList(), emptyList(), t2, t3, summaryCounts = null, summaryEarned = 4)
        val state = repo.detailStates(Platform.XBOX).getValue(g)
        assertEquals(4, state.earned)
        assertNull(state.counts)
        assertNull(repo.storedDetailCounts(g))
        // Con ambos contadores conocidos, earned es el del Progress.
        val k2 = key("2", Platform.XBOX)
        repo.saveGameDetail(game(k2), emptyList(), emptyList(), emptyList(), t2, t3, Progress(2, 5))
        assertEquals(2, repo.detailStates(Platform.XBOX).getValue(k2).earned)
        // Sin contadores (Steam), earned queda nulo.
        val k3 = key("3", Platform.XBOX)
        repo.saveGameDetail(game(k3), emptyList(), emptyList(), emptyList(), t2, t3)
        assertNull(repo.detailStates(Platform.XBOX).getValue(k3).earned)
    }

    @Test
    fun nullSummaryCountsDoNotEraseDetailCounts() = runTest {
        val repo = newRepo()
        val g = key("1")
        repo.saveGameDetail(
            game(g), listOf(AchievementGroup(g, BASE_GROUP_ID, "Base", true)), emptyList(), emptyList(),
            t2, t3, Progress(2, 3),
        )
        repo.saveGameSummaries(listOf(GameSummaryRow(game("1"), null, t3, null)))
        assertEquals(Progress(2, 3), repo.storedDetailCounts(g))
        assertEquals(Progress(2, 3), repo.detailStates(Platform.RETROACHIEVEMENTS)[g]?.counts)
    }

    @Test
    fun nullSummaryCountsKeepKnownSummaryCounts() = runTest {
        val repo = newRepo()
        repo.saveGameSummaries(listOf(GameSummaryRow(game("1"), null, t1, Progress(2, 3))))
        repo.saveGameSummaries(listOf(GameSummaryRow(game("1"), null, t2, null)))
        // Sin detalle, base muestra los contadores del resumen.
        assertEquals(Progress(2, 3), repo.observeGames(null).first().single().base)
    }

    @Test
    fun syncErrorsRoundTrip() = runTest {
        val repo = newRepo()
        val err = SyncError(SyncErrorKind.UNAUTHORIZED, "clave invalida", t1)
        repo.setSyncError(Platform.STEAM, err)
        assertEquals(mapOf(Platform.STEAM to err), repo.observeSyncErrors().first())
        repo.clearSyncError(Platform.STEAM)
        assertTrue(repo.observeSyncErrors().first().isEmpty())
    }

    @Test
    fun onlyOneAccountPerPlatform() = runTest {
        val repo = newRepo()
        repo.upsertAccount(account(Platform.STEAM, "JBoss"))
        repo.upsertAccount(account(Platform.STEAM, "01HZZZZZZZZZZZZZZZZZZZZZZZ"))
        repo.upsertAccount(account(Platform.RETROACHIEVEMENTS, "ra"))
        val accounts = repo.observeAccounts().first()
        assertEquals(2, accounts.size)
        assertEquals("01HZZZZZZZZZZZZZZZZZZZZZZZ", repo.accountOf(Platform.STEAM)?.externalId)
        assertNull(repo.accountOf(Platform.PSN))
    }

    @Test
    fun clearPlatformRemovesOnlyThatPlatform() = runTest {
        val repo = newRepo()
        for (p in listOf(Platform.RETROACHIEVEMENTS, Platform.STEAM)) {
            val g = key("1", p)
            repo.upsertAccount(account(p, "u"))
            repo.saveGameSummary(game("1", p), RaGameAward(RaAwardKind.MASTERED, t1), t1, Progress(1, 1))
            repo.saveGameDetail(
                game(g), listOf(AchievementGroup(g, BASE_GROUP_ID, "Base", true)), listOf(ach(g, "a")),
                listOf(Unlock(ach(g, "a").key, t1, null)), t2, t1, Progress(1, 1),
            )
            repo.setSyncState(p, t1)
            repo.setSyncError(p, SyncError(SyncErrorKind.NETWORK, null, t1))
        }
        val tables = listOf("account", "game", "achievement_group", "achievement", "unlock", "ra_award", "sync_state", "sync_error")
        tables.forEach { assertEquals(1L, rows(it, Platform.STEAM), "antes: $it STEAM") }
        repo.clearPlatform(Platform.STEAM)
        tables.forEach {
            assertEquals(0L, rows(it, Platform.STEAM), "despues: $it STEAM")
            assertEquals(1L, rows(it, Platform.RETROACHIEVEMENTS), "despues: $it RA")
        }
        assertTrue(repo.observeGames(Platform.STEAM).first().isEmpty())
        assertNull(repo.accountOf(Platform.STEAM))
        assertNull(repo.syncState(Platform.STEAM))
        assertEquals(setOf(Platform.RETROACHIEVEMENTS), repo.observeSyncErrors().first().keys)
        val ra = repo.observeGames(Platform.RETROACHIEVEMENTS).first().single()
        assertEquals(Progress(1, 1), ra.base)
        assertNotNull(ra.raAward)
        assertNotNull(repo.accountOf(Platform.RETROACHIEVEMENTS))
        assertEquals(t1, repo.syncState(Platform.RETROACHIEVEMENTS))
    }

    @Test
    fun gameListCountsBaseDlcTiersAndDates() = runTest {
        val repo = newRepo()
        val k = key("1", Platform.PSN)
        val groups = listOf(
            AchievementGroup(k, "001", "DLC", false),
            AchievementGroup(k, BASE_GROUP_ID, "Base", true),
        )
        val achs = listOf(
            ach(k, "1", Tier.PLATINUM), ach(k, "2", Tier.GOLD), ach(k, "3", Tier.BRONZE), ach(k, "4"),
            ach(k, "d1", Tier.BRONZE, "001"), ach(k, "d2", Tier.SILVER, "001"),
        )
        val unlocks = listOf(
            Unlock(achs[0].key, t3, null), Unlock(achs[1].key, t2, null),
            Unlock(achs[3].key, UNKNOWN_UNLOCK_TIME, null), Unlock(achs[4].key, t1, null),
        )
        repo.saveGameDetail(game(k), groups, achs, unlocks, t2, t3)
        val e = repo.observeGameList().first().single()
        assertTrue(e.hasDetail)
        assertEquals(Progress(3, 4), e.base)
        assertEquals(Progress(1, 2), e.dlc)
        assertEquals(1, e.dlcGroups)
        assertEquals(mapOf(Tier.PLATINUM to 1, Tier.GOLD to 1), e.earnedByTier)
        assertEquals(t3, e.platinumAt)
        assertEquals(t1, e.firstUnlockAt)
        assertEquals(t3, e.lastBaseUnlockAt)
    }

    @Test
    fun gameListPointsOnlyWhenAchievementsHavePoints() = runTest {
        val repo = newRepo()
        val x = key("x", Platform.XBOX)
        val s = key("s", Platform.STEAM)
        val groups = { g: GameKey -> listOf(AchievementGroup(g, BASE_GROUP_ID, "Base", true)) }
        val xa = listOf(ach(x, "1").copy(points = 10), ach(x, "2").copy(points = 20))
        repo.saveGameDetail(game(x), groups(x), xa, listOf(Unlock(xa[0].key, t1, null)), t2, t1)
        val sa = listOf(ach(s, "1"), ach(s, "2"))
        repo.saveGameDetail(game(s), groups(s), sa, listOf(Unlock(sa[0].key, t1, null)), t2, t1)
        val list = repo.observeGameList().first().associateBy { it.game.key }
        assertEquals(Progress(10, 30), list.getValue(x).points)
        assertNull(list.getValue(s).points)
    }

    @Test
    fun gameListUsesSummaryWithoutDetail() = runTest {
        val repo = newRepo()
        repo.saveGameSummary(game("1"), null, t1, Progress(4, 10))
        val e = repo.observeGameList().first().single()
        assertFalse(e.hasDetail)
        assertEquals(Progress(4, 10), e.base)
        assertEquals(Progress(0, 0), e.dlc)
        assertNull(e.firstUnlockAt)
    }

    @Test
    fun gameListOrdersByActivityWithNullsLast() = runTest {
        val repo = newRepo()
        repo.saveGameSummary(game("a"), null, t2)
        repo.saveGameSummary(game("b"), null, null)
        repo.saveGameSummary(game("c"), null, t3)
        assertEquals(listOf(t3, t2, null), repo.observeGameList().first().map { it.lastActivityAt })
    }

    @Test
    fun gameDetailReturnsGroupsAchievementsAndUnlocks() = runTest {
        val repo = newRepo()
        val k = key("1", Platform.PSN)
        repo.upsertAccount(Account(Platform.PSN, "acc", "jugador", null, emptyMap()))
        val groups = listOf(AchievementGroup(k, "001", "DLC", false), AchievementGroup(k, BASE_GROUP_ID, "Base", true))
        val achs = listOf(
            ach(k, "b").copy(displayOrder = 2), ach(k, "a").copy(displayOrder = 1),
            ach(k, "d", group = "001").copy(displayOrder = 3),
        )
        val u = Unlock(achs[1].key, t1, null)
        repo.saveGameDetail(game(k), groups, achs, listOf(u), t2, t1)
        val d = assertNotNull(repo.observeGameDetail(k).first())
        assertEquals("jugador", d.accountName)
        assertTrue(d.hasDetail)
        assertEquals(listOf(BASE_GROUP_ID, "001"), d.groups.map { it.groupId })
        assertEquals(listOf("a", "b", "d"), d.achievements.map { it.key.externalId })
        assertEquals(mapOf(u.achievement to u), d.unlocks)
        assertNull(repo.observeGameDetail(key("no-existe")).first())
    }

    @Test
    fun gameDetailCarriesSummaryCounts() = runTest {
        val repo = newRepo()
        repo.saveGameSummary(game("1"), null, t1, Progress(4, 10))
        val d = assertNotNull(repo.observeGameDetail(key("1")).first())
        assertEquals(false, d.hasDetail)
        assertEquals(Progress(4, 10), d.summary)
        // Total desconocido (Xbox): cuenta 0, como en la lista.
        repo.saveGameSummary(game("2"), null, t1, null)
        assertNull(assertNotNull(repo.observeGameDetail(key("2")).first()).summary)
    }

    @Test
    fun gameDetailReemitsAfterDetailSync() = runTest {
        val repo = newRepo()
        val k = key("1")
        repo.saveGameSummary(game(k), null, t1)
        val waiting = async { repo.observeGameDetail(k).first { it?.unlocks?.size == 1 } }
        val a = ach(k, "1")
        repo.saveGameDetail(
            game(k), listOf(AchievementGroup(k, BASE_GROUP_ID, "Base", true)), listOf(a),
            listOf(Unlock(a.key, t1, null)), t2, t1,
        )
        assertEquals(setOf(a.key), waiting.await()!!.unlocks.keys)
    }

    @Test
    fun gameListCountsRareEarnedAndMeanRarity() = runTest {
        val repo = newRepo()
        val g = key("1", Platform.STEAM)
        val groups = listOf(AchievementGroup(g, BASE_GROUP_ID, "Base", true))
        fun rare(id: String, pct: Double?) = ach(g, id).copy(globalRarityPercent = pct)
        val achs = listOf(rare("a", 4.0), rare("b", 9.9), rare("c", 10.0), rare("d", null))
        val unlocks = listOf(Unlock(achs[0].key, t1, null), Unlock(achs[2].key, t1, null))
        repo.saveGameDetail(game(g), groups, achs, unlocks, t2, t1)
        val e = repo.observeGameList().first().single()
        assertEquals(1, e.rareEarned)
        assertEquals(7.97, e.meanRarity!!, 0.01)
    }

    @Test
    fun gameListWithoutRarityHasNullMean() = runTest {
        val repo = newRepo()
        repo.seedDetail(key("1"), total = 2, earned = 1)
        val e = repo.observeGameList().first().single()
        assertEquals(0, e.rareEarned)
        assertNull(e.meanRarity)
    }

    @Test
    fun observeSyncStatesReemitsAfterSet() = runTest {
        val repo = newRepo()
        assertEquals(emptyMap(), repo.observeSyncStates().first())
        repo.setSyncState(Platform.STEAM, t1)
        assertEquals(mapOf(Platform.STEAM to t1), repo.observeSyncStates().first())
        repo.setSyncState(Platform.PSN, t2)
        assertEquals(mapOf(Platform.STEAM to t1, Platform.PSN to t2), repo.observeSyncStates().first())
    }

    @Test
    fun observeDatabaseStatsCountsTablesAndUndatedUnlocks() = runTest {
        val repo = newRepo()
        val artRepo = SqlGameArtRepository(LogrosDatabase(driver))

        assertEquals(
            DatabaseStats(0, 0, 0, 0, 0, 0, 0),
            repo.observeDatabaseStats().first(),
        )

        repo.upsertAccount(account(Platform.PSN, "p1"))
        repo.upsertAccount(account(Platform.STEAM, "s1"))
        val g1 = key("1", Platform.PSN)
        val g2 = key("2", Platform.STEAM)
        repo.saveGameSummary(game(g2), null, t1, Progress(1, 5))
        val a1 = ach(g1, "a1")
        val a2 = ach(g1, "a2")
        val a3 = ach(g1, "a3")
        repo.saveGameDetail(
            game(g1),
            listOf(AchievementGroup(g1, BASE_GROUP_ID, "Base", true)),
            listOf(a1, a2, a3),
            listOf(Unlock(a1.key, t1, null), Unlock(a2.key, UNKNOWN_UNLOCK_TIME, null)),
            t2,
            t1,
        )
        artRepo.saveFound(g1, GameArt(1L, "h", "l", "p", "t"), t2)
        artRepo.saveNotFound(g2, t2)

        assertEquals(
            DatabaseStats(
                accounts = 2,
                gamesTotal = 2,
                gamesWithDetail = 1,
                gamesWithArt = 1,
                achievementsTotal = 3,
                unlocksTotal = 2,
                unlocksUndated = 1,
            ),
            repo.observeDatabaseStats().first(),
        )

        repo.clearPlatform(Platform.PSN)
        assertEquals(
            DatabaseStats(
                accounts = 1,
                gamesTotal = 1,
                gamesWithDetail = 0,
                gamesWithArt = 0,
                achievementsTotal = 0,
                unlocksTotal = 0,
                unlocksUndated = 0,
            ),
            repo.observeDatabaseStats().first(),
        )
    }
}
