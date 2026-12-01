package dev.logros.data.repo

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.core.connector.GameDetail
import dev.logros.core.connector.GameSummary
import dev.logros.core.connector.PlatformConnector
import dev.logros.core.model.Account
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
import dev.logros.data.db.createVersionedDriver
import dev.logros.data.sync.SyncEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.io.path.createTempDirectory
import kotlin.io.path.div
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

class StatsQueriesTest {
    private fun newRepo(): SqlAchievementRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        LogrosDatabase.Schema.create(driver)
        return SqlAchievementRepository(LogrosDatabase(driver))
    }

    private val t1 = Instant.fromEpochMilliseconds(1_000_000)
    private val t2 = Instant.fromEpochMilliseconds(2_000_000)
    private val t3 = Instant.fromEpochMilliseconds(3_000_000)

    @Test
    fun observeUnlockStatsIncludesDatedAndUndatedFiltersByPlatformAndPreservesFields() = runTest {
        val repo = newRepo()
        val psnGame = GameKey(Platform.PSN, "psn-1")
        val raGame = GameKey(Platform.RETROACHIEVEMENTS, "ra-1")

        val psnA1 = Achievement(
            AchievementKey(psnGame, "t1"), BASE_GROUP_ID, "Platino", "desc", null,
            Tier.PLATINUM, null, 2.4, false, 1,
        )
        val psnA2 = Achievement(
            AchievementKey(psnGame, "t2"), BASE_GROUP_ID, "Sin fecha", "desc", null,
            Tier.BRONZE, null, null, false, 2,
        )
        repo.saveGameDetail(
            Game(psnGame, "Astro Bot", null, null, "PS5", null, null),
            listOf(AchievementGroup(psnGame, BASE_GROUP_ID, "Base", true)),
            listOf(psnA1, psnA2),
            listOf(Unlock(psnA1.key, t1, null), Unlock(psnA2.key, UNKNOWN_UNLOCK_TIME, null)),
            t2,
            t1,
        )

        val raA1 = Achievement(
            AchievementKey(raGame, "a1"), BASE_GROUP_ID, "Jefe final", "desc", null,
            null, 50, 12.5, false, 1,
        )
        repo.saveGameDetail(
            Game(raGame, "Super Metroid", null, null, "SNES", null, null),
            listOf(AchievementGroup(raGame, BASE_GROUP_ID, "Base", true)),
            listOf(raA1),
            listOf(Unlock(raA1.key, t2, t2)),
            t3,
            t2,
        )

        val all = repo.observeUnlockStats().first().associateBy { it.key }
        assertEquals(3, all.size)

        val rowPsn1 = all.getValue(psnA1.key)
        assertEquals("Astro Bot", rowPsn1.gameTitle)
        assertEquals("Platino", rowPsn1.achievementName)
        assertEquals(Tier.PLATINUM, rowPsn1.tier)
        assertEquals(null, rowPsn1.points)
        assertEquals(2.4, rowPsn1.globalRarityPercent)
        assertEquals(t1, rowPsn1.unlockedAt)
        assertEquals(null, rowPsn1.hardcoreAt)

        val rowPsn2 = all.getValue(psnA2.key)
        assertEquals(UNKNOWN_UNLOCK_TIME, rowPsn2.unlockedAt)
        assertEquals(null, rowPsn2.globalRarityPercent)

        val rowRa = all.getValue(raA1.key)
        assertEquals("Super Metroid", rowRa.gameTitle)
        assertEquals(50, rowRa.points)
        assertEquals(12.5, rowRa.globalRarityPercent)
        assertEquals(t2, rowRa.hardcoreAt)

        val onlyPsn = repo.observeUnlockStats(Platform.PSN).first()
        assertEquals(setOf(psnA1.key, psnA2.key), onlyPsn.map { it.key }.toSet())

        val onlyRa = repo.observeUnlockStats(Platform.RETROACHIEVEMENTS).first()
        assertEquals(listOf(raA1.key), onlyRa.map { it.key })
    }

    @Test
    fun profileSnapshotInsertsOnlyOnChangeAndClearsWithPlatform() = runTest {
        val repo = newRepo()
        val s1 = ProfileSnapshot(
            platform = Platform.PSN,
            at = t1,
            gamesCount = 10,
            completedCount = 3,
            unlocksCount = 120,
            meanCompletion = 50.0,
            nativeLevel = 300,
            nativePoints = null,
        )
        repo.saveProfileSnapshotIfChanged(s1)
        assertEquals(listOf(s1), repo.observeProfileSnapshots(Platform.PSN).first())

        // Mismos valores con distinta marca de tiempo o cambio de meanCompletion < 0.05 -> se ignora.
        repo.saveProfileSnapshotIfChanged(s1.copy(at = t2, meanCompletion = 50.04))
        assertEquals(listOf(s1), repo.observeProfileSnapshots(Platform.PSN).first())

        // Cambio en meanCompletion >= 0.05 -> se inserta.
        val s2 = s1.copy(at = t2, meanCompletion = 50.05)
        repo.saveProfileSnapshotIfChanged(s2)
        assertEquals(listOf(s1, s2), repo.observeProfileSnapshots(Platform.PSN).first())

        // Cambio en unlocksCount -> se inserta.
        val s3 = s2.copy(at = t3, unlocksCount = 121)
        repo.saveProfileSnapshotIfChanged(s3)
        assertEquals(listOf(s1, s2, s3), repo.observeProfileSnapshots(Platform.PSN).first())

        // Otra plataforma no interfiere y clearPlatform borra solo la indicada.
        val steam = ProfileSnapshot(Platform.STEAM, t1, 5, 1, 40, 60.0, 12, 900)
        repo.saveProfileSnapshotIfChanged(steam)
        assertEquals(4, repo.observeProfileSnapshots().first().size)

        repo.clearPlatform(Platform.PSN)
        assertTrue(repo.observeProfileSnapshots(Platform.PSN).first().isEmpty())
        assertEquals(listOf(steam), repo.observeProfileSnapshots(Platform.STEAM).first())
    }

    @Test
    fun syncEngineSavesProfileSnapshotWithoutDuplicatesWhenUnchanged() = runTest {
        val repo = newRepo()
        var currentTime = t1
        val clock = object : Clock {
            override fun now(): Instant = currentTime
        }
        val gameKey = GameKey(Platform.XBOX, "x1")
        val achKey = AchievementKey(gameKey, "a1")
        var earned = 1
        var gamerscore = 100
        val connector = object : PlatformConnector {
            override val platform = Platform.XBOX
            override suspend fun fetchProfile() =
                Account(platform, "u", "user", null, mapOf("gamerscore" to gamerscore.toString()))

            override suspend fun fetchGames() = listOf(
                GameSummary(Game(gameKey, "Halo", null, null, null, null, null), earned, 2, currentTime, null),
            )

            override suspend fun fetchGameDetail(game: GameKey) = GameDetail(
                game = Game(gameKey, "Halo", null, null, null, null, null),
                groups = listOf(AchievementGroup(gameKey, BASE_GROUP_ID, "Base", true)),
                achievements = listOf(
                    Achievement(achKey, BASE_GROUP_ID, "Uno", "d", null, null, 100, null, false, 1),
                    Achievement(AchievementKey(gameKey, "a2"), BASE_GROUP_ID, "Dos", "d", null, null, 100, null, false, 2),
                ),
                unlocks = listOf(Unlock(achKey, t1, null)),
            )
        }

        val engine = SyncEngine({ listOf(connector) }, repo, clock) { }
        engine.syncAll()

        val first = repo.observeProfileSnapshots(Platform.XBOX).first()
        assertEquals(1, first.size)
        assertEquals(1, first[0].gamesCount)
        assertEquals(0, first[0].completedCount)
        assertEquals(1, first[0].unlocksCount)
        assertEquals(50.0, first[0].meanCompletion)
        assertEquals(100, first[0].nativePoints)

        // Segunda sincronización sin cambios numéricos: no duplica la fila.
        currentTime = t2
        engine.syncAll()
        assertEquals(1, repo.observeProfileSnapshots(Platform.XBOX).first().size)

        // Cambio en gamerscore: guarda segunda instantánea.
        currentTime = t3
        gamerscore = 200
        engine.syncAll()
        val after = repo.observeProfileSnapshots(Platform.XBOX).first()
        assertEquals(2, after.size)
        assertEquals(200, after[1].nativePoints)
    }

    @Test
    fun migrationFromVersion5AddsIndexesAndProfileSnapshotKeepingData() {
        val file = (createTempDirectory("logros-db") / "logros.db").toFile()
        java.io.File("src/commonMain/sqldelight/databases/5.db").copyTo(file, overwrite = true)
        JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}").apply {
            execute(null, "PRAGMA user_version = 5", 0)
            execute(null, "INSERT INTO account(platform, external_id, username, avatar_url, native_stats) VALUES ('PSN', 'p1', 'ana', NULL, '{}')", 0)
            close()
        }
        val driver = createVersionedDriver(file)
        fun count(sql: String) = driver.executeQuery(
            null, sql, { c -> QueryResult.Value(if (c.next().value) c.getLong(0) else null) }, 0,
        ).value
        assertEquals(6L, count("PRAGMA user_version"))
        assertEquals(1L, count("SELECT COUNT(*) FROM account"))
        assertEquals(1L, count("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'profile_snapshot'"))
        assertEquals(1L, count("SELECT COUNT(*) FROM sqlite_master WHERE type = 'index' AND name = 'idx_unlock_unlocked_at'"))
        assertEquals(1L, count("SELECT COUNT(*) FROM sqlite_master WHERE type = 'index' AND name = 'idx_unlock_platform_unlocked_at'"))
        assertEquals(1L, count("SELECT COUNT(*) FROM sqlite_master WHERE type = 'index' AND name = 'idx_achievement_platform_game'"))
        driver.close()
    }
}
