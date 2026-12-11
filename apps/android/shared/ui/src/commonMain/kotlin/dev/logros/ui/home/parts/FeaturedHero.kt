package dev.logros.ui.home.parts

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.design.HoloBrush
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.focusGlow
import dev.logros.ui.home.FeaturedUi
import dev.logros.ui.media.AnimatedBackground
import dev.logros.ui.media.LocalBackgroundVideoEnabled
import dev.logros.ui.media.VideoCache
import dev.logros.ui.theme.LocalPalette
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape
import dev.logros.ui.theme.PillShape
import dev.logros.ui.theme.lineOf
import dev.logros.ui.theme.paletteFor
import kotlin.math.abs

/** Marca (de tamaño cero) de que el video del destacado está permitido: ausente si el destacado está fuera de pantalla. */
const val HOME_HERO_VIDEO_TAG = "home-hero-video"

/** Parte de la altura disponible que ocupa el destacado: la aplica quien lo coloca (con `Modifier.height`). */
const val FEATURED_HEIGHT_FRACTION = 0.44f

const val FEATURED_OPEN_TEXT = "Ver logros"

/** Por debajo de esta altura el destacado va compacto (la Thor): textos más pequeños y logo más bajo. */
private val CompactHeight = 260.dp

/** Parte del ancho, pegada a la derecha, que ocupa el arte; la izquierda queda para el texto. */
private const val ArtWidth = 0.74f

private val LogoMaxWidth = 280.dp
private val LogoMaxHeight = 92.dp
private val CompactLogoMaxWidth = 220.dp
private val CompactLogoMaxHeight = 44.dp
private val StackedDotsWidth = 412.dp

/**
 * Juego destacado a toda anchura con el arte de fondo y el título en el centro vertical. El pie distribuye el avance,
 * la selección de destacados y el acceso a los logros.
 *
 * El fondo, en este orden: la panorámica de SteamGridDB; si no hay (o no carga), el fondo de perfil de Steam
 * ([fallbackVideoUrl]/[fallbackImageUrl], con [cache] para el video); si tampoco, un degradado del acento.
 *
 * Es siempre un escenario oscuro (la paleta oscura del mismo acento), también en modo claro: los logos de SteamGridDB
 * suelen ser blancos y el arte es oscuro; sobre un velo claro no se leerían.
 *
 * [modifier] fija el tamaño y [openModifier] se aplica al acceso a los logros.
 * L1/R1 también permite recorrer los destacados.
 */
@Composable
fun FeaturedHero(
    item: FeaturedUi,
    fallbackVideoUrl: String?,
    fallbackImageUrl: String?,
    cache: VideoCache?,
    onOpen: () -> Unit,
    openModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
    shape: Shape = PanelShape,
    position: Int = 0,
    count: Int = 1,
    videoPlaying: Boolean = true,
    onSelectPage: (Int) -> Unit = {},
) {
    val accent = Logros.palette.accent
    val stage = remember(accent) { paletteFor(dark = true, accent = accent) }
    val selectPage by rememberUpdatedState(onSelectPage)
    CompositionLocalProvider(LocalPalette provides stage, LocalContentColor provides stage.text) {
        BoxWithConstraints(
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(stage.background)
                .border(1.dp, stage.border, shape)
                .pointerInput(position, count) {
                    if (count < 2) return@pointerInput
                    var distance = 0f
                    val threshold = minOf(44.dp.toPx(), size.width * 0.15f)
                    detectHorizontalDragGestures(
                        onDragStart = { distance = 0f },
                        onDragEnd = {
                            if (abs(distance) >= threshold) {
                                val step = if (distance < 0f) 1 else -1
                                selectPage((position + step).mod(count))
                            }
                        },
                    ) { _, delta -> distance += delta }
                }
                .focusGroup(),
        ) {
            val compact = maxHeight < CompactHeight
            val textWidth = (maxWidth * 0.5f).coerceIn(280.dp, 480.dp).coerceAtMost(maxWidth)
            HeroArt(item.heroUrl, fallbackVideoUrl, fallbackImageUrl, cache, videoPlaying)
            Scrim(textWidth / maxWidth, item.heroUrl != null || fallbackVideoUrl != null || fallbackImageUrl != null)
            HeroContent(
                item, compact, textWidth, maxWidth < StackedDotsWidth,
                onOpen, openModifier, position, count, onSelectPage,
            )
        }
    }
}

@Composable
private fun BoxScope.HeroArt(
    heroUrl: String?,
    videoUrl: String?,
    imageUrl: String?,
    cache: VideoCache?,
    videoPlaying: Boolean,
) {
    // Al cambiar de destacado (L1/R1) el arte se funde; el texto y el botón no se rehacen (el foco sigue en su sitio).
    Crossfade(heroUrl, Modifier.matchParentSize(), animationSpec = tween(400), label = "hero-art") { url ->
        var failed by remember(url) { mutableStateOf(false) }
        Box(Modifier.fillMaxSize()) {
            AccentGlow()
            val art = Modifier.fillMaxHeight().fillMaxWidth(ArtWidth).align(Alignment.CenterEnd)
            when {
                url != null && !failed -> AsyncImage(
                    model = url,
                    contentDescription = null,
                    modifier = art,
                    contentScale = ContentScale.Crop,
                    onError = { failed = true },
                )
                // Sin imagen, mientras llega el video se ve el degradado de debajo.
                // Con el destacado fuera de pantalla (videoPlaying = false) la capa de video sale de la composición: no se
                // sigue decodificando lo que no se ve. Al volver se vuelve a componer.
                videoUrl != null || imageUrl != null -> CompositionLocalProvider(
                    LocalBackgroundVideoEnabled provides (LocalBackgroundVideoEnabled.current && videoPlaying),
                ) {
                    AnimatedBackground(videoUrl, imageUrl, cache, art, gradient = SolidColor(Color.Transparent))
                    // Marca observable de que el video del destacado está permitido (no de que ya se reproduzca).
                    if (videoUrl != null && videoPlaying) Box(Modifier.size(0.dp).testTag(HOME_HERO_VIDEO_TAG))
                }
            }
        }
    }
}

/** Degradado del acento: una luz arriba a la derecha (donde iría el arte) que se apaga hacia el fondo. */
@Composable
private fun AccentGlow() {
    val fill = Logros.palette.accentFill
    Box(
        Modifier.fillMaxSize().drawBehind {
            drawRect(
                Brush.radialGradient(
                    0f to fill.copy(alpha = 0.9f),
                    0.45f to fill.copy(alpha = 0.4f),
                    1f to fill.copy(alpha = 0f),
                    center = Offset(size.width * 0.8f, size.height * 0.05f),
                    radius = size.width * 0.6f,
                ),
            )
        },
    )
}

/**
 * Velo para leer el texto: del fondo a transparente de izquierda a derecha (opaco en lo que ocupa el texto, que es la
 * parte [textFraction] del ancho) y de abajo arriba, más un resplandor tenue del acento arriba a la izquierda.
 */
@Composable
private fun Scrim(textFraction: Float, hasArtwork: Boolean) {
    val p = Logros.palette
    val bg = p.background
    val clear = bg.copy(alpha = 0f)
    val glow = p.backgroundGlow
    val f = textFraction.coerceIn(0.3f, 0.8f)
    Box(
        Modifier.fillMaxSize().drawBehind {
            drawRect(
                Brush.horizontalGradient(
                    0f to bg,
                    f * 0.62f to bg,
                    f to bg.copy(alpha = 0.72f),
                    (f + 0.16f).coerceAtMost(0.97f) to bg.copy(alpha = 0.3f),
                    (f + 0.32f).coerceAtMost(1f) to clear,
                ),
            )
            val vertical = if (hasArtwork) {
                Brush.verticalGradient(
                    0.53f to clear, 0.77f to bg.copy(alpha = 0.73f), 1f to bg.copy(alpha = 0.96f),
                )
            } else {
                Brush.verticalGradient(0.45f to clear, 1f to bg.copy(alpha = 0.92f))
            }
            drawRect(vertical)
            drawRect(
                Brush.radialGradient(
                    listOf(glow, glow.copy(alpha = 0f)),
                    center = Offset(0f, 0f),
                    radius = size.height * 1.4f,
                ),
            )
        },
    )
}

@Composable
private fun HeroContent(
    item: FeaturedUi,
    compact: Boolean,
    titleWidth: Dp,
    dotsAbove: Boolean,
    onOpen: () -> Unit,
    openModifier: Modifier,
    position: Int,
    count: Int,
    onSelectPage: (Int) -> Unit,
) {
    val side = if (compact) 18.dp else 28.dp
    Column(Modifier.fillMaxSize().padding(horizontal = side, vertical = if (compact) 6.dp else 18.dp)) {
        if (dotsAbove && count > 1) {
            PageDots(position, count, onSelectPage, Modifier.align(Alignment.CenterHorizontally))
        }
        Box(
            Modifier.weight(1f).width(titleWidth).padding(vertical = 4.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            LogoOrTitle(item, compact)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PlatformTag(item.platform, size = if (compact) 18.dp else 22.dp)
                Progress(item)
            }
            if (!dotsAbove && count > 1) PageDots(position, count, onSelectPage, Modifier)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                OpenButton(onOpen, openModifier)
            }
        }
    }
}

/** El logo de SteamGridDB conserva sus proporciones; si no hay o no carga, se muestra el título. */
@Composable
private fun LogoOrTitle(item: FeaturedUi, compact: Boolean) {
    val url = item.logoUrl
    var failed by remember(url) { mutableStateOf(false) }
    if (url != null && !failed) {
        AsyncImage(
            model = url,
            contentDescription = item.title,
            modifier = Modifier
                .widthIn(max = if (compact) CompactLogoMaxWidth else LogoMaxWidth)
                .heightIn(max = if (compact) CompactLogoMaxHeight else LogoMaxHeight),
            alignment = Alignment.CenterStart,
            contentScale = ContentScale.Fit,
            onError = { failed = true },
        )
    } else {
        val size = if (compact) 24.sp else 34.sp
        Text(
            item.title,
            style = Logros.type.display.copy(fontSize = size, lineHeight = size * 1.12f),
            color = Logros.palette.text,
            maxLines = if (compact) 1 else 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** El avance del juego: el texto y, debajo, una barra fina. */
@Composable
private fun Progress(item: FeaturedUi) {
    val p = Logros.palette
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            item.progressText,
            style = Logros.type.label.copy(fontWeight = FontWeight.SemiBold),
            color = p.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        item.percent?.let {
            ProgressBar(
                (it / 100.0).toFloat(),
                Modifier.widthIn(max = 92.dp),
                color = p.lineOf(item.platform),
                height = 3.dp,
                trackColor = p.track,
                brush = HoloBrush.takeIf { item.completed },
            )
        }
    }
}

@Composable
private fun OpenButton(onOpen: () -> Unit, openModifier: Modifier) {
    val p = Logros.palette
    IconButton(
        onClick = onOpen,
        modifier = openModifier.size(48.dp)
            .focusGlow(CircleShape, grow = false)
            .semantics { contentDescription = FEATURED_OPEN_TEXT },
    ) {
        Box(
            Modifier.size(30.dp).background(p.background.copy(alpha = 0.40f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(LogrosIcons.Trophy, contentDescription = null, modifier = Modifier.size(17.dp), tint = p.text.copy(alpha = 0.88f))
        }
    }
}

@Composable
private fun PageDots(position: Int, count: Int, onSelectPage: (Int) -> Unit, modifier: Modifier) {
    val p = Logros.palette
    Row(
        modifier.selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { i ->
            val current = i == position
            Box(
                Modifier
                    .size(24.dp, 40.dp)
                    .focusGlow(PillShape, grow = false)
                    .clip(PillShape)
                    .selectable(selected = current, role = Role.Tab, onClick = { onSelectPage(i) })
                    .semantics { contentDescription = "Destacado ${i + 1} de $count" },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(if (current) 7.dp else 5.dp)
                        .background(p.text.copy(alpha = if (current) 0.82f else 0.39f), PillShape),
                )
            }
        }
    }
}
