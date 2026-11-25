package dev.logros.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.ui.design.focusGlow
import dev.logros.ui.design.glass
import dev.logros.ui.input.Hint
import dev.logros.ui.input.HintAction
import dev.logros.ui.input.hintKeys
import dev.logros.ui.input.isGamepadPlatform
import dev.logros.ui.nav.Section
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape
import dev.logros.ui.theme.PillShape

/** Pistas de la tarjeta izquierda (Atrás y Detalles) y de la derecha (el resto), cada lado en su orden. */
fun splitHints(hints: List<Hint>): Pair<List<Hint>, List<Hint>> =
    hints.partition { it.action == HintAction.BACK || it.action == HintAction.DETAILS }

private const val DISABLED_ALPHA = 0.38f

/**
 * Tarjetas de pistas a los lados y el dock de secciones en medio. Cada tarjeta mide lo que su contenido; el dock va
 * centrado si caben las dos y, si no, se aparta lo justo hacia el lado de la más corta. Solo cuando de verdad no
 * caben se encogen (con «…»): la más corta se queda entera si cabe en su mitad.
 */
@Composable
internal fun BottomBar(
    section: Section,
    enabled: Set<Section>,
    onSection: (Section) -> Unit,
    hints: List<Hint>,
    requesters: Map<Section, FocusRequester>,
) {
    val (left, right) = splitHints(hints)
    Layout(
        content = {
            Box { HintCard(left) }
            Dock(section, enabled, onSection, requesters)
            Box { HintCard(right) }
        },
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp),
    ) { measurables, constraints ->
        val (leftM, dockM, rightM) = measurables
        val gap = BAR_GAP.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val dock = dockM.measure(loose)
        val wantL = leftM.maxIntrinsicWidth(loose.maxHeight)
        val wantR = rightM.maxIntrinsicWidth(loose.maxHeight)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else wantL + wantR + dock.width + 2 * gap
        val room = (width - dock.width - 2 * gap).coerceAtLeast(0)
        val (maxL, maxR) = when {
            wantL + wantR <= room -> wantL to wantR
            wantL <= room / 2 -> wantL to room - wantL
            wantR <= room / 2 -> room - wantR to wantR
            else -> room / 2 to room - room / 2
        }
        val l = leftM.measure(loose.copy(maxWidth = maxL))
        val r = rightM.measure(loose.copy(maxWidth = maxR))
        val height = maxOf(l.height, dock.height, r.height).coerceAtLeast(constraints.minHeight)
        val centered = (width - dock.width) / 2
        val dockX = maxOf(l.width + gap, minOf(centered, width - r.width - gap - dock.width))
        layout(width, height) {
            l.place(0, (height - l.height) / 2)
            dock.place(dockX, (height - dock.height) / 2)
            r.place(width - r.width, (height - r.height) / 2)
        }
    }
}

private val BAR_GAP = 12.dp

@Composable
private fun HintCard(hints: List<Hint>) {
    if (hints.isEmpty()) return
    val p = Logros.palette
    Row(
        Modifier.glass(PanelShape).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        hints.forEach { hint ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                hintKeys(hint.action, isGamepadPlatform).forEach { KeyCap(it) }
                Text(
                    hint.text, style = Logros.type.label, color = p.textMuted,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Tecla o botón: un carácter en círculo, más de uno en pastilla. */
@Composable
private fun KeyCap(text: String) {
    val p = Logros.palette
    val single = text.length == 1
    val shape = if (single) CircleShape else PillShape
    val size = if (single) Modifier.size(20.dp) else Modifier.height(20.dp).widthIn(min = 20.dp)
    Box(
        size.background(p.track, shape).padding(horizontal = if (single) 0.dp else 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Logros.type.label.copy(fontSize = 10.sp), color = p.text, maxLines = 1, softWrap = false)
    }
}

/**
 * Pastilla de vidrio con un botón por sección. Al entrar con el D-pad o con `moveFocus` (no con un clic o un
 * `requestFocus` concreto), el foco va al botón de la sección actual.
 */
@Composable
private fun Dock(
    section: Section,
    enabled: Set<Section>,
    onSection: (Section) -> Unit,
    requesters: Map<Section, FocusRequester>,
) {
    Box {
        Row(
            Modifier
                .glass(PillShape)
                .focusProperties {
                    onEnter = {
                        if (requestedFocusDirection != FocusDirection.Enter) requesters[section]?.requestFocus()
                    }
                }
                .focusGroup()
                .padding(5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Section.entries.forEach { s ->
                DockButton(s, selected = s == section, isEnabled = s in enabled, requesters.getValue(s)) {
                    onSection(s)
                }
            }
        }
        if (isGamepadPlatform) {
            CornerKey("L2", Modifier.align(Alignment.TopStart).offset(x = (-6).dp, y = (-8).dp))
            CornerKey("R2", Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-8).dp))
        }
    }
}

@Composable
private fun CornerKey(text: String, modifier: Modifier) {
    val p = Logros.palette
    Text(
        text,
        style = Logros.type.label.copy(fontSize = 10.sp),
        color = p.text,
        modifier = modifier.background(p.track, PillShape).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

private fun glyphOf(s: Section): String = when (s) {
    Section.HOME -> "⌂"
    Section.GAMES -> "▦"
    Section.PROFILES -> "☺"
    Section.ACCOUNTS -> "⚙"
}

/**
 * Botón del dock: la sección actual con el degradado de acento. Desactivado: al 38 %, marcado `disabled` para
 * accesibilidad, sigue siendo enfocable (el foco nunca se pierde ni queda algo inalcanzable) y el clic no hace nada.
 */
@Composable
private fun DockButton(
    s: Section,
    selected: Boolean,
    isEnabled: Boolean,
    requester: FocusRequester,
    onClick: () -> Unit,
) {
    val p = Logros.palette
    val fill = if (selected) {
        Modifier.background(Brush.linearGradient(listOf(p.accentStart, p.accentEnd)), PillShape)
    } else {
        Modifier
    }
    val fg = if (selected) p.onAccent else p.text
    Column(
        Modifier
            .testTag(dockTag(s))
            .focusRequester(requester)
            .focusGlow(PillShape)
            // Después del foco: el borde y el halo se ven enteros también en un botón desactivado.
            .then(if (isEnabled) Modifier else Modifier.alpha(DISABLED_ALPHA))
            .then(fill)
            .clickable { if (isEnabled) onClick() }
            .semantics(mergeDescendants = true) { if (!isEnabled) disabled() }
            .heightIn(min = 44.dp)
            .widthIn(min = 72.dp)
            .padding(horizontal = 14.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(glyphOf(s), color = fg, fontSize = 15.sp, modifier = Modifier.clearAndSetSemantics { })
        Text(sectionLabel(s), style = Logros.type.label, color = fg, maxLines = 1, softWrap = false)
    }
}
