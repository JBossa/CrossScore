package dev.logros.ui.home.parts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape

const val ACTIVITY_CHART_DESCRIPTION = "Actividad (12 semanas)"

fun activityBarTag(index: Int): String = "activity-bar-$index"

/** Opacidad de las semanas pasadas; la actual (la última) o la seleccionada va entera. */
private const val PastAlpha = 0.55f

/** Etiqueta breve para la semana [index] de un tramo de [total] semanas (la última es la actual). */
fun weeklyBarLabel(index: Int, total: Int): String {
    val weeksAgo = (total - 1 - index).coerceAtLeast(0)
    return when (weeksAgo) {
        0 -> "Esta sem."
        1 -> "Hace 1 sem."
        else -> "Hace $weeksAgo sem."
    }
}

/**
 * Desbloqueos por semana estilo Tiempo en pantalla: barras proporcionales al máximo, línea punteada de promedio
 * semanal, escala en el eje Y y etiquetas de referencia en el eje X.
 */
@Composable
fun ActivityChart(
    weekly: List<Int>,
    modifier: Modifier = Modifier,
    selectedIndex: Int? = null,
    onSelect: ((Int) -> Unit)? = null,
    description: String = ACTIVITY_CHART_DESCRIPTION,
    periodLabel: (Int) -> String = { weeklyBarLabel(it, weekly.size) },
    axisLabels: List<String> = listOf("-${weekly.lastIndex}s", "-${weekly.size / 2}s", "Actual"),
) {
    val p = Logros.palette
    val rawMax = weekly.maxOrNull() ?: 0
    val max = rawMax.coerceAtLeast(1)
    val avg = if (weekly.isEmpty()) 0f else weekly.sum().toFloat() / weekly.size
    val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
    val axisStyle = Logros.type.label.copy(fontSize = 10.sp, lineHeight = 12.sp)

    Column(
        modifier.semantics { contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                // Rejilla sutil y línea punteada del promedio semanal.
                Canvas(Modifier.fillMaxSize()) {
                    val lineStroke = 1.dp.toPx()
                    drawLine(p.border.copy(alpha = 0.45f), Offset(0f, 0f), Offset(size.width, 0f), lineStroke)
                    drawLine(
                        p.border.copy(alpha = 0.45f),
                        Offset(0f, size.height),
                        Offset(size.width, size.height),
                        lineStroke,
                    )
                    if (rawMax > 0 && avg > 0f) {
                        val avgY = size.height * (1f - (avg / max).coerceIn(0f, 1f))
                        drawLine(
                            color = p.accentLine.copy(alpha = 0.55f),
                            start = Offset(0f, avgY),
                            end = Offset(size.width, avgY),
                            strokeWidth = 1.2.dp.toPx(),
                            pathEffect = dash,
                        )
                    }
                }
                Row(
                    Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    weekly.forEachIndexed { i, count ->
                        val isSelected = selectedIndex == i
                        val isCurrent = i == weekly.lastIndex
                        val color = when {
                            isSelected -> p.accentLine
                            count == 0 -> p.track
                            selectedIndex != null -> p.accentLine.copy(alpha = 0.32f)
                            isCurrent -> p.accentLine
                            else -> p.accentLine.copy(alpha = PastAlpha)
                        }
                        val clickMod = if (onSelect != null) {
                            Modifier
                                .focusProperties { canFocus = false }
                                .clickable(
                                    interactionSource = null,
                                    indication = null,
                                    role = Role.Button,
                                    onClick = { onSelect(i) },
                                )
                        } else {
                            Modifier
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .semantics {
                                    contentDescription = "${periodLabel(i)} · ${if (count == 1) "1 logro" else "$count logros"}"
                                    if (onSelect != null) selected = isSelected
                                }
                                .then(clickMod),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            Box(
                                Modifier
                                    .testTag(activityBarTag(i))
                                    .fillMaxWidth(if (isSelected) 0.56f else 0.44f)
                                    .heightIn(min = 3.dp)
                                    .fillMaxHeight(count.toFloat() / max)
                                    .background(color, PillShape),
                            )
                        }
                    }
                }
            }
            Column(
                Modifier.fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text(if (rawMax > 0) "$rawMax" else "—", style = axisStyle, color = p.textMuted)
                Text("0", style = axisStyle, color = p.textMuted)
            }
        }
        if (weekly.size >= 3) {
            Row(
                Modifier.fillMaxWidth().padding(end = 18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                axisLabels.forEach { Text(it, style = axisStyle, color = p.textMuted) }
            }
        }
    }
}
