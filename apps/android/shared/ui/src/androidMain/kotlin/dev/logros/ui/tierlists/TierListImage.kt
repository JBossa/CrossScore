package dev.logros.ui.tierlists

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.unit.IntRect
import androidx.core.graphics.withSave
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Scale
import coil3.toBitmap
import dev.logros.core.model.GameKey
import dev.logros.data.repo.TierListView
import dev.logros.ui.resources.Res
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

suspend fun renderTierListImage(
    context: Context,
    view: TierListView,
    covers: Map<GameKey, String?>,
): Bitmap = withContext(Dispatchers.Default) {
    val layout = tierListImageLayout(view)
    val loaded = loadCovers(context, view, layout, covers)
    val logo = Res.readBytes("drawable/sello_completado.png").let { BitmapFactory.decodeByteArray(it, 0, it.size) }
    val bitmap = Bitmap.createBitmap(layout.width, layout.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    paint.shader = LinearGradient(
        0f, 0f, layout.width * 0.9f, layout.height.toFloat(),
        intArrayOf(0xFF272136.toInt(), 0xFF181820.toInt(), 0xFF101517.toInt()),
        floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP,
    )
    canvas.drawPaint(paint)
    paint.shader = null
    canvas.text(view.name, layout.title.rect(), 40, align = Layout.Alignment.ALIGN_NORMAL)
    view.tiers.forEachIndexed { index, tier ->
        val row = layout.rows[index]
        val bounds = row.bounds.rect()
        val label = row.label.rect()
        canvas.withSave {
            clipPath(Path().apply { addRoundRect(bounds, 12f, 12f, Path.Direction.CW) })
            paint.color = 0x15FFFFFF
            drawRect(bounds, paint)
            paint.color = Color.parseColor(tier.color)
            drawRect(label, paint)
        }
        val ink = if (TierListTexts.usesDarkText(tier.color)) Color.BLACK else Color.WHITE
        val size = when (tier.name.length) {
            in 1..3 -> 42
            in 4..14 -> 24
            else -> 18
        }
        label.inset(8f, 8f)
        canvas.text(tier.name, label, size, ink)
        tier.games.forEachIndexed { i, item ->
            val box = row.covers[i].rect()
            val image = loaded[item.game.key]
            paint.color = 0xFF363640.toInt()
            canvas.drawRoundRect(box, 5f, 5f, paint)
            if (image != null) {
                canvas.withSave {
                    clipPath(Path().apply { addRoundRect(box, 5f, 5f, Path.Direction.CW) })
                    val scale = maxOf(box.width() / image.width, box.height() / image.height)
                    translate(box.centerX() - image.width * scale / 2, box.centerY() - image.height * scale / 2)
                    scale(scale, scale)
                    drawBitmap(image, null, RectF(0f, 0f, image.width.toFloat(), image.height.toFloat()), paint)
                }
            } else {
                val area = RectF(box).apply { inset(5f, 5f); if (item.completed) bottom -= 27f }
                canvas.text(item.game.title, area, 14, maxLines = if (item.completed) 5 else 6)
            }
            if (item.completed) canvas.seal(box.left + 18f, box.bottom - 18f, logo, paint)
        }
    }
    val footer = layout.footer.rect()
    canvas.drawBitmap(logo, null, RectF(footer.left, footer.top, footer.left + 34, footer.bottom), paint)
    footer.left += 44
    val date = LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT))
    canvas.text("CrossScore · $date", footer, 20, 0xFFD8D6E5.toInt(), Layout.Alignment.ALIGN_NORMAL)
    bitmap
}

/** Un plazo para toda la imagen. Al vencer, conservamos cada portada que ya llegó. */
private suspend fun loadCovers(
    context: Context,
    view: TierListView,
    layout: TierListImageLayout,
    covers: Map<GameKey, String?>,
): Map<GameKey, Bitmap> {
    val loader = SingletonImageLoader.get(context)
    val loaded = ConcurrentHashMap<GameKey, Bitmap>()
    val slots = Semaphore(8)
    suspend fun load(url: String?, box: IntRect): Bitmap? {
        val source = url?.trim()?.let { if (it.startsWith("//")) "https:$it" else it } ?: return null
        if (!source.startsWith("https://")) return null
        val request = ImageRequest.Builder(context).data(source).size(box.width, box.height)
            .scale(Scale.FILL).allowHardware(false).build()
        return try {
            (loader.execute(request) as? SuccessResult)?.image?.toBitmap()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
    withTimeoutOrNull(10_000) {
        view.tiers.forEachIndexed { index, tier ->
            tier.games.forEachIndexed { i, item ->
                val game = item.game
                val box = layout.rows[index].covers[i]
                launch {
                    slots.withPermit {
                        val art = covers[game.key]
                        val result = load(art, box) ?: load(game.coverUrl?.takeUnless { it == art }, box)
                        if (result != null) loaded[game.key] = result
                    }
                }
            }
        }
    }
    return loaded
}

private fun IntRect.rect() = RectF(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())

private fun Canvas.text(
    value: String,
    area: RectF,
    size: Int,
    color: Int = Color.WHITE,
    align: Layout.Alignment = Layout.Alignment.ALIGN_CENTER,
    maxLines: Int = Int.MAX_VALUE,
) {
    val text = value.replace('\n', ' ')
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = size.toFloat()
    }
    // Una etiqueta de una sola palabra puede caber entera con una reducción pequeña.
    if (text.isNotBlank() && ' ' !in text) {
        val ratio = area.width() / paint.measureText(text)
        if (ratio in 0.8f..1f) paint.textSize *= ratio * 0.99f
    }
    fun layout() = StaticLayout.Builder.obtain(text, 0, text.length, paint, area.width().toInt())
        .setAlignment(align).setIncludePad(false).setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
        .setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END).build()
    var block = layout()
    while (block.height > area.height() && paint.textSize > 10f) {
        paint.textSize -= 1f
        block = layout()
    }
    withSave {
        clipRect(area)
        translate(area.left, area.centerY() - block.height / 2f)
        block.draw(this)
    }
}

private fun Canvas.seal(x: Float, y: Float, logo: Bitmap, paint: Paint) {
    paint.shader = LinearGradient(
        x - 10, y - 10, x + 10, y + 10,
        intArrayOf(0xFFADC7EB.toInt(), Color.WHITE, 0xFFB4AACA.toInt(), Color.WHITE), null, Shader.TileMode.CLAMP,
    )
    drawCircle(x, y, 14f, paint)
    paint.shader = null
    paint.color = 0xFF101116.toInt()
    drawCircle(x, y, 11f, paint)
    drawBitmap(logo, null, RectF(x - 11, y - 11, x + 11, y + 11), paint)
}
