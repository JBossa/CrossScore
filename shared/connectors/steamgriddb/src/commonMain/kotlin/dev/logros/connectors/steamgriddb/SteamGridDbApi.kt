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

/** Imagen de una lista de SteamGridDB: la URL completa y, si la hay, su miniatura. */
data class SgdbImage(val url: String, val thumbUrl: String?)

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
        envelope("/games/steam/${appId.encodeURLPathPart()}")?.single()?.id

    /**
     * Id del primer resultado cuyo nombre coincide con [term] sin contar mayúsculas, tildes, puntuación ni espacios
     * («&» vale «and»); si ninguno coincide, el del primer resultado. Solo el primero tiene que estar bien formado:
     * los demás que no lo estén se saltan al buscar la coincidencia.
     */
    suspend fun searchGameId(term: String): Long? {
        val envelope = envelope("/search/autocomplete/${term.encodeURLPathPart()}") ?: return null
        val wanted = normalizeForMatch(term)
        return envelope.elements().firstNotNullOfOrNull { element ->
            SgdbItem.parseOrNull(element)?.takeIf { it.name != null && normalizeForMatch(it.name) == wanted }?.id
        } ?: envelope.first()?.id
    }

    /** Portada vertical (600x900, 342x482 o 660x930), con su miniatura. */
    suspend fun portrait(gameId: Long): SgdbImage? =
        firstImage("/grids/game/$gameId") { parameter("dimensions", PORTRAIT_DIMENSIONS) }

    /** Héroe de 1920x620: el tamaño que usa el Inicio, sin descargar los de 3840x1240. */
    suspend fun heroUrl(gameId: Long): String? =
        firstImage("/heroes/game/$gameId") { parameter("dimensions", HERO_DIMENSIONS) }?.url

    /** Logo oficial o blanco: uno negro no se vería sobre el arte oscuro del destacado. */
    suspend fun logoUrl(gameId: Long): String? =
        firstImage("/logos/game/$gameId") { parameter("styles", LOGO_STYLES) }?.url

    /** Solo se lee el primer elemento de la lista: uno mal formado más adelante no estorba. */
    private suspend fun firstImage(path: String, extra: HttpRequestBuilder.() -> Unit = {}): SgdbImage? =
        envelope(path) {
            extra()
            parameter("types", "static")
            parameter("nsfw", "false")
            parameter("humor", "false")
            parameter("epilepsy", "false")
        }?.first()?.let { item -> item.url?.let { SgdbImage(it, item.thumb) } }

    /** Sobre decodificado de una respuesta 2xx con `success = true`; null si es 404 o `success = false`. */
    private suspend fun envelope(path: String, block: HttpRequestBuilder.() -> Unit = {}): SgdbEnvelope? =
        get(path, block)?.let { json.decodeOrUnexpected<SgdbEnvelope>(SGDB_SERVICE, it) }?.takeIf { it.success }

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

    /** Elementos de la lista, sin interpretar. */
    fun elements(): List<JsonElement> = when (data) {
        null, JsonNull -> emptyList()
        is JsonArray -> data
        else -> throw unexpected()
    }

    /** Primer elemento de la lista; Unexpected si no tiene la forma esperada. Los demás no se leen. */
    fun first(): SgdbItem? = elements().firstOrNull()?.let(SgdbItem::from)
}

internal data class SgdbItem(val id: Long?, val name: String?, val url: String?, val thumb: String?) {
    companion object {
        /** Unexpected si [e] no es un objeto o algún campo conocido tiene otro tipo. */
        fun from(e: JsonElement): SgdbItem {
            val o = e as? JsonObject ?: throw unexpected()
            val id = o.field("id")?.let { it.takeIf { p -> !p.isString }?.longOrNull ?: throw unexpected() }
            return SgdbItem(id, o.string("name"), o.string("url"), o.string("thumb"))
        }

        /** Como [from], pero null en vez de Unexpected. */
        fun parseOrNull(e: JsonElement): SgdbItem? = try {
            from(e)
        } catch (e: ConnectorError.Unexpected) {
            null
        }

        /** Primitivo de [key]; null si falta o es null; Unexpected si es un objeto o una lista. */
        private fun JsonObject.field(key: String): JsonPrimitive? =
            this[key]?.takeIf { it !is JsonNull }?.let { it as? JsonPrimitive ?: throw unexpected() }

        private fun JsonObject.string(key: String): String? =
            field(key)?.let { it.takeIf { p -> p.isString }?.content ?: throw unexpected() }
    }
}

private const val HERO_DIMENSIONS = "1920x620"
private const val LOGO_STYLES = "official,white"
private const val PORTRAIT_DIMENSIONS = "600x900,342x482,660x930"

private fun unexpected() = ConnectorError.Unexpected("Respuesta de SteamGridDB con un formato inesperado")
