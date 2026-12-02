package dev.logros.connectors.psn

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Tokens de PSN. Las expiraciones son epoch ms. Nunca muestra los tokens en toString. */
@Serializable
data class PsnTokens(
    val accessToken: String,
    val accessExpiresAt: Long,
    val refreshToken: String,
    val refreshExpiresAt: Long,
) {
    override fun toString() = "PsnTokens(***)"

    fun toJson(): String = Json.encodeToString(serializer(), this)

    companion object {
        /** null si no se puede leer (sin propagar el contenido). */
        fun fromJson(s: String): PsnTokens? =
            try {
                Json.decodeFromString(serializer(), s)
            } catch (e: Exception) {
                null
            }
    }
}

interface PsnTokenStore {
    suspend fun load(): PsnTokens?
    suspend fun save(tokens: PsnTokens)
}

/** Almacén en memoria: guarda los tokens que el conector renueva durante la validación al vincular. */
class MemoryPsnTokenStore(initial: PsnTokens? = null) : PsnTokenStore {
    private var current: PsnTokens? = initial
    override suspend fun load(): PsnTokens? = current
    override suspend fun save(tokens: PsnTokens) { current = tokens }
}
