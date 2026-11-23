package dev.logros.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.ui.components.LocalWindowHasFocus
import dev.logros.ui.components.focusHalo
import dev.logros.ui.input.Hint
import dev.logros.ui.input.hintKeys
import dev.logros.ui.input.isGamepadPlatform
import dev.logros.ui.theme.LogrosColors
import kotlinx.coroutines.delay

enum class RailItem { GAMES, ACCOUNTS }

/**
 * Espera antes del respaldo de foco: más que lo que tardan las pantallas en poner su foco inicial o en devolverlo
 * (el detalle lo intenta durante ~1 s).
 */
private const val RAIL_FALLBACK_DELAY_MS = 1_500L

@Composable
fun AppShell(
    selected: RailItem,
    onRail: (RailItem) -> Unit,
    hints: List<Hint>,
    status: String?,
    content: @Composable () -> Unit,
) {
    val railRequesters = remember { RailItem.entries.associateWith { FocusRequester() } }
    val hasFocus = remember { mutableStateOf(false) }
    // Respaldo: si nada de la ventana tiene el foco (la pantalla nueva no lo puso, o desapareció el elemento enfocado y
    // la pantalla no lo devolvió), va al botón del riel seleccionado, que siempre está compuesto. Sin foco Compose no
    // entrega teclas: Esc/F5 no harían nada y en Android B/Y/X irían a la traducción del sistema (B cerraría la app).
    LaunchedEffect(hasFocus.value, selected) {
        if (hasFocus.value) return@LaunchedEffect
        delay(RAIL_FALLBACK_DELAY_MS)
        while (!hasFocus.value) {
            runCatching { railRequesters.getValue(selected).requestFocus() }
            delay(250)
        }
    }
    CompositionLocalProvider(LocalWindowHasFocus provides hasFocus) {
        Column(Modifier.fillMaxSize().background(LogrosColors.Background).onFocusChanged { hasFocus.value = it.hasFocus }) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Rail(selected, onRail, railRequesters)
                Box(Modifier.weight(1f).fillMaxHeight()) { content() }
            }
            HintsBar(hints, status)
        }
    }
}

@Composable
private fun Rail(selected: RailItem, onRail: (RailItem) -> Unit, requesters: Map<RailItem, FocusRequester>) {
    Row(Modifier.width(64.dp).fillMaxHeight().background(LogrosColors.Rail)) {
        Column(
            Modifier.weight(1f).fillMaxHeight().padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            RailButton("▦", "Juegos", selected == RailItem.GAMES, requesters.getValue(RailItem.GAMES)) { onRail(RailItem.GAMES) }
            RailButton("⚙", "Cuentas", selected == RailItem.ACCOUNTS, requesters.getValue(RailItem.ACCOUNTS)) {
                onRail(RailItem.ACCOUNTS)
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(LogrosColors.Border))
    }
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
