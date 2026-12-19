package dev.logros.ui.tierlists

import androidx.compose.ui.unit.IntRect
import dev.logros.data.repo.TierListView

data class TierListImageLayout(
    val width: Int,
    val height: Int,
    val title: IntRect,
    val rows: List<Row>,
    val footer: IntRect,
) {
    data class Row(val bounds: IntRect, val label: IntRect, val covers: List<IntRect>)
}

// En píxeles, como en Windows. Ni la densidad ni el tamaño de la pantalla afectan al PNG.
private const val Margin = 36
private const val LabelWidth = 152
private const val Padding = 12
private const val Gap = 8
private const val CoverWidth = 88
private const val CoverHeight = 132

fun tierListImageLayout(view: TierListView, widthPx: Int = 1200): TierListImageLayout {
    val right = widthPx - Margin
    val start = Margin + LabelWidth + Padding
    val columns = (right - Padding - start + Gap) / (CoverWidth + Gap)
    require(columns >= 1) { "El ancho debe admitir al menos una portada." }
    val title = IntRect(Margin, Margin, right, Margin + if (view.name.length <= 28) 52 else 100)
    var top = title.bottom + 24
    val rows = view.tiers.map { tier ->
        val lines = maxOf(1, (tier.games.size + columns - 1) / columns)
        val bottom = top + 2 * Padding + lines * (CoverHeight + Gap) - Gap
        val bounds = IntRect(Margin, top, right, bottom)
        val label = IntRect(Margin, top, Margin + LabelWidth, bottom)
        val covers = List(tier.games.size) { index ->
            val x = start + (index % columns) * (CoverWidth + Gap)
            val y = top + Padding + (index / columns) * (CoverHeight + Gap)
            IntRect(x, y, x + CoverWidth, y + CoverHeight)
        }
        top = bottom + 10
        TierListImageLayout.Row(bounds, label, covers)
    }
    val footerTop = rows.last().bounds.bottom + 24
    val footer = IntRect(Margin, footerTop, right, footerTop + 34)
    return TierListImageLayout(widthPx, footer.bottom + Margin, title, rows, footer)
}
