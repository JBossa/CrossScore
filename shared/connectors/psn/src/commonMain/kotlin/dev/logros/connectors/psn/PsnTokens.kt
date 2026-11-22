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
