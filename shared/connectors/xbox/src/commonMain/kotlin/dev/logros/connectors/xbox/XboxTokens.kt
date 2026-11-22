package dev.logros.connectors.xbox

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Código de dispositivo de Microsoft. El `deviceCode` es secreto y vive solo en memoria. */
data class XboxDeviceCode(
    val userCode: String,
    val verificationUri: String,
    val deviceCode: String,
    val expiresInSeconds: Int,
    val intervalSeconds: Int,
) {
    override fun toString() = "XboxDeviceCode(userCode=$userCode, verificationUri=$verificationUri, deviceCode=***)"
}

/** Tokens de Xbox. Las expiraciones son epoch ms. Nunca muestra los tokens en toString. */
@Serializable
data class XboxTokens(
    val refreshToken: String,
    val accessToken: String,
    val accessExpiresAt: Long,
    val userToken: String?,
    val xsts: String?,
    val xstsExpiresAt: Long,
    val userHash: String?,
    val xuid: String?,
) {
    override fun toString() = "XboxTokens(***)"

    fun toJson(): String = Json.encodeToString(serializer(), this)

    companion object {
        /** null si no se puede leer (sin propagar el contenido). */
        fun fromJson(s: String): XboxTokens? =
            try {
                Json.decodeFromString(serializer(), s)
            } catch (e: Exception) {
                null
            }
    }
}

interface XboxTokenStore {
    suspend fun load(): XboxTokens?
    suspend fun save(tokens: XboxTokens)
}

/** Almacén en memoria: guarda los tokens que el conector renueva durante la validación al vincular. */
class MemoryXboxTokenStore(initial: XboxTokens? = null) : XboxTokenStore {
    private var current: XboxTokens? = initial
    override suspend fun load(): XboxTokens? = current
    override suspend fun save(tokens: XboxTokens) { current = tokens }
}
