package dev.logros.connectors.xbox

import dev.logros.connectors.common.ApiResponse
import dev.logros.connectors.common.apiPostForm
import dev.logros.connectors.common.apiPostJson
import dev.logros.connectors.common.decodeOrUnexpected
import dev.logros.core.connector.ConnectorError
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.delay
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

const val XBOX_CLIENT_ID = "000000004c12ae6f"
const val XBOX_SCOPE = "service::user.auth.xboxlive.com::MBI_SSL"
const val XBOX_DEVICE_CODE_URL = "https://login.live.com/oauth20_connect.srf"
const val XBOX_TOKEN_URL = "https://login.live.com/oauth20_token.srf"
const val XBOX_USER_AUTH_URL = "https://user.auth.xboxlive.com/user/authenticate"
const val XBOX_XSTS_URL = "https://xsts.auth.xboxlive.com/xsts/authorize"
const val XBOX_LINK_PAGE = "https://www.microsoft.com/link"
const val XBOX_SERVICE = "Xbox"

const val XBOX_CODE_EXPIRED_MESSAGE = "El código venció. Vuelve a empezar."
const val XBOX_CODE_DECLINED_MESSAGE = "Se canceló el inicio de sesión en Microsoft."
const val XBOX_SESSION_EXPIRED_MESSAGE = "Tu sesión de Xbox venció. Vuelve a vincular Xbox."

private const val MAX_POLL_RETRY_AFTER_SECONDS = 60L
private const val DEVICE_GRANT = "urn:ietf:params:oauth:grant-type:device_code"
private val lenientJson = Json { ignoreUnknownKeys = true }

/** Mensaje en español para un `XErr` de XSTS. */
fun xstsErrorMessage(xerr: Long): String = when (xerr) {
    2148916233L -> "Esta cuenta Microsoft no tiene perfil de Xbox. Créalo en xbox.com e inténtalo de nuevo."
    2148916235L -> "Xbox Live no está disponible en tu país o región."
    2148916236L, 2148916237L -> "Microsoft pide verificar tu edad o tu cuenta tiene un límite de uso. Revísalo en account.microsoft.com."
    2148916238L -> "Las cuentas de menores deben estar en una familia de Microsoft para usar Xbox Live."
    else -> "No se pudo iniciar sesión en Xbox Live (código $xerr)."
}

@Serializable
private data class DeviceCodeResponse(
    @SerialName("user_code") val userCode: String,
    @SerialName("device_code") val deviceCode: String,
    @SerialName("verification_uri") val verificationUri: String = XBOX_LINK_PAGE,
    @SerialName("expires_in") val expiresIn: Int = 900,
    val interval: Int = 5,
) {
    override fun toString(): String = "DeviceCodeResponse(***)"
}

@Serializable
private data class TokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("expires_in") val expiresIn: Long,
    @SerialName("refresh_token") val refreshToken: String? = null,
) {
    override fun toString(): String = "TokenResponse(***)"
}

@Serializable
private data class PollError(val error: String? = null)

class XboxAuth(
    private val http: HttpClient,
    private val clock: Clock = Clock.System,
    private val sleep: suspend (Duration) -> Unit = { delay(it) },
) {
    // Cookie del código de dispositivo, que se reenvía al sondear. Vive solo en memoria.
    private var cookie: String? = null

    suspend fun startDeviceCode(): XboxDeviceCode {
        val r = http.apiPostForm(
            XBOX_SERVICE,
            XBOX_DEVICE_CODE_URL,
            Parameters.build {
                append("client_id", XBOX_CLIENT_ID)
                append("scope", XBOX_SCOPE)
                append("response_type", "device_code")
            },
        )
        if (r.status !in 200..299) throw ConnectorError.Unexpected("No se pudo pedir el código a Microsoft (HTTP ${r.status})")
        val d = lenientJson.decodeOrUnexpected<DeviceCodeResponse>(XBOX_SERVICE, r.body)
        cookie = r.setCookies
            .map { it.substringBefore(';').trim() }
            .filter { it.contains('=') }
            .joinToString("; ")
            .ifEmpty { null }
        return XboxDeviceCode(d.userCode, d.verificationUri, d.deviceCode, d.expiresIn, d.interval)
    }

    /**
     * Sondea hasta obtener los tokens o hasta que venza el codigo. Un fallo de red o un 429 sueltos no
     * cortan el sondeo: espera (el intervalo actual, o Retry-After si es mayor, tope 60 s) y sigue. Si al
     * vencer el plazo la ultima respuesta fue uno de esos fallos, se lanza ese fallo y no "codigo vencido".
     */
    suspend fun awaitTokens(code: XboxDeviceCode): XboxTokens {
        val deadline = clock.now().toEpochMilliseconds() + code.expiresInSeconds * 1000L
        var interval = code.intervalSeconds.coerceAtLeast(1).seconds
        var transient: ConnectorError? = null
        while (true) {
            if (clock.now().toEpochMilliseconds() >= deadline) {
                throw transient ?: ConnectorError.Unauthorized(XBOX_CODE_EXPIRED_MESSAGE)
            }
            val r = try {
                http.apiPostForm(
                    XBOX_SERVICE,
                    "$XBOX_TOKEN_URL?client_id=${XBOX_CLIENT_ID.encodeURLParameter()}",
                    Parameters.build {
                        append("client_id", XBOX_CLIENT_ID)
                        append("device_code", code.deviceCode)
                        append("grant_type", DEVICE_GRANT)
                    },
                ) { cookie?.let { header(HttpHeaders.Cookie, it) } }
            } catch (e: ConnectorError.Network) {
                transient = e
                sleep(interval)
                continue
            } catch (e: ConnectorError.RateLimited) {
                transient = e
                val retryAfter = e.retryAfterSeconds?.coerceIn(0, MAX_POLL_RETRY_AFTER_SECONDS)?.seconds ?: Duration.ZERO
                sleep(maxOf(interval, retryAfter))
                continue
            }
            transient = null
            if (r.status in 200..299) return tokensFrom(r, previousRefresh = null, base = null)
            when (val err = errorOf(r)) {
                "authorization_pending" -> Unit
                "slow_down" -> interval += 5.seconds
                "expired_token" -> throw ConnectorError.Unauthorized(XBOX_CODE_EXPIRED_MESSAGE)
                "authorization_declined", "access_denied" -> throw ConnectorError.Unauthorized(XBOX_CODE_DECLINED_MESSAGE)
                else -> throw ConnectorError.Unexpected("Respuesta inesperada de $XBOX_SERVICE (HTTP ${r.status}${if (err != null) ", $err" else ""})")
            }
            sleep(interval)
        }
    }

    suspend fun refreshAccess(t: XboxTokens): XboxTokens {
        val r = http.apiPostForm(
            XBOX_SERVICE,
            XBOX_TOKEN_URL,
            Parameters.build {
                append("client_id", XBOX_CLIENT_ID)
                append("grant_type", "refresh_token")
                append("refresh_token", t.refreshToken)
                append("scope", XBOX_SCOPE)
            },
        )
        if (r.status == 400 || r.status == 401) throw ConnectorError.Unauthorized(XBOX_SESSION_EXPIRED_MESSAGE)
        if (r.status !in 200..299) throw ConnectorError.Unexpected("Respuesta inesperada de $XBOX_SERVICE (HTTP ${r.status})")
        return tokensFrom(r, previousRefresh = t.refreshToken, base = t)
    }

    suspend fun authorizeXsts(t: XboxTokens): XboxTokens =
        authorizeXstsOrNull(t) ?: throw ConnectorError.Unauthorized(XBOX_SESSION_EXPIRED_MESSAGE)

    /**
     * Como [authorizeXsts], pero devuelve null si el user token rechaza el access token (400/401/403):
     * quien llama puede renovar el access token y reintentar una vez.
     */
    internal suspend fun authorizeXstsOrNull(t: XboxTokens): XboxTokens? {
        val userBody = buildJsonObject {
            put("RelyingParty", "http://auth.xboxlive.com")
            put("TokenType", "JWT")
            putJsonObject("Properties") {
                put("AuthMethod", "RPS")
                put("SiteName", "user.auth.xboxlive.com")
                put("RpsTicket", "t=${t.accessToken}")
            }
        }.toString()
        val ur = http.apiPostJson(XBOX_SERVICE, XBOX_USER_AUTH_URL, userBody) {
            header("x-xbl-contract-version", "1")
            header(HttpHeaders.Accept, "application/json")
        }
        if (ur.status == 400 || ur.status == 401 || ur.status == 403) return null
        if (ur.status !in 200..299) throw ConnectorError.Unexpected("Respuesta inesperada de $XBOX_SERVICE (HTTP ${ur.status})")
        val userObj = parseObject(ur.body)
        val userToken = userObj.string("Token") ?: throw ConnectorError.Unexpected("Respuesta inesperada de $XBOX_SERVICE")

        val xstsBody = buildJsonObject {
            put("RelyingParty", "http://xboxlive.com")
            put("TokenType", "JWT")
            putJsonObject("Properties") {
                putJsonArray("UserTokens") { add(JsonPrimitive(userToken)) }
                put("SandboxId", "RETAIL")
            }
        }.toString()
        val xr = http.apiPostJson(XBOX_SERVICE, XBOX_XSTS_URL, xstsBody) {
            header("x-xbl-contract-version", "1")
            header(HttpHeaders.Accept, "application/json")
        }
        if (xr.status !in 200..299) {
            val xerr = xerrOf(xr)
            if (xerr != null) throw ConnectorError.Unauthorized(xstsErrorMessage(xerr))
            if (xr.status == 401 || xr.status == 403) throw ConnectorError.Unauthorized(XBOX_SESSION_EXPIRED_MESSAGE)
            throw ConnectorError.Unexpected("Respuesta inesperada de $XBOX_SERVICE (HTTP ${xr.status})")
        }
        val xo = parseObject(xr.body)
        val xsts = xo.string("Token") ?: throw ConnectorError.Unexpected("Respuesta inesperada de $XBOX_SERVICE")
        val notAfter = xo.string("NotAfter")?.let {
            try { Instant.parse(it).toEpochMilliseconds() } catch (e: Exception) { null }
        } ?: throw ConnectorError.Unexpected("Respuesta inesperada de $XBOX_SERVICE")
        val claims = firstClaims(xo)
        return t.copy(
            userToken = userToken,
            xsts = xsts,
            xstsExpiresAt = notAfter,
            userHash = claims?.string("uhs") ?: firstClaims(userObj)?.string("uhs"),
            xuid = claims?.string("xid"),
        )
    }

    private fun firstClaims(o: JsonObject): JsonObject? =
        ((o["DisplayClaims"] as? JsonObject)?.get("xui") as? JsonArray)?.firstOrNull() as? JsonObject

    private fun tokensFrom(r: ApiResponse, previousRefresh: String?, base: XboxTokens?): XboxTokens {
        val tr = lenientJson.decodeOrUnexpected<TokenResponse>(XBOX_SERVICE, r.body)
        val refresh = tr.refreshToken ?: previousRefresh
            ?: throw ConnectorError.Unexpected("Respuesta inesperada de $XBOX_SERVICE")
        val expires = clock.now().toEpochMilliseconds() + tr.expiresIn * 1000L
        return base?.copy(refreshToken = refresh, accessToken = tr.accessToken, accessExpiresAt = expires)
            ?: XboxTokens(refresh, tr.accessToken, expires, null, null, 0, null, null)
    }

    private fun errorOf(r: ApiResponse): String? =
        try { lenientJson.decodeFromString<PollError>(r.body).error } catch (e: Exception) { null }

    /** `XErr` del cuerpo (número) o del encabezado `x-err`. */
    private fun xerrOf(r: ApiResponse): Long? {
        val fromBody = try {
            (lenientJson.parseToJsonElement(r.body) as? JsonObject)?.get("XErr")?.jsonPrimitive?.longOrNull
        } catch (e: Exception) {
            null
        }
        return fromBody ?: r.xErr?.trim()?.toLongOrNull()
    }

    private fun parseObject(body: String): JsonObject =
        try { lenientJson.parseToJsonElement(body).jsonObject } catch (e: Exception) {
            throw ConnectorError.Unexpected("Respuesta inesperada de $XBOX_SERVICE")
        }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
}
