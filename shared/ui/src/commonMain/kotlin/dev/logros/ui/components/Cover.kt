package dev.logros.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.logros.ui.theme.LogrosColors

/** Carátula: fondo de tarjeta mientras carga, si falla o si no hay URL. */
@Composable
fun Cover(url: String?, contentDescription: String?, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(8.dp)
    val placeholder = ColorPainter(LogrosColors.Card)
    if (url == null) {
        Box(modifier.clip(shape).background(LogrosColors.Card))
    } else {
        AsyncImage(
            model = url,
            contentDescription = contentDescription,
            modifier = modifier.clip(shape).background(LogrosColors.Card),
            placeholder = placeholder,
            error = placeholder,
            fallback = placeholder,
            contentScale = ContentScale.Crop,
        )
    }
}
