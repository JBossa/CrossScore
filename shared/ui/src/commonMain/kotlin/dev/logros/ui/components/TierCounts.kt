package dev.logros.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.ui.theme.LogrosColors

/** Conteos por tipo de trofeo (platino, oro, plata, bronce); los nulos no se muestran. */
@Composable
fun TierCounts(
    platinum: Int?,
    gold: Int?,
    silver: Int?,
    bronze: Int?,
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Tier(platinum, LogrosColors.Platinum)
        Tier(gold, LogrosColors.Gold)
        Tier(silver, LogrosColors.Silver)
        Tier(bronze, LogrosColors.Bronze)
    }
}

@Composable
private fun Tier(n: Int?, color: Color) {
    if (n == null) return
    Text("● $n", color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold)
}
