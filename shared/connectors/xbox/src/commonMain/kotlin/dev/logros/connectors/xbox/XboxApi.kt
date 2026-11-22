package dev.logros.connectors.xbox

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
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock

const val XBOX_PROFILE_BASE = "https://profile.xboxlive.com"
const val XBOX_SESSION_SAVE_MESSAGE = "No se pudo guardar la sesión de Xbox. Vuelve a vincular Xbox."
const val XBOX_PRIVATE_MESSAGE = "Xbox no permite ver tus logros. Revisa la privacidad de tu cuenta en xbox.com."

private const val XBOX_LANGUAGE = "es-CO"
private const val REFRESH_MARGIN_MS = 60_000L

@Serializable
internal data class XboxProfileResponseDto(val profileUsers: List<XboxProfileUserDto> = emptyList())

@Serializable
internal data class XboxProfileUserDto(
    val id: String? = null,
    val settings: List<XboxSettingDto> = emptyList(),
)

@Serializable
internal data class XboxSettingDto(val id: String? = null, val value: JsonElement? = null)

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

    private fun ok(response: ApiResponse): String {
        if (response.status in 200..299) return response.body
        throw ConnectorError.Unexpected("Xbox respondió HTTP ${response.status}")
    }

    /** Devuelve la respuesta (2xx u otro estado salvo 401/403, que se resuelven aquí). */
    private suspend fun request(contract: String, url: (Credentials) -> String): ApiResponse {
        var creds = freshCredentials()
        var retried = false
        while (true) {
            val response = client.apiGet(XBOX_SERVICE, url(creds)) {
                header(HttpHeaders.Authorization, "XBL3.0 x=${creds.userHash};${creds.xsts}")
                header("x-xbl-contract-version", contract)
                header(HttpHeaders.AcceptLanguage, XBOX_LANGUAGE)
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

    /** Renueva el access token si hace falta y luego la cadena Xbox; guarda cada paso ANTES de usarlo. */
    private suspend fun renew(tokens: XboxTokens): XboxTokens = withContext(NonCancellable) {
        var t = tokens
        if (expiresSoon(t.accessExpiresAt)) {
            t = auth.refreshAccess(t)
            persist(t)
        }
        t = auth.authorizeXsts(t)
        persist(t)
        t
    }

    private suspend fun persist(t: XboxTokens) {
        try {
            store.save(t)
        } catch (e: Exception) {
            // Sin mensaje original (podría arrastrar datos); el refresh token rotado se perdió: hay que re-vincular.
            throw ConnectorError.Unauthorized(XBOX_SESSION_SAVE_MESSAGE)
        }
    }
}
