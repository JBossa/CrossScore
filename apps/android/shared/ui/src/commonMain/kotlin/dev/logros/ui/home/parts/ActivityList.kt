package dev.logros.ui.home.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.focusGlow
import dev.logros.ui.home.ActivityRowUi
import dev.logros.ui.theme.Logros

private val RowShape = RoundedCornerShape(12.dp)
private val IconShape = RoundedCornerShape(10.dp)

/** Ancho de la columna de la línea de tiempo (a la izquierda de cada fila) y posición de la línea en ella. */
private val GutterWidth = 30.dp
private val LineX = 14.dp

/**
 * Últimos desbloqueos como línea de tiempo: a la izquierda una línea vertical con un punto por fila; en cada fila, el
 * icono del logro (40 dp, redondeado), el nombre y «juego · plataforma», y a la derecha los puntos (si los hay) y
 * «hace X». Las filas van pegadas (la línea es continua); cada una es enfocable y A la abre ([onOpen]).
 * [rowModifier] da a cada fila (por su posición) el foco y las etiquetas de la pantalla.
 */
@Composable
fun ActivityList(
    rows: List<ActivityRowUi>,
    onOpen: (ActivityRowUi) -> Unit,
    modifier: Modifier = Modifier,
    rowModifier: (Int) -> Modifier = { Modifier },
) {
    Column(modifier) {
        rows.forEachIndexed { i, row ->
            key(row.id) {
                ActivityRow(row, first = i == 0, last = i == rows.lastIndex, modifier = rowModifier(i)) { onOpen(row) }
            }
        }
    }
}

@Composable
private fun ActivityRow(row: ActivityRowUi, first: Boolean, last: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = Logros.palette
    val t = Logros.type
    val line = p.accentLine.copy(alpha = 0.3f)
    val dot = p.accentLine
    val halo = p.accentLine.copy(alpha = 0.22f)
    Row(
        modifier
            .fillMaxWidth()
            .focusGlow(RowShape, grow = false)
            .clip(RowShape)
            // Sin el velo de Material (gris, fuera de la paleta): el foco ya lo marca focusGlow.
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .drawBehind {
                val x = LineX.toPx()
                val cy = size.height / 2
                val top = if (first) cy else 0f
                val bottom = if (last) cy else size.height
                if (bottom > top) drawLine(line, Offset(x, top), Offset(x, bottom), strokeWidth = 2.dp.toPx())
                drawCircle(halo, radius = 7.dp.toPx(), center = Offset(x, cy))
                drawCircle(dot, radius = 4.dp.toPx(), center = Offset(x, cy))
            }
            .padding(start = GutterWidth, end = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AchievementIcon(row.iconUrl)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                row.name,
                style = t.body.copy(fontWeight = FontWeight.SemiBold),
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                row.gameAndPlatform,
                style = t.label.copy(fontWeight = FontWeight.Normal),
                color = p.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            row.pointsText?.let {
                Text(it, style = t.body.copy(fontWeight = FontWeight.SemiBold), color = p.text, maxLines = 1)
            }
            Text(row.agoText, style = t.label.copy(fontWeight = FontWeight.Normal), color = p.textMuted, maxLines = 1)
        }
    }
}

/** Icono del logro; sin él (o si no carga), un trofeo del acento. */
@Composable
private fun AchievementIcon(url: String?) {
    val p = Logros.palette
    var failed by remember(url) { mutableStateOf(false) }
    Box(
        Modifier
            .size(40.dp)
            .clip(IconShape)
            .background(p.surfaceRaised)
            .border(1.dp, p.border, IconShape),
        contentAlignment = Alignment.Center,
    ) {
        if (url != null && !failed) {
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onError = { failed = true },
            )
        } else {
            Icon(LogrosIcons.Trophy, contentDescription = null, tint = p.accentLine, modifier = Modifier.size(22.dp))
        }
    }
}
