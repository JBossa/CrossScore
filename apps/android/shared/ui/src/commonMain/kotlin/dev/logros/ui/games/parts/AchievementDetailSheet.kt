package dev.logros.ui.games.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.logros.core.model.GameKey
import dev.logros.ui.components.PadButton
import dev.logros.ui.design.BottomSheet
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.PlatformLogo
import dev.logros.ui.design.TrophyTierIcon
import dev.logros.ui.design.trophyTierColor
import dev.logros.ui.design.trophyTierLabel
import dev.logros.ui.games.AchievementDetailSource
import dev.logros.ui.games.DetalleLeido
import dev.logros.ui.games.detalleDelLogro
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.TileShape
import dev.logros.ui.theme.lineOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.datetime.TimeZone

internal const val ACHIEVEMENT_DETAIL_TAG = "detalle-logro"

internal data class AchievementDetailSelection(val logro: AchievementDetailSource, val foco: FocusRequester)

@Composable
internal fun AchievementDetailHost(
    seleccion: AchievementDetailSelection?,
    leerDetalle: (GameKey) -> Flow<DetalleLeido>,
    onClear: () -> Unit,
    onOpenGame: (GameKey) -> Unit,
    zona: TimeZone = TimeZone.currentSystemDefault(),
) {
    var focoPendiente by remember { mutableStateOf<FocusRequester?>(null) }
    LaunchedEffect(seleccion, focoPendiente) {
        val foco = focoPendiente ?: return@LaunchedEffect
        if (seleccion == null) {
            withFrameNanos { }
            runCatching { foco.requestFocus() }
        }
        focoPendiente = null
    }
    seleccion ?: return
    AchievementDetailSheet(
        origen = seleccion.logro,
        leerDetalle = leerDetalle,
        zona = zona,
        onDismiss = {
            focoPendiente = seleccion.foco
            onClear()
        },
        onOpenGame = {
            onClear()
            onOpenGame(seleccion.logro.clave.game)
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AchievementDetailSheet(
    origen: AchievementDetailSource,
    leerDetalle: (GameKey) -> Flow<DetalleLeido>,
    zona: TimeZone,
    onDismiss: () -> Unit,
    onOpenGame: () -> Unit,
) {
    var datos by remember(origen) { mutableStateOf<DetalleLeido?>(null) }
    var cargando by remember(origen) { mutableStateOf(true) }
    LaunchedEffect(origen) {
        datos = leerDetalle(origen.clave.game).catch { emit(DetalleLeido(null, null)) }.first()
        cargando = false
    }
    val modelo = remember(origen, datos, zona) { detalleDelLogro(origen, datos?.datos, zona, datos?.arte) }
    val p = Logros.palette
    val plataforma = origen.clave.game.platform
    val color = p.lineOf(plataforma)
    BottomSheet(
        visible = true,
        onDismiss = onDismiss,
        title = "Detalle del logro",
        modifier = Modifier.testTag(ACHIEVEMENT_DETAIL_TAG),
        footer = {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                PadButton("Ver juego", onOpenGame)
            }
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Miniatura(listOf(modelo.icono), LogrosIcons.Trophy, Modifier.size(72.dp))
            Text(modelo.nombre, style = Logros.type.title, color = p.text)
        }
        Text(
            if (cargando) "Cargando descripción…" else modelo.descripcion,
            style = Logros.type.body,
            color = if (cargando) p.textMuted else p.text,
        )
        Row(
            Modifier.fillMaxWidth()
                .background(p.surfaceRaised, TileShape)
                .border(1.dp, p.border, TileShape)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Miniatura(listOf(modelo.portada, modelo.portadaAlternativa), LogrosIcons.Games, Modifier.size(42.dp, 56.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(modelo.juego, style = Logros.type.body, color = p.text)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    PlatformLogo(plataforma, Modifier.size(16.dp), tint = color)
                    Text(modelo.plataforma, style = Logros.type.label, color = color)
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            modelo.rareza?.let { EtiquetaDelLogro(it) }
            modelo.trofeo?.let { trofeo ->
                EtiquetaDelLogro(trophyTierLabel(trofeo)) {
                    TrophyTierIcon(trofeo, size = 14.dp, tint = trophyTierColor(trofeo, p))
                }
            }
            modelo.puntos?.let { EtiquetaDelLogro(it) }
            modelo.grupo?.let { EtiquetaDelLogro(it) }
            modelo.fecha?.let { EtiquetaDelLogro("Desbloqueo · $it") }
        }
    }
}

@Composable
private fun Miniatura(urls: List<String?>, icono: ImageVector, modifier: Modifier) {
    val p = Logros.palette
    val fuentes = remember(urls) { urls.filterNotNull().map { ArtworkSource(it) } }
    GameArtwork(fuentes, modifier.clip(TileShape).background(p.track).border(1.dp, p.border, TileShape)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icono, contentDescription = null, tint = p.accentLine)
        }
    }
}

@Composable
private fun EtiquetaDelLogro(texto: String, icono: (@Composable () -> Unit)? = null) {
    val p = Logros.palette
    Row(
        Modifier.background(p.surfaceRaised, TileShape).border(1.dp, p.border, TileShape)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icono?.invoke()
        Text(texto, style = Logros.type.label, color = p.textMuted)
    }
}
