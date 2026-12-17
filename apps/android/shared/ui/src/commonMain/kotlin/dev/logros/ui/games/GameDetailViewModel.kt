package dev.logros.ui.games

import dev.logros.core.art.GameArt
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.GameKey
import dev.logros.data.art.GameArtRepository
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.GameDetailData
import dev.logros.ui.games.catalog.CatalogGame
import dev.logros.ui.games.catalog.GameCatalogLoader
import dev.logros.ui.games.catalog.GameGuideRules
import dev.logros.ui.games.catalog.GameGuides
import dev.logros.ui.games.catalog.GameGuidesCatalog
import dev.logros.ui.games.catalog.PsnProfilesGuideLink
import dev.logros.ui.games.catalog.catalogAttempt
import dev.logros.ui.games.catalog.combineCatalogInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.datetime.TimeZone

/**
 * Detalle de un juego: los datos guardados más las opciones de pantalla, que sobreviven a las resincronizaciones.
 * [build] solo lo cambian las pruebas (para contar reconstrucciones); el constructor público usa [buildDetailUi].
 */
class GameDetailViewModel internal constructor(
    repo: AchievementRepository,
    private val key: GameKey,
    scope: CoroutineScope,
    internal val zone: TimeZone = TimeZone.currentSystemDefault(),
    gamepad: Boolean,
    artRepo: GameArtRepository? = null,
    initial: DetailOptions = DetailOptions(),
    private val build: (GameDetailData, DetailOptions, TimeZone, Boolean, GameArt?) -> DetailUi,
    private val catalog: GameCatalogLoader? = null,
    private val guidesCatalog: GameGuidesCatalog? = null,
) {
    constructor(
        repo: AchievementRepository,
        key: GameKey,
        scope: CoroutineScope,
        zone: TimeZone = TimeZone.currentSystemDefault(),
        gamepad: Boolean,
        artRepo: GameArtRepository? = null,
        initial: DetailOptions = DetailOptions(),
        catalog: GameCatalogLoader? = null,
        guidesCatalog: GameGuidesCatalog? = null,
    ) : this(repo, key, scope, zone, gamepad, artRepo, initial, ::buildDetailUi, catalog, guidesCatalog)

    private val data = repo.observeGameDetail(key).shareIn(scope, SharingStarted.Eagerly, replay = 1)
    internal val catalogAvailable = (catalog?.configurationChanges?.map {
        catalogAttempt { catalog.isConfigured() }.getOrDefault(false)
    } ?: flowOf(false)).stateIn(scope, SharingStarted.Eagerly, false)
    internal val catalogStatus = MutableStateFlow<String?>(null)
    internal val canCustomizeBanner: Boolean get() = catalog != null
    internal val canManageGuides: Boolean get() = guidesCatalog != null
    private val autoGuides = MutableStateFlow(GameGuides.Empty)
    internal val guidesLoading = MutableStateFlow(false)
    internal val customPsnProfilesUrl: StateFlow<String?> = (guidesCatalog?.observeCustomPsnProfilesUrl(key) ?: flowOf(null))
        .stateIn(scope, SharingStarted.Eagerly, null)
    internal val guides: StateFlow<GameGuides> = combine(autoGuides, customPsnProfilesUrl) { auto, custom ->
        val normalized = GameGuideRules.tryNormalizePsnProfilesUrl(custom)
        val psn = if (normalized != null) PsnProfilesGuideLink(normalized, isCustomDirectUrl = true) else auto.psnProfiles
        auto.copy(psnProfiles = psn)
    }.stateIn(scope, SharingStarted.Eagerly, GameGuides.Empty)

    init {
        if (catalog != null) scope.launch {
            combine(data.map { it?.game?.let { game -> game.title to game.subPlatform } }.distinctUntilChanged(),
                catalog.configurationChanges) { game, _ -> game }
                .collectLatest { game ->
                    catalogStatus.value = null
                    if (game != null && catalogAttempt { catalog.isConfigured() }.getOrDefault(false)) {
                        val (title, subPlatform) = game
                        catalogStatus.value = "Cargando información de IGDB…"
                        catalogStatus.value = catalogAttempt { catalog.load(key, title, subPlatform) }.exceptionOrNull()
                            ?.let { "No se pudieron consultar los datos de IGDB." }
                    }
                }
        }
        if (guidesCatalog != null) scope.launch {
            data.map { detail -> detail?.let { it.game.title to it.igdbMetadata?.igdbId } }
                .distinctUntilChanged()
                .collectLatest { info ->
                    if (info == null) {
                        autoGuides.value = GameGuides.Empty
                        guidesLoading.value = false
                        return@collectLatest
                    }
                    val (title, igdbId) = info
                    if (!autoGuides.value.hasAny) {
                        autoGuides.value = GameGuidesCatalog.buildImmediate(key, title, null)
                    }
                    guidesLoading.value = true
                    val resolved = catalogAttempt { guidesCatalog.getGuides(key, title, igdbId, null) }.getOrNull()
                    if (resolved != null) autoGuides.value = resolved
                    guidesLoading.value = false
                }
        }
    }

    // El foco va aparte: moverlo (cada paso del D-pad) no debe reconstruir toda la pantalla.
    private val _options = MutableStateFlow(initial.copy(focused = null))
    private val _focused = MutableStateFlow(initial.focused)

    /** Opciones actuales (con el foco), para guardarlas fuera y volver a pasarlas como `initial`. */
    val options: StateFlow<DetailOptions> =
        combine(_options, _focused) { o, f -> o.copy(focused = f) }
            .stateIn(scope + Dispatchers.Unconfined, SharingStarted.Eagerly, initial)

    /** Pestañas de los últimos datos leídos (0 mientras carga o sin detalle); se actualiza antes de emitir [state]. */
    @Volatile private var tabCount = 0

    /** Null mientras carga o si el juego no existe. */
    val state: StateFlow<DetailUi?> =
        combine(
            data,
            _options,
            (artRepo?.observeArt() ?: flowOf(emptyMap<GameKey, GameArt>())).map { it[key] }.distinctUntilChanged(),
            catalog?.preference(key) ?: flowOf(null),
            catalog?.banner(key) ?: flowOf(null),
        ) { detail, o, art, preference, banner ->
            detail?.let {
                val ui = build(it, o, zone, gamepad, art)
                ui.copy(
                    catalog = if (preference == "manual") combineCatalogInfo(it.nativeMetadata, it.igdbMetadata, true) else ui.catalog,
                    bannerOverride = banner,
                )
            }.also { tabCount = it?.tabs?.size ?: 0 }
        }.stateIn(scope, SharingStarted.Eagerly, null)

    internal suspend fun searchCatalog(title: String): List<CatalogGame> = catalog?.search(title).orEmpty()

    internal suspend fun saveCatalogMatch(match: CatalogGame) {
        catalog?.saveManualMatch(key, match)
        catalogStatus.value = null
    }

    internal suspend fun translateSummary(summary: String): String =
        catalogAttempt { catalog?.descriptions?.getSpanish(summary) }.getOrNull() ?: summary

    internal suspend fun updateBanner(url: String?) { catalog?.setBanner(key, url) }

    internal suspend fun saveCustomPsnProfilesUrl(url: String?) { guidesCatalog?.saveCustomPsnProfilesUrl(key, url) }

    /** Pestaña a la que se pasó, o null si no se movió (ya estaba en el borde o no hay pestañas). */
    fun nextTab(): Int? = moveTab(+1)
    fun prevTab(): Int? = moveTab(-1)

    /**
     * Sin dar la vuelta. Parte de la última pestaña pedida (recortada a las pestañas actuales), no de [state]: con
     * L1/R1 en autorrepetición [state] puede ir atrasado y dos pulsaciones seguidas deben avanzar dos pestañas.
     */
    private fun moveTab(delta: Int): Int? = changeTab { current -> current + delta }

    /** Salta a una pestaña (clic en su chip); devuelve la pestaña, o null si está fuera de rango o ya era esa. */
    fun selectTab(index: Int): Int? = changeTab { index }

    private fun changeTab(target: (current: Int) -> Int): Int? {
        while (true) {
            val count = tabCount
            if (count == 0) return null
            val o = _options.value
            val current = o.tab.coerceIn(0, count - 1)
            val t = target(current)
            if (t !in 0 until count || t == current) return null
            if (_options.compareAndSet(o, o.copy(tab = t))) return t
        }
    }

    fun cycleSort() = _options.update { it.copy(sort = it.sort.next()) }
    fun setSort(sort: AchievementSort) = _options.update { it.copy(sort = sort) }
    fun toggleHideEarned() = _options.update { it.copy(hideEarned = !it.hideEarned) }

    internal fun showAchievement(tab: Int, row: AchievementRowUi) {
        if (tab !in 0 until tabCount) return
        setFocused(row.key)
        _options.update { it.copy(tab = tab, hideEarned = it.hideEarned && !row.earned) }
    }
    fun toggleReveal(key: AchievementKey) =
        _options.update { it.copy(revealed = if (key in it.revealed) it.revealed - key else it.revealed + key) }

    /** Revela todos los logros ocultos pendientes o los vuelve a ocultar si ya estaban todos revelados. */
    fun toggleRevealAll(keys: Collection<AchievementKey>) = _options.update { o ->
        if (keys.isNotEmpty() && keys.all { it in o.revealed }) {
            o.copy(revealed = o.revealed - keys.toSet())
        } else {
            o.copy(revealed = o.revealed + keys)
        }
    }

    fun setFocused(key: AchievementKey?) { _focused.value = key }
}
