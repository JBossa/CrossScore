package dev.logros.data.db

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.io.File
import java.util.Properties

actual class DriverFactory {
    actual fun createDriver(): SqlDriver {
        val base = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
            ?: (System.getProperty("user.home") + File.separator + ".config")
        val dir = File(base, "logros").apply { mkdirs() }
        return createVersionedDriver(File(dir, "logros.db"))
    }
}

/**
 * Abre la base con versionado por `PRAGMA user_version`: si es nueva crea el esquema, y si su
 * versión es menor que [LogrosDatabase.Schema] aplica las migraciones (`.sqm`) pendientes.
 */
internal fun createVersionedDriver(file: File): SqlDriver {
    if (isLegacyUnversioned(file)) {
        // Base de desarrollo creada antes del versionado (user_version 0 con tablas): es una caché
        // que se vuelve a llenar al sincronizar (los secretos viven aparte), así que se recrea.
        listOf(file, File(file.path + "-journal"), File(file.path + "-wal"), File(file.path + "-shm"))
            .forEach { it.delete() }
    }
    return JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}", Properties(), LogrosDatabase.Schema)
}

private fun isLegacyUnversioned(file: File): Boolean {
    if (!file.exists()) return false
    val driver = JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}")
    try {
        val version = driver.longQuery("PRAGMA user_version")
        val tables = driver.longQuery("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table'")
        return version == 0L && tables > 0L
    } finally {
        driver.close()
    }
}

private fun SqlDriver.longQuery(sql: String): Long =
    executeQuery(null, sql, { c -> QueryResult.Value(if (c.next().value) c.getLong(0) else null) }, 0).value ?: 0L
