package dev.logros.ui.games.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.ui.design.CompletionSeal
import dev.logros.ui.design.SelloSubset
import dev.logros.ui.design.completionFill
import dev.logros.ui.games.PodioUi
import dev.logros.ui.games.formatThousands
import dev.logros.ui.theme.Logros

internal const val PODIO_TAG = "podio-vitrina"

/**
 * El podio que encabeza la Vitrina: dos escalones pegados con la tapa de foil, el más alto para los juegos al 100 % y el
 * otro para los subsets, de todas las plataformas. [compacto]: más bajo, para pantallas apaisadas pequeñas.
 */
@Composable
internal fun PodioVitrina(podio: PodioUi, modifier: Modifier = Modifier, compacto: Boolean = false) {
    Box(modifier.fillMaxWidth().testTag(PODIO_TAG), contentAlignment = Alignment.Center) {
        Row(Modifier.widthIn(max = 420.dp).fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Escalon(podio.juegos, "Al 100 %", "juegos completos", if (compacto) 78.dp else 128.dp,
                RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp), compacto, peso = 1.15f,
                numero = if (compacto) 30.sp else 42.sp) { CompletionSeal(size = if (compacto) 34.dp else 50.dp) }
            Escalon(podio.subsets, "Subsets", "DLC incluidos", if (compacto) 62.dp else 96.dp,
                RoundedCornerShape(topEnd = 8.dp), compacto,
                numero = if (compacto) 24.sp else 32.sp) { SelloSubset(tamaño = if (compacto) 28.dp else 40.dp) }
        }
    }
}

@Composable
private fun RowScope.Escalon(
    cantidad: Int,
    rotulo: String,
    detalle: String,
    alto: Dp,
    forma: Shape,
    compacto: Boolean,
    numero: TextUnit,
    peso: Float = 1f,
    icono: @Composable () -> Unit,
) {
    val p = Logros.palette
    val cara = if (p.isDark) Brush.verticalGradient(listOf(Color(0x38DCE3F2), Color(0x0CDCE3F2)))
    else Brush.verticalGradient(listOf(Color.White, Color(0x99DDE2EC)))
    Column(
        Modifier.weight(peso).clearAndSetSemantics { contentDescription = "${formatThousands(cantidad)} $rotulo, $detalle" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icono()
        Box(Modifier.fillMaxWidth().height(alto).background(cara, forma)) {
            Box(Modifier.fillMaxWidth().height(5.dp).completionFill(RoundedCornerShape(2.5.dp)))
            Column(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = if (compacto) 7.dp else 11.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(formatThousands(cantidad), color = p.text, maxLines = 1, softWrap = false,
                    style = Logros.type.number.copy(fontSize = numero, lineHeight = numero * 1.15f))
                Text(rotulo, color = p.text, maxLines = 1,
                    style = Logros.type.body.copy(fontWeight = FontWeight.SemiBold))
                if (!compacto) Text(detalle, color = p.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = Logros.type.label.copy(fontSize = 11.sp))
            }
        }
    }
}
