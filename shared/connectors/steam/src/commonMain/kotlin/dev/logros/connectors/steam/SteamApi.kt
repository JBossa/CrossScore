package dev.logros.connectors.steam

import dev.logros.connectors.common.apiGet
import dev.logros.connectors.common.decodeOrUnexpected
import dev.logros.core.connector.ConnectorError
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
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

internal const val STEAM_API_BASE = "https://api.steampowered.com/"
internal const val STEAM_SERVICE = "Steam"
internal const val STEAM_ASSETS_BASE = "https://shared.cloudflare.steamstatic.com/community_assets/images/"

const val STEAM_INVALID_KEY_MESSAGE = "Clave de Steam Web API inválida"
const val STEAM_NOT_FOUND_MESSAGE = "No encontramos ese perfil de Steam"
const val STEAM_PRIVATE_MESSAGE =
    "Tu perfil de Steam es privado. En Steam → Editar perfil → Privacidad, pon «Detalles de juego» en Público."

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
internal data class SteamResolveEnvelope(val response: SteamResolveDto = SteamResolveDto())

@Serializable
internal data class SteamResolveDto(
    val steamid: String? = null,
    @Serializable(with = LenientLongSerializer::class) val success: Long? = null,
)

@Serializable
internal data class SteamPlayersEnvelope(val response: SteamPlayersDto = SteamPlayersDto())

@Serializable
internal data class SteamPlayersDto(val players: List<SteamPlayerDto> = emptyList())

@Serializable
internal data class SteamPlayerDto(
    val steamid: String? = null,
    @Serializable(with = LenientLongSerializer::class) val communityvisibilitystate: Long? = null,
    val personaname: String? = null,
    val avatarfull: String? = null,
)

@Serializable
internal data class SteamBadgesEnvelope(val response: SteamBadgesDto = SteamBadgesDto())

@Serializable
internal data class SteamBadgesDto(
    val badges: List<SteamBadgeDto> = emptyList(),
    @SerialName("player_xp") @Serializable(with = LenientLongSerializer::class) val playerXp: Long? = null,
    @SerialName("player_level") @Serializable(with = LenientLongSerializer::class) val playerLevel: Long? = null,
    @SerialName("player_xp_needed_to_level_up")
    @Serializable(with = LenientLongSerializer::class) val xpNeededToLevelUp: Long? = null,
)

@Serializable
internal data class SteamBadgeDto(
    @Serializable(with = LenientLongSerializer::class) val badgeid: Long? = null,
)

@Serializable
internal data class SteamItemsEnvelope(val response: SteamItemsDto = SteamItemsDto())

@Serializable
internal data class SteamItemsDto(
    @SerialName("profile_background") val profileBackground: SteamBackgroundDto? = null,
)

@Serializable
internal data class SteamBackgroundDto(
    @SerialName("image_large") val imageLarge: String? = null,
    @SerialName("movie_webm") val movieWebm: String? = null,
    @SerialName("movie_mp4") val movieMp4: String? = null,
)

/** Llamadas HTTP a la Steam Web API. La clave viaja solo en el encabezado y nunca en mensajes de error. */
internal class SteamApi(
    private val http: HttpClient,
    private val apiKey: String,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun resolveVanity(vanity: String): SteamResolveDto =
        decode<SteamResolveEnvelope>(
            fetchText("ISteamUser/ResolveVanityURL/v1/", authIsKey = true) { parameter("vanityurl", vanity) },
        ).response

    suspend fun playerSummary(steamId: String): SteamPlayerDto? =
        decode<SteamPlayersEnvelope>(
            fetchText("ISteamUser/GetPlayerSummaries/v2/", authIsKey = true) { parameter("steamids", steamId) },
        ).response.players.firstOrNull()

    suspend fun badges(steamId: String): SteamBadgesDto =
        decode<SteamBadgesEnvelope>(
            fetchText("IPlayerService/GetBadges/v1/") { parameter("steamid", steamId) },
        ).response

    suspend fun equippedItems(steamId: String): SteamItemsDto =
        decode<SteamItemsEnvelope>(
            fetchText("IPlayerService/GetProfileItemsEquipped/v1/") { parameter("steamid", steamId) },
        ).response

    private inline fun <reified T> decode(text: String): T = json.decodeOrUnexpected(STEAM_SERVICE, text)

    /**
     * 401/403 es clave inválida cuando [authIsKey]; en las demás llamadas (insignias, fondo) un 403 puede
     * ser un perfil restringido, así que se trata como fallo genérico que el conector tolera.
     */
    private suspend fun fetchText(
        endpoint: String,
        authIsKey: Boolean = false,
        block: io.ktor.client.request.HttpRequestBuilder.() -> Unit,
    ): String {
        val response = http.apiGet(STEAM_SERVICE, STEAM_API_BASE + endpoint) {
            header("x-webapi-key", apiKey)
            block()
        }
        val status = response.status
        when {
            (status == 401 || status == 403) && authIsKey -> throw ConnectorError.Unauthorized(STEAM_INVALID_KEY_MESSAGE)
            status !in 200..299 -> throw ConnectorError.Unexpected("Steam respondió HTTP $status")
        }
        return response.body
    }
}
