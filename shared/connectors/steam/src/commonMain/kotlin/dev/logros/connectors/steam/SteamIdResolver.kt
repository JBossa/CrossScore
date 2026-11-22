package dev.logros.connectors.steam

import dev.logros.core.connector.ConnectorError
import io.ktor.client.HttpClient

private val STEAM_ID64 = Regex("^7656119\\d{10}$")

/**
 * Acepta URL /id/<vanity>, URL /profiles/<id64>, un SteamID64 o un nombre personalizado.
 * Solo los nombres personalizados llaman a ResolveVanityURL.
 */
suspend fun resolveSteamId(http: HttpClient, apiKey: String, input: String): String {
    val trimmed = input.trim()
    if (STEAM_ID64.matches(trimmed)) return trimmed
    val vanity = when {
        trimmed.contains("/") || trimmed.contains("steamcommunity.com", ignoreCase = true) -> {
            val segments = trimmed
                .substringBefore('?').substringBefore('#')
                .removePrefix("https://").removePrefix("http://")
                .split('/').filter { it.isNotEmpty() }
            // segments[0] es el host; después viene "id" o "profiles" y el valor.
            val kind = segments.getOrNull(1)?.lowercase()
            val value = segments.getOrNull(2)
            when {
                value == null -> notFound()
                kind == "profiles" -> if (STEAM_ID64.matches(value)) return value else notFound()
                kind == "id" -> value
                else -> notFound()
            }
        }
        else -> trimmed
    }
    if (vanity.isEmpty()) notFound()
    val dto = SteamApi(http, apiKey).resolveVanity(vanity)
    val id = dto.steamid
    if (dto.success != 1L || id.isNullOrBlank()) notFound()
    return id
}

private fun notFound(): Nothing = throw ConnectorError.Unauthorized(STEAM_NOT_FOUND_MESSAGE)
