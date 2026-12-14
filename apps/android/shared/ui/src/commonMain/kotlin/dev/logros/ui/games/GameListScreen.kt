package dev.logros.ui.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.core.metrics.Rank
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.ui.components.rememberFocusRestorer
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.bringIntoViewWithHalo
import dev.logros.ui.design.focusGlow
import dev.logros.ui.design.glass
import dev.logros.ui.design.widenBy
import dev.logros.ui.games.parts.LibraryGameCard
import dev.logros.ui.games.parts.SHOWCASE_EXTRA_HEIGHT
import dev.logros.ui.games.parts.ShowcaseCard
import dev.logros.ui.games.parts.SortMenu
import dev.logros.ui.input.Hint
import dev.logros.ui.input.HintAction
import dev.logros.ui.input.PadAction
import dev.logros.ui.input.PlatformBackHandler
import dev.logros.ui.input.onPadAction
import dev.logros.ui.nav.Section
import dev.logros.ui.shell.sectionLabel
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape
import dev.logros.ui.theme.TileShape
import dev.logros.ui.theme.paletteFor
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlinx.coroutines.delay

val GAME_LIST_HINTS: List<Hint> = listOf(
    Hint(HintAction.CONFIRM, "Abrir"),
    Hint(HintAction.TABS, "Plataforma"),
    Hint(HintAction.SORT, "Ordenar"),
    Hint(HintAction.SYNC, "Sincronizar"),
)

/** Pistas de Juegos: «Plataforma» (L1/R1) solo si hay más de una pastilla de plataforma entre las que elegir. */
fun gameListHints(platformChips: Int): List<Hint> =
    if (platformChips > 1) GAME_LIST_HINTS else GAME_LIST_HINTS.filter { it.action != HintAction.TABS }

const val GAMES_TITLE = "Juegos"
const val EMPTY_LIBRARY_TEXT = "Aún no hay juegos. Vincula una cuenta en Ajustes."
const val NO_MATCH_TEXT = "Ningún juego coincide con este filtro."

/** Texto «<n> juegos» de la cabecera. */
const val GAMES_COUNT_TAG = "games-count"

/** Portada de un juego en la cuadrícula. */
fun gameRowTag(key: GameKey): String = "game-row-${key.platform.name}-${key.externalId}"

/** Pastilla de plataforma ([p] null: «Todas»). */
fun gamesChipTag(p: Platform?): String = "games-chip-${p?.name ?: "ALL"}"

/** «1 juego», «3 juegos», «1.204 juegos». */
fun gamesCountText(n: Int): String = if (n == 1) "1 juego" else "${formatThousands(n)} juegos"

private fun platformChipText(p: Platform?): String = when (p) {
    null -> "Todas"
    Platform.PSN -> "PS"
    Platform.STEAM -> "Steam"
    Platform.RETROACHIEVEMENTS -> "RA"
    Platform.XBOX -> "Xbox"
}

private fun filterChipText(f: GameFilter): String = when (f) {
    GameFilter.ALL -> "Todos"
    GameFilter.IN_PROGRESS -> "En progreso"
    GameFilter.COMPLETED -> "Completados"
    GameFilter.NOT_STARTED -> "Sin empezar"
}

private fun gameSortLabel(s: GameSort): String = when (s) {
    GameSort.RECENT -> "Reciente"
    GameSort.PERCENT -> "% completado"
    GameSort.ALPHA -> "Alfabético"
    GameSort.GLOBAL_PENDING -> "% global pendiente"
}

private fun cardKey(key: GameKey): String = "${key.platform.name}:${key.externalId}"

/** Margen del contenido: el halo del foco (8 dp) y lo que crece lo enfocado caben sin recortarse (como en el Inicio). */
private val EdgeRoom = 14.dp

/** Lo que se trae a la vista alrededor de lo enfocado: su halo crecido. */
private val HaloRoom = 16.dp

/** Ancho mínimo de una portada: la cuadrícula es `GridCells.Adaptive(CoverMinWidth)`. */
private val CoverMinWidth = 150.dp

/** Alto del pie de una portada (título, barra y «<plataforma> · <p>%»), para saber si cabe entera en la vista. */
private val CoverFooterHeight = 112.dp

private val ColumnGap = 16.dp
private val RowGap = 18.dp
private val HeaderGap = 12.dp
/** Espacio entre el filtro de plataformas y el de estado. */
private val GroupGap = 12.dp

/** Columnas de la cuadrícula, cómo pedirlas a `LazyVerticalGrid` y el alto (px) de una portada. */
private class CoverGrid(val columns: Int, val cells: GridCells, val cardHeight: Int)

/**
 * Cuadrícula para [available] px de ancho (sin márgenes) y [viewport] px de alto: `GridCells.Adaptive(150.dp)`; si en esa
 * altura una portada (2:3 más su pie) no cabe entera con su halo, más columnas, más estrechas, hasta que quepa (la Thor y
 * las ventanas bajas).
 */
private fun Density.coverGrid(available: Int, viewport: Int, footerHeight: Dp): CoverGrid {
    val gap = ColumnGap.roundToPx()
    val footer = footerHeight.roundToPx()
    // Lo mismo que calcula GridCells.Adaptive.
    val adaptive = max((available + gap) / (CoverMinWidth.roundToPx() + gap), 1)
    val maxWidth = ((viewport - 2 * HaloRoom.roundToPx() - footer) / 1.5f).toInt().coerceAtLeast(1)
    val fitting = ceil((available + gap).toFloat() / (maxWidth + gap)).toInt()
    val columns = max(adaptive, fitting)
    val cellWidth = (available - gap * (columns - 1)) / columns
    val cells = if (columns > adaptive) GridCells.Fixed(columns) else GridCells.Adaptive(CoverMinWidth)
    return CoverGrid(columns, cells, (cellWidth * 1.5f).toInt() + footer)
}

/**
 * Juegos: la cabecera con buscador y orden, los filtros de plataforma y estado y la cuadrícula de portadas. Todo se
 * desplaza junto, como en el Inicio: en pantallas bajas la cuadrícula aprovecha toda la altura.
 *
 * Mando: L1/R1 cambian de plataforma (sin dar la vuelta) y X el orden; con el foco en la cuadrícula, el foco pasa a la
 * primera portada de la lista nueva (o, sin portadas, a la pastilla de la plataforma elegida). El D-pad sube de la
 * cuadrícula a las pastillas.
 *
 * Foco inicial: la portada de [focusKey] (o la primera); sin portadas, la pastilla de la plataforma elegida. Se decide
 * una vez, con la primera lista no vacía. [onFocused] avisa de cada portada enfocada. Si la portada enfocada desaparece
 * (una sincronización), el foco va a la primera.
 */
@Composable
fun GameListScreen(
    vm: GameListViewModel,
    linked: List<Platform>,
    focusKey: GameKey?,
    onOpen: (GameKey) -> Unit,
    onFocused: (GameKey) -> Unit = {},
) {
    val listing by vm.listing.collectAsState()
    val query by vm.query.collectAsState()
    // Leídos aquí y no solo dentro de BoxWithConstraints (una subcomposición), como en el Inicio.
    val shown = listing
    val rows = shown?.rows.orEmpty()
    val showcase = query.hallOfFame
    val entrance = if (showcase) {
        val progress = remember { Animatable(0f) }
        LaunchedEffect(rows.isNotEmpty()) {
            if (rows.isNotEmpty() && progress.value < 1f) {
                progress.animateTo(1f, tween(durationMillis = SWING_MS, easing = LinearEasing))
            }
        }
        progress
    } else null
    val chips = remember(linked) { linkedPlatformChips(linked) }
    val restorer = rememberFocusRestorer()
    val cardRequesters = remember { mutableMapOf<GameKey, FocusRequester>() }
    val chipRequesters = remember { mutableMapOf<Platform?, FocusRequester>() }
    val state = remember { ScreenFocus() }
    val metrics = remember { GridMetrics() }
    val searchField = remember { FocusRequester() }
    val searchButton = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var showSearch by remember { mutableStateOf(query.search.isNotEmpty()) }

    LaunchedEffect(showSearch) {
        if (state.searchFocusPending) {
            withFrameNanos { }
            restorer.request(if (showSearch) searchField else searchButton)
            state.searchFocusPending = false
        }
    }

    fun cardRequester(k: GameKey) = cardRequesters.getOrPut(k) { FocusRequester() }
    fun chipRequester(p: Platform?) = chipRequesters.getOrPut(p) { FocusRequester() }

    // La plataforma elegida se ha desvinculado: vuelve a Todas.
    LaunchedEffect(chips, query.platform) {
        if (query.platform !in chips) vm.setPlatform(null)
    }

    // Se decide una sola vez, con la primera lista no vacía: la cuadrícula nace ya posicionada en la portada a enfocar
    // (sin scrollToItem, que depende de un diseño previo) y esa portada pide el foco al componerse.
    val initial = remember { InitialFocus() }

    // Cambia plataforma, filtro u orden. Con el foco en una portada, el foco irá a la primera de la lista nueva.
    fun changeQuery(change: () -> Unit) {
        val fromCard = state.inScreen && state.onCard
        val before = vm.query.value
        change()
        state.untouched = false
        if (vm.query.value != before) state.refocusFor = if (fromCard) vm.query.value else null
    }

    fun closeSearch() {
        state.searchFocusPending = true
        state.onCard = false
        showSearch = false
        changeQuery { vm.setSearch("") }
        keyboard?.hide()
    }

    fun stepPlatform(by: Int) {
        // De lo pedido al ViewModel, no del estado compuesto: con L1/R1 en autorrepetición puede ir atrasado.
        val i = chips.indexOf(vm.query.value.platform) + by
        // (No getOrNull: la primera pastilla, Todas, es null.)
        if (i !in chips.indices) return
        changeQuery { vm.setPlatform(chips[i]) }
    }

    fun chipFocused(platform: Platform?, isPlatform: Boolean) {
        state.onCard = false
        if (!isPlatform || platform != state.autoChip) state.untouched = false
    }

    suspend fun retry(request: () -> Boolean): Boolean {
        repeat(40) {
            if (request()) return true
            delay(50)
        }
        return false
    }

    // Sin portadas al entrar (biblioteca vacía o un filtro sin resultados): a la pastilla de la plataforma elegida. Si
    // luego llegan portadas (primera sincronización) y nadie ha movido el foco, pasa una vez a la primera.
    LaunchedEffect(shown != null && rows.isEmpty()) {
        if (shown == null || rows.isNotEmpty() || initial.state != null) return@LaunchedEffect
        val platform = vm.query.value.platform
        var requested = false
        retry { state.inScreen || restorer.request(chipRequester(platform)).also { requested = it } }
        if (requested && state.autoChip === UNSET) {
            state.autoChip = platform
            state.untouched = true
        }
    }

    // Primera portada de [list] (llevando la cuadrícula al principio) o, sin portadas, la pastilla de la plataforma.
    suspend fun focusFirst(list: List<GameRowUi>, grid: LazyGridState) {
        if (list.isEmpty()) {
            retry { restorer.request(chipRequester(vm.query.value.platform)) }
        } else {
            grid.scrollToItem(0)
            retry { restorer.request(cardRequester(list.first().key)) }
        }
    }

    PlatformBackHandler(showSearch, ::closeSearch)
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onPadAction { a ->
                when (a) {
                    PadAction.PREV_TAB -> stepPlatform(-1)
                    PadAction.NEXT_TAB -> stepPlatform(1)
                    PadAction.SORT -> changeQuery { vm.cycleSort() }
                    PadAction.BACK -> if (showSearch) closeSearch() else return@onPadAction false
                    else -> return@onPadAction false
                }
                true
            }
            .onFocusChanged { state.inScreen = it.hasFocus }
            .then(restorer.rootModifier),
    ) {
        val density = LocalDensity.current
        val footerHeight = if (showcase) SHOWCASE_EXTRA_HEIGHT else CoverFooterHeight
        val shape = with(density) {
            coverGrid(constraints.maxWidth - 2 * EdgeRoom.roundToPx(), constraints.maxHeight, footerHeight)
        }
        val columns = shape.columns
        val stackHeader = query.hallOfFame || maxWidth < 420.dp

        if (initial.state == null && rows.isNotEmpty()) {
            val index = rows.indexOfFirst { it.key == focusKey }.coerceAtLeast(0)
            // En la primera fila, la cuadrícula empieza arriba del todo (con la cabecera y las pastillas a la vista).
            initial.state = LazyGridState(firstVisibleItemIndex = if (index < columns) 0 else TOP_ITEMS + index)
            // Con el foco ya en las pastillas, movido por alguien, no se le quita.
            initial.pending = if (!state.inScreen || state.untouched) rows[index].key else null
        }
        val grid = initial.state ?: initial.empty

        LaunchedEffect(shown) {
            val l = shown ?: return@LaunchedEffect
            val target = state.refocusFor
            if (target != null) {
                // Hasta que llegan las filas de lo pedido, nada (una lista intermedia puede no tener la portada enfocada).
                if (l.query != target) return@LaunchedEffect
                state.refocusFor = null
                focusFirst(l.rows, grid)
                return@LaunchedEffect
            }
            if (initial.state == null || initial.pending != null) return@LaunchedEffect
            // Restauración: si nada tiene el foco (la portada enfocada desapareció, o la pastilla de una plataforma
            // desvinculada), a la primera portada o a la pastilla de la plataforma. Nunca se roba el foco.
            restorer.restore(
                ids = listOf(FIRST_ID),
                focus = {
                    val first = l.rows.firstOrNull()
                    if (first != null && state.onCard) {
                        restorer.request(cardRequester(first.key)).also { ok -> if (!ok) grid.requestScrollToItem(0) }
                    } else {
                        restorer.request(chipRequester(vm.query.value.platform))
                    }
                },
                abort = { state.refocusFor != null },
            )
        }

        val viewportDp = with(density) { constraints.maxHeight.toDp() }
        // La primera fila trae a la vista también la cabecera y las pastillas, si caben con la portada entera.
        val firstRowTop = with(density) {
            val above = (metrics.top + RowGap.roundToPx() + EdgeRoom.roundToPx()).toDp()
            val fits = viewportDp - shape.cardHeight.toDp() - HaloRoom
            minOf(above, fits).coerceAtLeast(HaloRoom)
        }
        val chipsTop = with(density) { (metrics.header + HeaderGap.roundToPx() + EdgeRoom.roundToPx()).toDp() }

        LazyVerticalGrid(
            columns = shape.cells,
            modifier = Modifier.fillMaxSize(),
            state = grid,
            contentPadding = PaddingValues(EdgeRoom),
            horizontalArrangement = Arrangement.spacedBy(ColumnGap),
            verticalArrangement = Arrangement.spacedBy(RowGap),
        ) {
            item(key = TOP_KEY, span = { GridItemSpan(maxLineSpan) }, contentType = TOP_KEY) {
                Column(Modifier.fillMaxWidth().onSizeChanged { metrics.top = it.height }) {
                    Column(Modifier.fillMaxWidth().onSizeChanged { metrics.header = it.height }) {
                        val title = if (showcase) sectionLabel(Section.HALL_OF_FAME) else GAMES_TITLE
                        if (stackHeader) Header(title, shown?.rows?.size)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (!stackHeader) Header(title, shown?.rows?.size, Modifier.weight(1f))
                            SortMenu(vm.sortOptions, query.sort, ::gameSortLabel, { sort ->
                                changeQuery { vm.setSort(sort) }
                            }) { open ->
                                FilterPill(
                                    text = "Orden: ${gameSortLabel(query.sort)}",
                                    selected = null,
                                    top = EdgeRoom,
                                    onFocused = { chipFocused(null, isPlatform = false) },
                                    onClick = open,
                                    leading = {
                                        Icon(
                                            LogrosIcons.Sort,
                                            contentDescription = null,
                                            tint = Logros.palette.accentLine,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    },
                                )
                            }
                            IconButton(
                                modifier = Modifier.focusRequester(searchButton).onFocusChanged {
                                    if (it.isFocused) chipFocused(null, isPlatform = false)
                                },
                                onClick = {
                                    if (showSearch) closeSearch() else {
                                        chipFocused(null, isPlatform = false)
                                        state.searchFocusPending = true
                                        showSearch = true
                                    }
                                },
                            ) {
                                Icon(if (showSearch) Icons.Filled.Close else Icons.Filled.Search,
                                    if (showSearch) "Cerrar búsqueda" else "Buscar juegos")
                            }
                        }
                        if (showSearch) {
                            OutlinedTextField(
                                value = query.search,
                                onValueChange = { term -> changeQuery { vm.setSearch(term) } },
                                modifier = Modifier.fillMaxWidth().focusRequester(searchField).onFocusChanged {
                                    if (it.isFocused) chipFocused(null, isPlatform = false)
                                }.testTag("games-search"),
                                label = { Text("Buscar por título") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                            )
                        }
                    }
                    Spacer(Modifier.height(HeaderGap))
                    Row(
                        modifier = Modifier.fillMaxWidth().widenBy(EdgeRoom).horizontalScroll(rememberScrollState())
                            .padding(horizontal = EdgeRoom),
                        horizontalArrangement = Arrangement.spacedBy(GroupGap),
                    ) {
                        GameFilterGroup("Plataforma") {
                            chips.forEach { p ->
                                FilterPill(
                                    text = platformChipText(p),
                                    selected = query.platform == p,
                                    top = chipsTop,
                                    onFocused = { chipFocused(p, isPlatform = true) },
                                    onClick = { changeQuery { vm.setPlatform(p) } },
                                    modifier = Modifier.testTag(gamesChipTag(p)).focusRequester(chipRequester(p)),
                                )
                            }
                        }
                        if (!query.hallOfFame) GameFilterGroup("Estado") {
                            GameFilter.entries.forEach { f ->
                                FilterPill(
                                    text = filterChipText(f),
                                    selected = query.filter == f,
                                    top = chipsTop,
                                    onFocused = { chipFocused(null, isPlatform = false) },
                                    onClick = { changeQuery { vm.setFilter(f) } },
                                )
                            }
                        }
                    }
                }
            }
            if (shown == null) {
                item(key = "loading", span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(26.dp).semantics { contentDescription = "Cargando juegos" },
                            color = Logros.palette.accentLine, strokeWidth = 3.dp)
                    }
                }
            } else if (rows.isEmpty()) {
                item(key = EMPTY_KEY, span = { GridItemSpan(maxLineSpan) }, contentType = EMPTY_KEY) {
                    val searching = query.search.isNotBlank()
                    val unfiltered = !searching && query.platform == null && query.filter == GameFilter.ALL
                    val libraryEmpty = unfiltered && !query.usesGlobalProgress
                    val message = when {
                        searching -> "Ningún juego coincide con tu búsqueda."
                        query.hallOfFame && unfiltered -> "Aún no hay juegos con todos sus logros desbloqueados."
                        query.sort == GameSort.GLOBAL_PENDING -> "No hay juegos pendientes con estos filtros."
                        libraryEmpty -> EMPTY_LIBRARY_TEXT
                        else -> NO_MATCH_TEXT
                    }
                    EmptyCard(message, libraryEmpty)
                }
            }
            itemsIndexed(rows, key = { _, row -> cardKey(row.key) }, contentType = { _, _ -> CARD_TYPE }) { index, row ->
                val requester = cardRequester(row.key)
                val reveal = if (entrance != null && index < columns * 2) Modifier.graphicsLayer {
                    // Las obras se cuelgan una tras otra: bajan y se balancean sobre su clavo hasta quedarse quietas.
                    val start = (index % columns) * 0.06f + (index / columns) * 0.12f
                    val t = ((entrance.value - start) / (1f - start)).coerceIn(0f, 1f)
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    rotationZ = swingAngle(t)
                    alpha = (t * 3f).coerceAtMost(1f)
                    translationY = -(1f - t) * (1f - t) * (1f - t) * 18.dp.toPx()
                } else Modifier
                val cardModifier = Modifier
                        .testTag(gameRowTag(row.key))
                        .focusRequester(requester)
                        .onFocusChanged {
                            if (it.isFocused) {
                                state.onCard = true
                                onFocused(row.key)
                            }
                        }
                        .bringIntoViewWithHalo(top = if (index < columns) firstRowTop else HaloRoom, bottom = HaloRoom)
                        .then(reveal)
                if (showcase) {
                    ShowcaseCard(row, onClick = { onOpen(row.key) }, modifier = cardModifier)
                } else {
                    LibraryGameCard(row = row, onClick = { onOpen(row.key) }, modifier = cardModifier) { row.rank?.let { RankBadge(it) } }
                }
                if (initial.pending == row.key) {
                    // La portada ya está compuesta y enlazada a su FocusRequester: se pide el foco una sola vez.
                    LaunchedEffect(row.key) {
                        retry { restorer.request(requester) }
                        // Con o sin éxito, no se reintenta después (al volver a componerse robaría el foco).
                        initial.pending = null
                    }
                }
            }
        }
    }
}

private const val TOP_KEY = "top"

/** Lo que dura la entrada de la Vitrina: el balanceo de la última obra que se cuelga. */
private const val SWING_MS = 1400

/** Ángulo (grados) de una obra recién colgada en el instante [t] (0..1): un vaivén que se amortigua hasta 0. */
internal fun swingAngle(t: Float): Float = -7f * (1f - t) * cos(2.5f * PI.toFloat() * t)
private const val EMPTY_KEY = "empty"
private const val CARD_TYPE = "card"
private const val FIRST_ID = "first"

/** Elementos de la cuadrícula antes de la primera portada (cabecera y pastillas). */
private const val TOP_ITEMS = 1

/** Estado de foco inicial, decidido una vez; no es estado observable a propósito (se lee al componer cada portada). */
private class InitialFocus {
    var state: LazyGridState? = null
    val empty = LazyGridState()
    var pending: GameKey? = null
}

/** Marca de [ScreenFocus.autoChip] mientras la pantalla no ha enfocado sola ninguna pastilla. */
private object UNSET

/**
 * Dónde está el foco de la pantalla; la consulta cuya lista, al llegar, lleva el foco a la primera portada; y la pastilla
 * que enfocó la pantalla sola (sin portadas al entrar), con [untouched] mientras nadie mueve el foco ni cambia la consulta.
 */
private class ScreenFocus {
    var inScreen = false
    var onCard = false
    var refocusFor: GameListQuery? = null
    var autoChip: Any? = UNSET
    var searchFocusPending = false
    var untouched = false
}

/** Altos medidos (px): el bloque de arriba (cabecera y pastillas) y la cabecera sola. */
private class GridMetrics {
    var top by mutableIntStateOf(0)
    var header by mutableIntStateOf(0)
}

@Composable
private fun Header(title: String, count: Int?, modifier: Modifier = Modifier) {
    val p = Logros.palette
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Text(
            title,
            style = Logros.type.display.copy(lineHeight = 36.sp),
            color = p.text,
            maxLines = 1,
            modifier = Modifier.alignByBaseline(),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            // Mientras se lee la lista, sin número (no «0 juegos» un instante).
            count?.let(::gamesCountText).orEmpty(),
            style = Logros.type.body,
            color = p.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.alignByBaseline().testTag(GAMES_COUNT_TAG),
        )
    }
}

/**
 * Pastilla de filtro: [selected] true va en el acento, false en vidrio; null (el orden) no es una opción a elegir. El foco
 * trae a la vista también lo de encima ([top]: la cabecera).
 */
@Composable
private fun FilterPill(
    text: String,
    selected: Boolean?,
    top: Dp,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
) {
    val focus = modifier
        .onFocusChanged { if (it.isFocused) onFocused() }
        .bringIntoViewWithHalo(horizontal = EdgeRoom, top = top, bottom = HaloRoom)
        .focusGlow(PillShape, grow = false)
    if (selected == null) {
        AssistChip(onClick, label = { Text(text) }, modifier = focus, leadingIcon = leading)
    } else {
        val p = Logros.palette
        Box(
            focus.defaultMinSize(minWidth = 40.dp, minHeight = 36.dp).clip(PillShape)
                .background(if (selected) p.accentSoft else p.surface)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = Logros.type.label, color = if (selected) p.accentLine else p.textMuted, maxLines = 1)
        }
    }
}

@Composable
private fun GameFilterGroup(label: String, content: @Composable () -> Unit) {
    Row(
        Modifier.glass(TileShape).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.padding(start = 8.dp, end = 6.dp), style = Logros.type.label, color = Logros.palette.textMuted)
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(2.dp)) { content() }
    }
}

/**
 * Rango S–F en un círculo pequeño sobre la portada. Va siempre en la paleta oscura (sobre el arte, como el destacado):
 * casi opaco para leerse sobre cualquier portada; el S en oro.
 */
@Composable
private fun RankBadge(rank: Rank) {
    val accent = Logros.palette.accent
    val stage = remember(accent) { paletteFor(dark = true, accent = accent) }
    val ink = if (rank == Rank.S) stage.gold else stage.text
    Box(
        Modifier
            .size(26.dp)
            .background(stage.surfaceRaised.copy(alpha = 0.92f), CircleShape)
            .border(1.dp, if (rank == Rank.S) stage.gold.copy(alpha = 0.7f) else stage.border, CircleShape)
            .clearAndSetSemantics { contentDescription = "Rango ${rank.name}" },
        contentAlignment = Alignment.Center,
    ) {
        Text(rank.name, style = Logros.type.label.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold), color = ink)
    }
}

/** Sin portadas: un vidrio centrado con el aviso (biblioteca vacía o filtro sin resultados). */
@Composable
private fun EmptyCard(text: String, libraryEmpty: Boolean) {
    val p = Logros.palette
    Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().glass().padding(horizontal = 28.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.size(56.dp).background(p.accentSoft, CircleShape), contentAlignment = Alignment.Center) {
                Icon(
                    if (libraryEmpty) LogrosIcons.Games else LogrosIcons.NoMatch,
                    contentDescription = null,
                    tint = p.accentLine,
                    modifier = Modifier.size(28.dp),
                )
            }
            Text(text, style = Logros.type.body, color = p.text, textAlign = TextAlign.Center)
        }
    }
}
