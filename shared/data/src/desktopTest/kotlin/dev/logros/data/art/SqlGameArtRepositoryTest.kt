package dev.logros.data.art

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.core.art.GameArt
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.db.createVersionedDriver
import dev.logros.data.repo.SqlAchievementRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.io.path.createTempDirectory
import kotlin.io.path.div
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class SqlGameArtRepositoryTest {
    private val now = Instant.fromEpochMilliseconds(1_800_000_000_000)
    private val retry = 30.days

    private class Env {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { LogrosDatabase.Schema.create(it) }
        val db = LogrosDatabase(driver)
        val games = SqlAchievementRepository(db, Dispatchers.Unconfined)
        val art = SqlGameArtRepository(db, Dispatchers.Unconfined)
    }

    private fun game(p: Platform, id: String, played: Instant? = null) =
        Game(GameKey(p, id), "Juego $id", null, null, null, played, null)

    private val someArt = GameArt(7L, "h", "l", "p", "pt")

    @Test
    fun savedArtIsObserved() = runBlocking {
        val e = Env()
        val g = game(Platform.STEAM, "1")
        e.games.saveGameSummary(g, null, null, null)
        assertTrue(e.art.observeArt().first().isEmpty())
        e.art.saveFound(g.key, someArt, now)
        assertEquals(mapOf(g.key to someArt), e.art.observeArt().first())
        e.art.saveNotFound(game(Platform.STEAM, "2").key, now)
        assertEquals(setOf(g.key), e.art.observeArt().first().keys)
    }

    @Test
    fun needingArtOrdersByActivityAndLimits() = runBlocking {
        val e = Env()
        e.games.saveGameSummary(game(Platform.STEAM, "old"), null, now - 30.days, null)
        e.games.saveGameSummary(game(Platform.STEAM, "new"), null, now - 1.days, null)
        e.games.saveGameSummary(game(Platform.STEAM, "mid"), null, now - 10.days, null)
        e.games.saveGameSummary(game(Platform.STEAM, "none"), null, null, null)
        val ids = e.art.gamesNeedingArt(now, retry, 2).map { it.key.externalId }
        assertEquals(listOf("new", "mid"), ids)
        val all = e.art.gamesNeedingArt(now, retry, 10).map { it.key.externalId }
        assertEquals(listOf("new", "mid", "old", "none"), all)
    }

    @Test
    fun notFoundIsRetriedAfter30Days() = runBlocking {
        val e = Env()
        val recent = game(Platform.STEAM, "recent")
        val stale = game(Platform.STEAM, "stale")
        e.games.saveGameSummary(recent, null, null, null)
        e.games.saveGameSummary(stale, null, null, null)
        e.art.saveNotFound(recent.key, now - 10.days)
        e.art.saveNotFound(stale.key, now - 31.days)
        assertEquals(listOf("stale"), e.art.gamesNeedingArt(now, retry, 10).map { it.key.externalId })
    }

    /** Un fallo puntual no es un «no encontrado»: se reintenta al día siguiente, no a los 30 días. */
    @Test
    fun failureIsRetriedAfterOneDayWhileNotFoundWaits30() = runBlocking {
        val e = Env()
        val failed = game(Platform.STEAM, "failed")
        val missing = game(Platform.STEAM, "missing")
        e.games.saveGameSummary(failed, null, null, null)
        e.games.saveGameSummary(missing, null, null, null)
        e.art.saveFailed(failed.key, now)
        e.art.saveNotFound(missing.key, now)
        assertTrue(e.art.gamesNeedingArt(now, retry, 10).isEmpty())
        assertTrue(e.art.gamesNeedingArt(now + 23.hours, retry, 10).isEmpty())
        assertEquals(listOf("failed"), e.art.gamesNeedingArt(now + 25.hours, retry, 10).map { it.key.externalId })
        assertEquals(
            setOf("failed", "missing"),
            e.art.gamesNeedingArt(now + 31.days, retry, 10).map { it.key.externalId }.toSet(),
        )
        assertTrue(e.art.observeArt().first().isEmpty())
    }

    /** Un «no encontrado» viejo que se vuelve a buscar y ahora sí está se guarda como encontrado y ya no se reintenta. */
    @Test
    fun notFoundThenFoundIsUpdated() = runBlocking {
        val e = Env()
        val g = game(Platform.STEAM, "1")
        e.games.saveGameSummary(g, null, null, null)
        e.art.saveNotFound(g.key, now - 31.days)
        assertEquals(listOf(g.key), e.art.gamesNeedingArt(now, retry, 10).map { it.key })
        e.art.saveFound(g.key, someArt, now)
        assertEquals(mapOf(g.key to someArt), e.art.observeArt().first())
        assertTrue(e.art.gamesNeedingArt(now + 400.days, retry, 10).isEmpty())
    }

    @Test
    fun foundIsNeverRetried() = runBlocking {
        val e = Env()
        val g = game(Platform.STEAM, "1")
        e.games.saveGameSummary(g, null, null, null)
        e.art.saveFound(g.key, someArt, now - 400.days)
        assertTrue(e.art.gamesNeedingArt(now, retry, 10).isEmpty())
    }

    @Test
    fun clearPlatformRemovesItsArt() = runBlocking {
        val e = Env()
        val psn = game(Platform.PSN, "a")
        val steam = game(Platform.STEAM, "b")
        e.games.saveGameSummary(psn, null, null, null)
        e.games.saveGameSummary(steam, null, null, null)
        e.art.saveFound(psn.key, someArt, now)
        e.art.saveFound(steam.key, someArt, now)
        e.games.clearPlatform(Platform.PSN)
        assertEquals(setOf(steam.key), e.art.observeArt().first().keys)
    }

    @Test
    fun migrationFromVersion3KeepsData() {
        val file = (createTempDirectory("logros-db") / "logros.db").toFile()
        java.io.File("src/commonMain/sqldelight/databases/3.db").copyTo(file, overwrite = true)
        JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}").apply {
            execute(null, "PRAGMA user_version = 3", 0)
            execute(null, "INSERT INTO account(platform, external_id, username, avatar_url, native_stats) VALUES ('STEAM', '1', 'ana', NULL, '{}')", 0)
            execute(null, "INSERT INTO app_setting(key, value) VALUES ('k', 'v')", 0)
            close()
        }
        val driver = createVersionedDriver(file)
        fun count(sql: String) = driver.executeQuery(
            null, sql, { c -> QueryResult.Value(if (c.next().value) c.getLong(0) else null) }, 0,
        ).value
        assertEquals(6L, LogrosDatabase.Schema.version)
        assertEquals(1L, count("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'game_art'"))
        assertEquals(1L, count("SELECT COUNT(*) FROM pragma_table_info('game_art') WHERE name = 'portrait_thumb_url'"))
        assertEquals(1L, count("SELECT COUNT(*) FROM account"))
        assertEquals(1L, count("SELECT COUNT(*) FROM app_setting"))
        driver.close()
    }

    /** v4 (game_art sin miniatura, como la dejó la primera versión de esta rama) → v5: las filas de arte se conservan. */
    @Test
    fun migrationFromVersion4KeepsArtRows() = runBlocking {
        val file = (createTempDirectory("logros-db") / "logros.db").toFile()
        java.io.File("src/commonMain/sqldelight/databases/4.db").copyTo(file, overwrite = true)
        JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}").apply {
            execute(null, "PRAGMA user_version = 4", 0)
            execute(
                null,
                "INSERT INTO game_art(platform, game_id, sgdb_id, hero_url, logo_url, portrait_url, fetched_at, found) " +
                    "VALUES ('STEAM', '620', 9, 'h', 'l', 'p', 1, 1), ('PSN', 'x', NULL, NULL, NULL, NULL, 2, 0)",
                0,
            )
            close()
        }
        val driver = createVersionedDriver(file)
        fun count(sql: String) = driver.executeQuery(
            null, sql, { c -> QueryResult.Value(if (c.next().value) c.getLong(0) else null) }, 0,
        ).value
        assertEquals(6L, count("PRAGMA user_version"))
        assertEquals(2L, count("SELECT COUNT(*) FROM game_art"))
        assertEquals(1L, count("SELECT COUNT(*) FROM game_art WHERE found = 0 AND platform = 'PSN'"))
        val art = SqlGameArtRepository(LogrosDatabase(driver), Dispatchers.Unconfined)
        val steam = GameKey(Platform.STEAM, "620")
        assertEquals(mapOf(steam to GameArt(9L, "h", "l", "p", null)), art.observeArt().first())
        art.saveFound(steam, someArt, now)
        assertEquals(mapOf(steam to someArt), art.observeArt().first())
        driver.close()
    }
}
