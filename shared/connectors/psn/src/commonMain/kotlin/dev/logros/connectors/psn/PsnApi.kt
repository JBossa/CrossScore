package dev.logros.connectors.psn

import dev.logros.connectors.common.apiGet
import dev.logros.connectors.common.decodeOrUnexpected
import dev.logros.core.connector.ConnectorError
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.time.Clock

const val PSN_PRIVATE_MESSAGE = "PlayStation no permite ver tus trofeos. Revisa la privacidad de tu cuenta."

private const val PSN_TROPHY_LANGUAGE = "es-419"
private const val REFRESH_MARGIN_MS = 60_000L

/** Acepta un número o un texto con número; cualquier otra cosa es nulo. */
internal object LenientLongSerializer : KSerializer<Long?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("LenientLong", PrimitiveKind.LONG)

    override fun deserialize(decoder: Decoder): Long? {
        val element = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return null
        if (element is JsonNull || element !is JsonPrimitive) return null
        return element.longOrNull ?: element.content.trim().toLongOrNull()
    }

    override fun serialize(encoder: Encoder, value: Long?) {
        if (value == null) encoder.encodeNull() else encoder.encodeLong(value)
    }
}

@Serializable
internal data class PsnTrophySummaryDto(
    val accountId: String? = null,
    @Serializable(with = LenientLongSerializer::class) val trophyLevel: Long? = null,
    @Serializable(with = LenientLongSerializer::class) val progress: Long? = null,
    @Serializable(with = LenientLongSerializer::class) val tier: Long? = null,
    val earnedTrophies: PsnEarnedDto? = null,
)

@Serializable
internal data class PsnEarnedDto(
    @Serializable(with = LenientLongSerializer::class) val bronze: Long? = null,
    @Serializable(with = LenientLongSerializer::class) val silver: Long? = null,
    @Serializable(with = LenientLongSerializer::class) val gold: Long? = null,
    @Serializable(with = LenientLongSerializer::class) val platinum: Long? = null,
)

@Serializable
internal data class PsnProfileDto(
    val onlineId: String? = null,
    val avatars: List<PsnAvatarDto> = emptyList(),
)

@Serializable
internal data class PsnAvatarDto(val size: String? = null, val url: String? = null)

/**
 * Llamadas HTTP a la API móvil de PSN. Antes de cada llamada garantiza un access token vigente
 * (renueva y guarda si le quedan menos de 60 s) y ante un 401 renueva una vez y reintenta.
 * Los tokens solo viajan en el encabezado Authorization; nunca en URLs ni mensajes.
 * Un [Mutex] serializa la renovación para que dos llamadas concurrentes no gasten el mismo refresh token.
 */
internal class PsnApi(
    private val http: HttpClient,
    private val store: PsnTokenStore,
    private val clock: Clock,
) {
    private val auth = PsnAuth(http, clock)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val refreshLock = Mutex()

    suspend fun trophySummary(): PsnTrophySummaryDto =
        decode(get("$PSN_API_BASE/trophy/v1/users/me/trophySummary", trophy = true))

    suspend fun profile(accountId: String): PsnProfileDto =
        decode(get("$PSN_API_BASE/userProfile/v1/internal/users/$accountId/profiles", trophy = false))

    private suspend inline fun <reified T> decode(body: String): T = json.decodeOrUnexpected<T>(PSN_SERVICE, body)

    private suspend fun get(url: String, trophy: Boolean): String {
        var access = freshAccessToken()
        var retried = false
        while (true) {
            val response = http.apiGet(PSN_SERVICE, url) {
                header(HttpHeaders.Authorization, "Bearer $access")
                if (trophy) header(HttpHeaders.AcceptLanguage, PSN_TROPHY_LANGUAGE)
            }
            when (response.status) {
                in 200..299 -> return response.body
                401 -> {
                    if (retried) throw ConnectorError.Unauthorized(PSN_SESSION_EXPIRED_MESSAGE)
                    retried = true
                    access = forceRefresh()
                }
                403 -> throw ConnectorError.Unauthorized(PSN_PRIVATE_MESSAGE)
                else -> throw ConnectorError.Unexpected("PSN respondió HTTP ${response.status}")
            }
        }
    }

    private suspend fun loadOrExpired(): PsnTokens =
        store.load() ?: throw ConnectorError.Unauthorized(PSN_SESSION_EXPIRED_MESSAGE)

    private suspend fun freshAccessToken(): String = refreshLock.withLock {
        val tokens = loadOrExpired()
        if (tokens.accessExpiresAt - clock.now().toEpochMilliseconds() < REFRESH_MARGIN_MS) renew(tokens) else tokens.accessToken
    }

    private suspend fun forceRefresh(): String = refreshLock.withLock { renew(loadOrExpired()) }

    /** Renueva y guarda el refresh token nuevo ANTES de devolver el access token para usarlo. */
    private suspend fun renew(tokens: PsnTokens): String {
        val fresh = auth.refresh(tokens.refreshToken)
        store.save(fresh)
        return fresh.accessToken
    }
}
