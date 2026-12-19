package dev.logros.ui.tierlists

import dev.logros.core.model.Platform
import dev.logros.data.repo.TierListSource
import dev.logros.data.repo.TierListSourceKind

object TierListTexts {
    const val missing = "La tier list ya no existe."

    fun addGameEmpty(query: String) = if (query.isBlank()) "No hay juegos para añadir."
        else "Ningún juego coincide con tu búsqueda."

    fun kindLabel(kind: TierListSourceKind) = when (kind) {
        TierListSourceKind.PLAYED -> "Jugados"
        TierListSourceKind.COMPLETED -> "Completados al 100 %"
        TierListSourceKind.PLATINUM -> "Platinos"
        TierListSourceKind.MANUAL -> "Solo los que añada a mano"
    }

    fun platformLabel(platform: Platform?) = when (platform) {
        null -> "Todas"
        Platform.PSN -> "PlayStation"
        Platform.STEAM -> "Steam"
        Platform.RETROACHIEVEMENTS -> "RetroAchievements"
        Platform.XBOX -> "Xbox"
    }

    fun sourceLabel(source: TierListSource): String {
        val kind = kindLabel(source.kind)
        return source.platform?.let { "$kind · ${platformLabel(it)}" } ?: kind
    }

    fun countLabel(ranked: Int, total: Int) =
        if (total == 0) "Sin juegos todavía" else "$ranked de $total clasificados"

    fun unrankedLabel(n: Int) = "Sin clasificar ($n)"

    fun skippedMessage(n: Int) = if (n == 1) "1 juego no está en este dispositivo y se omitió."
        else "$n juegos no están en este dispositivo y se omitieron."

    fun deleteConfirm(name: String) = "¿Eliminar «$name»? No se puede deshacer."

    fun usesDarkText(hexColor: String): Boolean {
        val rgb = hexColor.removePrefix("#").toInt(16)
        // Luma sobre sRGB sin linealizar, igual que en Windows.
        val red = (rgb shr 16) / 255.0
        val green = ((rgb shr 8) and 255) / 255.0
        val blue = (rgb and 255) / 255.0
        return 0.2126 * red + 0.7152 * green + 0.0722 * blue > 0.5
    }
}
