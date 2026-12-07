package dev.logros.ui.backlog

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Consulta la API pública de la tienda de Steam para confirmar si un juego tiene logros.
 *
 * Solo confirma cuando la respuesta reporta un total de logros positivo o la categoría 22
 * («Steam Achievements»).
 */
class SteamAchievementCatalog(
    private val http: HttpClient,
) : BacklogSteamCatalog {
    override suspend fun find(appId: UInt): SteamAchievementEvidence? {
        val id = appId.toString()
        val url = "https://store.steampowered.com/api/appdetails?appids=$id&filters=categories,achievements&l=english"
        val response = http.get(url)
        if (!response.status.isSuccess()) return null
        val body = response.bodyAsText()
        val root = try {
            Json.parseToJsonElement(body) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        }
        val app = root?.get(id) as? JsonObject ?: return null
        if ((app["success"] as? JsonPrimitive)?.booleanOrNull != true) return null
        val data = app["data"] as? JsonObject ?: return null

        val achievements = data["achievements"] as? JsonObject
        val total = (achievements?.get("total") as? JsonPrimitive)?.intOrNull
        if (total != null && total > 0) {
            return SteamAchievementEvidence(total = total)
        }

        val categories = data["categories"] as? JsonArray
        val hasAchievementCategory = categories?.any { item ->
            val category = item as? JsonObject
            (category?.get("id") as? JsonPrimitive)?.intOrNull == STEAM_ACHIEVEMENTS_CATEGORY
        } == true
        return if (hasAchievementCategory) SteamAchievementEvidence(total = null) else null
    }

    private companion object {
        const val STEAM_ACHIEVEMENTS_CATEGORY = 22
    }
}
