package dev.logros.ui.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.logros.core.metrics.PsnLevelMilestone
import dev.logros.core.model.GameKey
import dev.logros.ui.components.FocusMemory
import dev.logros.ui.components.rememberFocusRestorer
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.Pill
import dev.logros.ui.design.PillEmphasis
import dev.logros.ui.design.bringIntoViewWithHalo
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.parts.SortMenu
import dev.logros.ui.input.Hint
import dev.logros.ui.input.HintAction
import dev.logros.ui.input.PadAction
import dev.logros.ui.input.PlatformBackHandler
import dev.logros.ui.input.onPadAction
import dev.logros.ui.media.VideoCache
import dev.logros.ui.profile.parts.PROFILE_HEADER_TAG
import dev.logros.ui.profile.parts.PROFILE_STATS_TAG
import dev.logros.ui.profile.parts.ProfileActivity
import dev.logros.ui.profile.parts.ProfileBanner
import dev.logros.ui.profile.parts.ProfileShowcase
import dev.logros.ui.profile.parts.ProfileStats
import dev.logros.ui.stats.StatsReportBody
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape
import dev.logros.ui.theme.PillShape

val PROFILE_HINTS: List<Hint> = listOf(
    Hint(HintAction.TABS, "Cambiar plataforma"),
    Hint(HintAction.CONFIRM, "Ver juego"),
    Hint(HintAction.BACK, "Inicio"),
)

const val SHOWCASE_TITLE = "Expositor de completista"
const val ACTIVITY_TITLE = "Actividad reciente"
const val TROPHIES_TITLE = "Trofeos"
const val PROFILE_ALL_GAMES_TITLE = "Todos los juegos"
const val PROFILE_EMPTY_GAMES_TEXT = "Aún no hay juegos sincronizados en esta plataforma."
const val PROFILE_EMPTY_METRICS_TEXT = "Sincroniza tus juegos y logros para ver las métricas de esta plataforma."

enum class ProfileTab { SUMMARY, METRICS, GAMES }

enum class ProfileGamesSort(val label: String) {
    RECENT("Recientes"),
    PERCENT("% Completado"),
    ALPHA("A–Z"),
}

fun profileActivityTag(key: GameKey): String = "profile-activity-${key.platform.name}-${key.externalId}"
fun profileShowcaseTag(key: GameKey): String = "profile-showcase-${key.platform.name}-${key.externalId}"
fun profileTabTag(tab: ProfileTab): String = "profile-tab-${tab.name}"
fun profileGameTag(key: GameKey): String = "profile-game-${key.platform.name}-${key.externalId}"
fun profileGamesSortTag(sort: ProfileGamesSort): String = "profile-games-sort-${sort.name}"

const val PROFILE_RECENT_LIMIT_TAG = "profile-recent-limit"

internal val PROFILE_RECENT_LIMITS: List<Int?> = listOf(10, 20, 50, 100, null)
internal fun recentLimitLabel(limit: Int?): String = limit?.toString() ?: "Todos"

private const val HEADER_ID = "header"
private const val STATS_ID = "stats"
private fun tabId(tab: ProfileTab) = "tab:${tab.name}"
private fun showcaseId(k: GameKey) = "showcase:${k.platform.name}:${k.externalId}"
private fun activityId(k: GameKey) = "activity:${k.platform.name}:${k.externalId}"
private fun gameId(k: GameKey) = "game:${k.platform.name}:${k.externalId}"
private fun milestoneId(milestone: PsnLevelMilestone) = "psn-level:${milestone.level}"

private val EdgeRoom = 14.dp
private val SectionGap = 12.dp
private val HaloRoom = 16.dp
private val TitleRoom = 52.dp
private val TwoColumnsMinWidth = 860.dp

/**
 * Perfil de una plataforma: banner panorámico con fondo y dato principal, estadísticas nativas de la plataforma y
 * pestañas de Resumen (expositor + actividad reciente), Métricas (analíticas de esa plataforma) y Todos los juegos.
 * [focus] recuerda el último elemento enfocado fuera de la pantalla: al volver con B de un juego, el foco vuelve a esa fila.
 */
@Composable
fun ProfileScreen(
    vm: ProfileViewModel,
    cache: VideoCache?,
    onOpenGame: (GameKey) -> Unit,
    onPrevPlatform: () -> Unit,
    onNextPlatform: () -> Unit,
    onBack: () -> Unit,
    focus: FocusMemory? = null,
    canGoBack: Boolean = true,
) {
    val ui by vm.state.collectAsState()
    val restorer = rememberFocusRestorer(focus)
    val showcaseState = rememberLazyListState()
    val scroll = rememberScrollState()
    var bannerHeight by remember { mutableIntStateOf(0) }
    val bannerVisible by remember { derivedStateOf { bannerHeight == 0 || scroll.value < bannerHeight } }
    val selectedTab by vm.selectedTab.collectAsState()
    val gamesSort by vm.gamesSort.collectAsState()
    val recentLimit by vm.recentLimit.collectAsState()

    PlatformBackHandler(canGoBack, onBack)

    val current = ui
    val showcase = (current as? ProfileUi.Steam)?.showcase.orEmpty()
    val recentAll = current?.recentAll.orEmpty()
    val recent = remember(recentAll, recentLimit) { takeRecent(recentAll, recentLimit) }
    val sortedGames = remember(current?.allGames, gamesSort) {
        val list = current?.allGames.orEmpty()
        when (gamesSort) {
            ProfileGamesSort.RECENT -> list
            ProfileGamesSort.PERCENT -> list.sortedWith(
                compareByDescending<ActivityRowUi> { it.percent ?: Double.NEGATIVE_INFINITY }
                    .thenBy { it.title.lowercase() },
            )
            ProfileGamesSort.ALPHA -> list.sortedBy { it.title.lowercase() }
        }
    }

    // Orden de navegación (arriba abajo): cabecera, métricas, pestañas y contenido de la pestaña activa.
    val tabIds = ProfileTab.entries.map(::tabId)
    val bodyIds = when (selectedTab) {
        ProfileTab.SUMMARY -> showcase.map { showcaseId(it.key) } + recent.map { activityId(it.key) }
        ProfileTab.METRICS -> current?.metrics?.psnLevelTimeline?.milestones.orEmpty().takeLast(5).asReversed().map(::milestoneId)
        ProfileTab.GAMES -> sortedGames.map { gameId(it.key) }
    }
    val ids: List<String> = listOf(HEADER_ID, STATS_ID) + tabIds + bodyIds

    fun focusId(id: String): Boolean {
        if (restorer.request(id)) return true
        val i = showcase.indexOfFirst { showcaseId(it.key) == id }
        if (i >= 0) showcaseState.requestScrollToItem(i)
        return false
    }

    LaunchedEffect(ids, current == null) {
        val u = current ?: return@LaunchedEffect
        if (!restorer.initialDone) {
            // Primera fila de actividad; si no hay, el primer juego del expositor; sin juegos, la cabecera.
            // Volviendo de un juego, lo recordado.
            val preferred = if (selectedTab == ProfileTab.SUMMARY) {
                recent.firstOrNull()?.let { activityId(it.key) }
                    ?: showcase.firstOrNull()?.let { showcaseId(it.key) }
                    ?: HEADER_ID
            } else {
                tabId(selectedTab)
            }
            restorer.initial(ids, preferred, ::focusId)
            return@LaunchedEffect
        }
        restorer.restore(ids, ::focusId)
    }

    val order = ids.withIndex().associate { (i, id) -> id to i }
    fun tracker(id: String, top: androidx.compose.ui.unit.Dp = HaloRoom, horizontal: androidx.compose.ui.unit.Dp = 0.dp): Modifier =
        restorer.item(id, order[id] ?: 0)
            .bringIntoViewWithHalo(horizontal = horizontal, top = top, bottom = HaloRoom)

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onPadAction { a ->
                when (a) {
                    PadAction.PREV_TAB -> { onPrevPlatform(); true }
                    PadAction.NEXT_TAB -> { onNextPlatform(); true }
                    PadAction.BACK -> { onBack(); true }
                    else -> false
                }
            }
            .then(restorer.rootModifier)
            .testTag("profile-root"),
    ) {
        val u = current ?: return@BoxWithConstraints
        val viewportHeight = maxHeight
        val wide = maxWidth - EdgeRoom * 2 >= TwoColumnsMinWidth
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll)
                .padding(PaddingValues(start = EdgeRoom, top = EdgeRoom, end = EdgeRoom, bottom = 68.dp)),
            verticalArrangement = Arrangement.spacedBy(SectionGap),
        ) {
            ProfileBanner(
                profile = u,
                cache = cache,
                videoPlaying = bannerVisible,
                modifier = Modifier
                    .testTag(PROFILE_HEADER_TAG)
                    .then(tracker(HEADER_ID, top = EdgeRoom))
                    .focusGlow(PanelShape, grow = false)
                    .focusable()
                    .onSizeChanged { bannerHeight = it.height },
            )
            ProfileStats(
                profile = u,
                trophiesTitle = TROPHIES_TITLE,
                modifier = Modifier
                    .testTag(PROFILE_STATS_TAG)
                    .then(tracker(STATS_ID))
                    .focusGlow(PanelShape, grow = false)
                    .focusable(),
            )
            ProfileTabBar(
                selectedTab = selectedTab,
                gamesCount = u.allGames.size,
                onSelect = { vm.selectedTab.value = it },
                tabModifier = { tab -> Modifier.testTag(profileTabTag(tab)).then(tracker(tabId(tab))) },
            )
            when (selectedTab) {
                ProfileTab.SUMMARY -> {
                    if (showcase.isNotEmpty()) {
                        ProfileShowcase(
                            title = SHOWCASE_TITLE,
                            items = showcase,
                            viewportHeight = viewportHeight,
                            edgeRoom = EdgeRoom,
                            state = showcaseState,
                            onOpen = onOpenGame,
                            itemModifier = { _, s ->
                                Modifier
                                    .testTag(profileShowcaseTag(s.key))
                                    .then(tracker(showcaseId(s.key), top = TitleRoom, horizontal = EdgeRoom))
                            },
                        )
                    }
                    ProfileActivity(
                        title = ACTIVITY_TITLE,
                        platform = u.platform,
                        rows = recent,
                        onOpen = onOpenGame,
                        rowModifier = { i, r ->
                            Modifier
                                .testTag(profileActivityTag(r.key))
                                .then(tracker(activityId(r.key), top = if (i == 0) TitleRoom else HaloRoom))
                        },
                        headerActions = if (recentAll.isEmpty()) null else ({
                            SortMenu(
                                choices = PROFILE_RECENT_LIMITS,
                                selected = recentLimit,
                                label = ::recentLimitLabel,
                                onSelect = { vm.recentLimit.value = it },
                            ) { open ->
                                Pill(
                                    text = "Mostrar: ${recentLimitLabel(recentLimit)}",
                                    modifier = Modifier
                                        .testTag(PROFILE_RECENT_LIMIT_TAG)
                                        .focusGlow(PillShape, grow = false)
                                        .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = open),
                                    emphasis = PillEmphasis.GLASS,
                                )
                            }
                        }),
                    )
                }
                ProfileTab.METRICS -> {
                    val report = u.metrics
                    if (report == null || (report.highlights.totalGames == 0 && report.highlights.totalUnlocks == 0)) {
                        GlassPanel(Modifier.fillMaxWidth()) {
                            Text(PROFILE_EMPTY_METRICS_TEXT, style = Logros.type.body, color = Logros.palette.textMuted)
                        }
                    } else {
                        StatsReportBody(
                            report = report,
                            onOpenGame = onOpenGame,
                            zone = vm.zone,
                            wide = wide,
                            milestoneModifier = { tracker(milestoneId(it)) },
                        )
                    }
                }
                ProfileTab.GAMES -> {
                    if (sortedGames.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Ordenar:", style = Logros.type.label, color = Logros.palette.textMuted)
                            ProfileGamesSort.entries.forEach { option ->
                                Pill(
                                    text = option.label,
                                    modifier = Modifier
                                        .testTag(profileGamesSortTag(option))
                                        .focusGlow(PillShape, grow = false)
                                        .clickable(interactionSource = null, indication = null, role = Role.Button) {
                                            vm.gamesSort.value = option
                                        },
                                    emphasis = if (gamesSort == option) PillEmphasis.ACCENT else PillEmphasis.GLASS,
                                )
                            }
                        }
                    }
                    ProfileActivity(
                        title = "$PROFILE_ALL_GAMES_TITLE (${sortedGames.size})",
                        platform = u.platform,
                        rows = sortedGames,
                        onOpen = onOpenGame,
                        rowModifier = { i, r ->
                            Modifier
                                .testTag(profileGameTag(r.key))
                                .then(tracker(gameId(r.key), top = if (i == 0) TitleRoom else HaloRoom))
                        },
                        emptyText = PROFILE_EMPTY_GAMES_TEXT,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileTabBar(
    selectedTab: ProfileTab,
    gamesCount: Int,
    onSelect: (ProfileTab) -> Unit,
    tabModifier: (ProfileTab) -> Modifier,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val labels = listOf(
            ProfileTab.SUMMARY to "Resumen",
            ProfileTab.METRICS to "Métricas",
            ProfileTab.GAMES to "Juegos ($gamesCount)",
        )
        labels.forEach { (tab, label) ->
            val isSelected = selectedTab == tab
            Pill(
                text = label,
                modifier = tabModifier(tab)
                    .focusGlow(PillShape, grow = false)
                    .clickable(interactionSource = null, indication = null, role = Role.Tab) { onSelect(tab) }
                    .semantics { selected = isSelected },
                emphasis = if (isSelected) PillEmphasis.ACCENT else PillEmphasis.GLASS,
            )
        }
    }
}
