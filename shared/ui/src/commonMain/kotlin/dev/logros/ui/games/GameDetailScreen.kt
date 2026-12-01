package dev.logros.ui.games

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.logros.core.model.AchievementKey
import dev.logros.ui.components.rememberFocusRestorer
import dev.logros.ui.design.Pill
import dev.logros.ui.design.PillEmphasis
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.parts.AchievementGrid
import dev.logros.ui.games.parts.AchievementPanel
import dev.logros.ui.games.parts.DetailHero
import dev.logros.ui.games.parts.DetailTabs
import dev.logros.ui.games.parts.DetailsSheet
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

fun achievementRowTag(key: AchievementKey): String = "achievement-row-${key.externalId}"

private fun sortChipText(sort: AchievementSort) = "Orden: " + when (sort) {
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
) {
    val ui by vm.state.collectAsState()
    val model = ui ?: return
    val options by vm.options.collectAsState()
    val rows = model.rows
    val ids = remember(rows) { rows.map { it.key.externalId } }
    val indices = remember(ids) { ids.withIndex().associate { (index, id) -> id to index } }
    val selected = indices[options.focused?.externalId]?.let(rows::get) ?: rows.firstOrNull()
    val restorer = rememberFocusRestorer()
    val hide = remember { FocusRequester() }
    val summary = remember { FocusRequester() }
    val grid = key(model.tabs.getOrNull(model.selectedTab)?.groupId) { rememberLazyGridState() }
    var requestedTab by remember { mutableStateOf<Int?>(null) }
    var sheetOpen by remember { mutableStateOf(false) }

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
        }
    }

    LaunchedEffect(active, sheetOpen, requestedTab, model.selectedTab, ids, model.hasDetail) {
        if (!active || sheetOpen) return@LaunchedEffect
        val target = requestedTab
        if (target != null && target in model.tabs.indices && target != model.selectedTab) return@LaunchedEffect
        if (target != null) {
            repeat(40) {
                if (if (rows.isEmpty()) fallback() else focusRow(0)) {
                    requestedTab = null
                    return@LaunchedEffect
                }
                delay(50)
            }
            requestedTab = null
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
                    PadAction.DETAILS -> sheetOpen = true
                    PadAction.BACK -> onBack()
                    else -> return@onPadAction false
                }
                true
            },
    ) {
        val compact = maxWidth < 760.dp
        val heroHeight = (maxHeight * 0.32f).coerceAtMost(240.dp)
        val panelHeight = (maxHeight * 0.25f).coerceIn(68.dp, 104.dp)
        Column(Modifier.fillMaxSize()) {
            DetailHero(model.header, Modifier.fillMaxWidth().height(heroHeight))
            Row(
                Modifier.fillMaxWidth().padding(vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (model.hasDetail) {
                    DetailTabs(model.tabs, model.selectedTab, { changeTab(vm.selectTab(it)) }, Modifier.weight(1f))
                    ActionPill(sortChipText(model.sort), onClick = vm::cycleSort)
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
                }
                ActionPill("Métricas", Modifier.testTag(DETAIL_METRICS_BUTTON_TAG)) { sheetOpen = true }
            }
            if (!model.hasDetail) {
                EmptyDetail(NO_DETAIL_TEXT, Modifier.fillMaxSize())
            } else {
                val cells: @Composable (Modifier) -> Unit = { modifier ->
                    if (rows.isEmpty()) EmptyDetail(NOTHING_LEFT_TEXT, modifier)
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
                    )
                }
                val toggleSelectedReveal = {
                    selected?.takeIf { it.masked || (it.hidden && !it.earned) }?.let { vm.toggleReveal(it.key) }
                    Unit
                }
                if (compact) {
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
            onDismiss = { sheetOpen = false },
            visible = active && sheetOpen,
            metrics = model.metrics,
            rarestEarned = model.rarestEarned,
        )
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
    val action = if (selected == null) {
        Modifier.clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
    } else {
        Modifier.selectable(selected, interactionSource = null, indication = null, role = Role.Checkbox, onClick = onClick)
    }
    Pill(text, modifier.focusGlow(PillShape, grow = false).then(action),
        emphasis = if (selected == true) PillEmphasis.ACCENT else PillEmphasis.GLASS)
}
