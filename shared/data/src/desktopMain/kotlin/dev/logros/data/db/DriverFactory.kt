package dev.logros.data.db

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.io.File

actual class DriverFactory {
    actual fun createDriver(): SqlDriver {
        val base = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
            ?: (System.getProperty("user.home") + File.separator + ".config")
        val dir = File(base, "logros").apply { mkdirs() }
        val file = File(dir, "logros.db")
        val isNew = !file.exists()
        val driver = JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}")
        if (isNew) LogrosDatabase.Schema.create(driver)
        return driver
    }
}
