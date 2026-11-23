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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.ui.components.focusHalo
import dev.logros.ui.input.Hint
import dev.logros.ui.input.hintKeys
import dev.logros.ui.input.isGamepadPlatform
import dev.logros.ui.theme.LogrosColors

enum class RailItem { GAMES, ACCOUNTS }

@Composable
fun AppShell(
    selected: RailItem,
    onRail: (RailItem) -> Unit,
    hints: List<Hint>,
    status: String?,
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(LogrosColors.Background)) {
        Row(Modifier.weight(1f).fillMaxWidth()) {
            Rail(selected, onRail)
            Box(Modifier.weight(1f).fillMaxHeight()) { content() }
        }
        HintsBar(hints, status)
    }
}

@Composable
private fun Rail(selected: RailItem, onRail: (RailItem) -> Unit) {
    Row(Modifier.width(64.dp).fillMaxHeight().background(LogrosColors.Rail)) {
        Column(
            Modifier.weight(1f).fillMaxHeight().padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            RailButton("▦", "Juegos", selected == RailItem.GAMES) { onRail(RailItem.GAMES) }
            RailButton("⚙", "Cuentas", selected == RailItem.ACCOUNTS) { onRail(RailItem.ACCOUNTS) }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(LogrosColors.Border))
    }
}

/** Ícono (glifo) con la etiqueta debajo; todo el conjunto es un solo botón con foco y halo. */
@Composable
private fun RailButton(glyph: String, label: String, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .width(52.dp)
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
