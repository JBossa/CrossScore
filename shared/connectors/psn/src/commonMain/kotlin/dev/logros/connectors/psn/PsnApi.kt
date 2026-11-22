package dev.logros.connectors.psn

import dev.logros.connectors.common.ApiResponse
import dev.logros.connectors.common.apiGet
import dev.logros.connectors.common.decodeOrUnexpected
import dev.logros.core.connector.ConnectorError
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.time.Clock

const val PSN_SESSION_SAVE_MESSAGE = "No se pudo guardar la sesión de PlayStation. Vuelve a vincular PSN."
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

@Serializable
internal data class PsnTitleDto(
    val npServiceName: String? = null,
    val npCommunicationId: String? = null,
    val trophyTitleName: String? = null,
    val trophyTitleIconUrl: String? = null,
    val trophyTitlePlatform: String? = null,
    val definedTrophies: PsnEarnedDto? = null,
    val earnedTrophies: PsnEarnedDto? = null,
    val lastUpdatedDateTime: String? = null,
)

@Serializable
internal data class PsnTitlesPageDto(
    val trophyTitles: List<PsnTitleDto> = emptyList(),
    @Serializable(with = LenientLongSerializer::class) val nextOffset: Long? = null,
    @Serializable(with = LenientLongSerializer::class) val totalItemCount: Long? = null,
)

@Serializable
internal data class PsnGroupDto(val trophyGroupId: String? = null, val trophyGroupName: String? = null)

@Serializable
internal data class PsnGroupsDto(val trophyGroups: List<PsnGroupDto> = emptyList())

@Serializable
internal data class PsnTrophyDto(
    @Serializable(with = LenientLongSerializer::class) val trophyId: Long? = null,
    val trophyHidden: Boolean? = null,
    val trophyType: String? = null,
    val trophyName: String? = null,
    val trophyDetail: String? = null,
    val trophyIconUrl: String? = null,
    val trophyGroupId: String? = null,
    val earned: Boolean? = null,
    val earnedDateTime: String? = null,
    val trophyEarnedRate: JsonElement? = null,
)

@Serializable
internal data class PsnTrophiesPageDto(
    val trophies: List<PsnTrophyDto> = emptyList(),
    @Serializable(with = LenientLongSerializer::class) val nextOffset: Long? = null,
    @Serializable(with = LenientLongSerializer::class) val totalItemCount: Long? = null,
)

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

    /** Todas las páginas de títulos de trofeos del usuario. */
    suspend fun trophyTitles(): List<PsnTitleDto> {
        val all = mutableListOf<PsnTitleDto>()
        var offset = 0L
        while (true) {
            val page: PsnTitlesPageDto =
                decode(get("$PSN_API_BASE/trophy/v1/users/me/trophyTitles?limit=800&offset=$offset", trophy = true))
            all += page.trophyTitles
            val total = page.totalItemCount
            val next = page.nextOffset ?: if (total != null) offset + page.trophyTitles.size else break
            if (page.trophyTitles.isEmpty() || next <= offset || (total != null && next >= total)) break
            offset = next
        }
        return all
    }

    /** Grupos del título; null si PSN responde 404 (título sin grupos). Cualquier otro fallo se propaga. */
    suspend fun trophyGroups(id: String, service: String): PsnGroupsDto? {
        val response = request("$PSN_API_BASE/trophy/v1/npCommunicationIds/$id/trophyGroups?npServiceName=$service", trophy = true)
        return when (response.status) {
            in 200..299 -> decode(response.body)
            404 -> null
            else -> throw ConnectorError.Unexpected("PSN respondió HTTP ${response.status}")
        }
    }

    suspend fun titleTrophies(id: String, service: String): List<PsnTrophyDto> =
        trophyPages("$PSN_API_BASE/trophy/v1/npCommunicationIds/$id/trophyGroups/all/trophies?npServiceName=$service")

    suspend fun earnedTrophies(id: String, service: String): List<PsnTrophyDto> =
        trophyPages("$PSN_API_BASE/trophy/v1/users/me/npCommunicationIds/$id/trophyGroups/all/trophies?npServiceName=$service")

    /** Normalmente llega todo en una respuesta; si trae nextOffset se sigue con limit/offset. */
    private suspend fun trophyPages(baseUrl: String): List<PsnTrophyDto> {
        val all = mutableListOf<PsnTrophyDto>()
        var url = baseUrl
        var offset = 0L
        while (true) {
            val page: PsnTrophiesPageDto = decode(get(url, trophy = true))
            all += page.trophies
            val next = page.nextOffset ?: break
            if (page.trophies.isEmpty() || next <= offset) break
            offset = next
            url = "$baseUrl&limit=800&offset=$offset"
        }
        return all
    }

    suspend fun profile(accountId: String): PsnProfileDto =
        decode(get("$PSN_API_BASE/userProfile/v1/internal/users/$accountId/profiles", trophy = false))

    private suspend inline fun <reified T> decode(body: String): T = json.decodeOrUnexpected<T>(PSN_SERVICE, body)

    private suspend fun get(url: String, trophy: Boolean): String {
        val response = request(url, trophy)
        if (response.status in 200..299) return response.body
        throw ConnectorError.Unexpected("PSN respondió HTTP ${response.status}")
    }

    /** Devuelve la respuesta (2xx u otro estado salvo 401/403, que se resuelven aquí). */
    private suspend fun request(url: String, trophy: Boolean): ApiResponse {
        var access = freshAccessToken()
        var retried = false
        while (true) {
            val response = http.apiGet(PSN_SERVICE, url) {
                header(HttpHeaders.Authorization, "Bearer $access")
                if (trophy) header(HttpHeaders.AcceptLanguage, PSN_TROPHY_LANGUAGE)
            }
            when (response.status) {
                401 -> {
                    if (retried) throw ConnectorError.Unauthorized(PSN_SESSION_EXPIRED_MESSAGE)
                    retried = true
                    access = forceRefresh()
                }
                403 -> throw ConnectorError.Unauthorized(PSN_PRIVATE_MESSAGE)
                else -> return response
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
    private suspend fun renew(tokens: PsnTokens): String = withContext(NonCancellable) {
        val fresh = auth.refresh(tokens.refreshToken)
        try {
            store.save(fresh)
        } catch (e: Exception) {
            // Sin mensaje original (podría arrastrar datos); el refresh token rotado se perdió: hay que re-vincular.
            throw ConnectorError.Unauthorized(PSN_SESSION_SAVE_MESSAGE)
        }
        fresh.accessToken
    }
}
