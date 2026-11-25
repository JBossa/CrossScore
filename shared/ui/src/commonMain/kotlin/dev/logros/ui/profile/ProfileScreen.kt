package dev.logros.ui.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.ui.components.Cover
import dev.logros.ui.components.FocusMemory
import dev.logros.ui.components.rememberFocusRestorer
import dev.logros.ui.components.PlatformBadge
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.components.TierCounts
import dev.logros.ui.components.focusHalo
import dev.logros.ui.input.Hint
import dev.logros.ui.input.HintAction
import dev.logros.ui.input.PadAction
import dev.logros.ui.input.PlatformBackHandler
import dev.logros.ui.input.onPadAction
import dev.logros.ui.media.AnimatedBackground
import dev.logros.ui.media.VideoCache
import dev.logros.ui.theme.LogrosColors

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

private fun activityId(k: GameKey) = "activity:${k.platform.name}:${k.externalId}"
private fun showcaseId(k: GameKey) = "showcase:${k.platform.name}:${k.externalId}"

private fun accentOf(p: Platform): Color = when (p) {
    Platform.STEAM -> LogrosColors.SteamFg
    Platform.PSN -> Color(0xFF4D8DFF)
    Platform.RETROACHIEVEMENTS -> LogrosColors.RaFg
    Platform.XBOX -> LogrosColors.XboxBg
}

/**
 * Perfil de una plataforma. [focus] recuerda el último elemento enfocado fuera de la pantalla: al volver con B de un
 * juego, el foco vuelve a esa fila (la pantalla sale de composición mientras tanto). Con [canGoBack] en false (raíz de
 * la sección Perfiles) el gesto atrás del sistema no se intercepta.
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
    val rootRequester = remember { FocusRequester() }

    PlatformBackHandler(canGoBack, onBack)

    val current = ui
    val showcase = (current as? ProfileUi.Steam)?.showcase.orEmpty()
    val recent = current?.recent.orEmpty()
    // Orden de navegación (arriba abajo): expositor y actividad.
    val ids: List<String> = showcase.map { showcaseId(it.key) } + recent.map { activityId(it.key) }

    LaunchedEffect(ids, current == null) {
        val u = ui ?: return@LaunchedEffect
        val toLeft = { restorer.request(rootRequester) }
        if (!restorer.initialDone) {
            // Primera fila de actividad; si no hay, el primer mosaico; sin juegos, la columna izquierda. Volviendo de
            // un juego, lo recordado.
            val preferred = u.recent.firstOrNull()?.let { activityId(it.key) } ?: ids.firstOrNull()
            restorer.initial(ids, preferred, fallback = toLeft)
            return@LaunchedEffect
        }
        // Restauración: si nada tiene foco (lo enfocado desapareció), pasa a un vecino o a la columna izquierda.
        restorer.restore(ids, fallback = toLeft)
    }

    fun tracker(id: String, index: Int): Modifier = restorer.item(id, index)

    Box(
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
        if (current == null) return@Box
        if (current is ProfileUi.Steam) {
            AnimatedBackground(current.videoUrl, current.imageUrl, cache, Modifier.fillMaxSize())
        }
        val cardColor = if (current is ProfileUi.Steam) Color(0x66000000) else LogrosColors.Card
        val accent = accentOf(current.platform)
        Row(
            Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            LeftColumn(
                current, accent, cardColor,
                if (ids.isEmpty()) rootRequester else null,
            )
            Column(
                Modifier.weight(1f).fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (showcase.isNotEmpty()) {
                    SectionTitle(SHOWCASE_TITLE)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        showcase.forEachIndexed { i, s ->
                            ShowcaseTile(s, cardColor, tracker(showcaseId(s.key), i), Modifier.weight(1f)) { onOpenGame(s.key) }
                        }
                    }
                }
                SectionTitle(ACTIVITY_TITLE)
                recent.forEachIndexed { i, r ->
                    ActivityRow(r, accent, cardColor, tracker(activityId(r.key), showcase.size + i)) { onOpenGame(r.key) }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = LogrosColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun LeftColumn(p: ProfileUi, accent: Color, cardColor: Color, topRequester: FocusRequester?) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.width(280.dp).fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().testTag("profile-left").leftStop(shape, topRequester).background(cardColor, shape).padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box {
                Cover(p.avatarUrl, null, Modifier.size(96.dp))
                PlatformBadge(p.platform, Modifier.align(Alignment.BottomEnd), size = 26.dp)
            }
            Text(
                p.username, color = LogrosColors.Text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            when (p) {
                is ProfileUi.Steam -> {
                    p.level?.let { LevelCircle(it, accent) }
                    p.xpText?.let { Text(it, color = LogrosColors.TextMuted, fontSize = 12.sp) }
                }
                is ProfileUi.Psn -> {
                    p.level?.let { LevelCircle(it, accent) }
                    p.levelProgress?.let { ProgressBar(it / 100f, Modifier.fillMaxWidth(), color = accent) }
                    p.progressText?.let { Text(it, color = LogrosColors.TextMuted, fontSize = 12.sp) }
                }
                is ProfileUi.Ra -> Text(
                    p.beatenText, color = accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                )
                is ProfileUi.Xbox -> Unit
            }
        }
        if (p is ProfileUi.Steam && p.badgesText != null) {
            Text(
                p.badgesText, color = LogrosColors.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth().testTag("profile-left-badges").leftStop(shape).background(cardColor, shape).padding(12.dp),
            )
        }
        if (p is ProfileUi.Psn) {
            Column(
                Modifier.fillMaxWidth().testTag("profile-left-trophies").leftStop(shape).background(cardColor, shape).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(TROPHIES_TITLE, color = LogrosColors.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                TierCounts(
                    p.trophies[Tier.PLATINUM], p.trophies[Tier.GOLD], p.trophies[Tier.SILVER], p.trophies[Tier.BRONZE],
                )
            }
        }
        Column(
            Modifier.fillMaxWidth().testTag("profile-left-stats").leftStop(shape).padding(2.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            p.stats.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { StatCard(it, accent, cardColor, Modifier.weight(1f)) }
                    if (pair.size == 1) Box(Modifier.weight(1f))
                }
            }
        }
    }
}

/** Parada de foco informativa de la columna izquierda: se llega con el mando y se desplaza a la vista. */
@Composable
private fun Modifier.leftStop(shape: Shape, requester: FocusRequester? = null): Modifier =
    (if (requester != null) focusRequester(requester) else this).focusHalo(shape).focusable()

@Composable
private fun LevelCircle(level: Int, accent: Color) {
    Box(Modifier.size(56.dp).border(BorderStroke(3.dp, accent), CircleShape), contentAlignment = Alignment.Center) {
        Text("$level", color = LogrosColors.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun StatCard(s: StatUi, accent: Color, cardColor: Color, modifier: Modifier) {
    Column(
        modifier.testTag("profile-stat").background(cardColor, RoundedCornerShape(12.dp)).padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(s.value, color = accent, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
        Text(s.label, color = LogrosColors.TextMuted, fontSize = 10.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ShowcaseTile(s: ShowcaseUi, cardColor: Color, tracker: Modifier, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .testTag(profileShowcaseTag(s.key))
            .then(tracker)
            .focusHalo(shape)
            .background(cardColor, shape)
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Cover(s.coverUrl, null, Modifier.fillMaxWidth().height(90.dp))
        Text(s.title, color = LogrosColors.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(s.caption, color = LogrosColors.TextMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ActivityRow(r: ActivityRowUi, accent: Color, cardColor: Color, tracker: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .testTag(profileActivityTag(r.key))
            .then(tracker)
            .focusHalo(shape)
            .background(cardColor, shape)
            .clickable(onClick = onClick)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(r.coverUrl, null, Modifier.size(width = 88.dp, height = 50.dp))
        Column(Modifier.weight(1f)) {
            Text(r.title, color = LogrosColors.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (r.detail.isNotEmpty()) {
                Text(r.detail, color = LogrosColors.TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(r.progress, color = LogrosColors.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            r.extra?.let { Text(it, color = accent, fontSize = 11.sp, maxLines = 1) }
        }
    }
}
