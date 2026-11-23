package dev.logros.ui.games

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.focusable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.ui.components.Cover
import dev.logros.ui.components.PlatformBadge
import dev.logros.ui.components.ProgressRing
import dev.logros.ui.components.TierCounts
import dev.logros.ui.components.focusHalo
import dev.logros.ui.input.Hint
import dev.logros.ui.input.HintAction
import dev.logros.ui.input.PadAction
import dev.logros.ui.input.PlatformBackHandler
import dev.logros.ui.input.onPadAction
import dev.logros.ui.theme.LogrosColors
import kotlinx.coroutines.delay

val GAME_DETAIL_HINTS: List<Hint> = listOf(
    Hint(HintAction.TABS, "Base / DLC"),
    Hint(HintAction.SORT, "Ordenar"),
    Hint(HintAction.CONFIRM, "Revelar"),
    Hint(HintAction.BACK, "Atrás"),
)

const val NO_DETAIL_TEXT = "Aún no hay logros sincronizados para este juego."
const val NOTHING_LEFT_TEXT = "No quedan logros por ganar."

private val ChipOnText = Color(0xFF111111)
private const val ANY_TAB = -1

private fun sortChipText(s: AchievementSort): String = "Orden: " + when (s) {
    AchievementSort.DATE -> "Fecha"
    AchievementSort.RARITY -> "Rareza"
    AchievementSort.TYPE -> "Tipo"
} + " ▾"

private fun tierColor(t: Tier?): Color = when (t) {
    Tier.PLATINUM -> LogrosColors.Platinum
    Tier.GOLD -> LogrosColors.Gold
    Tier.SILVER -> LogrosColors.Silver
    Tier.BRONZE -> LogrosColors.Bronze
    null -> LogrosColors.Track
}

fun achievementRowTag(key: AchievementKey): String = "achievement-row-${key.externalId}"

private fun rowKey(groupId: String, key: AchievementKey) = "$groupId:${key.externalId}"

@Composable
fun GameDetailScreen(vm: GameDetailViewModel, onBack: () -> Unit) {
    val ui by vm.state.collectAsState()
    val rowRequesters = remember { mutableMapOf<AchievementKey, FocusRequester>() }
    val tabRequesters = remember { mutableMapOf<Int, FocusRequester>() }
    val hideRequester = remember { FocusRequester() }
    val rootRequester = remember { FocusRequester() }
    // Pestaña a la que hay que llevar el foco (ANY_TAB: la que haya al cargar). Se consume una sola vez:
    // las resincronizaciones posteriores no roban el foco.
    var pendingTab by remember { mutableStateOf<Int?>(ANY_TAB) }
    var anyFocused by remember { mutableStateOf(false) }
    var lastKey by remember { mutableStateOf<AchievementKey?>(null) }
    var lastIndex by remember { mutableStateOf(0) }

    fun goToTab(target: Int) {
        val s = ui ?: return
        if (target !in s.tabs.indices || target == s.selectedTab) return
        pendingTab = target
    }

    LaunchedEffect(pendingTab, ui?.selectedTab, ui == null) {
        val wanted = pendingTab ?: return@LaunchedEffect
        repeat(40) {
            val s = ui
            if (s != null && (wanted == ANY_TAB || wanted == s.selectedTab)) {
                val target = when {
                    s.rows.isNotEmpty() -> rowRequesters.getOrPut(s.rows.first().key) { FocusRequester() }
                    s.tabs.isNotEmpty() -> tabRequesters.getOrPut(s.selectedTab) { FocusRequester() }
                    else -> rootRequester
                }
                if (runCatching { target.requestFocus() }.getOrDefault(false)) {
                    pendingTab = null
                    return@LaunchedEffect
                }
            }
            delay(50)
        }
    }

    // Restauración general: si nada tiene foco (la fila enfocada desapareció, o llegó el detalle y la raíz dejó de ser
    // el destino), se devuelve a la fila vecina (mismo índice acotado), a la primera, o al chip. Nunca se roba el foco
    // mientras algo siga enfocado.
    LaunchedEffect(ui?.rows?.map { it.key }, ui?.hasDetail, ui?.tabs?.size, ui?.selectedTab, ui?.hideEarned) {
        if (pendingTab != null) return@LaunchedEffect
        repeat(20) {
            delay(50)
            if (pendingTab != null || anyFocused) return@LaunchedEffect
            val s = ui ?: return@LaunchedEffect
            val rows = s.rows
            val target = when {
                rows.isNotEmpty() -> {
                    val k = lastKey?.takeIf { k -> rows.any { it.key == k } } ?: rows[lastIndex.coerceIn(0, rows.lastIndex)].key
                    rowRequesters.getOrPut(k) { FocusRequester() }
                }
                s.hasDetail && s.hideEarned -> hideRequester
                s.tabs.isNotEmpty() -> tabRequesters.getOrPut(s.selectedTab) { FocusRequester() }
                else -> rootRequester
            }
            if (runCatching { target.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }

    PlatformBackHandler(true, onBack)

    val current = ui
    Row(
        Modifier
            .fillMaxSize()
            .onPadAction { a ->
                when (a) {
                    PadAction.PREV_TAB -> {
                        current?.let { goToTab(it.selectedTab - 1) }
                        vm.prevTab()
                        true
                    }
                    PadAction.NEXT_TAB -> {
                        current?.let { goToTab(it.selectedTab + 1) }
                        vm.nextTab()
                        true
                    }
                    PadAction.SORT -> {
                        vm.cycleSort()
                        true
                    }
                    PadAction.BACK -> {
                        onBack()
                        true
                    }
                    PadAction.SYNC -> false
                }
            }
            .testTag("game-detail-root")
            .onFocusChanged { anyFocused = it.hasFocus }
            .then(if (current != null && !current.hasDetail) Modifier.focusRequester(rootRequester).focusable() else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (current == null) return@Row
        LeftColumn(current)
        Column(Modifier.weight(1f).fillMaxHeight()) {
            if (!current.hasDetail) {
                Text(
                    NO_DETAIL_TEXT, color = LogrosColors.TextMuted, fontSize = 14.sp,
                    modifier = Modifier.padding(top = 24.dp),
                )
                return@Column
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                current.tabs.forEachIndexed { i, t ->
                    Chip(
                        text = "${t.title} ${t.progress.earned}/${t.progress.total}",
                        selected = i == current.selectedTab,
                        onClick = {
                            goToTab(i)
                            vm.selectTab(i)
                        },
                        modifier = Modifier.focusRequester(tabRequesters.getOrPut(i) { FocusRequester() }),
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Chip(sortChipText(current.sort), selected = false, onClick = { vm.cycleSort() })
                Chip(
                    "Ocultar ganados", selected = current.hideEarned,
                    onClick = {
                        vm.toggleHideEarned()
                        runCatching { hideRequester.requestFocus() }
                    },
                    modifier = Modifier.focusRequester(hideRequester),
                )
            }
            val groupId = current.tabs.getOrNull(current.selectedTab)?.groupId.orEmpty()
            LazyColumn(Modifier.fillMaxSize()) {
                current.rarestEarned?.let { r ->
                    item(key = "rarest") { RarestCard(r) }
                }
                if (current.rows.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            NOTHING_LEFT_TEXT, color = LogrosColors.TextMuted, fontSize = 14.sp,
                            modifier = Modifier.padding(top = 16.dp),
                        )
                    }
                }
                items(current.rows, key = { rowKey(groupId, it.key) }) { row ->
                    val requester = rowRequesters.getOrPut(row.key) { FocusRequester() }
                    AchievementRow(row, requester, onFocused = { lastKey = row.key; lastIndex = current.rows.indexOf(row) }, onClick = { if (row.masked) vm.toggleReveal(row.key) })
                }
            }
        }
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier
            .focusHalo(shape)
            .background(if (selected) LogrosColors.Text else LogrosColors.Card, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp),
    ) {
        Text(text, color = if (selected) ChipOnText else LogrosColors.TextMuted, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier.fillMaxWidth().background(LogrosColors.Card, RoundedCornerShape(12.dp)).padding(12.dp),
    ) { content() }
}

@Composable
private fun LeftColumn(ui: DetailUi) {
    val h = ui.header
    Column(
        Modifier.width(330.dp).fillMaxHeight().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(150.dp)) {
            Cover(h.coverUrl, null, Modifier.fillMaxSize())
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))),
                    RoundedCornerShape(8.dp),
                ),
            )
            Row(
                Modifier.align(Alignment.BottomStart).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlatformBadge(h.platform, size = 26.dp)
                Column {
                    Text(
                        h.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    if (h.subtitle.isNotEmpty()) Text(h.subtitle, color = LogrosColors.TextMuted, fontSize = 10.sp)
                }
            }
        }
        Card {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Stat("Ganados", h.base.earned.toString())
                    ProgressRing(h.base.percent, size = 64.dp)
                    Stat("Disponibles", h.base.total.toString())
                }
                if (h.platform == Platform.PSN) {
                    TierCounts(
                        h.earnedByTier[Tier.PLATINUM], h.earnedByTier[Tier.GOLD],
                        h.earnedByTier[Tier.SILVER], h.earnedByTier[Tier.BRONZE],
                    )
                } else {
                    h.pointsText?.let { Text(it, color = LogrosColors.TextMuted, fontSize = 12.sp) }
                }
            }
        }
        if (h.completionText != null || h.datesText != null || h.rank != null) {
            Card {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        h.completionText?.let {
                            Text(it, color = LogrosColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        h.datesText?.let { Text(it, color = LogrosColors.TextMuted, fontSize = 11.sp) }
                    }
                    h.rank?.let {
                        Text(it.name, color = LogrosColors.Text, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }
        Card {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Avance en el tiempo", color = LogrosColors.TextMuted, fontSize = 11.sp)
                ProgressChart(ui.chart, Modifier.fillMaxWidth().height(90.dp))
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = LogrosColors.Text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        Text(label, color = LogrosColors.TextMuted, fontSize = 10.sp)
    }
}

@Composable
private fun RarestCard(r: AchievementRowUi) {
    Card(Modifier.padding(bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Cover(r.iconUrl, null, Modifier.size(40.dp))
            Column(Modifier.weight(1f)) {
                Text("Más raro ganado", color = LogrosColors.TextMuted, fontSize = 10.sp)
                Text(
                    r.name, color = LogrosColors.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(r.rarityText, color = LogrosColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AchievementRow(row: AchievementRowUi, requester: FocusRequester, onFocused: () -> Unit, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 7.dp)
            .testTag(achievementRowTag(row.key))
            .alpha(if (row.earned) 1f else 0.75f)
            .focusRequester(requester)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .focusHalo(shape)
            .background(LogrosColors.Card, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp)) {
            if (row.masked) Box(Modifier.fillMaxSize().background(LogrosColors.Track, RoundedCornerShape(8.dp)))
            else Cover(row.iconUrl, null, Modifier.fillMaxSize())
        }
        Box(Modifier.size(8.dp).background(tierColor(row.tier), RoundedCornerShape(4.dp)))
        Column(Modifier.weight(1f)) {
            Text(
                row.name, color = LogrosColors.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(row.description, color = LogrosColors.TextMuted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End) {
            row.timeText?.let { Text(it, color = LogrosColors.Text, fontSize = 11.sp) }
            Text(row.rarityText, color = LogrosColors.TextMuted, fontSize = 10.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.pointsText?.let { Text(it, color = LogrosColors.TextMuted, fontSize = 10.sp) }
                if (row.hardcore) Text("HC", color = LogrosColors.Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
