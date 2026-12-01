package dev.logros.ui.games.parts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.logros.ui.design.BottomSheet
import dev.logros.ui.design.DataChip
import dev.logros.ui.games.ChartPoint
import dev.logros.ui.games.DetailHeader
import dev.logros.ui.games.ProgressChart
import dev.logros.ui.theme.Logros

const val DETAIL_SHEET_TAG = "detail-sheet"

/** Hoja «Detalles» del juego: hitos de fecha (Primer logro, Platino/Masterizado) y gráfica de avance en el tiempo. */
@Composable
fun DetailsSheet(
    header: DetailHeader,
    chart: List<ChartPoint>,
    onDismiss: () -> Unit,
    visible: Boolean,
) {
    val p = Logros.palette
    BottomSheet(
        visible = visible,
        onDismiss = onDismiss,
        title = "Detalles",
        modifier = Modifier.testTag(DETAIL_SHEET_TAG),
    ) {
        if (header.firstUnlockText != null || header.milestone != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                header.firstUnlockText?.let { DataChip("Primer logro", it) }
                header.milestone?.let { DataChip(it.label, it.dateText) }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Avance en el tiempo", style = Logros.type.label, color = p.textMuted)
            if (chart.isEmpty()) {
                Text("Sin logros con fecha", style = Logros.type.body, color = p.textMuted)
            } else {
                val description = if (chart.size == 1) "1 logro con fecha" else "${chart.size} logros con fecha"
                ProgressChart(
                    points = chart,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .testTag("detail-chart")
                        .semantics { contentDescription = description },
                )
            }
        }
    }
}
