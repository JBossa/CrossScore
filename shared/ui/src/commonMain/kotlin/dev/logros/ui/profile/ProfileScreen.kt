package dev.logros.ui.profile

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.unit.dp
import dev.logros.core.model.GameKey
import dev.logros.ui.components.FocusMemory
import dev.logros.ui.components.rememberFocusRestorer
import dev.logros.ui.design.bringIntoViewWithHalo
import dev.logros.ui.design.focusGlow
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
import dev.logros.ui.theme.PanelShape

val PROFILE_HINTS: List<Hint> = listOf(
    Hint(HintAction.TABS, "Cambiar plataforma"),
    Hint(HintAction.CONFIRM, "Ver juego"),
    Hint(HintAction.BACK, "Inicio"),
)

const val SHOWCASE_TITLE = "Expositor de completista"
const val ACTIVITY_TITLE = "Actividad reciente"
const val TROPHIES_TITLE = "Trofeos"

fun profileActivityTag(key: GameKey): String = "profile-activity-${key.platform.name}-${key.externalId}"
fun profileShowcaseTag(key: GameKey): String = "profile-showcase-${key.platform.name}-${key.externalId}"

private const val HEADER_ID = "header"
private const val STATS_ID = "stats"
private fun showcaseId(k: GameKey) = "showcase:${k.platform.name}:${k.externalId}"
private fun activityId(k: GameKey) = "activity:${k.platform.name}:${k.externalId}"

private val EdgeRoom = 14.dp
private val SectionGap = 18.dp
private val HaloRoom = 16.dp
private val TitleRoom = 52.dp

/**
 * Perfil de una plataforma: arriba el banner con el fondo y dato principal; debajo las métricas, el expositor de
 * completista (Steam) y la actividad reciente. [focus] recuerda el último elemento enfocado fuera de la pantalla: al
 * volver con B de un juego, el foco vuelve a esa fila. Con [canGoBack] en false (raíz de Perfiles) el gesto atrás
 * del sistema no se intercepta.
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

    PlatformBackHandler(canGoBack, onBack)

    val current = ui
    val showcase = (current as? ProfileUi.Steam)?.showcase.orEmpty()
    val recent = current?.recent.orEmpty()
    // Orden de navegación (arriba abajo): cabecera, métricas, expositor y actividad.
    val ids: List<String> = listOf(HEADER_ID, STATS_ID) +
        showcase.map { showcaseId(it.key) } +
        recent.map { activityId(it.key) }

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
            val preferred = u.recent.firstOrNull()?.let { activityId(it.key) }
                ?: showcase.firstOrNull()?.let { showcaseId(it.key) }
                ?: HEADER_ID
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
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).padding(EdgeRoom),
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
            )
        }
    }
}
