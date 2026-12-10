package dev.logros.ui.home.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.focusGlow
import dev.logros.ui.design.glass
import dev.logros.ui.home.NextGoalUi
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape
import dev.logros.ui.theme.lineOf
import kotlin.math.roundToInt

const val NEXT_GOAL_EMPTY_TEXT = "Sin objetivos pendientes"

private val BadgeShape = RoundedCornerShape(14.dp)
private val ThumbShape = RoundedCornerShape(8.dp)

/**
 * Próximo objetivo: tarjeta de vidrio con un trofeo, el texto («Te faltan 2 logros para completar X»), la barra del
 * acento y, si la hay, la portada del juego; enfocable, A lo abre ([onOpen]). Sin objetivo, «Sin objetivos
 * pendientes», atenuado y sin foco.
 */
@Composable
fun NextGoalCard(goal: NextGoalUi?, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val p = Logros.palette
    val t = Logros.type
    if (goal == null) {
        Row(modifier.fillMaxWidth().glass().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            TrophyBadge(active = false)
            Spacer(Modifier.width(14.dp))
            Text(NEXT_GOAL_EMPTY_TEXT, style = t.body, color = p.textMuted)
        }
        return
    }
    Row(
        modifier
            .fillMaxWidth()
            .focusGlow(PanelShape, grow = false)
            .glass()
            .clip(PanelShape)
            // Sin el velo de Material (gris, fuera de la paleta): el foco ya lo marca focusGlow.
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = "Abrir juego", onClick = onOpen)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 50.dp, height = 70.dp), contentAlignment = Alignment.Center) {
            Thumb(goal.portraitUrl)
            PlatformTag(goal.key.platform, Modifier.align(Alignment.BottomEnd), size = 18.dp, onArtwork = true)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                goal.text,
                style = t.body.copy(fontWeight = FontWeight.SemiBold),
                color = p.text,
            )
            Spacer(Modifier.height(6.dp))
            val platformColor = p.lineOf(goal.key.platform)
            Text("${(goal.fraction * 100).roundToInt()}% completado", style = t.label, color = p.textMuted)
            Spacer(Modifier.height(4.dp))
            ProgressBar(goal.fraction, color = platformColor, height = 5.dp, trackColor = p.track)
        }
        Spacer(Modifier.width(6.dp))
        Icon(LogrosIcons.ChevronRight, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun TrophyBadge(active: Boolean) {
    val p = Logros.palette
    Box(
        Modifier.size(52.dp).background(if (active) p.accentSoft else p.track, BadgeShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            LogrosIcons.Trophy,
            contentDescription = null,
            tint = if (active) p.accentLine else p.textMuted,
            modifier = Modifier.size(28.dp),
        )
    }
}

/** Portada pequeña del juego (2:3); si no carga, no ocupa sitio. */
@Composable
private fun Thumb(url: String?) {
    var failed by remember(url) { mutableStateOf(false) }
    if (url == null || failed) {
        TrophyBadge(active = true)
        return
    }
    AsyncImage(
        model = url,
        contentDescription = null,
        modifier = Modifier.size(width = 44.dp, height = 66.dp).clip(ThumbShape).background(Logros.palette.track),
        contentScale = ContentScale.Crop,
        onError = { failed = true },
    )
}
