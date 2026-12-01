package dev.logros.ui.home.parts

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.logros.ui.design.COVER_ART_TAG
import dev.logros.ui.design.CoverCard
import dev.logros.ui.home.RecentTileUi

/** Etiqueta de la zona del arte (2:3) de [PortraitCard], para las pruebas: la de [CoverCard]. */
const val PORTRAIT_ART_TAG = COVER_ART_TAG

/**
 * Portada vertical de un juego reciente del Inicio: una [CoverCard] con la portada de SteamGridDB, la carátula de la
 * plataforma de respaldo y «<plataforma> · <p>%». El ancho lo da [modifier].
 */
@Composable
fun PortraitCard(tile: RecentTileUi, onClick: () -> Unit, modifier: Modifier = Modifier) {
    CoverCard(
        title = tile.title,
        imageUrl = tile.portraitUrl,
        fallbackCoverUrl = tile.coverUrl,
        caption = tile.caption,
        percent = tile.percent,
        onClick = onClick,
        modifier = modifier,
    )
}
