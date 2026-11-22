package dev.logros.connectors.ra

import dev.logros.core.connector.ConnectorError
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.io.IOException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonTransformingSerializer

internal const val RA_API_BASE = "https://retroachievements.org/API/"
internal const val RA_MEDIA_BASE = "https://media.retroachievements.org"
internal const val RA_PAGE_SIZE = 500
internal const val RA_RECENT_PAGE_SIZE = 50
internal const val RA_UNAUTHORIZED_MESSAGE = "Usuario o clave de RetroAchievements inválidos"

@Serializable
internal data class RaProfileDto(
    @SerialName("User") val user: String? = null,
    @SerialName("UserPic") val userPic: String? = null,
    @SerialName("TotalPoints") val totalPoints: Long? = null,
    @SerialName("TotalSoftcorePoints") val totalSoftcorePoints: Long? = null,
)

@Serializable
internal data class RaCompletionPageDto(
    @SerialName("Count") val count: Int = 0,
    @SerialName("Total") val total: Int = 0,
    @SerialName("Results") val results: List<RaCompletionEntryDto> = emptyList(),
)

@Serializable
internal data class RaCompletionEntryDto(
    @SerialName("GameID") val gameId: Long,
    @SerialName("Title") val title: String,
    @SerialName("ImageIcon") val imageIcon: String? = null,
    @SerialName("ConsoleName") val consoleName: String? = null,
    @SerialName("MaxPossible") val maxPossible: Int = 0,
    @SerialName("NumAwarded") val numAwarded: Int = 0,
    @SerialName("MostRecentAwardedDate") val mostRecentAwardedDate: String? = null,
    @SerialName("HighestAwardKind") val highestAwardKind: String? = null,
    @SerialName("HighestAwardDate") val highestAwardDate: String? = null,
)

/** Entrada de API_GetUserRecentlyPlayedGames: incluye juegos sin logros desbloqueados. */
@Serializable
internal data class RaRecentGameDto(
    @SerialName("GameID") val gameId: Long,
    @SerialName("Title") val title: String,
    @SerialName("ImageIcon") val imageIcon: String? = null,
    @SerialName("ConsoleName") val consoleName: String? = null,
    @SerialName("LastPlayed") val lastPlayed: String? = null,
    @SerialName("NumPossibleAchievements") val numPossibleAchievements: Int = 0,
    @SerialName("NumAchieved") val numAchieved: Int = 0,
)

@Serializable
internal data class RaGameProgressDto(
    @SerialName("ID") val id: Long? = null,
    @SerialName("Title") val title: String,
    @SerialName("ConsoleName") val consoleName: String? = null,
    @SerialName("ImageIcon") val imageIcon: String? = null,
    @SerialName("ImageBoxArt") val imageBoxArt: String? = null,
    @SerialName("NumDistinctPlayers") val numDistinctPlayers: Int = 0,
    @Serializable(with = RaAchievementMapSerializer::class)
    @SerialName("Achievements") val achievements: Map<String, RaAchievementDto> = emptyMap(),
)

/** PHP codifica un mapa vacío como `[]`; se acepta como mapa vacío. */
internal object RaAchievementMapSerializer : JsonTransformingSerializer<Map<String, RaAchievementDto>>(
    MapSerializer(String.serializer(), RaAchievementDto.serializer()),
) {
    override fun transformDeserialize(element: JsonElement): JsonElement =
        if (element is JsonArray && element.isEmpty()) JsonObject(emptyMap()) else element
}

@Serializable
internal data class RaAchievementDto(
    @SerialName("ID") val id: Long,
    @SerialName("Title") val title: String,
    @SerialName("Description") val description: String = "",
    @SerialName("Points") val points: Int? = null,
    @SerialName("BadgeName") val badgeName: String? = null,
    @SerialName("NumAwarded") val numAwarded: Int = 0,
    @SerialName("DisplayOrder") val displayOrder: Int = 0,
    @SerialName("DateEarned") val dateEarned: String? = null,
    @SerialName("DateEarnedHardcore") val dateEarnedHardcore: String? = null,
)

/** Llamadas HTTP a la API web de RetroAchievements. Nunca incluye la clave en mensajes de error. */
internal class RaApi(
    private val http: HttpClient,
    private val username: String,
    private val apiKey: String,
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Perfil del usuario. RA responde a un usuario inexistente con HTTP 404 y cuerpo `[]`, y a
     * credenciales no válidas con un cuerpo vacío, `[]` o `{}`: todo eso es [ConnectorError.Unauthorized].
     */
    suspend fun profile(): RaProfileDto {
        val text = fetchText("API_GetUserProfile.php", notFoundIsUnauthorized = true) { auth() }
        val element = try {
            if (text.isBlank()) null else json.parseToJsonElement(text)
        } catch (e: Exception) {
            throw ConnectorError.Unexpected("Respuesta inesperada de RetroAchievements")
        }
        if (element == null || element is JsonArray || (element is JsonObject && element.isEmpty())) {
            throw ConnectorError.Unauthorized(RA_UNAUTHORIZED_MESSAGE)
        }
        return decode(text)
    }

    suspend fun completionPage(offset: Int): RaCompletionPageDto =
        get("API_GetUserCompletionProgress.php") {
            parameter("c", RA_PAGE_SIZE)
            parameter("o", offset)
        }

    suspend fun recentlyPlayedPage(offset: Int): List<RaRecentGameDto> =
        get("API_GetUserRecentlyPlayedGames.php") {
            parameter("c", RA_RECENT_PAGE_SIZE)
            parameter("o", offset)
        }

    suspend fun gameProgress(gameId: String): RaGameProgressDto =
        get("API_GetGameInfoAndUserProgress.php") {
            parameter("g", gameId)
            parameter("a", 1)
        }

    private suspend inline fun <reified T> get(
        endpoint: String,
        crossinline extra: io.ktor.client.request.HttpRequestBuilder.() -> Unit,
    ): T {
        val text = fetchText(endpoint) {
            auth()
            extra()
        }
        return decode(text)
    }

    private fun io.ktor.client.request.HttpRequestBuilder.auth() {
        parameter("u", username)
        parameter("y", apiKey)
    }

    private inline fun <reified T> decode(text: String): T =
        try {
            json.decodeFromString<T>(text)
        } catch (e: Exception) {
            // No se propaga e: su mensaje puede contener fragmentos de la respuesta.
            throw ConnectorError.Unexpected("Respuesta inesperada de RetroAchievements")
        }

    private suspend fun fetchText(
        endpoint: String,
        notFoundIsUnauthorized: Boolean = false,
        block: io.ktor.client.request.HttpRequestBuilder.() -> Unit,
    ): String {
        val response = try {
            http.get(RA_API_BASE + endpoint) { block() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ConnectorError) {
            throw e
        } catch (e: IOException) {
            throw ConnectorError.Network(e)
        } catch (e: HttpRequestTimeoutException) {
            throw ConnectorError.Network(e)
        } catch (e: Exception) {
            throw ConnectorError.Unexpected("Error inesperado al llamar a RetroAchievements")
        }
        val status = response.status
        when {
            status.value == 401 || status.value == 403 || (notFoundIsUnauthorized && status.value == 404) ->
                throw ConnectorError.Unauthorized(RA_UNAUTHORIZED_MESSAGE)
            status.value == 429 ->
                throw ConnectorError.RateLimited(response.headers[HttpHeaders.RetryAfter]?.trim()?.toLongOrNull())
            !status.isSuccess() ->
                throw ConnectorError.Unexpected("RetroAchievements respondió HTTP ${status.value}")
        }
        return try {
            response.bodyAsText()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw ConnectorError.Network(e)
        } catch (e: Exception) {
            throw ConnectorError.Unexpected("Respuesta ilegible de RetroAchievements")
        }
    }
}
