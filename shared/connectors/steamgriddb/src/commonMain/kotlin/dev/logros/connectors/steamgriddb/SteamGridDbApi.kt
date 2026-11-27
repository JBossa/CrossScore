package dev.logros.connectors.steamgriddb

import dev.logros.connectors.common.apiGet
import dev.logros.connectors.common.decodeOrUnexpected
import dev.logros.core.connector.ConnectorError
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.http.HttpHeaders
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

private const val SGDB_SERVICE = "SteamGridDB"

/**
 * Cliente mínimo de la API v2 de SteamGridDB. Devuelve `null` cuando no hay resultado
 * (404, lista vacía o `success = false`); 401/403 → Unauthorized, 429 → RateLimited,
 * fallos de transporte → Network. La clave nunca aparece en toString ni en mensajes.
 */
class SteamGridDbApi(
    private val http: HttpClient,
    private val apiKey: String,
    private val baseUrl: String = "https://www.steamgriddb.com/api/v2",
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun gameIdForSteamApp(appId: String): Long? =
        get("/games/steam/${appId.encodeURLPathPart()}")
            ?.let { json.decodeOrUnexpected<SgdbEnvelope>(SGDB_SERVICE, it) }
            ?.takeIf { it.success }?.single()?.id

    suspend fun searchGameId(term: String): Long? =
        get("/search/autocomplete/${term.encodeURLPathPart()}")
            ?.let { json.decodeOrUnexpected<SgdbEnvelope>(SGDB_SERVICE, it) }
            ?.takeIf { it.success }?.items()?.firstOrNull()?.id

    suspend fun portraitUrl(gameId: Long): String? =
        firstUrl("/grids/game/$gameId") { parameter("dimensions", "600x900") }

    suspend fun heroUrl(gameId: Long): String? = firstUrl("/heroes/game/$gameId")

    suspend fun logoUrl(gameId: Long): String? = firstUrl("/logos/game/$gameId")

    private suspend fun firstUrl(path: String, extra: HttpRequestBuilder.() -> Unit = {}): String? =
        get(path) {
            extra()
            parameter("types", "static")
            parameter("nsfw", "false")
            parameter("humor", "false")
            parameter("epilepsy", "false")
        }
            ?.let { json.decodeOrUnexpected<SgdbEnvelope>(SGDB_SERVICE, it) }
            ?.takeIf { it.success }?.items()?.firstOrNull()?.url

    /** Cuerpo de una respuesta 2xx, o null si es 404. */
    private suspend fun get(path: String, block: HttpRequestBuilder.() -> Unit = {}): String? {
        val response = http.apiGet(SGDB_SERVICE, baseUrl.trimEnd('/') + path) {
            header(HttpHeaders.Authorization, "Bearer $apiKey")
            block()
        }
        return when (response.status) {
            in 200..299 -> response.body
            404 -> null
            401, 403 -> throw ConnectorError.Unauthorized("Clave de SteamGridDB inválida")
            else -> throw ConnectorError.Unexpected("Respuesta inesperada de SteamGridDB (${response.status})")
        }
    }

    override fun toString(): String = "SteamGridDbApi(baseUrl=$baseUrl)"
}

/**
 * `data` puede venir como objeto, lista (incluso vacía) o null según el endpoint. Ausente, null o
 * lista vacía significan «sin resultado»; un tipo que no corresponde al endpoint es un error
 * (Unexpected), para no darlo por «no encontrado» si el esquema de la API cambia.
 */
@Serializable
internal data class SgdbEnvelope(val success: Boolean = false, val data: JsonElement? = null) {
    fun single(): SgdbItem? = when (data) {
        null, JsonNull -> null
        is JsonObject -> SgdbItem.from(data)
        is JsonArray -> if (data.isEmpty()) null else throw unexpected()
        else -> throw unexpected()
    }

    fun items(): List<SgdbItem> = when (data) {
        null, JsonNull -> emptyList()
        is JsonArray -> data.map { SgdbItem.from(it as? JsonObject ?: throw unexpected()) }
        else -> throw unexpected()
    }
}

internal data class SgdbItem(val id: Long?, val url: String?) {
    companion object {
        fun from(o: JsonObject): SgdbItem {
            val id = o["id"]?.takeIf { it !is JsonNull }?.let {
                (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.longOrNull ?: throw unexpected()
            }
            val url = o["url"]?.takeIf { it !is JsonNull }?.let {
                (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: throw unexpected()
            }
            return SgdbItem(id, url)
        }
    }
}

private fun unexpected() = ConnectorError.Unexpected("Respuesta de SteamGridDB con un formato inesperado")
