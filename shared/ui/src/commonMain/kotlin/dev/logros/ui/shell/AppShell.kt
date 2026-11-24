package dev.logros.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.core.model.Platform
import dev.logros.ui.components.LocalWindowHasFocus
import dev.logros.ui.components.PlatformBadge
import dev.logros.ui.components.focusHalo
import dev.logros.ui.input.Hint
import dev.logros.ui.input.hintKeys
import dev.logros.ui.input.isGamepadPlatform
import dev.logros.ui.theme.LogrosColors
import kotlinx.coroutines.delay

sealed interface RailItem {
    data object Home : RailItem
    data object Games : RailItem
    data object Accounts : RailItem
    data class Profile(val platform: Platform) : RailItem
}

private val PROFILE_ORDER = listOf(Platform.PSN, Platform.STEAM, Platform.RETROACHIEVEMENTS, Platform.XBOX)

/** Inicio, Juegos, Cuentas y luego un acceso por plataforma vinculada (orden PSN, Steam, RA, Xbox). */
fun railItems(linked: List<Platform>): List<RailItem> =
    listOf(RailItem.Home, RailItem.Games, RailItem.Accounts) +
        PROFILE_ORDER.filter { it in linked }.map { RailItem.Profile(it) }

/** Plataforma vecina entre las vinculadas, en el orden del riel; sin dar la vuelta. Null si [current] no está vinculada. */
fun neighbourProfile(current: Platform, linked: List<Platform>, step: Int): Platform? {
    val ordered = PROFILE_ORDER.filter { it in linked }
    val i = ordered.indexOf(current)
    if (i < 0) return null
    return ordered.getOrNull(i + step)
}

private fun profileLabel(p: Platform): String = when (p) {
    Platform.PSN -> "PS"
    Platform.STEAM -> "Steam"
    Platform.RETROACHIEVEMENTS -> "RA"
    Platform.XBOX -> "Xbox"
}

/**
 * Espera antes del respaldo de foco: más que lo que tardan las pantallas en poner su foco inicial o en devolverlo
 * (el detalle lo intenta durante ~1 s).
 */
private const val RAIL_FALLBACK_DELAY_MS = 1_500L

@Composable
fun AppShell(
    selected: RailItem,
    items: List<RailItem>,
    onRail: (RailItem) -> Unit,
    hints: List<Hint>,
    status: String?,
    content: @Composable () -> Unit,
) {
    val railRequesters = remember { mutableMapOf<RailItem, FocusRequester>() }
    val hasFocus = remember { mutableStateOf(false) }
    // Respaldo: si nada de la ventana tiene el foco (la pantalla nueva no lo puso, o desapareció el elemento enfocado y
    // la pantalla no lo devolvió), va al botón del riel seleccionado, que siempre está compuesto. Sin foco Compose no
    // entrega teclas: Esc/F5 no harían nada y en Android B/Y/X irían a la traducción del sistema (B cerraría la app).
    LaunchedEffect(hasFocus.value, selected, items) {
        if (hasFocus.value) return@LaunchedEffect
        delay(RAIL_FALLBACK_DELAY_MS)
        while (!hasFocus.value) {
            // Si el seleccionado ya no está en el riel (perfil recién desvinculado), el primero.
            val target = if (selected in items) selected else items.firstOrNull()
            runCatching { target?.let { railRequesters[it] }?.requestFocus() }
            delay(250)
        }
    }
    CompositionLocalProvider(LocalWindowHasFocus provides hasFocus) {
        Column(Modifier.fillMaxSize().background(LogrosColors.Background).onFocusChanged { hasFocus.value = it.hasFocus }) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Rail(selected, items, onRail, railRequesters)
                Box(Modifier.weight(1f).fillMaxHeight()) { content() }
            }
            HintsBar(hints, status)
        }
    }
}

@Composable
private fun Rail(
    selected: RailItem,
    items: List<RailItem>,
    onRail: (RailItem) -> Unit,
    requesters: MutableMap<RailItem, FocusRequester>,
) {
    fun requester(item: RailItem) = requesters.getOrPut(item) { FocusRequester() }
    Row(Modifier.width(64.dp).fillMaxHeight().background(LogrosColors.Rail)) {
        // Se desplaza si no cabe (ventana baja); el elemento enfocado se trae a la vista solo. Con espacio de sobra,
        // Inicio/Juegos/Cuentas arriba y las insignias abajo (SpaceBetween con altura mínima = la del riel).
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            Column(
                Modifier.fillMaxWidth().heightIn(min = maxHeight).verticalScroll(rememberScrollState()).padding(vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    items.filter { it !is RailItem.Profile }.forEach { item ->
                        val (glyph, label) = when (item) {
                            RailItem.Home -> "⌂" to "Inicio"
                            RailItem.Games -> "▦" to "Juegos"
                            else -> "⚙" to "Cuentas"
                        }
                        RailButton(glyph, label, selected == item, requester(item)) { onRail(item) }
                    }
                }
                Column(
                    Modifier.padding(top = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items.filterIsInstance<RailItem.Profile>().forEach { item ->
                        ProfileBadgeButton(item.platform, selected == item, requester(item)) { onRail(item) }
                    }
                }
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(LogrosColors.Border))
    }
}

/** Insignia de la plataforma como botón con foco y halo; la seleccionada lleva un contorno (como el boceto). */
@Composable
private fun ProfileBadgeButton(platform: Platform, on: Boolean, requester: FocusRequester, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .focusRequester(requester)
            .focusHalo(shape)
            .then(if (on) Modifier.border(2.dp, LogrosColors.Text, shape) else Modifier)
            .clickable(onClick = onClick)
            .semantics { contentDescription = profileLabel(platform) }
            .padding(3.dp),
    ) { PlatformBadge(platform) }
}

/** Ícono (glifo) con la etiqueta debajo; todo el conjunto es un solo botón con foco y halo. */
@Composable
private fun RailButton(glyph: String, label: String, on: Boolean, requester: FocusRequester, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .width(52.dp)
            .focusRequester(requester)
            .focusHalo(shape)
            .background(if (on) LogrosColors.Text else LogrosColors.Rail, shape)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val fg = if (on) Color(0xFF111111) else LogrosColors.TextMuted
        Text(glyph, color = fg, fontSize = 17.sp)
        Text(label, color = fg, fontSize = 9.sp)
    }
}

@Composable
private fun HintsBar(hints: List<Hint>, status: String?) {
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(LogrosColors.Border))
        Row(
            Modifier.fillMaxWidth().height(30.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            if (status != null) Text(status, color = LogrosColors.TextMuted, fontSize = 11.sp)
            Box(Modifier.weight(1f))
            hints.forEach { hint ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    hintKeys(hint.action, isGamepadPlatform).forEach { KeyPill(it) }
                    Text(hint.text, color = LogrosColors.TextMuted, fontSize = 11.sp)
                }
            }
        }
    }
}

/** Un solo carácter: círculo (.btn); más de uno: pastilla (.sh). */
@Composable
private fun KeyPill(text: String) {
    val single = text.length == 1
    val shape = if (single) CircleShape else RoundedCornerShape(5.dp)
    val size = if (single) Modifier.size(18.dp) else Modifier.height(18.dp).padding(horizontal = 0.dp)
    Box(
        size.background(LogrosColors.Track, shape).padding(horizontal = if (single) 0.dp else 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = LogrosColors.Text, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}
