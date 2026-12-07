package dev.logros.ui.home.parts

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.testTag
import dev.logros.ui.media.LocalBackgroundVideoEnabled
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.focusGlow
import dev.logros.ui.home.FeaturedUi
import dev.logros.ui.media.AnimatedBackground
import dev.logros.ui.media.VideoCache
import dev.logros.ui.theme.LocalPalette
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape
import dev.logros.ui.theme.PillShape
import dev.logros.ui.theme.paletteFor

/** Marca (de tamaño cero) de que el video del destacado está permitido: ausente si el destacado está fuera de pantalla. */
const val HOME_HERO_VIDEO_TAG = "home-hero-video"

/** Parte de la altura disponible que ocupa el destacado: la aplica quien lo coloca (con `Modifier.height`). */
const val FEATURED_HEIGHT_FRACTION = 0.44f

const val FEATURED_PILL_TEXT = "Sigue jugando"
const val FEATURED_OPEN_TEXT = "Ver logros"

/** Por debajo de esta altura el destacado va compacto (la Thor): textos más pequeños y logo más bajo. */
private val CompactHeight = 260.dp

/** Parte del ancho, pegada a la derecha, que ocupa el arte; la izquierda queda para el texto. */
private const val ArtWidth = 0.74f

private val LogoMaxWidth = 320.dp
private val LogoMaxHeight = 110.dp
private val ButtonShape = RoundedCornerShape(12.dp)

/**
 * Juego destacado a toda anchura: el arte del juego a la derecha, fundido hacia la izquierda y hacia abajo, y encima el
 * saludo, el estado, la pastilla «Sigue jugando», el logo (o el título), el avance y el botón «Ver logros».
 *
 * El fondo, en este orden: la panorámica de SteamGridDB; si no hay (o no carga), el fondo de perfil de Steam
 * ([fallbackVideoUrl]/[fallbackImageUrl], con [cache] para el video); si tampoco, un degradado del acento.
 *
 * Es siempre un escenario oscuro (la paleta oscura del mismo acento), también en modo claro: los logos de SteamGridDB
 * suelen ser blancos y el arte es oscuro; sobre un velo claro no se leerían.
 *
 * [modifier] fija el tamaño (alto: [FEATURED_HEIGHT_FRACTION] del disponible). [openModifier] va en el botón (foco,
 * etiquetas). Con [count] > 1, unos puntos abajo a la derecha marcan [position] (L1/R1 recorre los destacados).
 */
@Composable
fun FeaturedHero(
    item: FeaturedUi,
    greeting: String?,
    status: String,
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
    onStep: ((Int) -> Unit)? = null,
    rotating: Boolean = false,
    onToggleRotation: () -> Unit = {},
    onCarouselFocus: (Boolean) -> Unit = {},
) {
    val accent = Logros.palette.accent
    val stage = remember(accent) { paletteFor(dark = true, accent = accent) }
    CompositionLocalProvider(LocalPalette provides stage, LocalContentColor provides stage.text) {
        BoxWithConstraints(
            modifier
                .fillMaxWidth()
                .heightIn(min = 200.dp)
                .clip(shape)
                .background(stage.background)
                .border(1.dp, stage.border, shape)
                .onFocusChanged { onCarouselFocus(it.hasFocus) }
                .focusGroup(),
        ) {
            val compact = maxHeight < CompactHeight
            val textWidth = (maxWidth * if (compact) 0.68f else 0.5f).coerceIn(300.dp, 580.dp).coerceAtMost(maxWidth)
            HeroArt(item.heroUrl, fallbackVideoUrl, fallbackImageUrl, cache, videoPlaying)
            Scrim(textWidth / maxWidth)
            HeroText(item, greeting, status, compact, onOpen, openModifier, Modifier.width(textWidth))
            if (count > 1) {
                if (onStep == null) {
                    PageDots(position, count, Modifier.align(Alignment.BottomEnd).padding(18.dp))
                } else {
                    val controlsAlignment = if (maxWidth < 532.dp) Alignment.TopEnd else Alignment.BottomEnd
                    CarouselControls(
                        position, count, rotating, onStep, onToggleRotation,
                        Modifier.align(controlsAlignment).padding(8.dp),
                    )
                }
            }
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
private fun Scrim(textFraction: Float) {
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
            drawRect(Brush.verticalGradient(0.45f to clear, 1f to bg.copy(alpha = 0.92f)))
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
private fun HeroText(
    item: FeaturedUi,
    greeting: String?,
    status: String,
    compact: Boolean,
    onOpen: () -> Unit,
    openModifier: Modifier,
    modifier: Modifier,
) {
    val p = Logros.palette
    val t = Logros.type
    val side = if (compact) 22.dp else 34.dp
    val vertical = if (compact) 14.dp else 26.dp
    Column(modifier.fillMaxHeight().padding(start = side, top = vertical, bottom = vertical, end = 12.dp)) {
        if (greeting != null) Greeting(greeting, compact)
        if (status.isNotEmpty()) {
            Text(status, style = t.body, color = p.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // Lo del juego va abajo; el logo se lleva lo que sobre (hasta su máximo).
        Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Bottom) {
            Spacer(Modifier.height(if (compact) 6.dp else 12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FeaturedPill()
                PlatformTag(item.platform, size = 24.dp)
            }
            Spacer(Modifier.height(if (compact) 6.dp else 12.dp))
            LogoOrTitle(item, compact, Modifier.weight(1f, fill = false))
            Spacer(Modifier.height(if (compact) 10.dp else 18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OpenButton(onOpen, openModifier, compact)
                Spacer(Modifier.width(if (compact) 14.dp else 20.dp))
                Progress(item)
            }
        }
    }
}

/** «Hola, <usuario>» con el usuario en el trazo del acento (como en el arte conceptual). */
@Composable
private fun Greeting(greeting: String, compact: Boolean) {
    val p = Logros.palette
    val split = greeting.indexOf(", ")
    val text = buildAnnotatedString {
        if (split < 0) {
            append(greeting)
        } else {
            append(greeting.substring(0, split + 2))
            withStyle(SpanStyle(color = p.accentLine)) { append(greeting.substring(split + 2)) }
        }
    }
    Text(
        text,
        style = Logros.type.display.copy(fontSize = if (compact) 20.sp else 30.sp, lineHeight = if (compact) 26.sp else 38.sp),
        color = p.text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun FeaturedPill() {
    val p = Logros.palette
    Row(
        Modifier
            .background(p.accentSoft, PillShape)
            .border(1.dp, p.accentLine.copy(alpha = 0.4f), PillShape)
            .padding(start = 10.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(LogrosIcons.Star, contentDescription = null, tint = p.accentLine, modifier = Modifier.size(14.dp))
        Text(FEATURED_PILL_TEXT, style = Logros.type.label, color = p.text)
    }
}

/** El logo de SteamGridDB (hasta 320×110 dp, sin deformar); si no hay o no carga, el título. */
@Composable
private fun LogoOrTitle(item: FeaturedUi, compact: Boolean, modifier: Modifier) {
    val url = item.logoUrl
    var failed by remember(url) { mutableStateOf(false) }
    if (url != null && !failed) {
        AsyncImage(
            model = url,
            contentDescription = item.title,
            modifier = modifier.widthIn(max = LogoMaxWidth).heightIn(max = if (compact) 64.dp else LogoMaxHeight),
            alignment = Alignment.BottomStart,
            contentScale = ContentScale.Fit,
            onError = { failed = true },
        )
    } else {
        val size = if (compact) 24.sp else 34.sp
        Text(
            item.title,
            modifier = modifier,
            style = Logros.type.display.copy(fontSize = size, lineHeight = size * 1.12f),
            color = Logros.palette.text,
            maxLines = if (compact) 1 else 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** El avance junto al botón: el texto y, debajo, una barra fina. */
@Composable
private fun Progress(item: FeaturedUi) {
    val p = Logros.palette
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(
            item.progressText,
            style = Logros.type.body.copy(fontWeight = FontWeight.SemiBold),
            color = p.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        item.percent?.let {
            ProgressBar(
                (it / 100.0).toFloat(),
                Modifier.width(120.dp),
                color = p.accentLine,
                height = 4.dp,
                trackColor = p.track,
            )
        }
    }
}

@Composable
private fun CarouselControls(
    position: Int,
    count: Int,
    rotating: Boolean,
    onStep: (Int) -> Unit,
    onToggleRotation: () -> Unit,
    modifier: Modifier,
) {
    val p = Logros.palette
    Row(
        modifier.background(p.background.copy(alpha = 0.92f), PillShape).border(1.dp, p.border, PillShape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CarouselButton(Icons.Outlined.ChevronLeft, "Destacado anterior") { onStep(-1) }
        Text(
            "${position + 1}/$count",
            style = Logros.type.label,
            color = p.text,
            modifier = Modifier.semantics { contentDescription = "Destacado ${position + 1} de $count" },
        )
        CarouselButton(LogrosIcons.ChevronRight, "Destacado siguiente") { onStep(1) }
        CarouselButton(
            if (rotating) Icons.Rounded.Pause else LogrosIcons.Play,
            if (rotating) "Pausar rotación" else "Reproducir destacados",
            onToggleRotation,
        )
    }
}

@Composable
private fun CarouselButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .focusGlow(PillShape, grow = false)
            .clip(PillShape)
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = Logros.palette.text, modifier = Modifier.size(20.dp))
    }
}

/** Botón principal: relleno del acento con su resplandor e icono de play. */
@Composable
private fun OpenButton(onOpen: () -> Unit, openModifier: Modifier, compact: Boolean) {
    val p = Logros.palette
    val glow: Dp = if (compact) 10.dp else 16.dp
    Row(
        openModifier
            .focusGlow(ButtonShape)
            .shadow(glow, ButtonShape, clip = false, ambientColor = p.accentFill, spotColor = p.accentFill)
            .background(p.accentFill, ButtonShape)
            .clip(ButtonShape)
            // Sin el velo de Material (gris, fuera de la paleta): el foco ya lo marca focusGlow.
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onOpen)
            .padding(start = 18.dp, end = 24.dp, top = if (compact) 8.dp else 12.dp, bottom = if (compact) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(LogrosIcons.Play, contentDescription = null, tint = p.onAccent, modifier = Modifier.size(22.dp))
        Text(
            FEATURED_OPEN_TEXT,
            style = Logros.type.body.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
            color = p.onAccent,
        )
    }
}

/** Puntos del carrusel: el actual alargado en el trazo del acento. */
@Composable
private fun PageDots(position: Int, count: Int, modifier: Modifier) {
    val p = Logros.palette
    Row(
        modifier.semantics { contentDescription = "Destacado ${position + 1} de $count" },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { i ->
            val current = i == position
            Box(
                Modifier
                    .size(width = if (current) 20.dp else 6.dp, height = 6.dp)
                    .background(if (current) p.accentLine else p.text.copy(alpha = 0.35f), PillShape),
            )
        }
    }
}
