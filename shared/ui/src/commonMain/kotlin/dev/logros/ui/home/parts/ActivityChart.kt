package dev.logros.ui.home.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape

const val ACTIVITY_CHART_DESCRIPTION = "Actividad (12 semanas)"

fun activityBarTag(index: Int): String = "activity-bar-$index"

/** Opacidad de las semanas pasadas; la actual (la última) va entera. */
private const val PastAlpha = 0.6f

/**
 * Desbloqueos por semana: una barra por valor de [weekly] (la última es la semana actual), con altura proporcional al
 * máximo. Las semanas sin desbloqueos dejan un trazo mínimo en el color del carril, para que se vean las 12.
 */
@Composable
fun ActivityChart(weekly: List<Int>, modifier: Modifier = Modifier) {
    val p = Logros.palette
    val max = (weekly.maxOrNull() ?: 0).coerceAtLeast(1)
    Row(
        modifier.semantics { contentDescription = ACTIVITY_CHART_DESCRIPTION },
        verticalAlignment = Alignment.Bottom,
    ) {
        weekly.forEachIndexed { i, count ->
            val color = when {
                count == 0 -> p.track
                i == weekly.lastIndex -> p.accentLine
                else -> p.accentLine.copy(alpha = PastAlpha)
            }
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                Box(
                    Modifier
                        .testTag(activityBarTag(i))
                        .fillMaxWidth(0.42f)
                        .heightIn(min = 3.dp)
                        .fillMaxHeight(count.toFloat() / max)
                        .background(color, PillShape),
                )
            }
        }
    }
}
