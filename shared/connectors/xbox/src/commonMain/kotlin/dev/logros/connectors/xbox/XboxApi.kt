package dev.logros.connectors.xbox

import dev.logros.connectors.common.ApiResponse
import dev.logros.connectors.common.apiGet
import dev.logros.connectors.common.decodeOrUnexpected
import dev.logros.core.connector.ConnectorError
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock

const val XBOX_PROFILE_BASE = "https://profile.xboxlive.com"
const val XBOX_TITLEHUB_BASE = "https://titlehub.xboxlive.com"
const val XBOX_ACHIEVEMENTS_BASE = "https://achievements.xboxlive.com"
const val XBOX_SESSION_SAVE_MESSAGE = "No se pudo guardar la sesión de Xbox. Vuelve a vincular Xbox."
const val XBOX_PRIVATE_MESSAGE = "Xbox no permite ver tus logros. Revisa la privacidad de tu cuenta en xbox.com."

private const val XBOX_LANGUAGE = "es-CO"
private const val REFRESH_MARGIN_MS = 60_000L

private val TITLEHUB_HEADERS = mapOf(
    "x-xbl-client-name" to "XboxApp",
    "x-xbl-client-type" to "UWA",
    "x-xbl-client-version" to "39.39.22001.0",
)

@Serializable
internal data class XboxProfileResponseDto(val profileUsers: List<XboxProfileUserDto> = emptyList())

@Serializable
internal data class XboxProfileUserDto(
    val id: String? = null,
    val settings: List<XboxSettingDto> = emptyList(),
)

@Serializable
internal data class XboxSettingDto(val id: String? = null, val value: JsonElement? = null)

@Serializable
internal data class XboxTitleHistoryDto(val titles: List<XboxTitleDto> = emptyList(), val pagingInfo: XboxPagingDto? = null)

@Serializable
internal data class XboxPagingDto(val continuationToken: String? = null, val totalRecords: Int? = null)

@Serializable
internal data class XboxTitleDto(
    val titleId: String? = null,
    val name: String? = null,
    val type: String? = null,
    val devices: List<String> = emptyList(),
    val displayImage: String? = null,
    val titleHistory: XboxTitleHistoryInfoDto? = null,
    val achievement: XboxTitleAchievementDto? = null,
)

@Serializable
internal data class XboxTitleHistoryInfoDto(val lastTimePlayed: String? = null)

@Serializable
internal data class XboxTitleAchievementDto(
    val currentAchievements: Int? = null,
    val totalAchievements: Int? = null,
    val totalGamerscore: Int? = null,
    val sourceVersion: Int? = null,
)

@Serializable
internal data class XboxModernAchievementsDto(
    val achievements: List<XboxModernAchievementDto> = emptyList(),
    val pagingInfo: XboxPagingDto? = null,
)

@Serializable
internal data class XboxModernAchievementDto(
    val id: String? = null,
    val name: String? = null,
    val description: String? = null,
    val lockedDescription: String? = null,
    val progressState: String? = null,
    val progression: XboxProgressionDto? = null,
    val mediaAssets: List<XboxMediaAssetDto> = emptyList(),
    val rewards: List<XboxRewardDto> = emptyList(),
    val isSecret: Boolean = false,
    val rarity: XboxRarityDto? = null,
)

@Serializable
internal data class XboxProgressionDto(val timeUnlocked: String? = null)

@Serializable
internal data class XboxMediaAssetDto(val type: String? = null, val url: String? = null)

@Serializable
internal data class XboxRewardDto(val type: String? = null, val value: String? = null)

@Serializable
internal data class XboxRarityDto(val currentPercentage: Double? = null)

@Serializable
internal data class Xbox360AchievementsDto(
    val achievements: List<Xbox360AchievementDto> = emptyList(),
    val pagingInfo: XboxPagingDto? = null,
)

@Serializable
internal data class Xbox360AchievementDto(
    val id: Int? = null,
    val name: String? = null,
    val description: String? = null,
    val lockedDescription: String? = null,
    val gamerscore: Int? = null,
    val isSecret: Boolean = false,
    val timeUnlocked: String? = null,
)

/** Credenciales vigentes para una llamada. El XSTS nunca sale de [XboxApi] salvo en el encabezado. */
private class Credentials(val userHash: String, val xsts: String, val xuid: String?)

/**
 * Llamadas HTTP autenticadas a Xbox Live. Antes de cada llamada garantiza un XSTS vigente
 * (renueva la cadena access -> user token -> XSTS si hace falta y guarda ANTES de usarla) y ante
 * un 401 renueva una vez y reintenta. Los tokens solo viajan en el encabezado Authorization.
 * Un [Mutex] serializa las renovaciones para no gastar dos veces el mismo refresh token.
 */
internal class XboxApi(
    private val client: HttpClient,
    private val store: XboxTokenStore,
    private val clock: Clock,
) {
    private val auth = XboxAuth(client, clock)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val refreshLock = Mutex()

    /** Primer usuario del perfil y el xuid con el que se pidió. */
    suspend fun profile(): Pair<XboxProfileUserDto, String?> {
        var xuid: String? = null
        val response = request(contract = "3") { c ->
            xuid = c.xuid
            val id = c.xuid ?: throw ConnectorError.Unauthorized(XBOX_SESSION_EXPIRED_MESSAGE)
            "$XBOX_PROFILE_BASE/users/xuid($id)/profile/settings?settings=Gamertag,GameDisplayPicRaw,Gamerscore"
        }
        val dto: XboxProfileResponseDto = json.decodeOrUnexpected(XBOX_SERVICE, ok(response))
        val user = dto.profileUsers.firstOrNull() ?: throw ConnectorError.Unexpected("Respuesta inesperada de $XBOX_SERVICE")
        return user to xuid
    }

    /** Historial de titulos (titlehub, contrato 2 con encabezados de cliente de la app de Xbox). */
    suspend fun titleHistory(): XboxTitleHistoryDto {
        val response = request(contract = "2", extraHeaders = TITLEHUB_HEADERS) { c ->
            val id = c.xuid ?: throw ConnectorError.Unauthorized(XBOX_SESSION_EXPIRED_MESSAGE)
            "$XBOX_TITLEHUB_BASE/users/xuid($id)/titles/titlehistory/decoration/achievement,image?maxItems=1000"
        }
        return json.decodeOrUnexpected(XBOX_SERVICE, ok(response))
    }

    /** Logros modernos de un titulo (contrato 2), todas las paginas. */
    suspend fun modernAchievements(titleId: String): List<XboxModernAchievementDto> =
        pages("2", { id -> "$XBOX_ACHIEVEMENTS_BASE/users/xuid($id)/achievements?titleId=$titleId&maxItems=1000" }) { body ->
            val page: XboxModernAchievementsDto = json.decodeOrUnexpected(XBOX_SERVICE, body)
            page.achievements to page.pagingInfo?.continuationToken
        }.distinctBy { it.id }

    /** Xbox 360 (contrato 1): todos los logros del titulo. */
    suspend fun achievements360All(titleId: String): List<Xbox360AchievementDto> = legacy360(titleId, "titleachievements")

    /** Xbox 360 (contrato 1): solo los logros ganados. */
    suspend fun achievements360Earned(titleId: String): List<Xbox360AchievementDto> = legacy360(titleId, "achievements")

    private suspend fun legacy360(titleId: String, path: String): List<Xbox360AchievementDto> =
        pages("1", { id -> "$XBOX_ACHIEVEMENTS_BASE/users/xuid($id)/$path?titleId=$titleId&maxItems=1000" }) { body ->
            val page: Xbox360AchievementsDto = json.decodeOrUnexpected(XBOX_SERVICE, body)
            page.achievements to page.pagingInfo?.continuationToken
        }.distinctBy { it.id }

    /**
     * Sigue `continuationToken` (codificado en la URL) hasta que no venga o se repita. Una pagina con
     * token repetido ya se agrego: quien llama descarta duplicados por id.
     */
    private suspend fun <T> pages(
        contract: String,
        baseUrl: (xuid: String) -> String,
        decode: (body: String) -> Pair<List<T>, String?>,
    ): List<T> {
        val all = mutableListOf<T>()
        val seen = mutableSetOf<String>()
        var token: String? = null
        while (true) {
            val t = token
            val response = request(contract) { c ->
                val id = c.xuid ?: throw ConnectorError.Unauthorized(XBOX_SESSION_EXPIRED_MESSAGE)
                val base = baseUrl(id)
                if (t == null) base else "$base&continuationToken=${t.encodeURLParameter()}"
            }
            val (items, nextToken) = decode(ok(response))
            all += items
            val next = nextToken?.takeIf { it.isNotBlank() } ?: break
            if (!seen.add(next)) break
            token = next
        }
        return all
    }

    private fun ok(response: ApiResponse): String {
        if (response.status in 200..299) return response.body
        throw ConnectorError.Unexpected("Xbox respondió HTTP ${response.status}")
    }

    /** Devuelve la respuesta (2xx u otro estado salvo 401/403, que se resuelven aquí). */
    private suspend fun request(
        contract: String,
        extraHeaders: Map<String, String> = emptyMap(),
        url: (Credentials) -> String,
    ): ApiResponse {
        var creds = freshCredentials()
        var retried = false
        while (true) {
            val response = client.apiGet(XBOX_SERVICE, url(creds)) {
                header(HttpHeaders.Authorization, "XBL3.0 x=${creds.userHash};${creds.xsts}")
                header("x-xbl-contract-version", contract)
                header(HttpHeaders.AcceptLanguage, XBOX_LANGUAGE)
                extraHeaders.forEach { (k, v) -> header(k, v) }
            }
            when (response.status) {
                401 -> {
                    if (retried) throw ConnectorError.Unauthorized(XBOX_SESSION_EXPIRED_MESSAGE)
                    retried = true
                    creds = forceRenew(creds.xsts)
                }
                403 -> throw ConnectorError.Unauthorized(XBOX_PRIVATE_MESSAGE)
                else -> return response
            }
        }
    }

    private suspend fun loadOrExpired(): XboxTokens {
        val tokens = try {
            store.load()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        return tokens ?: throw ConnectorError.Unauthorized(XBOX_SESSION_EXPIRED_MESSAGE)
    }

    private fun expiresSoon(at: Long): Boolean = at - clock.now().toEpochMilliseconds() < REFRESH_MARGIN_MS

    private suspend fun freshCredentials(): Credentials = refreshLock.withLock {
        val tokens = loadOrExpired()
        val current = if (tokens.xsts == null || expiresSoon(tokens.xstsExpiresAt)) renew(tokens) else tokens
        credentialsOf(current)
    }

    /** Ante un 401: renueva una vez, salvo que otra llamada ya renovó el XSTS que falló. */
    private suspend fun forceRenew(failedXsts: String): Credentials = refreshLock.withLock {
        val tokens = loadOrExpired()
        credentialsOf(if (tokens.xsts != null && tokens.xsts != failedXsts) tokens else renew(tokens))
    }

    private fun credentialsOf(t: XboxTokens): Credentials {
        val xsts = t.xsts
        val uhs = t.userHash
        if (xsts == null || uhs == null) throw ConnectorError.Unexpected("Respuesta inesperada de $XBOX_SERVICE")
        return Credentials(uhs, xsts, t.xuid)
    }

    /**
     * Renueva el access token si hace falta y luego la cadena Xbox; guarda cada paso ANTES de usarlo.
     * Si el user token rechaza un access token aun vigente por reloj (revocado o caducado antes de
     * tiempo), renueva el access token una vez y repite la cadena antes de dar la sesion por vencida.
     */
    private suspend fun renew(tokens: XboxTokens): XboxTokens = withContext(NonCancellable) {
        var t = tokens
        var refreshed = false
        if (expiresSoon(t.accessExpiresAt)) {
            t = auth.refreshAccess(t)
            persist(t)
            refreshed = true
        }
        var chained = auth.authorizeXstsOrNull(t)
        if (chained == null && !refreshed) {
            t = auth.refreshAccess(t)
            persist(t)
            chained = auth.authorizeXstsOrNull(t)
        }
        t = chained ?: throw ConnectorError.Unauthorized(XBOX_SESSION_EXPIRED_MESSAGE)
        persist(t)
        t
    }

    private suspend fun persist(t: XboxTokens) {
        try {
            store.save(t)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Sin mensaje original (podría arrastrar datos); el refresh token rotado se perdió: hay que re-vincular.
            throw ConnectorError.Unauthorized(XBOX_SESSION_SAVE_MESSAGE)
        }
    }
}
