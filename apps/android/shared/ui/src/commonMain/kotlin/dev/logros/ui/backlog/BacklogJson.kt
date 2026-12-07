package dev.logros.ui.backlog

import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

internal class BacklogJsonException(message: String) : IllegalArgumentException(message)

/** Mantiene el esquema del backlog de Windows y admite las claves antiguas en minúscula. */
internal object BacklogJson {
    fun encodeEntries(entries: List<BacklogEntry>): String = buildJsonArray {
        for (entry in entries) {
            add(buildJsonObject {
                put("Game", encodeTitle(entry.game))
                put("PlannedPlatform", entry.plannedPlatform)
                entry.trackedKey?.let { key ->
                    put("TrackedPlatform", key.platform.name)
                    put("TrackedExternalId", key.externalId)
                }
            })
        }
    }.toString()

    fun decodeEntries(raw: String): List<BacklogEntry> {
        val root = try {
            Json.parseToJsonElement(raw)
        } catch (_: IllegalArgumentException) {
            throw BacklogJsonException("La lista guardada no tiene un formato JSON válido.")
        }
        val array = root as? JsonArray ?: throw BacklogJsonException("Se esperaba una lista de juegos.")
        return array.map { item ->
            val entry = item as? JsonObject ?: throw BacklogJsonException("Entrada de backlog inválida.")
            decodeEntry(entry)
        }
    }

    private fun encodeTitle(title: BacklogTitle): JsonObject = buildJsonObject {
        put("Id", title.id)
        put("Name", title.name)
        put("CoverUrl", title.coverUrl)
        put("Year", title.year)
        put("Platforms", buildJsonArray { title.platforms.forEach { add(it) } })
        put("SteamAppId", title.steamAppId?.toLong())
        put("IgdbSlug", title.igdbSlug)
    }

    private fun decodeEntry(entry: JsonObject): BacklogEntry {
        val game = entry.field("Game") as? JsonObject ?: throw BacklogJsonException("Falta el objeto Game.")
        val id = game.field("Id").number() ?: throw BacklogJsonException("Falta Id.")
        val name = game.field("Name").text() ?: throw BacklogJsonException("Falta Name.")
        val platformName = entry.field("TrackedPlatform").text()
        val platform = Platform.entries.firstOrNull { it.name == platformName }
        val externalId = entry.field("TrackedExternalId").text()?.takeIf(String::isNotEmpty)
        return BacklogEntry(
            game = BacklogTitle(
                id = id,
                name = name,
                coverUrl = game.field("CoverUrl").text(),
                year = game.field("Year").text(),
                platforms = (game.field("Platforms") as? JsonArray)?.mapNotNull { it.text() }.orEmpty(),
                steamAppId = game.field("SteamAppId").number()?.takeIf { it in 0L..UInt.MAX_VALUE.toLong() }?.toUInt(),
                igdbSlug = game.field("IgdbSlug").text(),
            ),
            plannedPlatform = entry.field("PlannedPlatform").text(),
            trackedKey = if (platform != null && externalId != null) GameKey(platform, externalId) else null,
        )
    }

    private fun JsonObject.field(name: String): JsonElement? = get(name) ?: get(name.replaceFirstChar(Char::lowercaseChar))

    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonElement?.number(): Long? = (this as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull
}
