package dev.logros.data.db

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.io.path.createTempDirectory
import kotlin.io.path.div
import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopDriverTest {
    private val file = (createTempDirectory("logros-db") / "logros.db").toFile()

    private fun SqlDriver.userVersion(): Long =
        executeQuery(null, "PRAGMA user_version", { c -> QueryResult.Value(if (c.next().value) c.getLong(0) else null) }, 0)
            .value ?: 0L

    private fun SqlDriver.gameCount(): Long =
        executeQuery(null, "SELECT COUNT(*) FROM game", { c -> QueryResult.Value(if (c.next().value) c.getLong(0) else null) }, 0)
            .value ?: 0L

    @Test
    fun newDatabaseIsCreatedWithSchemaVersion() {
        val driver = createVersionedDriver(file)
        assertEquals(LogrosDatabase.Schema.version, driver.userVersion())
        assertEquals(0L, driver.gameCount())
        driver.close()
    }

    @Test
    fun reopeningKeepsDataAndVersion() {
        createVersionedDriver(file).apply {
            LogrosDatabase(this).logrosQueries.insertGameIfAbsent("RETROACHIEVEMENTS", "1", "Sonic")
            close()
        }
        val again = createVersionedDriver(file)
        assertEquals(1L, again.gameCount())
        assertEquals(LogrosDatabase.Schema.version, again.userVersion())
        again.close()
    }

    @Test
    fun legacyUnversionedDatabaseIsRebuilt() {
        // Base creada antes del versionado: tablas presentes con user_version = 0 y columnas viejas.
        JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}").apply {
            execute(null, "CREATE TABLE game (platform TEXT NOT NULL, external_id TEXT NOT NULL, title TEXT NOT NULL)", 0)
            execute(null, "INSERT INTO game VALUES ('RETROACHIEVEMENTS', '1', 'x')", 0)
            close()
        }
        val driver = createVersionedDriver(file)
        assertEquals(LogrosDatabase.Schema.version, driver.userVersion())
        // La cache se reconstruye vacia con el esquema actual (se vuelve a llenar al sincronizar).
        assertEquals(0L, driver.gameCount())
        LogrosDatabase(driver).logrosQueries.selectDetailCounts("RETROACHIEVEMENTS", "1").executeAsOneOrNull()
        driver.close()
    }

    @Test
    fun migratesV1FileToLatest() {
        // Fixture v1: copia del snapshot confirmado de la version 1 del esquema.
        val snapshot = java.io.File("src/commonMain/sqldelight/databases/1.db")
        snapshot.copyTo(file, overwrite = true)
        JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}").apply {
            execute(null, "PRAGMA user_version = 1", 0)
            execute(null, "INSERT INTO game(platform, external_id, title) VALUES ('RETROACHIEVEMENTS', '1', 'Sonic')", 0)
            close()
        }
        val driver = createVersionedDriver(file)
        assertEquals(LogrosDatabase.Schema.version, driver.userVersion())
        assertEquals(1L, driver.gameCount())
        val tables = driver.executeQuery(
            null, "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'sync_error'",
            { c -> QueryResult.Value(if (c.next().value) c.getLong(0) else null) }, 0,
        ).value
        assertEquals(1L, tables)
        driver.close()
    }
}
