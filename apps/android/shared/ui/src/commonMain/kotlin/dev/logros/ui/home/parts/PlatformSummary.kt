package dev.logros.ui.home.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.logros.core.model.Platform
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.focusGlow
import dev.logros.ui.design.glass
import dev.logros.ui.home.PlatformSummaryUi
import dev.logros.ui.sync.platformLabel
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.TileShape
import dev.logros.ui.theme.lineOf

/** Ancho máximo de cada tarjeta: con una o dos cuentas no se estiran a todo el ancho. */
private val CardMaxWidth = 200.dp

/**
 * Separación entre tarjetas: más que lo que sobresale la enfocada (halo de 8 dp y el 5 % que crece, unos 5 dp), para que
 * la vecina, que se pinta después, no tape su halo.
 */
private val CardGap = 14.dp

/** Por debajo de este ancho por tarjeta (cuatro en una fila de la Thor) van de dos en dos: el usuario no se recorta. */
private val CardMinWidth = 120.dp

/**
 * Resumen por plataforma: una tarjeta de vidrio por cuenta, todas de la misma altura, con el avatar y la insignia de la
 * plataforma, el usuario, su línea de datos y una barra del color de la plataforma con su completado medio.
 * Van en una fila; si así cada una quedaría más estrecha que [CardMinWidth], en filas de dos. Cada tarjeta es enfocable
 * y A abre el perfil ([onOpen]); [itemModifier] le da (por su posición) el foco y las etiquetas de la pantalla. No debe
 * ir dentro de algo que pida medidas intrínsecas (usa `BoxWithConstraints`).
 */
@Composable
fun PlatformSummary(
    items: List<PlatformSummaryUi>,
    onOpen: (Platform) -> Unit,
    modifier: Modifier = Modifier,
    itemModifier: (Int) -> Modifier = { Modifier },
) {
    BoxWithConstraints(modifier) {
        val inOneRow = items.size.coerceAtLeast(1)
        val oneRowWidth = (maxWidth - CardGap * (inOneRow - 1)) / inOneRow
        val perRow = if (items.size > 2 && oneRowWidth < CardMinWidth) 2 else inOneRow
        Column(verticalArrangement = Arrangement.spacedBy(CardGap)) {
            items.chunked(perRow).forEachIndexed { row, chunk ->
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(CardGap)) {
                    chunk.forEachIndexed { column, item ->
                        key(item.platform) {
                            PlatformCard(
                                item,
                                Modifier
                                    .weight(1f, fill = false)
                                    .widthIn(max = CardMaxWidth)
                                    .fillMaxWidth()
                                    .fillMaxHeight()
                                    .then(itemModifier(row * perRow + column)),
                            ) { onOpen(item.platform) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlatformCard(item: PlatformSummaryUi, modifier: Modifier, onClick: () -> Unit) {
    val p = Logros.palette
    val t = Logros.type
    Column(
        modifier
            .focusGlow(TileShape)
            .glass(TileShape)
            .clip(TileShape)
            // Sin el velo de Material (gris, fuera de la paleta): el foco ya lo marca focusGlow.
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = "Abrir perfil", onClick = onClick)
            .padding(start = 10.dp, end = 10.dp, top = 14.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Avatar(item)
        Spacer(Modifier.height(8.dp))
        Text(platformLabel(item.platform), style = t.label, color = p.lineOf(item.platform), textAlign = TextAlign.Center)
        Text(
            item.username,
            style = t.body.copy(fontWeight = FontWeight.SemiBold),
            color = p.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Text(
            item.line.ifEmpty { "—" },
            style = t.label.copy(fontWeight = FontWeight.Normal),
            color = p.textMuted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Spacer(Modifier.weight(1f))
        ProgressBar(item.completion, color = p.lineOf(item.platform), height = 4.dp, trackColor = p.track)
    }
}

/** Avatar redondo con un aro del color de la plataforma y su insignia abajo a la derecha; sin avatar, la inicial. */
@Composable
private fun Avatar(item: PlatformSummaryUi) {
    val p = Logros.palette
    val ring = p.lineOf(item.platform)
    val url = item.avatarUrl
    var failed by remember(url) { mutableStateOf(false) }
    Box(Modifier.size(48.dp)) {
        val circle = Modifier
            .size(42.dp)
            .align(Alignment.Center)
            .border(2.dp, ring, CircleShape)
            .padding(3.dp)
            .clip(CircleShape)
            .background(p.accentSoft)
        if (url != null && !failed) {
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = circle,
                contentScale = ContentScale.Crop,
                onError = { failed = true },
            )
        } else {
            Box(circle, contentAlignment = Alignment.Center) {
                Text(item.username.trim().take(1).uppercase(), style = Logros.type.title, color = p.text)
            }
        }
        PlatformTag(item.platform, Modifier.align(Alignment.BottomEnd).offset(x = 3.dp, y = 2.dp), size = 20.dp, onArtwork = true)
    }
}
