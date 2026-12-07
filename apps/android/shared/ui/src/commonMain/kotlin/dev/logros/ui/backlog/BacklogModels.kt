package dev.logros.ui.backlog

import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform

/**
 * Título de catálogo/backlog (puede venir de IGDB o haberse añadido manualmente desde la ficha
 * de un juego sin vínculo IGDB, en cuyo caso usa un identificador negativo estable).
 */
data class BacklogTitle(
    val id: Long,
    val name: String,
    val coverUrl: String? = null,
    val year: String? = null,
    val platforms: List<String> = emptyList(),
    val steamAppId: UInt? = null,
    val igdbSlug: String? = null,
) {
    val platformsText: String
        get() = if (platforms.isEmpty()) "Plataformas por confirmar" else platforms.joinToString(" · ")

    val igdbPage: String?
        get() = validIgdbPage(igdbSlug)

    val steamPage: String?
        get() = steamAppId?.let { "https://store.steampowered.com/app/$it/" }

    /** Verdadero cuando [id] corresponde a un juego real de IGDB. */
    val hasIgdbId: Boolean
        get() = id > 0L
}

/** Información detallada de un juego del catálogo para la hoja «Información del juego». */
data class BacklogGameDetails(
    val id: Long,
    val name: String,
    val coverUrl: String? = null,
    val year: String? = null,
    val releaseDate: String? = null,
    val platforms: List<String> = emptyList(),
    val summary: String? = null,
    val genres: List<String> = emptyList(),
    val developers: List<String> = emptyList(),
    val publishers: List<String> = emptyList(),
    val images: List<String> = emptyList(),
    val steamAppId: UInt? = null,
    val igdbSlug: String? = null,
) {
    val platformsText: String
        get() = if (platforms.isEmpty()) "Plataformas por confirmar" else platforms.joinToString(" · ")

    val igdbPage: String?
        get() = validIgdbPage(igdbSlug)

    val steamPage: String?
        get() = steamAppId?.let { "https://store.steampowered.com/app/$it/" }
}

/** Plataformas soportadas por la app para planear una partida en el backlog. */
object BacklogPlatforms {
    val all: List<Platform> = listOf(
        Platform.PSN,
        Platform.STEAM,
        Platform.RETROACHIEVEMENTS,
        Platform.XBOX,
    )

    fun label(platform: Platform): String = when (platform) {
        Platform.PSN -> "PlayStation"
        Platform.STEAM -> "Steam"
        Platform.RETROACHIEVEMENTS -> "RetroAchievements"
        Platform.XBOX -> "Xbox"
    }

    /** Resuelve una etiqueta guardada (incluida nomenclatura de consolas) a la plataforma de la app. */
    fun resolve(value: String?): Platform? {
        if (value.isNullOrBlank()) return null
        val trimmed = value.trim()
        if (trimmed.equals("PlayStation", ignoreCase = true) ||
            trimmed.equals("PSN", ignoreCase = true) ||
            trimmed.equals("PS", ignoreCase = true) ||
            trimmed.startsWith("PlayStation ", ignoreCase = true) ||
            trimmed.startsWith("PS ", ignoreCase = true) ||
            (trimmed.startsWith("PS", ignoreCase = true) && trimmed.length in 3..5 &&
                (trimmed[2].isAsciiDigit() ||
                    trimmed.equals("PSP", ignoreCase = true) ||
                    trimmed.equals("PSV", ignoreCase = true)))
        ) {
            return Platform.PSN
        }

        if (trimmed.equals("Steam", ignoreCase = true)) {
            return Platform.STEAM
        }

        if (trimmed.equals("RetroAchievements", ignoreCase = true) ||
            trimmed.equals("RA", ignoreCase = true)
        ) {
            return Platform.RETROACHIEVEMENTS
        }

        if (trimmed.equals("Xbox", ignoreCase = true) ||
            trimmed.startsWith("Xbox ", ignoreCase = true)
        ) {
            return Platform.XBOX
        }

        return null
    }
}

/** Entrada persistida en el backlog del usuario (el orden de la lista es la prioridad de juego). */
data class BacklogEntry(
    val game: BacklogTitle,
    val plannedPlatform: String? = null,
    /** Clave del juego en la biblioteca local, si se añadió directamente desde su ficha. */
    val trackedKey: GameKey? = null,
) {
    val appPlatform: Platform?
        get() = BacklogPlatforms.resolve(plannedPlatform)

    val planText: String
        get() = appPlatform?.let(BacklogPlatforms::label) ?: plannedPlatform ?: "Plataforma por decidir"
}

/** Fila ligera «siguiente por jugar» para widgets del lanzador y resúmenes curados. */
data class BacklogNextToPlayRow(
    val rank: Int,
    val id: Long,
    val name: String,
    val coverUrl: String?,
    val platform: Platform?,
    val platformText: String,
    val trackedKey: GameKey? = null,
)

/** Proyección curada de los primeros juegos en prioridad del backlog y cuántos quedan detrás. */
data class BacklogNextToPlay(
    val rows: List<BacklogNextToPlayRow>,
    val totalCount: Int,
) {
    val remainingCount: Int
        get() = (totalCount - rows.size).coerceAtLeast(0)

    val moreText: String?
        get() = when {
            remainingCount <= 0 -> null
            remainingCount == 1 -> "+1 juego más en Backlog"
            else -> "+$remainingCount juegos más en Backlog"
        }
}

/** Evidencia explícita de logros confirmados en la tienda de Steam. */
data class SteamAchievementEvidence(val total: Int?)

/** Puerto para comprobar logros en la tienda de Steam. */
fun interface BacklogSteamCatalog {
    suspend fun find(appId: UInt): SteamAchievementEvidence?
}

/**
 * Puerto del catálogo externo (IGDB) para búsqueda y ficha de backlog.
 *
 * Permite adaptar `dev.logros.ui.games.catalog.IgdbCatalog` desde la app anfitriona sin acoplar
 * este paquete ni impedir la compilación independiente.
 */
interface BacklogCatalog {
    suspend fun isConfigured(): Boolean
    suspend fun search(query: String): List<BacklogTitle>
    suspend fun details(igdbId: Long): BacklogGameDetails?

    companion object {
        val Unconfigured: BacklogCatalog = object : BacklogCatalog {
            override suspend fun isConfigured(): Boolean = false
            override suspend fun search(query: String): List<BacklogTitle> = emptyList()
            override suspend fun details(igdbId: Long): BacklogGameDetails? = null
        }

        fun from(
            isConfigured: suspend () -> Boolean,
            search: suspend (String) -> List<BacklogTitle>,
            details: suspend (Long) -> BacklogGameDetails?,
        ): BacklogCatalog = object : BacklogCatalog {
            override suspend fun isConfigured(): Boolean = isConfigured()
            override suspend fun search(query: String): List<BacklogTitle> = search(query)
            override suspend fun details(igdbId: Long): BacklogGameDetails? = details(igdbId)
        }
    }
}

/** Traductor opcional de descripciones del catálogo al español. */
fun interface BacklogDescriptionTranslator {
    suspend fun toSpanish(text: String): String?
}

/**
 * Genera un identificador negativo determinista para juegos añadidos desde detalle sin `igdbId`,
 * evitando colisiones con los IDs positivos de IGDB y deduplicando re-inserciones del mismo juego.
 */
fun manualBacklogId(platform: Platform, title: String): Long {
    val key = "${platform.name}:${title.trim().lowercase()}"
    var hash = -3750763034362895579L // FNV-1a 64-bit offset basis (0xcbf29ce484222325)
    for (ch in key) {
        hash = hash xor ch.code.toLong()
        hash *= 1099511628211L
    }
    val positive = hash and Long.MAX_VALUE
    return if (positive == 0L) -1L else -positive
}

private fun validIgdbPage(slug: String?): String? {
    if (slug.isNullOrEmpty()) return null
    val valid = slug.all { it.isAsciiLetterOrDigit() || it == '-' || it == '_' }
    return if (valid) "https://www.igdb.com/games/$slug" else null
}

private fun Char.isAsciiDigit(): Boolean = this in '0'..'9'

private fun Char.isAsciiLetterOrDigit(): Boolean =
    this in '0'..'9' || this in 'a'..'z' || this in 'A'..'Z'
