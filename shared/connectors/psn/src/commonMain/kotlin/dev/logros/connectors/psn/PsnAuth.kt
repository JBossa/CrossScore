package dev.logros.connectors.psn

import dev.logros.connectors.common.apiGet
import dev.logros.connectors.common.apiPostForm
import dev.logros.connectors.common.decodeOrUnexpected
import dev.logros.core.connector.ConnectorError
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.http.encodeURLParameter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Clock

const val PSN_CLIENT_ID = "09515159-7237-4370-9b40-3806e67c0891"
const val PSN_BASIC_AUTH = "Basic MDk1MTUxNTktNzIzNy00MzcwLTliNDAtMzgwNmU2N2MwODkxOnVjUGprYTV0bnRCMktxc1A="
const val PSN_REDIRECT_URI = "com.scee.psxandroid.scecompcall://redirect"
const val PSN_SCOPE = "psn:mobile.v2.core psn:clientapp"
const val PSN_AUTH_BASE = "https://ca.account.sony.com/api/authz/v3/oauth"
const val PSN_API_BASE = "https://m.np.playstation.com/api"
const val PSN_NPSSO_PAGE = "https://ca.account.sony.com/api/v1/ssocookie"
const val PSN_WEB_LOGIN = "https://www.playstation.com"
const val PSN_SERVICE = "PlayStation"

const val PSN_INVALID_NPSSO_MESSAGE = "El código NPSSO no es válido o ya venció. Inicia sesión en playstation.com y cópialo otra vez."
const val PSN_SESSION_EXPIRED_MESSAGE = "Tu sesión de PlayStation venció. Vuelve a vincular PSN."

private val lenientJson = Json { ignoreUnknownKeys = true }

/** Acepta el NPSSO tal cual, entre comillas o el JSON {"npsso":"…"} completo de la página ssocookie. */
fun cleanNpsso(input: String): String {
    val t = input.trim()
    if (t.startsWith("{")) {
        try {
            val value = (lenientJson.parseToJsonElement(t) as? JsonObject)?.get("npsso") as? JsonPrimitive
            if (value != null && value.isString) return value.content.trim()
        } catch (e: Exception) {
            // Se sigue con el texto tal cual; no se propaga el contenido.
        }
    }
    return t.trim().trim('"', '\'').trim()
}

/** Extrae el código de una URL de redirección `com.scee.psxandroid.scecompcall://redirect/?code=…`; null si no lo trae. */
fun psnCodeFromRedirect(url: String): String? {
    val query = url.substringAfter('?', "").substringBefore('#')
    if (query.isEmpty()) return null
    return query.split('&')
        .firstOrNull { it.startsWith("code=") }
        ?.substringAfter('=')
        ?.takeIf { it.isNotEmpty() }
}

@Serializable
private data class TokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("expires_in") val expiresIn: Long,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("refresh_token_expires_in") val refreshExpiresIn: Long,
) {
    override fun toString(): String = "TokenResponse(***)"
}

/** URL `authorize` de Sony; la usan `codeFromNpsso` (con cookie) y el WebView de Android (sin cookie). */
fun psnAuthorizeUrl(): String =
    "$PSN_AUTH_BASE/authorize?access_type=offline&client_id=$PSN_CLIENT_ID" +
        "&redirect_uri=${PSN_REDIRECT_URI.encodeURLParameter()}&response_type=code&scope=${PSN_SCOPE.encodeURLParameter()}"

class PsnAuth(private val http: HttpClient, private val clock: Clock = Clock.System) {
    private val noRedirects by lazy { http.config { followRedirects = false } }

    suspend fun codeFromNpsso(npsso: String): String {
        val response = noRedirects.apiGet(
            PSN_SERVICE,
            psnAuthorizeUrl(),
        ) { header(HttpHeaders.Cookie, "npsso=$npsso") }
        val code = response.location?.let(::psnCodeFromRedirect)
        return code ?: throw ConnectorError.Unauthorized(PSN_INVALID_NPSSO_MESSAGE)
    }

    suspend fun tokensFromCode(code: String): PsnTokens = requestTokens(
        Parameters.build {
            append("code", code)
            append("redirect_uri", PSN_REDIRECT_URI)
            append("grant_type", "authorization_code")
            append("token_format", "jwt")
        },
    )

    suspend fun refresh(refreshToken: String): PsnTokens = requestTokens(
        Parameters.build {
            append("refresh_token", refreshToken)
            append("grant_type", "refresh_token")
            append("token_format", "jwt")
            append("scope", PSN_SCOPE)
        },
        expiredOnFailure = true,
    )

    private suspend fun requestTokens(form: Parameters, expiredOnFailure: Boolean = false): PsnTokens {
        val response = http.apiPostForm(PSN_SERVICE, "$PSN_AUTH_BASE/token", form) {
            header(HttpHeaders.Authorization, PSN_BASIC_AUTH)
        }
        when (response.status) {
            in 200..299 -> Unit
            400, 401 -> throw ConnectorError.Unauthorized(
                if (expiredOnFailure) PSN_SESSION_EXPIRED_MESSAGE else PSN_INVALID_NPSSO_MESSAGE,
            )
            else -> throw ConnectorError.Unexpected("Respuesta inesperada de $PSN_SERVICE (HTTP ${response.status})")
        }
        val t = lenientJson.decodeOrUnexpected<TokenResponse>(PSN_SERVICE, response.body)
        val now = clock.now().toEpochMilliseconds()
        return PsnTokens(
            accessToken = t.accessToken,
            accessExpiresAt = now + t.expiresIn * 1000,
            refreshToken = t.refreshToken,
            refreshExpiresAt = now + t.refreshExpiresIn * 1000,
        )
    }
}
