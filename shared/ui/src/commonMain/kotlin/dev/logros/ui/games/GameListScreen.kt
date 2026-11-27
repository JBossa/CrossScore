package dev.logros.ui.games

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.ui.components.Cover
import dev.logros.ui.components.PlatformBadge
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.components.TierCounts
import dev.logros.ui.components.focusHalo
import dev.logros.ui.input.Hint
import dev.logros.ui.input.HintAction
import dev.logros.ui.input.PadAction
import dev.logros.ui.input.onPadAction
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.LogrosColors

val GAME_LIST_HINTS: List<Hint> = listOf(
    Hint(HintAction.CONFIRM, "Abrir"),
    Hint(HintAction.SORT, "Ordenar"),
    Hint(HintAction.SYNC, "Sincronizar"),
)

const val EMPTY_LIBRARY_TEXT = "Aún no hay juegos. Vincula una cuenta en Cuentas."
const val NO_MATCH_TEXT = "Ningún juego coincide con este filtro."

fun gameRowTag(key: GameKey): String = "game-row-${key.platform.name}-${key.externalId}"

private val ChipOnText = Color(0xFF111111)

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

private fun sortChipText(s: GameSort): String = "Orden: " + when (s) {
    GameSort.RECENT -> "Reciente"
    GameSort.PERCENT -> "% completado"
    GameSort.ALPHA -> "A–Z"
} + " ▾"

private val PLATFORM_OPTIONS: List<Platform?> =
    listOf(null, Platform.PSN, Platform.STEAM, Platform.RETROACHIEVEMENTS, Platform.XBOX)

/** Lista de juegos. El foco inicial va a la fila de [focusKey] (o a la primera); [onFocused] avisa de cada fila enfocada. */
@Composable
fun GameListScreen(
    vm: GameListViewModel,
    focusKey: GameKey?,
    onOpen: (GameKey) -> Unit,
    onFocused: (GameKey) -> Unit = {},
) {
    val rows by vm.rows.collectAsState()
    val query by vm.query.collectAsState()
    val firstChip = remember { FocusRequester() }
    val rowRequesters = remember { mutableMapOf<GameKey, FocusRequester>() }
    var chipsFocused by remember { mutableStateOf(false) }
    // Se decide una sola vez, con la primera lista no vacía: la lista nace ya posicionada en la fila a enfocar
    // (sin scrollToItem, que depende de un diseño previo) y esa fila pide el foco al componerse.
    val initial = remember { InitialFocus() }
    if (initial.listState == null && rows.isNotEmpty()) {
        val index = rows.indexOfFirst { it.key == focusKey }.coerceAtLeast(0)
        initial.listState = LazyListState(firstVisibleItemIndex = index)
        initial.pending = rows[index].key
    }
    val listState = initial.listState ?: LazyListState()

    // Foco inicial en la fila de focusKey (o la primera); sin filas, en el primer chip.
    LaunchedEffect(rows.isEmpty()) {
        if (rows.isEmpty()) {
            if (!chipsFocused) runCatching { firstChip.requestFocus() }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .onPadAction { a ->
                if (a == PadAction.SORT) {
                    vm.cycleSort()
                    true
                } else {
                    false
                }
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        // Plataformas y filtros se desplazan en horizontal cuando no caben (Thor a densidad alta: ~576 dp); el chip
        // enfocado se trae a la vista solo (clickable lo hace al recibir el foco). El orden queda fijo a la derecha.
        Row(
            Modifier.fillMaxWidth().onFocusChanged { chipsFocused = it.hasFocus },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()).padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PLATFORM_OPTIONS.forEachIndexed { i, p ->
                    Chip(
                        text = platformChipText(p),
                        selected = query.platform == p,
                        onClick = { vm.setPlatform(p) },
                        modifier = if (i == 0) Modifier.focusRequester(firstChip) else Modifier,
                    )
                }
                Box(Modifier.width(10.dp))
                GameFilter.entries.forEach { f ->
                    Chip(filterChipText(f), query.filter == f, { vm.setFilter(f) })
                }
            }
            Box(Modifier.width(10.dp))
            Chip(sortChipText(query.sort), selected = false, onClick = { vm.cycleSort() })
        }
        Box(Modifier.size(10.dp))
        if (rows.isEmpty()) {
            val libraryEmpty = query.platform == null && query.filter == GameFilter.ALL
            Text(
                if (libraryEmpty) EMPTY_LIBRARY_TEXT else NO_MATCH_TEXT,
                color = LogrosColors.TextMuted,
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 24.dp),
            )
        } else {
            LazyColumn(Modifier.fillMaxSize().testTag("gameList"), state = listState) {
                items(rows, key = { "${it.key.platform.name}:${it.key.externalId}" }) { row ->
                    val requester = rowRequesters.getOrPut(row.key) { FocusRequester() }
                    GameRow(row, requester, onClick = { onOpen(row.key) }, onFocused = { onFocused(row.key) })
                    if (initial.pending == row.key) {
                        // La fila ya está compuesta y enlazada a su FocusRequester: se pide el foco una sola vez.
                        LaunchedEffect(row.key) {
                            repeat(40) {
                                if (runCatching { requester.requestFocus() }.getOrDefault(false)) {
                                    initial.pending = null
                                    return@LaunchedEffect
                                }
                                delay(50)
                            }
                            // Sin éxito tampoco se reintenta después (al volver a componerse la fila robaría el foco).
                            initial.pending = null
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier
            .focusHalo(shape)
            .background(if (selected) LogrosColors.Text else LogrosColors.Card, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp),
    ) {
        Text(
            text,
            color = if (selected) ChipOnText else LogrosColors.TextMuted,
            fontSize = 11.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun GameRow(row: GameRowUi, requester: FocusRequester, onClick: () -> Unit, onFocused: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 7.dp)
            .testTag(gameRowTag(row.key))
            .focusRequester(requester)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .focusHalo(shape)
            .background(LogrosColors.Card, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(row.coverUrl, null, Modifier.size(width = 64.dp, height = 40.dp))
        PlatformBadge(row.platform, size = 26.dp)
        Column(Modifier.weight(1f)) {
            Text(
                row.title, color = LogrosColors.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            row.subPlatform?.let { Text(it, color = LogrosColors.TextMuted, fontSize = 10.sp, maxLines = 1) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { ProgressBar(((row.percent ?: 0.0) / 100.0).toFloat()) }
                Text(row.progressText, color = LogrosColors.TextMuted, fontSize = 10.sp)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            if (row.platform == Platform.PSN) {
                TierCounts(
                    row.earnedByTier[Tier.PLATINUM], row.earnedByTier[Tier.GOLD],
                    row.earnedByTier[Tier.SILVER], row.earnedByTier[Tier.BRONZE],
                )
            }
            row.pointsText?.let { Text(it, color = LogrosColors.TextMuted, fontSize = 11.sp) }
            row.completionText?.let { Text(it, color = Logros.palette.accentLine, fontSize = 10.sp) }
            row.dlcText?.let { Text(it, color = LogrosColors.TextMuted, fontSize = 10.sp) }
        }
        row.rank?.let {
            Text(it.name, color = LogrosColors.Text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}

/** Estado de foco inicial, decidido una vez; no es estado observable a propósito (se lee al componer cada fila). */
private class InitialFocus {
    var listState: LazyListState? = null
    var pending: GameKey? = null
}
