package dev.logros.ui.backlog

import dev.logros.core.metrics.isCompleted
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.repo.GameListEntry
import dev.logros.ui.games.catalog.GameGuides
import dev.logros.ui.games.formatThousands

enum class BacklogTab { LIST, SEARCH }

enum class BacklogSort {
    PRIORITY,
    ALPHA,
    PLATFORM,
    ;

    fun next(): BacklogSort = entries[(ordinal + 1) % entries.size]
}

sealed interface BacklogFilter {
    data object All : BacklogFilter
    data class OnPlatform(val platform: Platform) : BacklogFilter
    data object Undecided : BacklogFilter
}

/** Fila preparada para la pestaña «Mi lista» del backlog. */
data class BacklogRowUi(
    val entry: BacklogEntry,
    /** Posición 1-based en el orden de prioridad completo del usuario. */
    val priorityRank: Int,
    val isNextToPlay: Boolean,
    val canMoveUp: Boolean,
    val canMoveDown: Boolean,
    val trackedGameKey: GameKey? = null,
    val trackedCaption: String? = null,
)

data class BacklogEditorState(
    val title: BacklogTitle,
    val existing: BacklogEntry?,
    val selectedPlatform: Platform?,
    val achievementsLoading: Boolean = true,
    val achievementsStatus: String = CHECKING_ACHIEVEMENTS_TEXT,
    val trackedGameKey: GameKey? = null,
    val guides: GameGuides = GameGuides.Empty,
    val guidesLoading: Boolean = false,
    val customPsnProfilesUrl: String? = null,
    val canManageGuides: Boolean = false,
    val saving: Boolean = false,
    val error: String? = null,
) {
    val isExisting: Boolean get() = existing != null
}

data class BacklogInfoState(
    val title: BacklogTitle,
    val inBacklog: Boolean,
    val trackedGameKey: GameKey? = null,
    val loading: Boolean = false,
    val notice: String? = null,
    val details: BacklogGameDetails? = null,
    val translatedSummary: String? = null,
    val selectedImageIndex: Int = 0,
    val guides: GameGuides = GameGuides.Empty,
    val guidesLoading: Boolean = false,
    val customPsnProfilesUrl: String? = null,
    val canManageGuides: Boolean = false,
) {
    val displayCoverUrl: String?
        get() = details?.coverUrl ?: title.coverUrl

    val displayPlatformsText: String
        get() = details?.takeIf { it.platforms.isNotEmpty() }?.platformsText ?: title.platformsText

    val displayIgdbPage: String?
        get() = details?.igdbPage ?: title.igdbPage

    val displaySteamPage: String?
        get() = details?.steamPage ?: title.steamPage

    val images: List<String>
        get() = details?.images.orEmpty()

    val currentImageUrl: String?
        get() = images.getOrNull(selectedImageIndex)

    val displaySummary: String?
        get() = translatedSummary?.takeIf { it.isNotBlank() }
            ?: details?.summary?.takeIf { it.isNotBlank() }

    val releaseLine: String?
        get() = when {
            details?.releaseDate != null -> "Lanzamiento · ${formatEditorialDate(details.releaseDate)}"
            details?.year != null -> "Año · ${details.year}"
            title.year != null -> "Año · ${title.year}"
            else -> null
        }
}

sealed interface BacklogSheet {
    data class Editor(val state: BacklogEditorState) : BacklogSheet
    data class Info(val state: BacklogInfoState) : BacklogSheet
}

data class BacklogUiState(
    val tab: BacklogTab = BacklogTab.LIST,
    val loaded: Boolean = false,
    val totalCount: Int = 0,
    val savedIds: Set<Long> = emptySet(),
    val rows: List<BacklogRowUi> = emptyList(),
    val filter: BacklogFilter = BacklogFilter.All,
    val availableFilters: List<BacklogFilter> = listOf(BacklogFilter.All),
    val sort: BacklogSort = BacklogSort.PRIORITY,
    val canReorder: Boolean = false,
    val listError: String? = null,
    val igdbConfigured: Boolean = false,
    val searchQuery: String = "",
    val searching: Boolean = false,
    val searchStatus: String = SEARCH_IDLE_TEXT,
    val searchResults: List<BacklogTitle> = emptyList(),
    val sheet: BacklogSheet? = null,
    val psnGuideLinkOpen: Boolean = false,
)

const val CHECKING_ACHIEVEMENTS_TEXT = "Comprobando logros…"
const val ACHIEVEMENTS_PENDING_TEXT = "Logros por confirmar."
const val OTHER_PLATFORMS_PENDING_TEXT = "En otras plataformas, los logros quedan por confirmar."
const val SEARCH_IDLE_TEXT = "Busca un juego por título."
const val SEARCH_EMPTY_QUERY_TEXT = "Escribe el título de un juego."
const val SEARCH_UNCONFIGURED_TEXT = "Conecta IGDB en Ajustes para buscar fuera de tu biblioteca."
const val SEARCH_LOADING_TEXT = "Buscando…"
const val SEARCH_ERROR_TEXT = "No se pudo completar la búsqueda. Puedes intentarlo de nuevo."
const val INFO_UNCONFIGURED_TEXT = "Conecta IGDB en Ajustes para ver la descripción y las imágenes del juego."
const val INFO_LOADING_TEXT = "Cargando descripción e imágenes…"
const val INFO_NOT_FOUND_TEXT = "No se encontró información adicional en IGDB para este juego."
const val INFO_ERROR_TEXT = "No se pudo cargar la descripción y las imágenes desde IGDB."
const val INFO_EMPTY_TEXT = "IGDB no tiene descripción ni imágenes registradas para este juego."

fun backlogCountText(n: Int): String = if (n == 1) "1 juego" else "${formatThousands(n)} juegos"

fun backlogSortLabel(sort: BacklogSort): String = "Orden: " + when (sort) {
    BacklogSort.PRIORITY -> "Prioridad"
    BacklogSort.ALPHA -> "Alfabético"
    BacklogSort.PLATFORM -> "Plataforma"
}

fun backlogFilterLabel(filter: BacklogFilter): String = when (filter) {
    BacklogFilter.All -> "Todas"
    is BacklogFilter.OnPlatform -> when (filter.platform) {
        Platform.PSN -> "PS"
        Platform.STEAM -> "Steam"
        Platform.RETROACHIEVEMENTS -> "RA"
        Platform.XBOX -> "Xbox"
    }
    BacklogFilter.Undecided -> "Por decidir"
}

fun formatAchievementStatus(
    steam: SteamAchievementEvidence?,
    libraryLines: List<String>,
): String {
    val lines = ArrayList<String>()
    if (steam != null) {
        lines.add(
            if (steam.total != null) {
                "Steam · ${formatThousands(steam.total)} logros confirmados en la tienda"
            } else {
                "Steam · Logros confirmados en la tienda"
            },
        )
    }
    lines.addAll(libraryLines)
    if (lines.isEmpty()) return ACHIEVEMENTS_PENDING_TEXT
    lines.add(OTHER_PLATFORMS_PENDING_TEXT)
    return lines.joinToString("\n")
}

/** Convierte `"yyyy-MM-dd"` en `"d/M/yyyy"`; si no coincide el formato, devuelve el texto original. */
fun formatEditorialDate(date: String): String {
    val parts = date.trim().split('-')
    if (parts.size != 3) return date
    val year = parts[0].toIntOrNull() ?: return date
    val month = parts[1].toIntOrNull()?.takeIf { it in 1..12 } ?: return date
    val day = parts[2].toIntOrNull()?.takeIf { it in 1..31 } ?: return date
    return "$day/$month/$year"
}

fun formatBacklogField(label: String, values: List<String>): String? =
    if (values.isEmpty()) null else "$label · ${values.joinToString(", ")}"

/** Pastillas de filtro relevantes según las plataformas presentes en el backlog. */
fun availableBacklogFilters(entries: List<BacklogEntry>): List<BacklogFilter> {
    if (entries.isEmpty()) return listOf(BacklogFilter.All)
    val presentPlatforms = entries.mapNotNull { it.appPlatform }.toSet()
    val hasUndecided = entries.any { it.appPlatform == null }
    return buildList {
        add(BacklogFilter.All)
        BacklogPlatforms.all.filter { it in presentPlatforms }.forEach { add(BacklogFilter.OnPlatform(it)) }
        if (hasUndecided) add(BacklogFilter.Undecided)
    }
}

fun applyBacklogQuery(
    entries: List<BacklogEntry>,
    filter: BacklogFilter,
    sort: BacklogSort,
    trackedByEntryId: Map<Long, GameListEntry> = emptyMap(),
): List<BacklogRowUi> {
    val indexed = entries.mapIndexed { index, entry -> index + 1 to entry }
    val filtered = when (filter) {
        BacklogFilter.All -> indexed
        is BacklogFilter.OnPlatform -> indexed.filter { (_, e) -> e.appPlatform == filter.platform }
        BacklogFilter.Undecided -> indexed.filter { (_, e) -> e.appPlatform == null }
    }
    val ordered = when (sort) {
        BacklogSort.PRIORITY -> filtered
        BacklogSort.ALPHA -> filtered.sortedWith(
            compareBy<Pair<Int, BacklogEntry>> { it.second.game.name.lowercase() }
                .thenBy { it.first },
        )
        BacklogSort.PLATFORM -> filtered.sortedWith(
            compareBy<Pair<Int, BacklogEntry>> { entryPlatformOrder(it.second.appPlatform) }
                .thenBy { it.first },
        )
    }
    val reorderable = sort == BacklogSort.PRIORITY && filter == BacklogFilter.All && ordered.size > 1
    return ordered.mapIndexed { displayIndex, (rank, entry) ->
        val tracked = trackedByEntryId[entry.game.id]
        BacklogRowUi(
            entry = entry,
            priorityRank = rank,
            isNextToPlay = rank == 1,
            canMoveUp = reorderable && displayIndex > 0,
            canMoveDown = reorderable && displayIndex < ordered.lastIndex,
            trackedGameKey = tracked?.game?.key ?: entry.trackedKey,
            trackedCaption = tracked?.let(::trackedLibraryCaption),
        )
    }
}

private fun entryPlatformOrder(platform: Platform?): Int = when (platform) {
    Platform.PSN -> 0
    Platform.STEAM -> 1
    Platform.RETROACHIEVEMENTS -> 2
    Platform.XBOX -> 3
    null -> 4
}

/**
 * Busca si un juego del backlog coincide con un juego ya sincronizado en la biblioteca local para
 * permitir abrir directamente su ficha desde el backlog.
 */
fun matchTrackedGame(
    entry: BacklogEntry,
    games: List<GameListEntry>,
    igdbIds: Map<GameKey, Long> = emptyMap(),
): GameListEntry? = matchTrackedGameForTitle(
    title = entry.game,
    preferredPlatform = entry.appPlatform,
    trackedKey = entry.trackedKey,
    games = games,
    igdbIds = igdbIds,
)

fun matchTrackedGameForTitle(
    title: BacklogTitle,
    preferredPlatform: Platform?,
    trackedKey: GameKey?,
    games: List<GameListEntry>,
    igdbIds: Map<GameKey, Long> = emptyMap(),
): GameListEntry? {
    if (games.isEmpty()) return null

    // 1. Clave explícita guardada al añadir desde el detalle.
    if (trackedKey != null) {
        games.firstOrNull { it.game.key == trackedKey }?.let { return it }
    }

    // 2. Coincidencia exacta por Steam AppID.
    val steamId = title.steamAppId?.toString()
    if (steamId != null) {
        games.firstOrNull {
            it.game.key.platform == Platform.STEAM && it.game.key.externalId == steamId
        }?.let { return it }
    }

    // 3. Coincidencia exacta por IGDB ID guardado en metadatos del catálogo.
    if (title.hasIgdbId && igdbIds.isNotEmpty()) {
        val igdbMatches = games.filter { igdbIds[it.game.key] == title.id }
        if (igdbMatches.isNotEmpty()) {
            return igdbMatches.firstOrNull { it.game.key.platform == preferredPlatform }
                ?: igdbMatches.first()
        }
    }

    // 4. Coincidencia exacta por título normalizado (prefiriendo la plataforma planeada si existe).
    val normalizedTarget = normalizeBacklogTitle(title.name)
    if (normalizedTarget.isEmpty()) return null
    val titleMatches = games.filter { normalizeBacklogTitle(it.game.title) == normalizedTarget }
    if (titleMatches.isEmpty()) return null
    if (preferredPlatform != null) {
        titleMatches.firstOrNull { it.game.key.platform == preferredPlatform }?.let { return it }
    }
    return titleMatches.singleOrNull()
}

internal fun trackedLibraryCaption(row: GameListEntry): String {
    val done = isCompleted(row.base, row.platinumAt != null, row.raAward?.kind)
    return when {
        done -> "En biblioteca · Completado"
        row.base.total > 0 -> "En biblioteca · ${row.base.earned}/${row.base.total}"
        else -> "En biblioteca"
    }
}

internal fun normalizeBacklogTitle(value: String): String {
    val cleaned = value
        .replace("™", "")
        .replace("®", "")
        .replace("©", "")
        .lowercase()
    val out = StringBuilder(cleaned.length)
    var lastWasSpace = true
    for (ch in cleaned) {
        val folded = when (ch) {
            'á', 'à', 'ä', 'â' -> 'a'
            'é', 'è', 'ë', 'ê' -> 'e'
            'í', 'ì', 'ï', 'î' -> 'i'
            'ó', 'ò', 'ö', 'ô' -> 'o'
            'ú', 'ù', 'ü', 'û' -> 'u'
            'ñ' -> 'n'
            else -> ch
        }
        if (folded.isLetterOrDigit()) {
            out.append(folded)
            lastWasSpace = false
        } else if (!lastWasSpace) {
            out.append(' ')
            lastWasSpace = true
        }
    }
    return out.toString().trim()
}
