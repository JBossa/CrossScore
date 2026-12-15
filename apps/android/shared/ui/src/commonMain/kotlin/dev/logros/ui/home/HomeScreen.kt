package dev.logros.ui.home

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.ui.components.FocusMemory
import dev.logros.ui.components.FocusRestorer
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.rememberFocusRestorer
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.CoverArtAspect
import dev.logros.ui.design.compactCoverFooterHeight
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.sync.platformLabel
import dev.logros.ui.design.bringIntoViewWithHalo
import dev.logros.ui.design.focusGlow
import dev.logros.ui.design.widenBy
import dev.logros.ui.games.parts.AchievementDetailHost
import dev.logros.ui.games.parts.AchievementDetailSelection
import dev.logros.ui.home.parts.ActivityList
import dev.logros.ui.home.parts.FEATURED_HEIGHT_FRACTION
import dev.logros.ui.home.parts.FeaturedHero
import dev.logros.ui.home.parts.NextGoalCard
import dev.logros.ui.home.parts.PlatformSummary
import dev.logros.ui.home.parts.PortraitCard
import dev.logros.ui.home.parts.ProgressCard
import dev.logros.ui.input.Hint
import dev.logros.ui.input.HintAction
import dev.logros.ui.input.PadAction
import dev.logros.ui.input.onPadAction
import dev.logros.ui.media.VideoCache
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.ceil

val HOME_HINTS: List<Hint> = listOf(
    Hint(HintAction.CONFIRM, "Abrir"),
    Hint(HintAction.TABS, "Destacado"),
    Hint(HintAction.SYNC, "Sincronizar"),
)

/** Pistas del Inicio: «Destacado» (L1/R1) solo si hay más de un destacado entre los que elegir. */
fun homeHints(featuredCount: Int): List<Hint> =
    if (featuredCount > 1) HOME_HINTS else HOME_HINTS.filter { it.action != HintAction.TABS }

const val HOME_LINK_TEXT = "Vincula una cuenta para empezar"
const val HOME_ADD_PROFILE_TEXT = "Agregar perfil"
const val HOME_RELINK_TEXT = "Volver a vincular"
const val HOME_RECENT_TITLE = "Jugado recientemente"
const val HOME_ACTIVITY_TITLE = "Actividad reciente"
const val HOME_PLATFORMS_TITLE = "Resumen por plataforma"
const val HOME_NEXT_GOAL_TITLE = "Próximo objetivo"

const val HOME_ROOT_TAG = "home-root"
const val HOME_FEATURED_TAG = "home-featured"
const val HOME_FEATURED_OPEN_TAG = "home-featured-open"
const val HOME_PROGRESS_TAG = "home-progress"
const val HOME_NEXT_GOAL_TAG = "home-next-goal"
const val HOME_ADD_PROFILE_TAG = "home-add-profile"

/** Tarjeta de la plataforma en «Resumen por plataforma». */
fun homeProfileTag(p: Platform): String = "home-profile-${p.name}"
fun homeAlertTag(p: Platform): String = "home-alert-${p.name}"
/** Portada de «Jugado recientemente». */
fun homeRecentTag(key: GameKey): String = "home-recent-${key.platform.name}-${key.externalId}"
/** Fila [i] de «Actividad reciente». */
fun homeActivityTag(i: Int): String = "home-activity-$i"

private const val FEATURED_OPEN_ID = "featured-open"
private fun recentId(k: GameKey) = "recent:${k.platform.name}:${k.externalId}"
private fun activityId(row: ActivityRowUi) = "activity:${row.id}"
private fun profileId(p: Platform) = "profile:${p.name}"
private const val PROGRESS_ID = "progress"
private const val NEXT_GOAL_ID = "next-goal"
private const val ADD_PROFILE_ID = "add-profile"

/**
 * Orden del D-pad (y de la memoria de foco) con alguna cuenta: «Ver logros», la tarjeta de progreso (solo si es parada,
 * [progressStop]), portadas, filas de actividad, tarjetas de plataforma y próximo objetivo.
 */
private fun focusIds(u: HomeUi, progressStop: Boolean, progressAfterRecent: Boolean): List<String> =
    listOfNotNull(FEATURED_OPEN_ID.takeIf { u.featured.isNotEmpty() }, PROGRESS_ID.takeIf { progressStop && !progressAfterRecent }) +
        u.recent.map { recentId(it.key) } +
        listOfNotNull(PROGRESS_ID.takeIf { progressStop && progressAfterRecent }) +
        u.activity.map(::activityId) +
        u.platforms.map { profileId(it.platform) } +
        listOfNotNull(u.nextGoal?.let { NEXT_GOAL_ID })

/** Margen del contenido: el halo del foco (8 dp) y lo que crece lo enfocado (~5 dp) caben sin recortarse. */
private val EdgeRoom = 14.dp
private val SectionGap = 18.dp
private val TitleGap = 10.dp

/** Lo que se trae a la vista alrededor de lo enfocado: su halo crecido y, arriba, el título de su sección. */
private val HaloRoom = 16.dp
private val TitleRoom = 52.dp

/** Desde este ancho de contenido, la actividad va a la izquierda y el resumen y el objetivo a la derecha. */
private val TwoColumnsMinWidth = 720.dp
private val CompactHeroWidth = 560.dp

/**
 * Peso de la columna derecha frente a la de la actividad (1): a 1280×720 caben las cuatro tarjetas de plataforma en una
 * fila sin bajar de su ancho mínimo; más estrecho, van de dos en dos.
 */
private const val RightColumnWeight = 1.2f

/** Mínimo del destacado (también lo pide él); por encima, [FEATURED_HEIGHT_FRACTION] de la altura disponible. */
private val FeaturedMinHeight = 200.dp

/** Ancho de las portadas: una parte de la altura (en la Thor y en pantallas bajas caben enteras con su título). */
private const val PortraitHeightFraction = 0.22f
private val PortraitMinWidth = 100.dp
private val PortraitMaxWidth = 150.dp
private val PortraitGap = 14.dp
private val CompactSectionGap = 12.dp
private val CompactPortraitGap = 18.dp
private val CompactGreetingGap = 6.dp
private val CompactGreetingHeight = 22.sp

/**
 * Inicio: arriba los avisos de sincronización; luego el destacado (L1/R1 lo cambian, ver [HomeViewModel.featuredIndex])
 * y la tarjeta de progreso; «Jugado recientemente» en una fila perezosa; y abajo «Actividad reciente» a la izquierda y
 * «Resumen por plataforma» y «Próximo objetivo» a la derecha (una sola columna si no cabe). Todo va en una columna
 * desplazable que trae a la vista lo enfocado con su halo. Sin cuentas, solo la tarjeta para vincular la primera.
 *
 * La tarjeta de progreso no es enfocable mientras quepa a la vista junto al destacado (se ve al subir a «Ver logros»); si
 * no cabe (640×360), es una parada del D-pad sin acción, justo después de «Ver logros», para poder verla entera.
 *
 * [focus] recuerda el último elemento enfocado fuera de la pantalla: al volver con B de un juego o de un perfil, el foco
 * vuelve a ese elemento (la pantalla sale de composición mientras tanto). Si no hay nada recordado, el foco empieza en
 * el primer aviso o, sin avisos, en «Ver logros».
 */
@Composable
fun HomeScreen(
    vm: HomeViewModel,
    cache: VideoCache?,
    onOpenProfile: (Platform) -> Unit,
    onOpenGame: (GameKey) -> Unit,
    onRelink: (Platform) -> Unit,
    onAddProfile: () -> Unit,
    focus: FocusMemory? = null,
    onOpenStats: (() -> Unit)? = null,
    companionActive: Boolean = false,
) {
    val ui by vm.state.collectAsState()
    val restorer = rememberFocusRestorer(focus)
    val recentState = rememberLazyListState()
    var logro by remember { mutableStateOf<AchievementDetailSelection?>(null) }
    // Alto medido del bloque de arriba (destacado y tarjeta de progreso); null hasta la primera medida.
    var topBlockHeight by remember { mutableStateOf<Int?>(null) }
    // Los estados se leen aquí y no dentro de BoxWithConstraints (una subcomposición): leídos solo ahí, a veces la
    // primera emisión del ViewModel no llegaba a recomponerla y el Inicio se quedaba vacío y sin foco.
    val current = if (companionActive) ui?.copy(activity = emptyList()) else ui
    val featuredIndex = current?.featuredIndex ?: 0
    val blockHeight = topBlockHeight

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onPadAction { action ->
                when (action) {
                    PadAction.PREV_TAB -> vm.stepFeatured(-1)
                    PadAction.NEXT_TAB -> vm.stepFeatured(1)
                    else -> return@onPadAction false
                }
                true
            }
            .then(restorer.rootModifier)
            .testTag(HOME_ROOT_TAG),
    ) {
        val compactLandscape = maxWidth >= 640.dp && maxHeight <= 520.dp
        val progressAfterRecent = compactLandscape && !companionActive && current?.recent?.isNotEmpty() == true
        val room = with(LocalDensity.current) { HaloRoom.roundToPx() }
        val progressStop = when {
            companionActive -> false
            progressAfterRecent -> true
            else -> blockHeight?.let { it + 2 * room > constraints.maxHeight }
        }
        // Con cuentas, hasta medir el bloque de arriba no se sabe si la tarjeta de progreso es parada: el orden (y con él
        // el foco inicial, que puede ser ella al volver) espera a esa medida.
        val ids: List<String>? = current?.let { u ->
            if (u.platforms.isEmpty()) listOf(ADD_PROFILE_ID) else progressStop?.let { focusIds(u, it, progressAfterRecent) }
        }

        // Enfoca un id. Una portada fuera de la vista de la fila perezosa aún no está compuesta: se pide llevarla a la
        // vista y el siguiente intento la enfoca.
        fun focusId(id: String): Boolean {
            if (restorer.request(id)) return true
            val i = current?.recent?.indexOfFirst { recentId(it.key) == id } ?: -1
            if (i >= 0) recentState.requestScrollToItem(i)
            return false
        }

        // Primera sincronización: con cuentas pero sin juegos, el foco inicial cae en la primera tarjeta de plataforma.
        // Cuando llega el primer destacado y el foco sigue ahí (nadie lo movió), pasa una vez a «Ver logros».
        val firstSync = remember { FirstSyncFocus() }
        LaunchedEffect(ids) {
            val list = ids ?: return@LaunchedEffect
            val hasFeatured = FEATURED_OPEN_ID in list
            val hadFeatured = firstSync.hadFeatured
            firstSync.hadFeatured = hasFeatured
            if (!restorer.initialDone) {
                restorer.initial(list, list.firstOrNull(), ::focusId)
                if (!hasFeatured) firstSync.defaultId = restorer.memory.id
                return@LaunchedEffect
            }
            if (hadFeatured == false && hasFeatured && firstSync.defaultId != null &&
                restorer.memory.id == firstSync.defaultId
            ) {
                firstSync.defaultId = null
                repeat(20) {
                    if (focusId(FEATURED_OPEN_ID)) return@LaunchedEffect
                    delay(50)
                }
                return@LaunchedEffect
            }
            // Si lo enfocado desapareció (un aviso resuelto, la primera cuenta vinculada), al que ocupa su posición.
            restorer.restore(list, ::focusId)
        }

        val u = current ?: return@BoxWithConstraints
        val order = ids.orEmpty().withIndex().associate { (i, id) -> id to i }
        val focusables = Focusables(restorer, order)
        if (u.platforms.isEmpty()) {
            LinkCard(onAddProfile, Modifier.testTag(HOME_ADD_PROFILE_TAG).then(focusables.item(ADD_PROFILE_ID)))
        } else {
            HomeContent(
                u, featuredIndex, maxWidth, maxHeight, progressStop == true, { topBlockHeight = it },
                focusables, recentState, cache, onOpenProfile, onOpenGame, onOpenStats, vm::selectFeatured,
                onOpenAchievement = { fila ->
                    if (logro == null) logro = AchievementDetailSelection(fila.logro, restorer.requester(activityId(fila)))
                },
                showProgress = !companionActive,
                compactLandscape = compactLandscape,
                progressAfterRecent = progressAfterRecent,
            )
        }
    }
    AchievementDetailHost(logro, vm.leerDetalle, { logro = null }, onOpenGame)
}

/** Memoria de la primera sincronización: si había destacado en la última lista y qué se enfocó por defecto sin él. */
private class FirstSyncFocus {
    var hadFeatured: Boolean? = null
    var defaultId: String? = null
}

/** Modificadores de foco de cada elemento: memoria (por id y posición) y traerlo a la vista con su halo. */
private class Focusables(val restorer: FocusRestorer, private val order: Map<String, Int>) {
    fun memory(id: String): Modifier = restorer.item(id, order[id] ?: 0)

    fun item(id: String, top: Dp = HaloRoom, horizontal: Dp = 0.dp): Modifier =
        memory(id).bringIntoViewWithHalo(horizontal = horizontal, top = top, bottom = HaloRoom)
}

/** Tamaños del bloque de arriba (destacado y progreso), para traerlo a la vista al enfocar «Ver logros». */
private class TopBlockSizes {
    var block = IntSize.Zero
    var hero by mutableIntStateOf(0)
    var heroOffset = 0f
}

@Composable
private fun HomeContent(
    u: HomeUi,
    featuredIndex: Int,
    width: Dp,
    viewport: Dp,
    progressStop: Boolean,
    onTopBlockHeight: (Int) -> Unit,
    focusables: Focusables,
    recentState: LazyListState,
    cache: VideoCache?,
    onOpenProfile: (Platform) -> Unit,
    onOpenGame: (GameKey) -> Unit,
    onOpenStats: (() -> Unit)?,
    onSelectFeatured: (GameKey) -> Unit,
    onOpenAchievement: (ActivityRowUi) -> Unit,
    showProgress: Boolean,
    compactLandscape: Boolean,
    progressAfterRecent: Boolean,
) {
    val scope = rememberCoroutineScope()
    val topRequester = remember { BringIntoViewRequester() }
    val sizes = remember { TopBlockSizes() }
    val density = LocalDensity.current
    val room = with(density) { HaloRoom.toPx() }
    val sectionGap = if (compactLandscape) CompactSectionGap else SectionGap
    val portraitGap = if (compactLandscape) CompactPortraitGap else PortraitGap
    val greetingGap = if (compactLandscape) CompactGreetingGap else sectionGap
    val compactGreetingHeight = with(density) { CompactGreetingHeight.toDp() }
    val heroHeight = if (compactLandscape) {
        val headerBudget = (viewport * 0.31f).coerceIn(140.dp, 166.dp)
        (headerBudget - compactGreetingHeight - greetingGap).coerceAtLeast(104.dp)
    } else {
        max(viewport * FEATURED_HEIGHT_FRACTION, FeaturedMinHeight)
    }
    val recentTitleHeight = Logros.type.title.lineHeight
    val portraitWidth = with(density) {
        if (compactLandscape) {
            // Reparte el ancho entre portadas que caben completas debajo del destacado.
            val above = compactGreetingHeight + if (u.featured.isEmpty()) 0.dp else greetingGap + heroHeight
            val availableArt = viewport - above - EdgeRoom * 2 - sectionGap - recentTitleHeight.toDp() -
                TitleGap - HaloRoom - compactCoverFooterHeight() - 6.dp
            val maxWidth = (availableArt * CoverArtAspect).coerceIn(64.dp, 112.dp).roundToPx()
            val gap = portraitGap.roundToPx()
            val availableWidth = (width - EdgeRoom * 2).roundToPx().coerceAtLeast(1)
            val columns = ceil((availableWidth + gap).toDouble() / (maxWidth + gap)).toInt().coerceAtLeast(1)
            ((availableWidth - gap * (columns - 1)) / columns).coerceAtLeast(1).toDp()
        } else {
            (viewport * PortraitHeightFraction).coerceIn(PortraitMinWidth, PortraitMaxWidth)
        }
    }

    // Al llegar a «Ver logros» se ve el destacado entero (saludo y estado incluidos, que no son enfocables) y, si cabe,
    // también la tarjeta de progreso (si no cabe, es la parada siguiente): el botón solo se traería a sí mismo.
    fun revealTop() {
        scope.launch {
            val s = sizes
            val bottom = if (progressStop) s.hero + s.heroOffset else s.block.height.toFloat()
            topRequester.bringIntoView(Rect(0f, -room, s.block.width.toFloat(), bottom + room))
        }
    }

    val scroll = rememberScrollState()
    var scrollTop by remember { mutableStateOf<Float?>(null) }
    var heroTop by remember { mutableStateOf<Float?>(null) }
    val viewportPx = with(density) { viewport.toPx() }
    val heroVisible by remember(viewportPx) {
        derivedStateOf {
            val top = heroTop ?: return@derivedStateOf false
            val viewportTop = scrollTop ?: return@derivedStateOf false
            top + sizes.hero > viewportTop && top < viewportTop + viewportPx
        }
    }
    val progress: @Composable () -> Unit = {
        ProgressCard(
            u.kpis,
            u.weeklyActivity,
            if (progressStop) {
                Modifier
                    .testTag(HOME_PROGRESS_TAG)
                    .then(focusables.item(PROGRESS_ID))
                    .focusGlow(PanelShape, grow = false)
                    .focusable()
            } else {
                Modifier.testTag(HOME_PROGRESS_TAG)
            },
            onOpenStats = onOpenStats,
            daily = u.dailyActivity,
        )
    }

    Column(
        Modifier.fillMaxSize()
            .onGloballyPositioned { scrollTop = it.positionInRoot().y }
            .verticalScroll(scroll).padding(EdgeRoom),
        verticalArrangement = Arrangement.spacedBy(sectionGap),
    ) {
        val firstPage = if (compactLandscape && u.recent.isNotEmpty()) {
            Modifier.heightIn(min = (viewport - EdgeRoom).coerceAtLeast(0.dp))
        } else {
            Modifier
        }
        Column(firstPage.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(sectionGap)) {
            Column(
                Modifier.bringIntoViewRequester(topRequester).onSizeChanged {
                    sizes.block = it
                    onTopBlockHeight(it.height)
                },
                verticalArrangement = Arrangement.spacedBy(greetingGap),
            ) {
                Greeting(u, inline = width >= CompactHeroWidth, compact = compactLandscape)
                val shown = featuredIndex.coerceIn(0, u.featured.lastIndex.coerceAtLeast(0))
                val featured = u.featured.getOrNull(shown)
                if (featured != null) {
                    FeaturedHero(
                        item = featured,
                        fallbackVideoUrl = u.backgroundVideoUrl,
                        fallbackImageUrl = u.backgroundImageUrl,
                        cache = cache,
                        onOpen = { onOpenGame(featured.key) },
                        openModifier = Modifier
                            .testTag(HOME_FEATURED_OPEN_TAG)
                            .then(focusables.memory(FEATURED_OPEN_ID))
                            .focusProperties {
                                down = if (progressStop && !progressAfterRecent) {
                                    focusables.restorer.requester(PROGRESS_ID)
                                } else {
                                    u.recent.getOrNull(recentState.firstVisibleItemIndex)
                                        ?.let { focusables.restorer.requester(recentId(it.key)) }
                                        ?: FocusRequester.Default
                                }
                            }
                            .onFocusChanged { if (it.isFocused) revealTop() },
                        modifier = Modifier
                            .height(heroHeight)
                            .testTag(HOME_FEATURED_TAG)
                            .onSizeChanged { sizes.hero = it.height }
                            .onGloballyPositioned {
                                heroTop = it.positionInRoot().y
                                sizes.heroOffset = it.positionInParent().y
                            },
                        position = shown,
                        count = u.featured.size,
                        videoPlaying = heroVisible,
                        onSelectPage = { index -> u.featured.getOrNull(index)?.let { onSelectFeatured(it.key) } },
                    )
                }
                if (showProgress && !progressAfterRecent) progress()
            }
            if (u.recent.isNotEmpty()) {
                val up = when {
                    progressStop && !progressAfterRecent -> focusables.restorer.requester(PROGRESS_ID)
                    u.featured.isNotEmpty() -> focusables.restorer.requester(FEATURED_OPEN_ID)
                    else -> FocusRequester.Default
                }
                val down = if (progressAfterRecent) focusables.restorer.requester(PROGRESS_ID) else FocusRequester.Default
                RecentSection(u.recent, portraitWidth, portraitGap, focusables, recentState, onOpenGame, up, down, compactLandscape)
            }
        }
        if (showProgress && progressAfterRecent) progress()
        val activity = @Composable { mod: Modifier ->
            if (u.activity.isNotEmpty()) ActivitySection(u.activity, focusables, onOpenAchievement, mod)
        }
        val right = @Composable { mod: Modifier, matchHeight: Boolean ->
            Column(
                mod,
                verticalArrangement = if (matchHeight) Arrangement.SpaceBetween else Arrangement.spacedBy(SectionGap),
            ) {
                PlatformsSection(u.platforms, focusables, onOpenProfile)
                NextGoalSection(u.nextGoal, focusables, onOpenGame)
            }
        }
        if (u.activity.isNotEmpty() && width - EdgeRoom * 2 >= TwoColumnsMinWidth) {
            // Igualamos la altura de ambas columnas sin IntrinsicSize (PlatformSummary usa BoxWithConstraints).
            var leftNaturalPx by remember(u.activity.size, width) { mutableIntStateOf(0) }
            var rightNaturalPx by remember(u.platforms.size, u.nextGoal != null, width) { mutableIntStateOf(0) }
            val matchedMinHeight = with(density) { maxOf(leftNaturalPx, rightNaturalPx).toDp() }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SectionGap),
            ) {
                activity(
                    Modifier
                        .weight(1f)
                        .onSizeChanged { if (leftNaturalPx == 0) leftNaturalPx = it.height }
                        .then(if (matchedMinHeight > 0.dp) Modifier.heightIn(min = matchedMinHeight) else Modifier),
                )
                right(
                    Modifier
                        .weight(RightColumnWeight)
                        .onSizeChanged { if (rightNaturalPx == 0) rightNaturalPx = it.height }
                        .then(if (matchedMinHeight > 0.dp) Modifier.heightIn(min = matchedMinHeight) else Modifier),
                    matchedMinHeight > 0.dp,
                )
            }
        } else {
            activity(Modifier.fillMaxWidth())
            right(Modifier.fillMaxWidth(), false)
        }
    }
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier,
        style = Logros.type.title,
        color = Logros.palette.text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Sin destacado (cuentas vinculadas pero ningún juego con actividad todavía): el saludo y el estado, sin el arte. */
@Composable
private fun Greeting(u: HomeUi, inline: Boolean, compact: Boolean) {
    val p = Logros.palette
    val t = Logros.type
    val greeting: @Composable () -> Unit = {
        u.greeting?.let {
            Text(
                it,
                style = if (compact) t.title.copy(fontSize = 16.sp, lineHeight = CompactGreetingHeight) else t.display,
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    val status: @Composable () -> Unit = {
        Text(u.statusText, style = if (compact) t.label else t.body, color = p.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
    if (inline) {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { greeting() }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { status() }
        }
    } else {
        Column(modifier) {
            greeting()
            status()
        }
    }
}

@Composable
private fun RecentSection(
    recent: List<RecentTileUi>,
    coverWidth: Dp,
    gap: Dp,
    focusables: Focusables,
    state: LazyListState,
    onOpenGame: (GameKey) -> Unit,
    upTo: FocusRequester,
    downTo: FocusRequester,
    compact: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(TitleGap)) {
        SectionTitle(HOME_RECENT_TITLE)
        // La fila recorta en sus bordes: ocupa también el margen del contenido (con ese relleno dentro) para que el halo
        // de la primera y la última portada no se corte, y las portadas siguen alineadas con lo demás.
        LazyRow(
            Modifier.fillMaxWidth().widenBy(EdgeRoom),
            state = state,
            contentPadding = PaddingValues(start = EdgeRoom, end = EdgeRoom, bottom = HaloRoom),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            items(recent, key = { recentId(it.key) }) { tile ->
                PortraitCard(
                    tile,
                    onClick = { onOpenGame(tile.key) },
                    compact = compact,
                    modifier = Modifier
                        .width(coverWidth)
                        .testTag(homeRecentTag(tile.key))
                        .then(focusables.item(recentId(tile.key), top = TitleRoom, horizontal = EdgeRoom))
                        .focusProperties {
                            up = upTo
                            down = downTo
                        },
                )
            }
        }
    }
}

@Composable
private fun ActivitySection(
    rows: List<ActivityRowUi>,
    focusables: Focusables,
    onOpenAchievement: (ActivityRowUi) -> Unit,
    modifier: Modifier,
) {
    GlassPanel(modifier) {
        SectionTitle(HOME_ACTIVITY_TITLE, Modifier.padding(bottom = 8.dp))
        ActivityList(
            rows,
            onOpen = onOpenAchievement,
            rowModifier = { i ->
                Modifier
                    .testTag(homeActivityTag(i))
                    .then(focusables.item(activityId(rows[i]), top = if (i == 0) TitleRoom else HaloRoom))
            },
        )
    }
}

@Composable
private fun PlatformsSection(items: List<PlatformSummaryUi>, focusables: Focusables, onOpenProfile: (Platform) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(TitleGap)) {
        SectionTitle(HOME_PLATFORMS_TITLE)
        PlatformSummary(
            items,
            onOpen = onOpenProfile,
            modifier = Modifier.fillMaxWidth(),
            itemModifier = { i ->
                val platform = items[i].platform
                Modifier.testTag(homeProfileTag(platform)).then(focusables.item(profileId(platform), top = TitleRoom))
            },
        )
    }
}

@Composable
private fun NextGoalSection(goal: NextGoalUi?, focusables: Focusables, onOpenGame: (GameKey) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(TitleGap)) {
        SectionTitle(HOME_NEXT_GOAL_TITLE)
        // Sin objetivo la tarjeta no es enfocable: no lleva foco ni etiqueta.
        NextGoalCard(
            goal,
            onOpen = { goal?.let { onOpenGame(it.key) } },
            modifier = if (goal == null) {
                Modifier
            } else {
                Modifier.testTag(HOME_NEXT_GOAL_TAG).then(focusables.item(NEXT_GOAL_ID, top = TitleRoom))
            },
        )
    }
}

/** Sin cuentas: una sola tarjeta, en el centro, con «Agregar perfil» (lleva a Ajustes → Cuentas). */
@Composable
private fun LinkCard(onAddProfile: () -> Unit, buttonModifier: Modifier) {
    val p = Logros.palette
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(EdgeRoom),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Inicio", style = Logros.type.display, color = p.text)
        GlassPanel(Modifier.fillMaxWidth(), padding = 20.dp) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(HOME_LINK_TEXT, style = Logros.type.title, color = p.text)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Platform.entries.forEach { platform ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PlatformTag(platform, size = 20.dp)
                            Text(platformLabel(platform), style = Logros.type.body, color = p.textMuted)
                        }
                    }
                }
                PadButton(HOME_ADD_PROFILE_TEXT, onAddProfile, buttonModifier)
            }
        }
    }
}
