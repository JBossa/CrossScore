package dev.logros.ui.games.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import dev.logros.ui.design.BottomSheet
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.DetailUi
import dev.logros.ui.games.catalog.CatalogGame
import dev.logros.ui.games.catalog.catalogAttempt
import dev.logros.ui.games.catalog.isHttpsImage
import dev.logros.ui.input.PadAction
import dev.logros.ui.input.onPadAction
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.TileShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun CatalogMatchSheet(
    title: String,
    search: suspend (String) -> List<CatalogGame>,
    save: suspend (CatalogGame) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember(title) { mutableStateOf(title) }
    var results by remember { mutableStateOf<List<CatalogGame>>(emptyList()) }
    var status by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var completedQuery by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(query) {
        results = emptyList()
        status = null
        if (query.isBlank()) return@LaunchedEffect
        status = "Buscando en IGDB…"
        delay(350)
        catalogAttempt { search(query) }.onSuccess { games ->
            results = games
            completedQuery = query
            status = "Ningún juego coincide con tu búsqueda.".takeIf { games.isEmpty() }
        }.onFailure {
            status = "No se pudieron consultar los datos de IGDB."
        }
    }
    BottomSheet(visible = true, onDismiss = onDismiss, title = "Vincular con IGDB") {
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), enabled = !saving,
            label = { Text("Título del juego") }, singleLine = true)
        status?.let { Text(it, style = Logros.type.body, color = Logros.palette.textMuted) }
        if (completedQuery == query) for (game in results) {
            Row(
                Modifier.fillMaxWidth().focusGlow(TileShape, grow = false).clip(TileShape)
                    .clickable(enabled = !saving, role = Role.Button) {
                        saving = true
                        scope.launch {
                            catalogAttempt { save(game) }.onSuccess { onDismiss() }.onFailure {
                                status = "No se pudo guardar la coincidencia de IGDB."
                                saving = false
                            }
                        }
                    }.padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GameArtwork(listOfNotNull(game.metadata.coverUrl?.let { ArtworkSource(it) }),
                    Modifier.width(36.dp).aspectRatio(2f / 3f).clip(TileShape).background(Logros.palette.track))
                Column {
                    Text(game.title, style = Logros.type.body, color = Logros.palette.text)
                    val details = listOfNotNull(
                        game.metadata.releaseDate?.substringBefore('-'),
                        game.platforms.joinToString(", ").takeIf(String::isNotEmpty),
                    ).joinToString(" · ")
                    if (details.isNotEmpty()) Text(details, style = Logros.type.label, color = Logros.palette.textMuted,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun BannerSheet(detail: DetailUi, save: suspend (String?) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf(detail.bannerOverride) }
    var custom by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val available = listOfNotNull(
        detail.bannerOverride?.let { "Banner personalizado" to it },
        detail.header.heroUrl?.let { "SteamGridDB" to it },
        detail.catalog.nativeHeroUrl?.let { "Plataforma" to it },
        detail.catalog.igdbHeroUrl?.let { "IGDB" to it },
    ).plus(detail.catalog.screenshots.mapIndexed { i, url -> "Captura ${i + 1}" to url }).distinctBy { it.second }
    val url = custom.trim().ifEmpty { chosen.orEmpty() }
    val valid = isHttpsImage(url)
    fun applyBanner(value: String?) {
        saving = true
        error = false
        scope.launch {
            catalogAttempt { save(value) }.onSuccess { onDismiss() }.onFailure {
                saving = false
                error = true
            }
        }
    }
    BottomSheet(visible = true, onDismiss = onDismiss, title = "Cambiar banner") {
        if (available.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(available, key = { it.second }) { (label, imageUrl) ->
                    Column(Modifier.focusGlow(TileShape, grow = false).clip(TileShape)
                        .background(if (chosen == imageUrl && custom.isBlank()) Logros.palette.accentSoft else Logros.palette.track)
                        .clickable(enabled = !saving, role = Role.Button) {
                            custom = ""
                            chosen = imageUrl
                        }.padding(4.dp)) {
                        GameArtwork(listOf(ArtworkSource(imageUrl)), Modifier.width(108.dp).aspectRatio(16f / 9f))
                        Text(label, style = Logros.type.label, color = Logros.palette.text)
                    }
                }
            }
        }
        OutlinedTextField(custom, { custom = it }, Modifier.fillMaxWidth(), enabled = !saving,
            label = { Text("URL de una imagen") }, placeholder = { Text("https://…") },
            singleLine = true, isError = custom.isNotBlank() && !valid,
            supportingText = if (custom.isNotBlank() && !valid) ({ Text("Ingresa una URL HTTPS válida.") }) else null)
        if (error) Text("No se pudo guardar el banner.", style = Logros.type.body, color = Logros.palette.textMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(enabled = valid && !saving, onClick = { applyBanner(url) }) { Text("Usar banner") }
            if (detail.bannerOverride != null) {
                TextButton(enabled = !saving, onClick = { applyBanner(null) }) { Text("Restablecer banner") }
            }
        }
    }
}

@Composable
internal fun ScreenshotViewer(images: List<String>, initial: Int, onDismiss: () -> Unit) {
    if (images.isEmpty()) return
    val pager = rememberPagerState(initialPage = initial.coerceIn(images.indices)) { images.size }
    val scope = rememberCoroutineScope()
    val close = remember { FocusRequester() }
    fun move(by: Int) {
        val target = pager.currentPage + by
        if (target in images.indices) scope.launch { pager.animateScrollToPage(target) }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        LaunchedEffect(Unit) { close.requestFocus() }
        Column(Modifier.fillMaxSize().background(Logros.palette.background).padding(12.dp).onPadAction { action ->
            when (action) {
                PadAction.BACK -> onDismiss()
                PadAction.PREV_TAB -> move(-1)
                PadAction.NEXT_TAB -> move(1)
                else -> return@onPadAction false
            }
            true
        }) {
            HorizontalPager(pager, Modifier.weight(1f)) { index ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    var failed by remember(images[index]) { mutableStateOf(false) }
                    AsyncImage(images[index], "Captura ${index + 1}", Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit, onError = { failed = true })
                    if (failed) Text("No se pudo cargar la captura.", color = Logros.palette.text)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { move(-1) }, enabled = pager.currentPage > 0) { Text("Anterior") }
                Text("${pager.currentPage + 1} de ${images.size}", color = Logros.palette.text)
                TextButton(onClick = { move(1) }, enabled = pager.currentPage < images.lastIndex) { Text("Siguiente") }
                TextButton(onClick = onDismiss, modifier = Modifier.focusRequester(close)) { Text("Cerrar") }
            }
        }
    }
}
