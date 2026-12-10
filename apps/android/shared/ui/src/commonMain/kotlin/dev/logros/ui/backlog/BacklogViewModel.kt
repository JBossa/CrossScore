package dev.logros.ui.backlog

import dev.logros.core.log.AppLog
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.GameListEntry
import dev.logros.ui.games.catalog.GameGuideRules
import dev.logros.ui.games.catalog.GameGuides
import dev.logros.ui.games.catalog.GameGuidesCatalog
import dev.logros.ui.games.catalog.PsnProfilesGuideLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Estado y lógica reactiva del backlog: lista priorizada con filtrado/orden/reordenado,
 * buscador IGDB con debounce, hoja de planeación (logros en Steam y biblioteca) y ficha de
 * información del juego con traducción opcional al español.
 */
class BacklogViewModel(
    private val store: BacklogStore,
    private val scope: CoroutineScope,
    private val catalog: BacklogCatalog = BacklogCatalog.Unconfigured,
    private val steamCatalog: BacklogSteamCatalog? = null,
    private val translator: BacklogDescriptionTranslator? = null,
    gamesRepo: AchievementRepository? = null,
    private val igdbIdOf: (suspend (GameKey) -> Long?)? = null,
    private val guidesCatalog: GameGuidesCatalog? = null,
    private val searchDebounce: Duration = DEFAULT_SEARCH_DEBOUNCE,
    initialQuery: String? = null,
) {
    private val _state = MutableStateFlow(BacklogUiState())
    val state: StateFlow<BacklogUiState> = _state.asStateFlow()

    private val entriesFlow = MutableStateFlow<List<BacklogEntry>>(emptyList())
    private val gamesFlow = MutableStateFlow<List<GameListEntry>>(emptyList())
    private val igdbIdsFlow = MutableStateFlow<Map<GameKey, Long>>(emptyMap())

    private var debounceJob: Job? = null
    private var searchJob: Job? = null
    private var sheetJob: Job? = null
    private var guidesJob: Job? = null
    private var lastSearchedQuery: String? = null

    init {
        val observedGames: Flow<List<GameListEntry>> = gamesRepo?.observeGameList() ?: flowOf(emptyList())

        scope.launch {
            observedGames.collect { games ->
                gamesFlow.value = games
                if (igdbIdOf != null) {
                    val map = HashMap<GameKey, Long>()
                    for (row in games) {
                        val id = try {
                            igdbIdOf.invoke(row.game.key)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            null
                        }
                        if (id != null && id > 0L) map[row.game.key] = id
                    }
                    igdbIdsFlow.value = map
                }
            }
        }

        scope.launch {
            combine(
                store.entries.catch { error ->
                    AppLog.error("backlog", "No se pudo leer la lista.", error)
                    _state.update { it.copy(loaded = true, listError = "No se pudo abrir la lista de juegos.") }
                    emit(emptyList())
                },
                gamesFlow,
                igdbIdsFlow,
            ) { entries, games, igdbIds -> Triple(entries, games, igdbIds) }
                .collect { (entries, games, igdbIds) ->
                    entriesFlow.value = entries
                    val trackedByEntryId = buildMap {
                        for (entry in entries) {
                            matchTrackedGame(entry, games, igdbIds)?.let { put(entry.game.id, it) }
                        }
                    }
                    _state.update { current ->
                        val filters = availableBacklogFilters(entries)
                        val activeFilter = if (current.filter in filters) current.filter else BacklogFilter.All
                        val rows = applyBacklogQuery(entries, activeFilter, current.sort, trackedByEntryId)
                        val canReorder = current.sort == BacklogSort.PRIORITY &&
                            activeFilter == BacklogFilter.All &&
                            rows.size > 1
                        current.copy(
                            loaded = true,
                            totalCount = entries.size,
                            savedIds = entries.mapTo(HashSet(entries.size)) { it.game.id },
                            rows = rows,
                            filter = activeFilter,
                            availableFilters = filters,
                            canReorder = canReorder,
                        )
                    }
                }
        }

        scope.launch {
            val configured = checkCatalogConfigured()
            if (initialQuery != null) {
                applyInitialQueryInternal(initialQuery, configured)
            }
        }
    }

    /** Vuelve a comprobar si IGDB está configurado (p. ej. al regresar de Ajustes). */
    fun refreshCatalogStatus() {
        scope.launch {
            checkCatalogConfigured()
        }
    }

    fun selectTab(tab: BacklogTab) {
        _state.update { it.copy(tab = tab) }
    }

    fun stepTab(delta: Int) {
        val tabs = BacklogTab.entries
        val nextIndex = (_state.value.tab.ordinal + delta).coerceIn(0, tabs.lastIndex)
        selectTab(tabs[nextIndex])
    }

    fun setFilter(filter: BacklogFilter) {
        _state.update { current ->
            val target = if (filter in current.availableFilters) filter else BacklogFilter.All
            rebuildRows(current.copy(filter = target))
        }
    }

    fun cycleSort() {
        _state.update { current ->
            rebuildRows(current.copy(sort = current.sort.next()))
        }
    }

    fun setSort(sort: BacklogSort) {
        _state.update { current ->
            rebuildRows(current.copy(sort = sort))
        }
    }

    /** Abre la pestaña Buscador y, si [query] no está vacía, lanza la búsqueda de inmediato. */
    fun openSearch(query: String? = null) {
        scope.launch {
            val configured = checkCatalogConfigured()
            if (query == null) {
                _state.update { it.copy(tab = BacklogTab.SEARCH) }
            } else {
                applyInitialQueryInternal(query, configured)
            }
        }
    }

    fun onSearchQueryChange(raw: String) {
        val limited = raw.take(MAX_QUERY_LENGTH)
        _state.update { it.copy(searchQuery = limited) }
        val trimmed = limited.trim()
        if (!_state.value.igdbConfigured) {
            debounceJob?.cancel()
            searchJob?.cancel()
            lastSearchedQuery = null
            _state.update {
                it.copy(
                    searching = false,
                    searchResults = emptyList(),
                    searchStatus = SEARCH_UNCONFIGURED_TEXT,
                )
            }
            return
        }
        if (trimmed.isEmpty()) {
            debounceJob?.cancel()
            searchJob?.cancel()
            lastSearchedQuery = null
            _state.update {
                it.copy(
                    searching = false,
                    searchResults = emptyList(),
                    searchStatus = SEARCH_EMPTY_QUERY_TEXT,
                )
            }
            return
        }
        if (trimmed == lastSearchedQuery) {
            debounceJob?.cancel()
            return
        }
        debounceJob?.cancel()
        debounceJob = scope.launch {
            if (searchDebounce > Duration.ZERO) {
                delay(searchDebounce)
            }
            executeSearch(force = false)
        }
    }

    fun searchNow() {
        scope.launch {
            checkCatalogConfigured()
            executeSearch(force = true)
        }
    }

    fun moveEntryUp(id: Long) = mutateListOrder { store.move(id, -1) }

    fun moveEntryDown(id: Long) = mutateListOrder { store.move(id, 1) }

    fun moveEntryToTop(id: Long) = mutateListOrder { store.moveToTop(id) }

    fun reorderEntries(orderedIds: List<Long>) = mutateListOrder { store.reorder(orderedIds) }

    fun removeEntry(id: Long) {
        scope.launch {
            try {
                store.remove(id)
                _state.update { it.copy(listError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (error: Throwable) {
                AppLog.error("backlog", "No se pudo quitar el juego del backlog.", error)
                _state.update { it.copy(listError = "No se pudo quitar el juego de la lista.") }
            }
        }
    }

    fun openEditor(title: BacklogTitle) {
        sheetJob?.cancel()
        guidesJob?.cancel()
        val existing = entriesFlow.value.firstOrNull { it.game.id == title.id }
        val tracked = matchTrackedGameForTitle(
            title = title,
            preferredPlatform = existing?.appPlatform,
            trackedKey = existing?.trackedKey,
            games = gamesFlow.value,
            igdbIds = igdbIdsFlow.value,
        )
        val trackedKey = tracked?.game?.key ?: existing?.trackedKey
        val immediateGuides = if (guidesCatalog != null) {
            GameGuidesCatalog.buildImmediateForBacklog(
                title = title.name,
                platforms = title.platforms,
                steamAppId = title.steamAppId,
                trackedKey = trackedKey,
            )
        } else {
            GameGuides.Empty
        }
        _state.update {
            it.copy(
                psnGuideLinkOpen = false,
                sheet = BacklogSheet.Editor(
                    BacklogEditorState(
                        title = title,
                        existing = existing,
                        selectedPlatform = existing?.appPlatform,
                        achievementsLoading = true,
                        achievementsStatus = CHECKING_ACHIEVEMENTS_TEXT,
                        trackedGameKey = trackedKey,
                        guides = immediateGuides,
                        guidesLoading = guidesCatalog != null,
                        canManageGuides = guidesCatalog != null,
                    ),
                ),
            )
        }
        startGuidesForSheet(title, trackedKey, title.platforms, title.steamAppId)
        sheetJob = scope.launch {
            val libraryDeferred = async { queryLibraryAchievements(title) }
            val steamDeferred = async { querySteamAchievements(title) }
            val steam = steamDeferred.await()
            val library = libraryDeferred.await()
            val status = formatAchievementStatus(steam, library)
            updateEditorState(title.id) { editor ->
                editor.copy(
                    achievementsLoading = false,
                    achievementsStatus = status,
                )
            }
        }
    }

    fun selectEditorPlatform(platform: Platform?) {
        _state.update { current ->
            val sheet = current.sheet as? BacklogSheet.Editor ?: return@update current
            current.copy(sheet = BacklogSheet.Editor(sheet.state.copy(selectedPlatform = platform, error = null)))
        }
    }

    fun saveEditor() {
        val currentSheet = _state.value.sheet as? BacklogSheet.Editor ?: return
        val editor = currentSheet.state
        if (editor.saving) return
        scope.launch {
            updateEditorState(editor.title.id) { it.copy(saving = true, error = null) }
            try {
                val planned = editor.selectedPlatform?.let(BacklogPlatforms::label)
                val entry = BacklogEntry(
                    game = editor.title,
                    plannedPlatform = planned,
                    trackedKey = editor.existing?.trackedKey ?: editor.trackedGameKey,
                )
                store.save(entry)
                sheetJob?.cancel()
                guidesJob?.cancel()
                guidesJob = null
                _state.update { it.copy(sheet = null, psnGuideLinkOpen = false, tab = BacklogTab.LIST, listError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (error: Throwable) {
                AppLog.error("backlog", "No se pudo actualizar la lista.", error)
                updateEditorState(editor.title.id) {
                    it.copy(saving = false, error = "No se pudo actualizar el backlog.")
                }
            }
        }
    }

    fun removeFromEditor() {
        val currentSheet = _state.value.sheet as? BacklogSheet.Editor ?: return
        val editor = currentSheet.state
        if (editor.saving) return
        scope.launch {
            updateEditorState(editor.title.id) { it.copy(saving = true, error = null) }
            try {
                store.remove(editor.title.id)
                sheetJob?.cancel()
                guidesJob?.cancel()
                guidesJob = null
                _state.update { it.copy(sheet = null, psnGuideLinkOpen = false, listError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (error: Throwable) {
                AppLog.error("backlog", "No se pudo actualizar la lista.", error)
                updateEditorState(editor.title.id) {
                    it.copy(saving = false, error = "No se pudo actualizar el backlog.")
                }
            }
        }
    }

    fun openInfo(title: BacklogTitle) {
        sheetJob?.cancel()
        guidesJob?.cancel()
        val existing = entriesFlow.value.firstOrNull { it.game.id == title.id }
        val tracked = matchTrackedGameForTitle(
            title = title,
            preferredPlatform = existing?.appPlatform,
            trackedKey = existing?.trackedKey,
            games = gamesFlow.value,
            igdbIds = igdbIdsFlow.value,
        )
        val trackedKey = tracked?.game?.key ?: existing?.trackedKey
        val immediateGuides = if (guidesCatalog != null) {
            GameGuidesCatalog.buildImmediateForBacklog(
                title = title.name,
                platforms = title.platforms,
                steamAppId = title.steamAppId,
                trackedKey = trackedKey,
            )
        } else {
            GameGuides.Empty
        }
        _state.update {
            it.copy(
                psnGuideLinkOpen = false,
                sheet = BacklogSheet.Info(
                    BacklogInfoState(
                        title = title,
                        inBacklog = existing != null,
                        trackedGameKey = trackedKey,
                        loading = title.hasIgdbId,
                        notice = if (!title.hasIgdbId) INFO_NOT_FOUND_TEXT else null,
                        guides = immediateGuides,
                        guidesLoading = guidesCatalog != null,
                        canManageGuides = guidesCatalog != null,
                    ),
                ),
            )
        }
        startGuidesForSheet(title, trackedKey, title.platforms, title.steamAppId)
        if (!title.hasIgdbId) return

        sheetJob = scope.launch {
            val configured = checkCatalogConfigured()
            if (!configured) {
                updateInfoState(title.id) { it.copy(loading = false, notice = INFO_UNCONFIGURED_TEXT) }
                return@launch
            }
            val details = try {
                catalog.details(title.id)
            } catch (e: CancellationException) {
                throw e
            } catch (error: Throwable) {
                AppLog.info("backlog", "No se pudo cargar la información del juego desde IGDB (${error::class.simpleName}).")
                updateInfoState(title.id) { it.copy(loading = false, notice = INFO_ERROR_TEXT) }
                return@launch
            }

            if (details == null) {
                updateInfoState(title.id) { it.copy(loading = false, notice = INFO_NOT_FOUND_TEXT) }
                return@launch
            }

            val emptyNotice = if (details.images.isEmpty() && details.summary.isNullOrBlank()) {
                INFO_EMPTY_TEXT
            } else {
                null
            }
            updateInfoState(title.id) {
                it.copy(
                    loading = false,
                    details = details,
                    notice = emptyNotice,
                    selectedImageIndex = 0,
                )
            }

            val enrichedSteam = details.steamAppId?.takeIf { it > 0u } ?: title.steamAppId
            val hadPsn = trackedKey?.platform == Platform.PSN ||
                title.platforms.any(GameGuideRules::isPlayStationTrophyPlatform)
            val hadXbox = trackedKey?.platform == Platform.XBOX ||
                title.platforms.any(GameGuideRules::isXboxAchievementPlatform)
            val detailsAddPsn = !hadPsn && details.platforms.any(GameGuideRules::isPlayStationTrophyPlatform)
            val detailsAddXbox = !hadXbox && details.platforms.any(GameGuideRules::isXboxAchievementPlatform)
            val detailsAddSteam = enrichedSteam != null && enrichedSteam != title.steamAppId
            if (detailsAddSteam || detailsAddPsn || detailsAddXbox) {
                val combinedPlatforms = (title.platforms + details.platforms).distinct()
                val currentAuto = (_state.value.sheet as? BacklogSheet.Info)
                    ?.state
                    ?.takeIf { it.title.id == title.id }
                    ?.guides
                startGuidesForSheet(title, trackedKey, combinedPlatforms, enrichedSteam, previousGuides = currentAuto)
            }

            val summary = details.summary
            if (!summary.isNullOrBlank() && translator != null) {
                val translated = try {
                    translator.toSpanish(summary)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Se conserva la descripción original si la traducción no está disponible.
                    null
                }
                if (!translated.isNullOrBlank()) {
                    updateInfoState(title.id) { it.copy(translatedSummary = translated) }
                }
            }
        }
    }

    fun switchSheetToInfo() {
        val current = _state.value.sheet as? BacklogSheet.Editor ?: return
        openInfo(current.state.title)
    }

    fun switchSheetToEditor() {
        val current = _state.value.sheet as? BacklogSheet.Info ?: return
        val details = current.state.details
        val enrichedTitle = if (details != null) {
            current.state.title.copy(
                coverUrl = details.coverUrl ?: current.state.title.coverUrl,
                year = details.year ?: current.state.title.year,
                platforms = if (details.platforms.isNotEmpty()) details.platforms else current.state.title.platforms,
                steamAppId = details.steamAppId ?: current.state.title.steamAppId,
                igdbSlug = details.igdbSlug ?: current.state.title.igdbSlug,
            )
        } else {
            current.state.title
        }
        openEditor(enrichedTitle)
    }

    fun stepInfoImage(delta: Int) {
        _state.update { current ->
            val info = (current.sheet as? BacklogSheet.Info)?.state ?: return@update current
            if (info.images.size <= 1) return@update current
            val next = ((info.selectedImageIndex + delta) % info.images.size + info.images.size) % info.images.size
            current.copy(sheet = BacklogSheet.Info(info.copy(selectedImageIndex = next)))
        }
    }

    fun selectInfoImage(index: Int) {
        _state.update { current ->
            val info = (current.sheet as? BacklogSheet.Info)?.state ?: return@update current
            if (index !in info.images.indices) return@update current
            current.copy(sheet = BacklogSheet.Info(info.copy(selectedImageIndex = index)))
        }
    }

    fun openPsnGuideLinkEditor() {
        if (guidesCatalog == null || _state.value.sheet == null) return
        _state.update { it.copy(psnGuideLinkOpen = true) }
    }

    fun closePsnGuideLinkEditor() {
        _state.update { it.copy(psnGuideLinkOpen = false) }
    }

    suspend fun saveCustomPsnProfilesUrl(url: String?) {
        val catalog = guidesCatalog ?: return
        val titleId = when (val sheet = _state.value.sheet) {
            is BacklogSheet.Editor -> sheet.state.title.id
            is BacklogSheet.Info -> sheet.state.title.id
            null -> return
        }
        catalog.saveCustomPsnProfilesUrlForBacklog(titleId, url)
    }

    fun dismissSheet() {
        sheetJob?.cancel()
        sheetJob = null
        guidesJob?.cancel()
        guidesJob = null
        _state.update { it.copy(sheet = null, psnGuideLinkOpen = false) }
    }

    private suspend fun applyInitialQueryInternal(query: String, configured: Boolean) {
        val limited = query.take(MAX_QUERY_LENGTH)
        debounceJob?.cancel()
        _state.update {
            it.copy(
                tab = BacklogTab.SEARCH,
                searchQuery = limited,
                igdbConfigured = configured,
            )
        }
        if (limited.isNotBlank()) {
            executeSearch(force = true)
        } else if (!configured) {
            _state.update { it.copy(searchStatus = SEARCH_UNCONFIGURED_TEXT) }
        }
    }

    private suspend fun checkCatalogConfigured(): Boolean {
        val configured = try {
            catalog.isConfigured()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
        _state.update { current ->
            val updatedStatus = when {
                !configured -> SEARCH_UNCONFIGURED_TEXT
                current.searchStatus == SEARCH_UNCONFIGURED_TEXT -> SEARCH_IDLE_TEXT
                else -> current.searchStatus
            }
            current.copy(igdbConfigured = configured, searchStatus = updatedStatus)
        }
        return configured
    }

    private fun executeSearch(force: Boolean) {
        debounceJob?.cancel()
        val query = _state.value.searchQuery.trim()
        val configured = _state.value.igdbConfigured
        if (!configured || query.isEmpty()) {
            searchJob?.cancel()
            lastSearchedQuery = null
            _state.update {
                it.copy(
                    searching = false,
                    searchResults = emptyList(),
                    searchStatus = if (configured) SEARCH_EMPTY_QUERY_TEXT else SEARCH_UNCONFIGURED_TEXT,
                )
            }
            return
        }
        if (!force && query == lastSearchedQuery) return

        searchJob?.cancel()
        lastSearchedQuery = query
        _state.update { it.copy(searching = true, searchStatus = SEARCH_LOADING_TEXT) }
        val activeJob = scope.launch {
            try {
                val results = catalog.search(query)
                _state.update {
                    it.copy(
                        searching = false,
                        searchResults = results,
                        searchStatus = if (results.isEmpty()) {
                            "No se encontraron resultados para «$query»."
                        } else {
                            "Resultados para «$query»"
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (error: Throwable) {
                lastSearchedQuery = null
                AppLog.error("backlog", "Falló la búsqueda en IGDB.", error)
                _state.update {
                    it.copy(
                        searching = false,
                        searchStatus = SEARCH_ERROR_TEXT,
                    )
                }
            }
        }
        searchJob = activeJob
    }

    private fun mutateListOrder(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
                _state.update { it.copy(listError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (error: Throwable) {
                AppLog.error("backlog", "No se pudo guardar el orden del backlog.", error)
                _state.update { it.copy(listError = "No se pudo guardar el nuevo orden de la lista.") }
            }
        }
    }

    private suspend fun queryLibraryAchievements(title: BacklogTitle): List<String> = try {
        store.findLibraryAchievements(title, gamesFlow.value, igdbIdOf)
    } catch (e: CancellationException) {
        throw e
    } catch (error: Throwable) {
        AppLog.error("backlog", "No se pudieron consultar los logros de la biblioteca.", error)
        emptyList()
    }

    private suspend fun querySteamAchievements(title: BacklogTitle): SteamAchievementEvidence? {
        val steamId = title.steamAppId ?: return null
        val client = steamCatalog ?: return null
        return try {
            client.find(steamId)
        } catch (e: CancellationException) {
            throw e
        } catch (error: Throwable) {
            AppLog.info("backlog", "No se pudieron verificar los logros de Steam (${error::class.simpleName}).")
            null
        }
    }

    private fun rebuildRows(state: BacklogUiState): BacklogUiState {
        val entries = entriesFlow.value
        val games = gamesFlow.value
        val igdbIds = igdbIdsFlow.value
        val trackedByEntryId = buildMap {
            for (entry in entries) {
                matchTrackedGame(entry, games, igdbIds)?.let { put(entry.game.id, it) }
            }
        }
        val rows = applyBacklogQuery(entries, state.filter, state.sort, trackedByEntryId)
        val canReorder = state.sort == BacklogSort.PRIORITY &&
            state.filter == BacklogFilter.All &&
            rows.size > 1
        return state.copy(rows = rows, canReorder = canReorder)
    }

    private fun startGuidesForSheet(
        title: BacklogTitle,
        trackedKey: GameKey?,
        platforms: List<String>,
        steamAppId: UInt?,
        previousGuides: GameGuides? = null,
    ) {
        val catalog = guidesCatalog ?: return
        guidesJob?.cancel()
        val immediate = GameGuidesCatalog.buildImmediateForBacklog(
            title = title.name,
            platforms = platforms,
            steamAppId = steamAppId,
            trackedKey = trackedKey,
        )
        val initialAuto = if (previousGuides != null) {
            GameGuides(
                steam = immediate.steam ?: previousGuides.steam,
                psnProfiles = immediate.psnProfiles ?: previousGuides.psnProfiles?.takeUnless { it.isCustomDirectUrl },
                powerPyx = immediate.powerPyx ?: previousGuides.powerPyx,
            )
        } else {
            immediate
        }
        val autoGuidesFlow = MutableStateFlow(initialAuto)
        val loadingFlow = MutableStateFlow(true)
        guidesJob = scope.launch {
            launch {
                combine(
                    autoGuidesFlow,
                    catalog.observeCustomPsnProfilesUrlForBacklog(title.id),
                    loadingFlow,
                ) { auto, rawCustom, loading ->
                    val normalizedCustom = GameGuideRules.tryNormalizePsnProfilesUrl(rawCustom)
                    val psn = if (normalizedCustom != null) {
                        PsnProfilesGuideLink(normalizedCustom, isCustomDirectUrl = true)
                    } else {
                        auto.psnProfiles
                    }
                    Triple(auto.copy(psnProfiles = psn), normalizedCustom, loading)
                }.collect { (effective, customUrl, loading) ->
                    updateActiveSheetGuides(title.id, effective, customUrl, loading)
                }
            }
            val resolved = try {
                catalog.getBacklogGuides(
                    backlogId = title.id,
                    title = title.name,
                    igdbId = title.id.takeIf { it > 0L },
                    platforms = platforms,
                    steamAppId = steamAppId,
                    trackedKey = trackedKey,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            if (resolved != null) {
                autoGuidesFlow.value = resolved
            }
            loadingFlow.value = false
        }
    }

    private fun updateActiveSheetGuides(
        titleId: Long,
        guides: GameGuides,
        customPsnProfilesUrl: String?,
        guidesLoading: Boolean,
    ) {
        _state.update { current ->
            when (val sheet = current.sheet) {
                is BacklogSheet.Editor -> if (sheet.state.title.id == titleId) {
                    current.copy(
                        sheet = BacklogSheet.Editor(
                            sheet.state.copy(
                                guides = guides,
                                guidesLoading = guidesLoading,
                                customPsnProfilesUrl = customPsnProfilesUrl,
                            ),
                        ),
                    )
                } else {
                    current
                }
                is BacklogSheet.Info -> if (sheet.state.title.id == titleId) {
                    current.copy(
                        sheet = BacklogSheet.Info(
                            sheet.state.copy(
                                guides = guides,
                                guidesLoading = guidesLoading,
                                customPsnProfilesUrl = customPsnProfilesUrl,
                            ),
                        ),
                    )
                } else {
                    current
                }
                null -> current
            }
        }
    }

    private fun updateEditorState(titleId: Long, transform: (BacklogEditorState) -> BacklogEditorState) {
        _state.update { current ->
            val sheet = current.sheet as? BacklogSheet.Editor ?: return@update current
            if (sheet.state.title.id != titleId) return@update current
            current.copy(sheet = BacklogSheet.Editor(transform(sheet.state)))
        }
    }

    private fun updateInfoState(titleId: Long, transform: (BacklogInfoState) -> BacklogInfoState) {
        _state.update { current ->
            val sheet = current.sheet as? BacklogSheet.Info ?: return@update current
            if (sheet.state.title.id != titleId) return@update current
            current.copy(sheet = BacklogSheet.Info(transform(sheet.state)))
        }
    }

    companion object {
        val DEFAULT_SEARCH_DEBOUNCE: Duration = 400.milliseconds
        const val MAX_QUERY_LENGTH = 180
    }
}
