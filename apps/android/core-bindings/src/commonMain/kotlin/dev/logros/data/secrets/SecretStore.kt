package dev.logros.data.secrets

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Almacén de secretos del usuario (claves de API, tokens). Nunca registrar los valores. */
interface SecretStore {
    suspend fun get(key: String): String?
    suspend fun put(key: String, value: String)
    suspend fun remove(key: String)
}

object SecretKeys {
    const val RA_USERNAME = "ra.username"
    const val RA_API_KEY = "ra.apiKey"
    const val STEAM_ID = "steam.id"
    const val STEAM_API_KEY = "steam.apiKey"
    const val PSN_TOKENS = "psn.tokens"
    const val XBOX_TOKENS = "xbox.tokens"
    const val SGDB_API_KEY = "sgdb.apiKey"
}

/** Implementación en memoria, para pruebas. */
class InMemorySecretStore : SecretStore {
    private val mutex = Mutex()
    private val map = mutableMapOf<String, String>()

    override suspend fun get(key: String): String? = mutex.withLock { map[key] }

    override suspend fun put(key: String, value: String) = mutex.withLock {
        map[key] = value
    }

    override suspend fun remove(key: String) = mutex.withLock {
        map.remove(key)
        Unit
    }
}
