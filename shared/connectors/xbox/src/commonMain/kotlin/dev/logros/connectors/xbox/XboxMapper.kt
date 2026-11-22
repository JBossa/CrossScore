package dev.logros.connectors.xbox

import dev.logros.core.connector.ConnectorError
import dev.logros.core.model.Account
import dev.logros.core.model.Platform
import kotlinx.serialization.json.JsonPrimitive

internal fun buildXboxAccount(user: XboxProfileUserDto, xuid: String?): Account {
    fun setting(id: String): String? =
        user.settings.firstOrNull { it.id == id }?.value
            ?.let { it as? JsonPrimitive }?.content?.takeIf { it.isNotBlank() }

    val externalId = xuid?.takeIf { it.isNotBlank() } ?: user.id?.takeIf { it.isNotBlank() }
        ?: throw ConnectorError.Unexpected("Respuesta inesperada de $XBOX_SERVICE")
    val gamertag = setting("Gamertag") ?: throw ConnectorError.Unexpected("Respuesta inesperada de $XBOX_SERVICE")
    val stats = setting("Gamerscore")?.let { mapOf("gamerscore" to it) } ?: emptyMap()
    return Account(Platform.XBOX, externalId, gamertag, setting("GameDisplayPicRaw"), stats)
}
