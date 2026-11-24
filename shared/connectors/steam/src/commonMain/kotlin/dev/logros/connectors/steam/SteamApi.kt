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
import kotlinx.serialization.json.doubleOrNull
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

/** Acepta un número o un texto con número (los porcentajes llegan de ambas formas); lo demás es nulo. */
internal object LenientDoubleSerializer : KSerializer<Double?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("LenientDouble", PrimitiveKind.DOUBLE)

    override fun deserialize(decoder: Decoder): Double? {
        val element = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return null
        if (element is JsonNull || element !is JsonPrimitive) return null
        return element.doubleOrNull ?: element.content.trim().toDoubleOrNull()
    }

    override fun serialize(encoder: Encoder, value: Double?) {
        if (value == null) encoder.encodeNull() else encoder.encodeDouble(value)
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

@Serializable
internal data class SteamOwnedEnvelope(val response: SteamOwnedDto = SteamOwnedDto())

@Serializable
internal data class SteamOwnedDto(
    @SerialName("game_count") @Serializable(with = LenientLongSerializer::class) val gameCount: Long? = null,
    val games: List<SteamOwnedGameDto>? = null,
)

@Serializable
internal data class SteamOwnedGameDto(
    @Serializable(with = LenientLongSerializer::class) val appid: Long? = null,
    val name: String? = null,
    @SerialName("playtime_forever") @Serializable(with = LenientLongSerializer::class) val playtimeForever: Long? = null,
    @SerialName("rtime_last_played") @Serializable(with = LenientLongSerializer::class) val rtimeLastPlayed: Long? = null,
    @SerialName("img_icon_url") val imgIconUrl: String? = null,
)

@Serializable
internal data class SteamRecentEnvelope(val response: SteamRecentDto = SteamRecentDto())

@Serializable
internal data class SteamRecentDto(val games: List<SteamRecentGameDto>? = null)

@Serializable
internal data class SteamRecentGameDto(
    @Serializable(with = LenientLongSerializer::class) val appid: Long? = null,
    val name: String? = null,
    @SerialName("playtime_2weeks") @Serializable(with = LenientLongSerializer::class) val playtime2Weeks: Long? = null,
)

@Serializable
internal data class SteamSchemaEnvelope(val game: SteamSchemaGameDto = SteamSchemaGameDto())

@Serializable
internal data class SteamSchemaGameDto(
    val gameName: String? = null,
    val availableGameStats: SteamSchemaStatsDto? = null,
)

@Serializable
internal data class SteamSchemaStatsDto(val achievements: List<SteamSchemaAchievementDto> = emptyList())

@Serializable
internal data class SteamSchemaAchievementDto(
    val name: String? = null,
    val displayName: String? = null,
    val description: String? = null,
    @Serializable(with = LenientLongSerializer::class) val hidden: Long? = null,
    val icon: String? = null,
)

@Serializable
internal data class SteamPlayerStatsEnvelope(val playerstats: SteamPlayerStatsDto = SteamPlayerStatsDto())

@Serializable
internal data class SteamPlayerStatsDto(
    val gameName: String? = null,
    val error: String? = null,
    val achievements: List<SteamPlayerAchievementDto> = emptyList(),
)

@Serializable
internal data class SteamPlayerAchievementDto(
    val apiname: String? = null,
    @Serializable(with = LenientLongSerializer::class) val achieved: Long? = null,
    @Serializable(with = LenientLongSerializer::class) val unlocktime: Long? = null,
)

@Serializable
internal data class SteamPercentagesEnvelope(
    val achievementpercentages: SteamPercentagesDto = SteamPercentagesDto(),
)

@Serializable
internal data class SteamPercentagesDto(val achievements: List<SteamPercentDto> = emptyList())

@Serializable
internal data class SteamPercentDto(
    val name: String? = null,
    @Serializable(with = LenientDoubleSerializer::class) val percent: Double? = null,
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

    /** Juegos jugados en las últimas 2 semanas; sin `games` (nadie jugado) devuelve lista vacía. */
    suspend fun recentlyPlayed(steamId: String): List<SteamRecentGameDto> =
        decode<SteamRecentEnvelope>(
            fetchText("IPlayerService/GetRecentlyPlayedGames/v1/") { parameter("steamid", steamId) },
        ).response.games.orEmpty()

    /** Sin `games` ni `game_count` los detalles de juego son privados → Unauthorized. */
    suspend fun ownedGames(steamId: String): List<SteamOwnedGameDto> {
        val dto = decode<SteamOwnedEnvelope>(
            fetchText("IPlayerService/GetOwnedGames/v1/") {
                parameter("steamid", steamId)
                parameter("include_appinfo", 1)
                parameter("include_played_free_games", 1)
            },
        ).response
        if (dto.games == null && dto.gameCount == null) throw ConnectorError.Unauthorized(STEAM_PRIVATE_MESSAGE)
        return dto.games.orEmpty()
    }

    suspend fun schema(appId: String): SteamSchemaGameDto =
        decode<SteamSchemaEnvelope>(
            fetchText("ISteamUserStats/GetSchemaForGame/v2/") {
                parameter("appid", appId)
                parameter("l", "spanish")
            },
        ).game

    /**
     * Decisión: un HTTP 400 cuyo `playerstats.error` contiene "no stats" es "juego sin estadísticas" y
     * devuelve null; cualquier otro 400 es Unexpected (juego problemático, se reintenta). Un 401/403, o una
     * respuesta de error con "not public", es perfil privado → Unauthorized. En una respuesta 2xx no se busca
     * ese texto (podría estar en el nombre de un logro). Sin `l`: solo se usan apiname, achieved y unlocktime.
     */
    suspend fun playerAchievements(steamId: String, appId: String): SteamPlayerStatsDto? {
        val response = rawGet("ISteamUserStats/GetPlayerAchievements/v1/") {
            parameter("steamid", steamId)
            parameter("appid", appId)
        }
        val status = response.status
        val notPublic = status !in 200..299 && response.body.contains("not public", ignoreCase = true)
        when {
            status == 401 || status == 403 || notPublic -> throw ConnectorError.Unauthorized(STEAM_PRIVATE_MESSAGE)
            status == 400 -> {
                if (hasNoStatsError(response.body)) return null
                throw ConnectorError.Unexpected("Steam respondió HTTP 400")
            }
            status !in 200..299 -> throw ConnectorError.Unexpected("Steam respondió HTTP $status")
        }
        return decode<SteamPlayerStatsEnvelope>(response.body).playerstats
    }

    /** `playerstats.error` con "no stats"; si el cuerpo no se puede leer, busca el texto en bruto. */
    private fun hasNoStatsError(body: String): Boolean {
        val error = try {
            json.decodeFromString<SteamPlayerStatsEnvelope>(body).playerstats.error
        } catch (e: Exception) {
            return body.contains("no stats", ignoreCase = true)
        }
        return error?.contains("no stats", ignoreCase = true) == true
    }

    suspend fun globalPercentages(appId: String): List<SteamPercentDto> =
        decode<SteamPercentagesEnvelope>(
            fetchText("ISteamUserStats/GetGlobalAchievementPercentagesForApp/v2/") { parameter("gameid", appId) },
        ).achievementpercentages.achievements

    private suspend fun rawGet(
        endpoint: String,
        block: io.ktor.client.request.HttpRequestBuilder.() -> Unit,
    ) = http.apiGet(STEAM_SERVICE, STEAM_API_BASE + endpoint) {
        header("x-webapi-key", apiKey)
        block()
    }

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
        val response = rawGet(endpoint, block)
        val status = response.status
        when {
            (status == 401 || status == 403) && authIsKey -> throw ConnectorError.Unauthorized(STEAM_INVALID_KEY_MESSAGE)
            status !in 200..299 -> throw ConnectorError.Unexpected("Steam respondió HTTP $status")
        }
        return response.body
    }
}
