package dev.logros.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.ui.components.Cover
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PlatformBadge
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.components.ProgressRing
import dev.logros.ui.components.focusHalo
import dev.logros.ui.input.Hint
import dev.logros.ui.input.HintAction
import dev.logros.ui.input.onPadAction
import dev.logros.ui.media.AnimatedBackground
import dev.logros.ui.media.VideoCache
import dev.logros.ui.theme.LogrosColors
import kotlinx.coroutines.delay
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import dev.logros.ui.components.FocusMemory
import dev.logros.ui.components.rememberFocusRestorer
import kotlinx.coroutines.launch

val HOME_HINTS: List<Hint> = listOf(
    Hint(HintAction.CONFIRM, "Abrir"),
    Hint(HintAction.SYNC, "Sincronizar"),
)

const val NO_ACCOUNTS_TEXT = "Vincula una cuenta en Cuentas para empezar."

fun homeProfileTag(p: Platform): String = "home-profile-${p.name}"
fun homeAlertTag(p: Platform): String = "home-alert-${p.name}"
fun homeRecentTag(key: GameKey): String = "home-recent-${key.platform.name}-${key.externalId}"

private fun profileId(p: Platform) = "profile:${p.name}"
private fun alertId(p: Platform) = "alert:${p.name}"
private fun recentId(k: GameKey) = "recent:${k.platform.name}:${k.externalId}"
private const val GO_ACCOUNTS_ID = "go-accounts"

const val GO_ACCOUNTS_TEXT = "Ir a Cuentas"
const val HOME_GO_ACCOUNTS_TAG = "home-go-accounts"

/** Posiciones de la primera fila de foco (avisos y tarjetas de perfil) dentro del contenido desplazable. */
private class TopRow {
    var content: LayoutCoordinates? = null
    val items = mutableMapOf<String, LayoutCoordinates>()
}

/**
 * Inicio. [focus] recuerda el último elemento enfocado fuera de la pantalla: al volver con B de un juego o de un
 * perfil, el foco vuelve a esa tarjeta (la pantalla sale de composición mientras tanto).
 */
@Composable
fun HomeScreen(
    vm: HomeViewModel,
    cache: VideoCache?,
    onOpenProfile: (Platform) -> Unit,
    onOpenGame: (GameKey) -> Unit,
    onRelink: (Platform) -> Unit,
    onGoToAccounts: () -> Unit,
    focus: FocusMemory? = null,
) {
    val ui by vm.state.collectAsState()
    val restorer = rememberFocusRestorer(focus)
    val scroll = rememberScrollState()
    val recentState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val topRow = remember { TopRow() }
    var viewportHeight by remember { mutableStateOf(0) }

    val current = ui
    // Orden de navegación: avisos, perfiles (o "Ir a Cuentas" sin cuentas, en la misma posición), recientes.
    val ids: List<String>? = current?.let { u ->
        u.alerts.map { alertId(it.platform) } +
            (if (u.profiles.isEmpty()) listOf(GO_ACCOUNTS_ID) else u.profiles.map { profileId(it.platform) }) +
            u.recent.map { recentId(it.key) }
    }

    // Enfoca un id. Un reciente fuera de la vista del carrusel perezoso aún no está compuesto: se pide llevarlo a la
    // vista y el siguiente intento lo enfoca.
    fun focusId(id: String): Boolean {
        if (restorer.request(id)) return true
        val i = current?.recent?.indexOfFirst { recentId(it.key) == id } ?: -1
        if (i >= 0) recentState.requestScrollToItem(i)
        return false
    }

    LaunchedEffect(ids) {
        val list = ids ?: return@LaunchedEffect
        val u = current ?: return@LaunchedEffect
        if (!restorer.initialDone) {
            // Primera tarjeta de perfil; sin cuentas, "Ir a Cuentas". Volviendo de un juego o perfil, lo recordado.
            val preferred = u.profiles.firstOrNull()?.let { profileId(it.platform) } ?: GO_ACCOUNTS_ID
            restorer.initial(list, preferred, ::focusId)
            return@LaunchedEffect
        }
        // Restauración: si nada tiene el foco (lo enfocado desapareció), a un vecino. Si desapareció "Ir a Cuentas"
        // (se vinculó la primera cuenta), a la primera tarjeta, que ocupa su posición.
        restorer.restore(list, ::focusId)
    }

    // En pantallas bajas, al subir a la primera fila se sube todo lo posible sin ocultar lo enfocado: traer a la vista
    // solo desplaza lo justo, y el banner (nombre, estado y KPIs, sin nada enfocable) quedaría oculto.
    fun revealTop(id: String) {
        scope.launch {
            // Primero termina el desplazamiento con el que el foco trae el elemento a la vista.
            delay(32)
            var waits = 0
            while (scroll.isScrollInProgress && waits++ < 30) delay(32)
            val content = topRow.content?.takeIf { it.isAttached } ?: return@launch
            val item = topRow.items[id]?.takeIf { it.isAttached } ?: return@launch
            val bottom = content.localBoundingBoxOf(item, clipBounds = false).bottom
            val target = (bottom - viewportHeight).toInt().coerceAtLeast(0)
            if (target < scroll.value) scroll.animateScrollTo(target)
        }
    }

    fun tracker(id: String, index: Int, top: Boolean = false): Modifier {
        val base = restorer.item(id, index)
        if (!top) return base
        return base
            .onGloballyPositioned { topRow.items[id] = it }
            .onFocusChanged { if (it.isFocused) revealTop(id) }
    }

    Column(
        Modifier
            .fillMaxSize()
            .onPadAction { false }
            .then(restorer.rootModifier)
            .onSizeChanged { viewportHeight = it.height }
            .verticalScroll(scroll)
            .onGloballyPositioned { topRow.content = it }
            .testTag("home-root"),
    ) {
        if (current == null) return@Column
        Banner(current, cache)
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            current.alerts.forEachIndexed { i, a ->
                AlertCard(a, tracker(alertId(a.platform), i, top = true)) { onRelink(a.platform) }
            }
            SectionTitle("Tus perfiles")
            if (current.profiles.isEmpty()) {
                Text(NO_ACCOUNTS_TEXT, color = LogrosColors.TextMuted, fontSize = 14.sp)
                PadButton(
                    GO_ACCOUNTS_TEXT, onGoToAccounts,
                    Modifier.testTag(HOME_GO_ACCOUNTS_TAG).then(tracker(GO_ACCOUNTS_ID, current.alerts.size, top = true)),
                )
            } else {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    current.profiles.forEachIndexed { i, p ->
                        ProfileCard(p, tracker(profileId(p.platform), current.alerts.size + i, top = true)) {
                            onOpenProfile(p.platform)
                        }
                    }
                }
            }
            if (current.recent.isNotEmpty()) {
                SectionTitle("Jugado recientemente")
                val base = current.alerts.size + current.profiles.size.coerceAtLeast(1)
                LazyRow(
                    Modifier.fillMaxWidth(),
                    state = recentState,
                    contentPadding = PaddingValues(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(current.recent.size, key = { recentId(current.recent[it].key) }) { i ->
                        val t = current.recent[i]
                        RecentTile(t, tracker(recentId(t.key), base + i)) { onOpenGame(t.key) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = LogrosColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun Banner(ui: HomeUi, cache: VideoCache?) {
    Box(Modifier.fillMaxWidth().height(150.dp).testTag("home-banner")) {
        AnimatedBackground(ui.backgroundVideoUrl, ui.backgroundImageUrl, cache, Modifier.fillMaxSize())
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))),
            ),
        )
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Cover(ui.avatarUrl, null, Modifier.size(78.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    ui.name ?: "Logros", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(ui.statusText, color = Color(0xFFDDDDDD), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            KpiRow(ui.kpis)
        }
    }
}

@Composable
private fun KpiRow(k: HomeKpis) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        KpiCard("Completado medio") {
            ProgressRing(k.meanCompletion.removeSuffix("%").toDoubleOrNull(), size = 54.dp, label = k.meanCompletion)
        }
        KpiCard("Platinos / 100%") { KpiValue(k.platinumOrFull) }
        KpiCard("Completados") { KpiValue(k.completed) }
        KpiCard("Logros totales") { KpiValue(k.totalUnlocks) }
    }
}

@Composable
private fun KpiValue(v: String) {
    Text(v, color = LogrosColors.Text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
}

@Composable
private fun KpiCard(label: String, value: @Composable () -> Unit) {
    Column(
        Modifier.testTag("home-kpi").background(Color(0x99000000), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        value()
        Text(label, color = LogrosColors.TextMuted, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun AlertCard(alert: SyncAlertUi, tracker: Modifier, onRelink: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().testTag(homeAlertTag(alert.platform))
            .background(Color(0xFF4A1219), shape).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlatformBadge(alert.platform, size = 28.dp)
        Text(alert.message, color = LogrosColors.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
        PadButton("Volver a vincular", onRelink, tracker)
    }
}

@Composable
private fun ProfileCard(p: ProfileCardUi, tracker: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .width(230.dp)
            .testTag(homeProfileTag(p.platform))
            .then(tracker)
            .focusHalo(shape)
            .background(LogrosColors.Card, shape)
            .clickable(onClick = onClick)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(p.avatarUrl, null, Modifier.size(46.dp))
        Column(Modifier.weight(1f)) {
            Text(
                p.username, color = LogrosColors.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                p.line.ifEmpty { "—" }, color = LogrosColors.TextMuted, fontSize = 11.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        PlatformBadge(p.platform, size = 26.dp)
    }
}

@Composable
private fun RecentTile(t: RecentTileUi, tracker: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .width(150.dp)
            .testTag(homeRecentTag(t.key))
            .then(tracker)
            .focusHalo(shape)
            .background(LogrosColors.Card, shape)
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Cover(t.coverUrl, null, Modifier.fillMaxWidth().height(80.dp))
        Text(
            t.title, color = LogrosColors.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        ProgressBar(((t.percent ?: 0.0) / 100.0).toFloat())
        Text(t.caption, color = LogrosColors.TextMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
