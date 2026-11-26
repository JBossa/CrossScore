package dev.logros.data.settings

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToOneOrNull
import dev.logros.data.db.LogrosDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Ajustes de la app guardados en el equipo (clave/valor). `put(key, null)` borra la clave. */
interface SettingsStore {
    fun observe(key: String): Flow<String?>
    suspend fun put(key: String, value: String?)
}

class SqlSettingsStore(
    db: LogrosDatabase,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : SettingsStore {
    private val q = db.logrosQueries

    override fun observe(key: String): Flow<String?> =
        q.selectSetting(key).asFlow().mapToOneOrNull(dispatcher)

    override suspend fun put(key: String, value: String?): Unit = withContext(dispatcher) {
        if (value == null) q.deleteSetting(key) else q.upsertSetting(key, value)
        Unit
    }
}

/** Implementación en memoria, para pruebas. */
class InMemorySettingsStore : SettingsStore {
    private val map = MutableStateFlow<Map<String, String>>(emptyMap())
    override fun observe(key: String): Flow<String?> = map.map { it[key] }
    override suspend fun put(key: String, value: String?) {
        map.value = if (value == null) map.value - key else map.value + (key to value)
    }
}
