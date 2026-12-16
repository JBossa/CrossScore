package dev.logros.android.widget

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * Lo que RemoteViews no sabe hacer (arte recortado con velos, anillos, foil) se dibuja aquí en un bitmap. El texto va
 * siempre en TextView, para que respete el tamaño de letra del sistema y lo lea TalkBack.
 */

internal fun Int.alpha(fraction: Float): Int =
    ColorUtils.setAlphaComponent(this, (fraction * 255).roundToInt().coerceIn(0, 255))

/**
 * El fondo del widget entero, con las esquinas de la tarjeta: [draw] pinta dentro, con las medidas en px. Se reduce si
 * el hueco es enorme: los bitmaps de un widget comparten un límite de memoria (1,5 pantallas).
 */
internal fun WidgetScene.card(color: Int, draw: Canvas.(width: Float, height: Float) -> Unit): Bitmap {
    val width = px(box.width)
    val height = px(box.height)
    val shrink = cardScale
    val content = createBitmap((width * shrink).roundToInt().coerceAtLeast(1), (height * shrink).roundToInt().coerceAtLeast(1))
    Canvas(content).apply {
        scale(shrink, shrink)
        drawColor(color)
        draw(width, height)
    }
    return content.rounded(cornerRadius * shrink)
}

/** Borde fino de la tarjeta, por dentro. */
internal fun WidgetScene.drawBorder(canvas: Canvas, width: Float, height: Float) =
    drawFrame(canvas, width, height, px(1)) { color = palette.border.toArgb() }

/** Marco de foil de lo completado al 100 %. */
internal fun WidgetScene.drawFoilFrame(canvas: Canvas, width: Float, height: Float) =
    drawFrame(canvas, width, height, px(2.5f)) { shader = foil(width, height, isDark = true) }

private fun WidgetScene.drawFrame(canvas: Canvas, width: Float, height: Float, stroke: Float, style: Paint.() -> Unit) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE; strokeWidth = stroke; style() }
    val half = stroke / 2
    val radius = (cornerRadius - half).coerceAtLeast(0f)
    canvas.drawRoundRect(half, half, width - half, height - half, radius, radius, paint)
}

/** Luz del acento en la esquina superior izquierda. */
internal fun WidgetScene.drawGlow(canvas: Canvas, width: Float, height: Float, strength: Float = 0.30f) {
    val accent = palette.accentFill.toArgb()
    val radius = width.coerceAtMost(px(400)) * 0.95f
    canvas.drawRect(0f, 0f, width, height, Paint().apply {
        shader = RadialGradient(0f, 0f, radius, accent.alpha(strength), accent.alpha(0f), Shader.TileMode.CLAMP)
    })
}

/** El foil de `design/Completion.kt` quieto: plata cruzada por la franja iridiscente, en diagonal. */
internal fun foil(width: Float, height: Float, isDark: Boolean): Shader {
    val edge = if (isDark) 0xFF9AA1AE.toInt() else 0xFF79808E.toInt()
    val silver = if (isDark) 0xFFDFE3EA.toInt() else 0xFFB9BEC8.toInt()
    return LinearGradient(
        0f, 0f, width, height,
        intArrayOf(
            edge, silver, 0xFFF594D8.toInt(), 0xFFB7A0FB.toInt(), 0xFF8BDDF8.toInt(), 0xFF8FE9BB.toInt(),
            0xFFF4DD83.toInt(), silver, edge,
        ),
        floatArrayOf(0f, 0.20f, 0.34f, 0.45f, 0.56f, 0.66f, 0.74f, 0.86f, 1f),
        Shader.TileMode.CLAMP,
    )
}

/** [bitmap] llenando [target] sin deformarse; [focusX] y [focusY] (0..1) dicen qué parte se conserva. */
internal fun Canvas.drawCropped(bitmap: Bitmap, target: RectF, focusX: Float = 0.5f, focusY: Float = 0.5f, paint: Paint = Paint()) {
    val scale = max(target.width() / bitmap.width, target.height() / bitmap.height)
    val left = target.left - (bitmap.width * scale - target.width()) * focusX
    val top = target.top - (bitmap.height * scale - target.height()) * focusY
    paint.isFilterBitmap = true
    save()
    clipRect(target)
    drawBitmap(bitmap, Matrix().apply { setScale(scale, scale); postTranslate(left, top) }, paint)
    restore()
}

/** Versión muy desenfocada, pequeña: hay que estirarla con filtro (lo hace [drawCropped]). */
internal fun Bitmap.blurred(): Bitmap {
    val w = 48
    val h = (48f * height / width).roundToInt().coerceIn(12, 96)
    val out = createBitmap(w, h)
    // Media de copias desplazadas: equivale a un desenfoque de caja y no necesita RenderEffect (Android 12).
    val small = scale(w, h)
    val canvas = Canvas(out)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    var n = 0
    for (dy in -4..4 step 2) for (dx in -4..4 step 2) {
        n++
        paint.alpha = (255f / n).roundToInt()
        // Se estira un poco para que el desplazamiento no deje bordes vacíos.
        canvas.drawBitmap(small, null, RectF(dx - 5f, dy - 5f, w + dx + 5f, h + dy + 5f), paint)
    }
    return out
}

internal fun Bitmap.rounded(radius: Float): Bitmap {
    val out = createBitmap(width, height)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = BitmapShader(this@rounded, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }
    Canvas(out).drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, paint)
    return out
}

/** Recorte de [width]×[height] dp con esquinas redondeadas: carátulas e iconos de logros. */
internal fun WidgetScene.tile(bitmap: Bitmap, width: Int, height: Int, radius: Number): Bitmap {
    val out = createBitmap(px(width).roundToInt().coerceAtLeast(1), px(height).roundToInt().coerceAtLeast(1))
    Canvas(out).drawCropped(bitmap, RectF(0f, 0f, out.width.toFloat(), out.height.toFloat()))
    return out.rounded(px(radius))
}

/**
 * Anillo de progreso de [size] dp, desde arriba; [fraction] en 0..1. Con [color] null, de foil. [center], si hay, va
 * dentro recortado en círculo.
 */
internal fun WidgetScene.ring(size: Int, stroke: Number, fraction: Float, color: Int?, center: Bitmap? = null): Bitmap {
    val side = px(size).coerceAtLeast(1f)
    val w = px(stroke)
    val out = createBitmap(side.roundToInt(), side.roundToInt())
    val canvas = Canvas(out)
    val arc = RectF(w / 2, w / 2, side - w / 2, side - w / 2)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = w
        this.color = palette.track.toArgb()
    }
    canvas.drawOval(arc, paint)
    if (fraction > 0f) {
        if (color != null) paint.color = color else paint.shader = foil(side, side, palette.isDark)
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawArc(arc, -90f, 360f * fraction.coerceIn(0f, 1f), false, paint)
    }
    if (center != null) {
        val gap = w + px(2.5f)
        val inner = (side - gap * 2).roundToInt().coerceAtLeast(1)
        val face = createBitmap(inner, inner)
        Canvas(face).drawCropped(center, RectF(0f, 0f, inner.toFloat(), inner.toFloat()))
        canvas.drawBitmap(face.rounded(inner / 2f), gap, gap, null)
    }
    return out
}

/** Barra de progreso de [width]×[height] dp. [foil]: lo completado. */
internal fun WidgetScene.bar(width: Int, height: Number, fraction: Float, color: Int, track: Int, foil: Boolean): Bitmap {
    val w = px(width)
    val h = px(height)
    val out = createBitmap(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1))
    val canvas = Canvas(out)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = track }
    canvas.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, paint)
    if (fraction > 0f) {
        if (foil) paint.shader = foil(w, h, isDark = true) else paint.color = color
        canvas.drawRoundRect(0f, 0f, (w * fraction.coerceIn(0f, 1f)).coerceAtLeast(h), h, h / 2, h / 2, paint)
    }
    return out
}
