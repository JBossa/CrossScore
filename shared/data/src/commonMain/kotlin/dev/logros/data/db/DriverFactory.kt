package dev.logros.data.db

import app.cash.sqldelight.db.SqlDriver

/** Crea el driver SQLite de cada plataforma, con el esquema ya aplicado. */
expect class DriverFactory {
    fun createDriver(): SqlDriver
}
