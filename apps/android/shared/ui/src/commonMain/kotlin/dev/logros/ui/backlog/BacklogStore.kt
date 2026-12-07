package dev.logros.ui.backlog

import dev.logros.core.log.AppLog
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.repo.GameListEntry
import dev.logros.data.settings.SettingsStore
import dev.logros.ui.games.formatThousands
import dev.logros.ui.sync.platformLabel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Almacén persistente del backlog sobre [SettingsStore] (tabla `settings` del core SQLite).
 *
 * Mantiene el orden de prioridad elegido por el usuario, serializa escrituras con un [Mutex]
 * y expone [entries] y [observeNextToPlay] para la pantalla de backlog y el widget de Android.
 */
class BacklogStore(
    private val settings: SettingsStore,
    private val settingKey: String = SETTING_KEY,
) {
    private val writes = Mutex()

    /** Flujo reactivo de la lista del backlog en orden de prioridad. Si el valor guardado está corrupto, emite vacío. */
    val entries: Flow<List<BacklogEntry>> = settings.observe(settingKey)
        .map { raw ->
            if (raw.isNullOrBlank()) {
                emptyList()
            } else {
                try {
                    BacklogJson.decodeEntries(raw)
                } catch (error: BacklogJsonException) {
                    AppLog.error("backlog", "No se pudo leer la lista.", error)
                    emptyList()
                }
            }
        }
        .distinctUntilChanged()

    /** Lee la lista actual del backlog; propaga [IllegalArgumentException] si el JSON guardado está corrupto. */
    suspend fun load(): List<BacklogEntry> = readStrict()

    /** Flujo curado «siguiente por jugar» (top [limit] por prioridad + conteo restante) para widgets y resúmenes. */
    fun observeNextToPlay(limit: Int = DEFAULT_NEXT_TO_PLAY_LIMIT): Flow<BacklogNextToPlay> =
        entries.map { list -> toNextToPlay(list, limit) }.distinctUntilChanged()

    /** Instantánea puntual de «siguiente por jugar» (útil para actualización de widgets de Android). */
    suspend fun nextToPlay(limit: Int = DEFAULT_NEXT_TO_PLAY_LIMIT): BacklogNextToPlay =
        toNextToPlay(entries.first(), limit)

    /** Observa si un juego por [id] ya está en el backlog. */
    fun observeContains(id: Long): Flow<Boolean> =
        entries.map { list -> list.any { it.game.id == id } }.distinctUntilChanged()

    /** Observa si el juego de una ficha de detalle ya está en el backlog. */
    fun observeContainsDetail(title: String, platform: Platform, igdbId: Long?): Flow<Boolean> {
        val targetId = resolveDetailId(title, platform, igdbId)
        return observeContains(targetId)
    }

    /** Guarda un juego nuevo al final o actualiza su entrada conservando su posición de prioridad. */
    suspend fun save(entry: BacklogEntry) = change { list ->
        val index = list.indexOfFirst { it.game.id == entry.game.id }
        if (index < 0) {
            list.add(entry)
        } else {
            val previous = list[index]
            list[index] = if (entry.trackedKey == null && previous.trackedKey != null) {
                entry.copy(trackedKey = previous.trackedKey)
            } else {
                entry
            }
        }
    }

    /**
     * Añade (o actualiza) un juego al backlog desde la ficha de detalle de la biblioteca.
     *
     * Usa [igdbId] cuando es positivo; en caso contrario genera un ID negativo estable por
     * `(platform, title)` para evitar duplicados. Si [key] es de Steam y su ID es numérico,
     * rellena también `steamAppId`.
     */
    suspend fun addFromDetail(
        title: String,
        platform: Platform,
        igdbId: Long?,
        key: GameKey? = null,
        coverUrl: String? = null,
    ): BacklogEntry {
        val cleanTitle = title.trim()
        val id = resolveDetailId(cleanTitle, platform, igdbId)
        val platformName = BacklogPlatforms.label(platform)
        val steamAppId = if (platform == Platform.STEAM) key?.externalId?.toUIntOrNull() else null
        val entry = BacklogEntry(
            game = BacklogTitle(
                id = id,
                name = cleanTitle,
                coverUrl = coverUrl,
                platforms = listOf(platformName),
                steamAppId = steamAppId,
            ),
            plannedPlatform = platformName,
            trackedKey = key,
        )
        val manualId = manualBacklogId(platform, cleanTitle)
        change { list ->
            val existingIndex = list.indexOfFirst { it.game.id == id }
            val manualIndex = if (id > 0L) list.indexOfFirst { it.game.id == manualId } else -1
            when {
                existingIndex >= 0 -> {
                    val previous = list[existingIndex]
                    list[existingIndex] = if (entry.trackedKey == null && previous.trackedKey != null) {
                        entry.copy(trackedKey = previous.trackedKey)
                    } else {
                        entry
                    }
                    if (manualIndex >= 0 && manualIndex != existingIndex) {
                        list.removeAt(manualIndex)
                    }
                }
                manualIndex >= 0 -> {
                    val previous = list[manualIndex]
                    list[manualIndex] = if (entry.trackedKey == null && previous.trackedKey != null) {
                        entry.copy(trackedKey = previous.trackedKey)
                    } else {
                        entry
                    }
                }
                else -> list.add(entry)
            }
        }
        return entry
    }

    /** Persiste un nuevo orden de prioridad; ignora IDs repetidos y conserva al final los no listados. */
    suspend fun reorder(orderedIds: List<Long>) = change { list ->
        if (list.size <= 1) return@change
        val byId = list.associateBy { it.game.id }
        val reordered = ArrayList<BacklogEntry>(list.size)
        val seen = HashSet<Long>(list.size)
        for (id in orderedIds) {
            if (seen.add(id)) {
                byId[id]?.let(reordered::add)
            }
        }
        for (entry in list) {
            if (seen.add(entry.game.id)) {
                reordered.add(entry)
            }
        }
        list.clear()
        list.addAll(reordered)
    }

    /** Desplaza la entrada [id] en [delta] posiciones (negativo = sube prioridad, positivo = baja). */
    suspend fun move(id: Long, delta: Int) = change { list ->
        if (list.size <= 1 || delta == 0) return@change
        val from = list.indexOfFirst { it.game.id == id }
        if (from < 0) return@change
        val to = (from + delta).coerceIn(0, list.lastIndex)
        if (to == from) return@change
        val item = list.removeAt(from)
        list.add(to, item)
    }

    /** Promueve la entrada [id] al primer puesto de prioridad («Siguiente por jugar»). */
    suspend fun moveToTop(id: Long) = change { list ->
        if (list.size <= 1) return@change
        val from = list.indexOfFirst { it.game.id == id }
        if (from <= 0) return@change
        val item = list.removeAt(from)
        list.add(0, item)
    }

    /** Quita la entrada con [id] del backlog. */
    suspend fun remove(id: Long) = change { list ->
        list.removeAll { it.game.id == id }
    }

    /**
     * Comprueba logros confirmados en la biblioteca del usuario para [title].
     *
     * Requiere coincidencia exacta por `steamAppId` en Steam o por `igdbId` guardado en el catálogo
     * (mediante [igdbIdOf]); nunca confirma solo por coincidencia de título.
     */
    suspend fun findLibraryAchievements(
        title: BacklogTitle,
        games: List<GameListEntry>,
        igdbIdOf: (suspend (GameKey) -> Long?)? = null,
    ): List<String> {
        val steamId = title.steamAppId?.toString()
        val lines = LinkedHashSet<String>()
        for (row in games) {
            val total = row.base.total + row.dlc.total
            if (total <= 0) continue
            val matchesSteam = steamId != null &&
                row.game.key.platform == Platform.STEAM &&
                row.game.key.externalId == steamId
            val matchesIgdb = !matchesSteam &&
                title.hasIgdbId &&
                igdbIdOf?.invoke(row.game.key) == title.id
            if (!matchesSteam && !matchesIgdb) continue

            val platform = row.game.subPlatform?.takeIf { it.isNotBlank() }
                ?: platformLabel(row.game.key.platform)
            lines.add("$platform · ${formatThousands(total)} logros en tu biblioteca")
        }
        return lines.toList()
    }

    private suspend fun change(mutation: (MutableList<BacklogEntry>) -> Unit) {
        writes.withLock {
            val current = readStrict().toMutableList()
            mutation(current)
            settings.put(settingKey, BacklogJson.encodeEntries(current))
        }
    }

    private suspend fun readStrict(): List<BacklogEntry> {
        val raw = settings.observe(settingKey).first()
        if (raw.isNullOrBlank()) return emptyList()
        return BacklogJson.decodeEntries(raw)
    }

    companion object {
        const val SETTING_KEY = "backlog.v1"
        const val DEFAULT_NEXT_TO_PLAY_LIMIT = 6

        internal fun resolveDetailId(title: String, platform: Platform, igdbId: Long?): Long =
            if (igdbId != null && igdbId > 0L) igdbId else manualBacklogId(platform, title)

        internal fun toNextToPlay(entries: List<BacklogEntry>, limit: Int): BacklogNextToPlay {
            val maxItems = limit.coerceAtLeast(0)
            val rows = entries.take(maxItems).mapIndexed { index, entry ->
                BacklogNextToPlayRow(
                    rank = index + 1,
                    id = entry.game.id,
                    name = entry.game.name,
                    coverUrl = entry.game.coverUrl,
                    platform = entry.appPlatform,
                    platformText = entry.planText,
                    trackedKey = entry.trackedKey,
                )
            }
            return BacklogNextToPlay(rows = rows, totalCount = entries.size)
        }
    }
}
