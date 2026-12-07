package dev.logros.ui.backlog

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess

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
        val root = BacklogJson.parseObject(response.bodyAsText())
        val app = root[id] as? Map<*, *> ?: return null
        if (app["success"] != true) return null
        val data = app["data"] as? Map<*, *> ?: return null

        val achievements = data["achievements"] as? Map<*, *>
        val total = (achievements?.get("total") as? Number)?.toInt()
        if (total != null && total > 0) {
            return SteamAchievementEvidence(total = total)
        }

        val categories = data["categories"] as? List<*>
        val hasAchievementCategory = categories?.any { item ->
            val category = item as? Map<*, *>
            (category?.get("id") as? Number)?.toInt() == STEAM_ACHIEVEMENTS_CATEGORY
        } == true
        return if (hasAchievementCategory) SteamAchievementEvidence(total = null) else null
    }

    private companion object {
        const val STEAM_ACHIEVEMENTS_CATEGORY = 22
    }
}
