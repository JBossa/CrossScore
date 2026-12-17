package dev.logros.ui.games

import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.Platform
import dev.logros.ui.components.rememberFocusRestorer
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.parts.AchievementGrid
import dev.logros.ui.games.parts.AchievementPanel
import dev.logros.ui.games.parts.ActiveGroupProgress
import dev.logros.ui.games.parts.SortMenu
import dev.logros.ui.games.parts.consoleBadges
import dev.logros.ui.games.parts.BannerSheet
import dev.logros.ui.games.parts.CatalogMatchSheet
import dev.logros.ui.games.parts.DETAIL_GUIDES_BUTTON_TAG
import dev.logros.ui.games.parts.DETAIL_REVEAL_BUTTON_TAG
import dev.logros.ui.games.parts.DetailHero
import dev.logros.ui.games.parts.DetailTabs
import dev.logros.ui.games.parts.DetailsSheet
import dev.logros.ui.games.parts.GameGuidesSheet
import dev.logros.ui.games.parts.GameInformation
import dev.logros.ui.games.parts.PsnProfilesLinkSheet
import dev.logros.ui.games.parts.ScreenshotViewer
import dev.logros.ui.input.Hint
import dev.logros.ui.input.HintAction
import dev.logros.ui.input.PadAction
import dev.logros.ui.input.PlatformBackHandler
import dev.logros.ui.input.onPadAction
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape
import kotlinx.coroutines.delay

val GAME_DETAIL_HINTS = listOf(
    Hint(HintAction.TABS, "Base / DLC"),
    Hint(HintAction.SORT, "Ordenar"),
    Hint(HintAction.DETAILS, "Métricas"),
    Hint(HintAction.BACK, "Atrás"),
)

const val NO_DETAIL_TEXT = "Aún no hay logros sincronizados para este juego."
const val NOTHING_LEFT_TEXT = "No quedan logros por ganar."
const val DETAIL_TOGGLE_HIDDEN_TAG = "detail-toggle-hidden"
const val DETAIL_METRICS_BUTTON_TAG = "detail-metrics-btn"

private enum class DetailModal { METRICS, INFORMATION, GUIDES, PSNP_GUIDE_LINK, CATALOG, BANNER, SCREENSHOTS }
private val noBacklogAction: (String, Platform, Long?) -> Unit = { _, _, _ -> }

fun achievementRowTag(key: AchievementKey): String = "achievement-row-${key.externalId}"

private fun achievementSortLabel(sort: AchievementSort): String = when (sort) {
    AchievementSort.DATE -> "Fecha"
    AchievementSort.RARITY -> "Rareza"
    AchievementSort.TYPE -> "Tipo"
}

@Composable
fun GameDetailScreen(
    vm: GameDetailViewModel,
    onBack: () -> Unit,
    active: Boolean = true,
    onHints: (List<Hint>) -> Unit = {},
    onAddToBacklog: (String, Platform, Long?) -> Unit = noBacklogAction,
    companionActive: Boolean = false,
) {
    val ui by vm.state.collectAsState()
    val model = ui ?: return
    val options by vm.options.collectAsState()
    val catalogAvailable by vm.catalogAvailable.collectAsState()
    val catalogStatus by vm.catalogStatus.collectAsState()
    val guides by vm.guides.collectAsState()
    val guidesLoading by vm.guidesLoading.collectAsState()
    val customPsnProfilesUrl by vm.customPsnProfilesUrl.collectAsState()
    val uriHandler = LocalUriHandler.current
    val rows = model.rows
    val ids = remember(rows) { rows.map { it.key.externalId } }
    val indices = remember(ids) { ids.withIndex().associate { (index, id) -> id to index } }
    val selected = indices[options.focused?.externalId]?.let(rows::get) ?: rows.firstOrNull()
    val restorer = rememberFocusRestorer()
    val hide = remember { FocusRequester() }
    val summary = remember { FocusRequester() }
    val grid = key(model.tabs.getOrNull(model.selectedTab)?.groupId) { rememberLazyGridState() }
    var requestedTab by remember { mutableStateOf<Int?>(null) }
    var requestedRow by remember { mutableStateOf<String?>(null) }
    var modal by remember { mutableStateOf<DetailModal?>(null) }
    var psnLinkReturnModal by remember { mutableStateOf(DetailModal.GUIDES) }
    var screenshot by remember { mutableStateOf(0) }
    val modalState = rememberSaveableStateHolder()
    val sheetOpen = modal != null
    val hasInfo = model.catalog.hasEditorialInfo || model.recentUnlocks.isNotEmpty() || model.pendingPreview.isNotEmpty() ||
        model.header.playtimeText != null || model.header.lastPlayedText != null || catalogAvailable ||
        model.header.completion != null || model.metrics.activeSpanText != null || model.metrics.paceText != null ||
        model.tabs.size > 1 || consoleBadges(model.header.platform, model.header.subPlatform).isNotEmpty() ||
        vm.canCustomizeBanner || guides.hasAny || vm.canManageGuides
    val openGuideUrl: (String) -> Unit = { url -> runCatching { uriHandler.openUri(url) } }
    LaunchedEffect(modal, model.catalog.screenshots.isEmpty()) {
        if (modal == DetailModal.SCREENSHOTS && model.catalog.screenshots.isEmpty()) modal = DetailModal.INFORMATION
    }

    fun focusRow(index: Int): Boolean {
        if (restorer.request(ids[index])) return true
        grid.requestScrollToItem(index)
        return false
    }

    fun fallback(): Boolean = restorer.request(if (model.hasDetail) hide else summary)

    fun changeTab(to: Int?) {
        if (to != null) {
            // Ancla estable entre las dos cuadrículas para recibir también R1/L1 en autorrepetición.
            restorer.request(hide)
            requestedTab = to
            requestedRow = null
        }
    }

    LaunchedEffect(active, sheetOpen, requestedTab, requestedRow, model.selectedTab, ids, model.hasDetail) {
        if (!active || sheetOpen) return@LaunchedEffect
        val target = requestedTab
        if (target != null && target in model.tabs.indices && target != model.selectedTab) return@LaunchedEffect
        if (target != null) {
            val rowIndex = requestedRow?.let { indices[it] }
            if (requestedRow != null && rowIndex == null && model.hideEarned) return@LaunchedEffect
            repeat(40) {
                if (if (rows.isEmpty()) fallback() else focusRow(rowIndex ?: 0)) {
                    requestedTab = null
                    requestedRow = null
                    return@LaunchedEffect
                }
                delay(50)
            }
            requestedTab = null
            requestedRow = null
        } else if (!restorer.initialDone) {
            restorer.initial(ids, options.focused?.externalId?.takeIf { it in indices } ?: ids.firstOrNull(),
                focus = { id -> focusRow(indices.getValue(id)) }, fallback = ::fallback)
        } else {
            restorer.restore(ids, focus = { id -> focusRow(indices.getValue(id)) }, fallback = ::fallback,
                abort = { requestedTab != null || sheetOpen })
        }
    }
    LaunchedEffect(model.hasDetail, model.tabs.size, sheetOpen, active) {
        if (active) onHints(GAME_DETAIL_HINTS.filter {
            when (it.action) {
                HintAction.BACK -> true
                HintAction.TABS -> !sheetOpen && model.tabs.size > 1
                HintAction.SORT -> !sheetOpen && model.hasDetail
                else -> !sheetOpen
            }
        }.map {
            if (it.action == HintAction.TABS && model.header.platform == Platform.RETROACHIEVEMENTS) {
                Hint(HintAction.TABS, "Subsets")
            } else it
        })
    }
    PlatformBackHandler(active && !sheetOpen, onBack)
    BoxWithConstraints(
        Modifier.fillMaxSize().testTag("game-detail-root").then(restorer.rootModifier)
            .then(if (!model.hasDetail) Modifier.focusRequester(summary).focusable() else Modifier)
            .onPadAction { action ->
                if (sheetOpen || !active) return@onPadAction false
                when (action) {
                    PadAction.PREV_TAB -> changeTab(vm.prevTab())
                    PadAction.NEXT_TAB -> changeTab(vm.nextTab())
                    PadAction.SORT -> if (model.hasDetail) vm.cycleSort()
                    PadAction.DETAILS -> modal = DetailModal.METRICS
                    PadAction.BACK -> onBack()
                    else -> return@onPadAction false
                }
                true
            },
    ) {
        val compact = maxWidth < 760.dp
        val heroHeight = (maxHeight * 0.26f).coerceIn(82.dp, 190.dp)
        val panelHeight = (maxHeight * 0.25f).coerceIn(68.dp, 104.dp)
        Column(Modifier.fillMaxSize()) {
            DetailHero(model.header, Modifier.fillMaxWidth().height(heroHeight), model.catalog, model.bannerOverride, onBack)
            if (model.tabs.size > 1) {
                DetailTabs(
                    model.tabs, model.selectedTab, { changeTab(vm.selectTab(it)) },
                    Modifier.fillMaxWidth().padding(top = 3.dp),
                )
                model.tabs.getOrNull(model.selectedTab)?.let { ActiveGroupProgress(it, model.header.platform) }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (model.hasDetail) {
                    SortMenu(AchievementSort.entries, model.sort, ::achievementSortLabel, vm::setSort) { open ->
                        ActionPill("Orden: ${achievementSortLabel(model.sort)}", onClick = open)
                    }
                    if (model.unearnedHiddenKeys.isNotEmpty()) {
                        ActionPill(
                            text = if (model.allHiddenRevealed) "Ocultar spoilers" else "Revelar ocultos",
                            modifier = Modifier.testTag(DETAIL_TOGGLE_HIDDEN_TAG),
                            selected = model.allHiddenRevealed,
                        ) {
                            vm.toggleRevealAll(model.unearnedHiddenKeys)
                        }
                    }
                    ActionPill("Ocultar ganados", Modifier.focusRequester(hide).testTag("detail-hide-earned"), model.hideEarned) {
                        restorer.request(hide)
                        vm.toggleHideEarned()
                    }
                    if (companionActive && selected?.hidden == true && !selected.earned) {
                        ActionPill(
                            text = if (selected.masked) "Revelar logro" else "Ocultar logro",
                            modifier = Modifier.testTag(DETAIL_REVEAL_BUTTON_TAG),
                        ) { vm.toggleReveal(selected.key) }
                    }
                }
                ActionPill("Métricas", Modifier.testTag(DETAIL_METRICS_BUTTON_TAG)) { modal = DetailModal.METRICS }
                if (guides.hasAny || guidesLoading) {
                    ActionPill("Guías", Modifier.testTag(DETAIL_GUIDES_BUTTON_TAG)) { modal = DetailModal.GUIDES }
                }
                if (hasInfo) ActionPill("Información") { modal = DetailModal.INFORMATION }
                if (onAddToBacklog !== noBacklogAction) {
                    ActionPill("Añadir al backlog") {
                        onAddToBacklog(model.header.title, model.header.platform, model.catalog.igdbId)
                    }
                }
            }
            if (!model.hasDetail) {
                EmptyDetail(NO_DETAIL_TEXT, Modifier.fillMaxSize())
            } else {
                val cells: @Composable (Modifier) -> Unit = { modifier ->
                    if (rows.isEmpty()) {
                        EmptyDetail(if (model.hideEarned) NOTHING_LEFT_TEXT else "Esta pestaña no tiene logros.", modifier)
                    }
                    else AchievementGrid(
                        rows, model.rarestEarned?.key, grid,
                        cellModifier = { i, row ->
                            restorer.item(row.key.externalId, i)
                                .onFocusChanged { if (it.isFocused) vm.setFocused(row.key) }
                        },
                        onActivate = { row ->
                            // Un toque/Enter selecciona la insignia para el panel sin revelar spoilers automáticamente.
                            restorer.request(row.key.externalId)
                            vm.setFocused(row.key)
                        },
                        modifier = modifier,
                        selectedKey = selected?.key,
                    )
                }
                val toggleSelectedReveal = {
                    selected?.takeIf { it.masked || (it.hidden && !it.earned) }?.let { vm.toggleReveal(it.key) }
                    Unit
                }
                if (companionActive) {
                    cells(Modifier.weight(1f).fillMaxWidth())
                } else if (compact) {
                    cells(Modifier.weight(1f).fillMaxWidth())
                    if (selected != null) AchievementPanel(selected, Modifier.fillMaxWidth().height(panelHeight), compact = true, onReveal = toggleSelectedReveal)
                } else {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        cells(Modifier.weight(1f).fillMaxHeight())
                        if (selected != null) AchievementPanel(selected, Modifier.width(300.dp).fillMaxHeight(), onReveal = toggleSelectedReveal)
                    }
                }
            }
        }
        DetailsSheet(
            header = model.header,
            chart = model.chart,
            onDismiss = { modal = null },
            visible = active && modal == DetailModal.METRICS,
            metrics = model.metrics,
            rarestEarned = model.rarestEarned,
            zone = vm.zone,
        )
        if (active) when (modal) {
            DetailModal.INFORMATION -> modalState.SaveableStateProvider("game-information") {
                GameInformation(
                    detail = model,
                    catalogStatus = catalogStatus,
                    canMatch = catalogAvailable,
                    canCustomizeBanner = vm.canCustomizeBanner,
                    guides = guides,
                    guidesLoading = guidesLoading,
                    canManageGuides = vm.canManageGuides,
                    hasCustomPsnGuide = customPsnProfilesUrl != null,
                    translate = vm::translateSummary,
                    onDismiss = { modal = null },
                    onMatch = { modal = DetailModal.CATALOG },
                    onBanner = { modal = DetailModal.BANNER },
                    onOpenGuideUrl = openGuideUrl,
                    onEditPsnGuide = {
                        psnLinkReturnModal = DetailModal.INFORMATION
                        modal = DetailModal.PSNP_GUIDE_LINK
                    },
                    onScreenshot = { index ->
                        screenshot = index
                        modal = DetailModal.SCREENSHOTS
                    },
                    onGroup = { index ->
                        changeTab(vm.selectTab(index))
                        modal = null
                    },
                    onAchievement = { row ->
                        val tab = model.tabs.indexOfFirst { it.groupId == row.groupId }
                        if (tab >= 0) {
                            vm.showAchievement(tab, row)
                            requestedRow = row.key.externalId
                            requestedTab = tab
                            modal = null
                        }
                    },
                )
            }
            DetailModal.GUIDES -> GameGuidesSheet(
                guides = guides,
                loading = guidesLoading,
                hasCustomPsnUrl = customPsnProfilesUrl != null,
                canEditPsnUrl = vm.canManageGuides,
                onOpenUrl = openGuideUrl,
                onEditPsnUrl = {
                    psnLinkReturnModal = DetailModal.GUIDES
                    modal = DetailModal.PSNP_GUIDE_LINK
                },
                onDismiss = { modal = null },
            )
            DetailModal.PSNP_GUIDE_LINK -> PsnProfilesLinkSheet(
                currentUrl = customPsnProfilesUrl,
                save = vm::saveCustomPsnProfilesUrl,
                onDismiss = { modal = psnLinkReturnModal },
            )
            DetailModal.CATALOG -> CatalogMatchSheet(model.header.title, vm::searchCatalog, vm::saveCatalogMatch) {
                modal = DetailModal.INFORMATION
            }
            DetailModal.BANNER -> BannerSheet(model, vm::updateBanner) { modal = DetailModal.INFORMATION }
            DetailModal.SCREENSHOTS -> ScreenshotViewer(model.catalog.screenshots, screenshot) {
                modal = DetailModal.INFORMATION
            }
            else -> Unit
        }
    }
}

@Composable
private fun EmptyDetail(message: String, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(message, style = Logros.type.body, color = Logros.palette.textMuted)
    }
}

@Composable
private fun ActionPill(text: String, modifier: Modifier = Modifier, selected: Boolean? = null, onClick: () -> Unit) {
    val focus = modifier.focusGlow(PillShape, grow = false)
    if (selected == null) {
        AssistChip(onClick = onClick, label = { Text(text) }, modifier = focus)
    } else {
        FilterChip(
            selected = selected,
            onClick = onClick,
            label = { Text(text) },
            modifier = focus,
            colors = FilterChipDefaults.filterChipColors(
                containerColor = Logros.palette.surface,
                selectedContainerColor = Logros.palette.accentSoft,
            ),
            border = null,
        )
    }
}
