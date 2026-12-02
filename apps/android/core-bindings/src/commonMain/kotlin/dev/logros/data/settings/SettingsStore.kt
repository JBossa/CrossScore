package dev.logros.data.settings

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** Ajustes de la app guardados en el equipo (clave/valor). `put(key, null)` borra la clave. */
interface SettingsStore {
    fun observe(key: String): Flow<String?>
    suspend fun put(key: String, value: String?)
}

/** Implementación en memoria, para pruebas. */
class InMemorySettingsStore : SettingsStore {
    private val map = MutableStateFlow<Map<String, String>>(emptyMap())

    override fun observe(key: String): Flow<String?> = map.map { it[key] }

    override suspend fun put(key: String, value: String?) {
        map.value = if (value == null) map.value - key else map.value + (key to value)
    }
}
