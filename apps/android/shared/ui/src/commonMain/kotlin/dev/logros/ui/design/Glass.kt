package dev.logros.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.CardDefaults
import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape

/** Superficie opaca para agrupar contenido sobre el fondo de la app. */
@Composable
fun Modifier.glass(shape: Shape = PanelShape): Modifier {
    val p = Logros.palette
    return this
        .background(p.surface, shape)
        .border(1.dp, p.border, shape)
}

@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = PanelShape,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = Logros.palette
    OutlinedCard(
        modifier = modifier,
        shape = shape,
        colors = CardDefaults.outlinedCardColors(containerColor = p.surface, contentColor = p.text),
        border = BorderStroke(1.dp, p.border),
    ) {
        Column(Modifier.padding(padding), content = content)
    }
}
