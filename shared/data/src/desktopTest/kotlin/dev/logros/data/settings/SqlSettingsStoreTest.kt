package dev.logros.data.settings

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.db.createVersionedDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.io.path.createTempDirectory
import kotlin.io.path.div
import kotlin.test.Test
import kotlin.test.assertEquals

class SqlSettingsStoreTest {
    @Test
    fun putObserveAndDelete() = runBlocking {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { LogrosDatabase.Schema.create(it) }
        val store = SqlSettingsStore(LogrosDatabase(driver), Dispatchers.Unconfined)
        assertEquals(null, store.observe("a").first())
        store.put("a", "1")
        assertEquals("1", store.observe("a").first())
        store.put("a", "2")
        assertEquals("2", store.observe("a").first())
        store.put("a", null)
        assertEquals(null, store.observe("a").first())
        driver.close()
    }

    @Test
    fun migrationFromVersion2KeepsData() {
        val file = (createTempDirectory("logros-db") / "logros.db").toFile()
        java.io.File("src/commonMain/sqldelight/databases/2.db").copyTo(file, overwrite = true)
        JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}").apply {
            execute(null, "PRAGMA user_version = 2", 0)
            execute(null, "INSERT INTO account(platform, external_id, username, avatar_url, native_stats) VALUES ('STEAM', '1', 'ana', NULL, '{}')", 0)
            close()
        }
        val driver = createVersionedDriver(file)
        fun count(sql: String) = driver.executeQuery(
            null, sql, { c -> QueryResult.Value(if (c.next().value) c.getLong(0) else null) }, 0,
        ).value
        assertEquals(3L, LogrosDatabase.Schema.version)
        assertEquals(1L, count("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'app_setting'"))
        assertEquals(1L, count("SELECT COUNT(*) FROM account"))
        driver.close()
    }
}
