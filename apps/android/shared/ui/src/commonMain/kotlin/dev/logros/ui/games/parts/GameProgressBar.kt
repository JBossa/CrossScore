package dev.logros.ui.games.parts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.logros.core.model.Platform
import dev.logros.ui.design.HoloMid
import dev.logros.ui.design.holoBrush
import dev.logros.ui.games.GameProgressSegment
import dev.logros.ui.sync.awardLabel
import dev.logros.ui.sync.percentLabel
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.lineOf

/** Barra del juego: cada tramo del color de su plataforma; el tramo completado, con el degradado holográfico. */
@Composable
internal fun GameProgressBar(segments: List<GameProgressSegment>, platform: Platform, modifier: Modifier = Modifier) {
    val palette = Logros.palette
    val tint = palette.lineOf(platform)
    val total = segments.sumOf { it.progress.total }
    val description = segments.joinToString("; ") {
        val status = if (it.completed) ", ${it.completionAward?.let(::awardLabel) ?: "Completado"}" else ""
        "${it.name}, ${it.progress.earned}/${it.progress.total}, ${percentLabel(it.progress.percent)}$status"
    }
    Canvas(
        modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
            .semantics { if (description.isNotEmpty()) contentDescription = description },
    ) {
        if (total == 0) {
            drawRect(palette.track)
            return@Canvas
        }
        val gap = minOf(2.dp.toPx(), size.width / (segments.size * 3))
        val available = size.width - gap * (segments.size - 1)
        var start = 0f
        val holo = holoBrush(Offset.Zero, Offset(size.width, 0f))
        segments.forEachIndexed { index, segment ->
            val width = available * (segment.progress.total.toFloat() / total)
            val fill = width * ((segment.progress.percent ?: 0.0).toFloat() / 100f).coerceIn(0f, 1f)
            if (segment.completed) {
                drawRect(lerp(palette.track, HoloMid, 0.30f), Offset(start, 0f), Size(width, size.height))
                // El degradado recorre la barra entera: los tramos completados seguidos se leen como uno.
                drawRect(holo, Offset(start, 0f), Size(fill, size.height))
            } else {
                val color = if (segment.isBase || index % 2 == 0) tint else lerp(tint, palette.text, 0.28f)
                drawRect(lerp(palette.track, color, 0.30f), Offset(start, 0f), Size(width, size.height))
                drawRect(color, Offset(start, 0f), Size(fill, size.height))
            }
            start += width + gap
        }
    }
}
