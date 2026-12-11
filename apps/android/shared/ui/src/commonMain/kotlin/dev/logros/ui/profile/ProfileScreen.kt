package dev.logros.ui.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.logros.core.model.GameKey
import dev.logros.ui.components.FocusMemory
import dev.logros.ui.components.rememberFocusRestorer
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
import dev.logros.ui.profile.parts.ProfileStats
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape
import dev.logros.ui.theme.PillShape
import dev.logros.ui.theme.lineOf
import dev.logros.ui.theme.paletteFor

val PROFILE_HINTS: List<Hint> = listOf(
    Hint(HintAction.TABS, "Cambiar plataforma"),
    Hint(HintAction.CONFIRM, "Ver juego"),
    Hint(HintAction.BACK, "Inicio"),
)

const val ACTIVITY_TITLE = "Actividad reciente"
const val TROPHIES_TITLE = "Trofeos"

fun profileActivityTag(key: GameKey): String = "profile-activity-${key.platform.name}-${key.externalId}"

const val PROFILE_RECENT_LIMIT_TAG = "profile-recent-limit"

internal val PROFILE_RECENT_LIMITS: List<Int?> = listOf(10, 20, 50, 100, null)
internal fun recentLimitLabel(limit: Int?): String = limit?.toString() ?: "Todos"

private const val HEADER_ID = "header"
private const val STATS_ID = "stats"
private fun activityId(k: GameKey) = "activity:${k.platform.name}:${k.externalId}"

private val EdgeRoom = 14.dp
private val SectionGap = 12.dp
private val HaloRoom = 16.dp
private val TitleRoom = 52.dp

/**
 * Perfil de una plataforma: banner panorámico con fondo y dato principal, estadísticas nativas de la plataforma y
 * actividad reciente (en paridad con la vista de Windows). [focus] recuerda el último elemento enfocado fuera de la
 * pantalla: al volver con B de un juego, el foco vuelve a esa fila.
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
    val scroll = rememberScrollState()
    var bannerHeight by remember { mutableIntStateOf(0) }
    val bannerVisible by remember { derivedStateOf { bannerHeight == 0 || scroll.value < bannerHeight } }
    val recentLimit by vm.recentLimit.collectAsState()

    PlatformBackHandler(canGoBack, onBack)

    val current = ui
    val recentAll = current?.recentAll.orEmpty()
    val recent = remember(recentAll, recentLimit) { takeRecent(recentAll, recentLimit) }

    // Orden de navegación (arriba abajo): cabecera, métricas y filas de actividad reciente.
    val ids: List<String> = listOf(HEADER_ID, STATS_ID) + recent.map { activityId(it.key) }

    fun focusId(id: String): Boolean = restorer.request(id)

    LaunchedEffect(ids, current == null) {
        if (current == null) return@LaunchedEffect
        if (!restorer.initialDone) {
            // Primera fila de actividad; sin juegos, la cabecera. Volviendo de un juego, lo recordado.
            val preferred = recent.firstOrNull()?.let { activityId(it.key) } ?: HEADER_ID
            restorer.initial(ids, preferred, ::focusId)
            return@LaunchedEffect
        }
        restorer.restore(ids, ::focusId)
    }

    val order = ids.withIndex().associate { (i, id) -> id to i }
    fun tracker(id: String, top: androidx.compose.ui.unit.Dp = HaloRoom): Modifier =
        restorer.item(id, order[id] ?: 0)
            .bringIntoViewWithHalo(horizontal = 0.dp, top = top, bottom = HaloRoom)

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
        val palette = Logros.palette
        val darkStage = remember(palette.accent) { paletteFor(dark = true, accent = palette.accent) }
        val bannerFocusColor = darkStage.lineOf(u.platform)
        val platformFocusColor = palette.lineOf(u.platform)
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
                    .focusGlow(PanelShape, grow = false, color = bannerFocusColor)
                    .focusable()
                    .onSizeChanged { bannerHeight = it.height },
            )
            ProfileStats(
                profile = u,
                trophiesTitle = TROPHIES_TITLE,
                modifier = Modifier
                    .testTag(PROFILE_STATS_TAG)
                    .then(tracker(STATS_ID))
                    .focusGlow(PanelShape, grow = false, color = platformFocusColor)
                    .focusable(),
            )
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
                                .focusGlow(PillShape, grow = false, color = platformFocusColor)
                                .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = open),
                            emphasis = PillEmphasis.GLASS,
                        )
                    }
                }),
            )
        }
    }
}
