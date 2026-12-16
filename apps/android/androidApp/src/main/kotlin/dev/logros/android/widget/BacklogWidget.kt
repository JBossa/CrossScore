package dev.logros.android.widget

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import dev.logros.android.R
import dev.logros.ui.backlog.BacklogPlatforms
import dev.logros.ui.nav.Dest
import dev.logros.ui.theme.LogrosPalette
import dev.logros.ui.widget.BacklogWidgetData
import dev.logros.ui.widget.WidgetBacklogGame
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Medidas de un formato en dp (texto en sp), sobre un hueco de [baseHeight] de alto. */
private class BacklogSpec(
    val layout: Int,
    val baseHeight: Int,
    /** Altos de las carátulas de la cola. */
    val queue: List<Int>,
    /** Por debajo de este ancho no se ve bien una carátula de la cola. */
    val minQueueWidth: Int,
    val numbered: Boolean,
    /** Ancho que conserva la columna de texto, con sus márgenes, antes de enseñar la cola. */
    val minTextColumn: Int,
    val textLeft: Int,
    /** Separación con la cola, además del margen de su sombra. */
    val textRight: Int,
    val end: Int,
    /** Margen de la cola por debajo. */
    val shelfBottom: Int,
    val verticalMargin: Int,
    val title: Int,
    val minTitle: Int,
    val titleTop: Int,
    val titleBottom: Int,
    /** null: no dice cuántos quedan en la cola. */
    val moreTop: Int?,
)

private fun backlogSpec(box: WidgetBox) = when (box.format) {
    WidgetFormat.LARGE -> BacklogSpec(
        R.layout.widget_backlog_medium, baseHeight = 238, queue = listOf(168, 150, 132, 114), minQueueWidth = 40,
        numbered = true, minTextColumn = 182, textLeft = 24, textRight = 2, end = 24, shelfBottom = 18, verticalMargin = 14,
        title = 30, minTitle = 18, titleTop = 5, titleBottom = 13, moreTop = 18,
    )
    WidgetFormat.MEDIUM -> BacklogSpec(
        R.layout.widget_backlog_medium, baseHeight = 238, queue = listOf(114, 96, 81, 68), minQueueWidth = 40,
        numbered = true, minTextColumn = 142, textLeft = 18, textRight = 0, end = 18, shelfBottom = 16, verticalMargin = 14,
        title = 23, minTitle = 14, titleTop = 4, titleBottom = 11, moreTop = 14,
    )
    WidgetFormat.SMALL -> BacklogSpec(
        R.layout.widget_backlog_small, baseHeight = 110,
        queue = if (box.width >= 560) listOf(72, 64, 56, 48) else listOf(72),
        minQueueWidth = 28, numbered = false, minTextColumn = 142, textLeft = 16, textRight = 2, end = 18, shelfBottom = 0,
        verticalMargin = if (box.height < 90) 5 else 8,
        title = 20, minTitle = 13, titleTop = 2, titleBottom = if (box.height < 90) 6 else 8, moreTop = null,
    )
}

private const val LABEL_SP = 13
private const val LOGO_DP = 17
private const val LOGO_GAP_DP = 13

/** Margen para la sombra dentro del bitmap de cada carátula de la cola: entre dos suma la separación, y abajo, la del número. */
private const val SHADOW_SIDE_DP = 6
private const val SHADOW_TOP_DP = 4
private const val SHADOW_BOTTOM_DP = 7

/** Tope de memoria para el conjunto de carátulas de la cola, independientemente de la densidad. */
private const val MAX_QUEUE_BYTES = 3_800_000f

private val PLATFORM_VIEWS = intArrayOf(
    R.id.widget_backlog_platform_1,
    R.id.widget_backlog_platform_2,
    R.id.widget_backlog_platform_3,
    R.id.widget_backlog_platform_4,
)

private class QueueSlot(val item: Int, val cover: Int, val position: Int)

private val QUEUE_SLOTS = listOf(
    QueueSlot(R.id.widget_backlog_queue_1, R.id.widget_backlog_queue_cover_1, R.id.widget_backlog_queue_pos_1),
    QueueSlot(R.id.widget_backlog_queue_2, R.id.widget_backlog_queue_cover_2, R.id.widget_backlog_queue_pos_2),
    QueueSlot(R.id.widget_backlog_queue_3, R.id.widget_backlog_queue_cover_3, R.id.widget_backlog_queue_pos_3),
    QueueSlot(R.id.widget_backlog_queue_4, R.id.widget_backlog_queue_cover_4, R.id.widget_backlog_queue_pos_4),
)

internal suspend fun renderBacklog(scene: WidgetScene, data: BacklogWidgetData): RemoteViews = coroutineScope {
    val spec = backlogSpec(scene.box)
    val width = scene.box.width
    val height = scene.box.height
    if (scene.format == WidgetFormat.MEDIUM && width < 180) {
        return@coroutineScope renderNarrowBacklog(scene, spec, data)
    }

    val coverWidth = min(height * 2f / 3, width * if (width < 180) 0.36f else 0.4f)
    val queue = scene.queueSizes(spec, data.queue.size, width - coverWidth)
    val queuePixelScale = scene.queuePixelScale(queue)
    // card() reduce los huecos enormes: no hace falta descargar una carátula mayor que el lienzo.
    val bgShrink = scene.cardScale

    val coverDeferred = async {
        scene.images.load(
            data.next.coverUrl,
            (scene.px(coverWidth) * bgShrink).roundToInt().coerceAtLeast(1),
            (scene.px(height) * bgShrink).roundToInt().coerceAtLeast(1),
        )
    }
    val queueDeferred = queue.mapIndexed { i, size ->
        async {
            scene.images.load(
                data.queue[i].coverUrl,
                (scene.px(size.width) * queuePixelScale).roundToInt().coerceAtLeast(1),
                (scene.px(size.height) * queuePixelScale).roundToInt().coerceAtLeast(1),
            )
        }
    }
    val cover = coverDeferred.await()
    val queueCovers = queueDeferred.awaitAll()
    val background = scene.backlogBackground(data.next.name, cover, coverWidth)

    scene.views(spec.layout).apply {
        setImageViewBitmap(R.id.widget_bg, background)
        setOnClickPendingIntent(android.R.id.background, scene.link(Dest.Backlog()))

        // Antes de Android 12 no se puede fijar el ancho de una vista: lo da el relleno.
        setViewPadding(R.id.widget_backlog_cover, scene.px(coverWidth).roundToInt(), 0, 0, 0)
        setContentDescription(
            R.id.widget_backlog_cover, scene.context.getString(R.string.widget_backlog_next_description, data.next.name),
        )
        setOnClickPendingIntent(R.id.widget_backlog_cover, scene.gameLink(data.next))

        val tight = width < 170
        val compact = width <= 220
        val leftMargin = when {
            tight -> 8
            compact -> 10
            else -> spec.textLeft
        }
        val endMargin = when {
            tight -> 8
            compact -> 10
            else -> spec.end
        }
        val left = coverWidth + leftMargin
        val shelfWidth = queue.sumOf { it.width + SHADOW_SIDE_DP * 2 }
        val right = if (queue.isNotEmpty()) {
            spec.textRight + shelfWidth + spec.end - SHADOW_SIDE_DP
        } else {
            endMargin
        }
        setViewPadding(R.id.widget_backlog_text, scene.px(left).roundToInt(), 0, scene.px(right).roundToInt(), 0)
        backlogText(
            scene, spec, data,
            textWidth = (width - left - right).coerceAtLeast(1f),
            freeHeight = (height - spec.verticalMargin * 2).toFloat().coerceAtLeast(1f),
        )

        show(R.id.widget_backlog_shelf, queue.isNotEmpty())
        setViewPadding(
            R.id.widget_backlog_shelf, 0,
            if (spec.numbered) 0 else scene.px(SHADOW_BOTTOM_DP - SHADOW_TOP_DP).roundToInt(),
            scene.px(spec.end - SHADOW_SIDE_DP).roundToInt(),
            scene.px(spec.shelfBottom).roundToInt(),
        )
        QUEUE_SLOTS.forEachIndexed { i, slot ->
            val size = queue.getOrNull(i)
            show(slot.item, size != null)
            if (size != null) {
                val game = data.queue[i]
                val position = i + 2
                setImageViewBitmap(slot.cover, scene.queueCover(game.name, queueCovers[i], size, queuePixelScale))
                setTextViewText(slot.position, position.toString())
                setTextColor(slot.position, scene.palette.textMuted.toArgb())
                show(slot.position, spec.numbered)
                setContentDescription(
                    slot.item, scene.context.getString(R.string.widget_backlog_queue_description, position, game.name),
                )
                setOnClickPendingIntent(slot.item, scene.gameLink(game))
            } else {
                setImageViewResource(slot.cover, 0)
                setTextViewText(slot.position, "")
                setContentDescription(slot.item, null)
            }
        }
    }
}

/** Composición vertical para huecos medianos muy estrechos: evita recortar la carátula en una tira y da ancho al texto. */
private suspend fun renderNarrowBacklog(scene: WidgetScene, spec: BacklogSpec, data: BacklogWidgetData): RemoteViews {
    val width = scene.box.width
    val height = scene.box.height
    val pad = if (width < 160) 12f else 14f
    val tileHeight = (height * 0.40f).coerceIn(52f, 90f)
    val tileWidth = tileHeight * 2f / 3f
    val bgShrink = scene.cardScale
    val cover = scene.images.load(
        data.next.coverUrl,
        (scene.px(tileWidth) * bgShrink).roundToInt().coerceAtLeast(1),
        (scene.px(tileHeight) * bgShrink).roundToInt().coerceAtLeast(1),
    )
    val background = scene.narrowBacklogBackground(data.next.name, cover, pad, tileWidth, tileHeight)
    val coverBottom = pad + tileHeight + 8f

    return scene.views(R.layout.widget_backlog_narrow).apply {
        setImageViewBitmap(R.id.widget_bg, background)
        setOnClickPendingIntent(android.R.id.background, scene.link(Dest.Backlog()))

        setViewPadding(R.id.widget_backlog_cover, 0, scene.px(coverBottom).roundToInt(), 0, 0)
        setContentDescription(
            R.id.widget_backlog_cover, scene.context.getString(R.string.widget_backlog_next_description, data.next.name),
        )
        setOnClickPendingIntent(R.id.widget_backlog_cover, scene.gameLink(data.next))

        val padPx = scene.px(pad).roundToInt()
        setViewPadding(R.id.widget_backlog_text, padPx, scene.px(coverBottom).roundToInt(), padPx, padPx)
        backlogText(
            scene, spec, data,
            textWidth = (width - pad * 2).coerceAtLeast(1f),
            freeHeight = (height - coverBottom - pad).coerceAtLeast(1f),
        )
    }
}

private fun WidgetScene.gameLink(game: WidgetBacklogGame) =
    link(game.trackedKey?.let { Dest.GameDetail(it) } ?: Dest.Backlog())

/** Las carátulas de la cola que caben enteras sin ahogar el texto; [available] es el ancho que deja la carátula grande. */
private fun WidgetScene.queueSizes(spec: BacklogSpec, count: Int, available: Float): List<WidgetBox> {
    if (count <= 0 || spec.queue.isEmpty()) return emptyList()
    fun width(height: Float) = height * 2 / 3
    val tallest = spec.queue.first().toFloat()
    val number = if (spec.numbered) lineHeight(textPaint(LABEL_SP)) else 0f
    val freeHeight = if (spec.numbered) {
        box.height - spec.verticalMargin - SHADOW_BOTTOM_DP - number - spec.shelfBottom
    } else {
        box.height.toFloat() - spec.verticalMargin * 2 - SHADOW_TOP_DP - SHADOW_BOTTOM_DP
    }
    val freeWidth = available - spec.minTextColumn - spec.end
    if (freeHeight <= 0f || freeWidth <= 0f) return emptyList()
    val scale = minOf(
        box.height.toFloat() / spec.baseHeight,
        freeHeight / tallest,
        freeWidth / width(tallest),
    )
    if (scale <= 0f) return emptyList()
    var used = 0f
    return spec.queue.take(count).map { it * scale }.takeWhile { height ->
        val itemWidth = width(height)
        used += itemWidth + if (used > 0f) SHADOW_SIDE_DP * 2 else 0
        // El medio dp absorbe el redondeo cuando la primera se ha ajustado justo al ancho libre.
        itemWidth >= spec.minQueueWidth && used <= freeWidth + 0.5f
    }.map { WidgetBox(width(it).roundToInt().coerceAtLeast(1), it.roundToInt().coerceAtLeast(1)) }
}

/** Reduce solo la resolución de los bitmaps de la cola si superarían el tope de memoria, manteniendo su tamaño en dp. */
private fun WidgetScene.queuePixelScale(queue: List<WidgetBox>): Float {
    val bytes = queue.sumOf { size ->
        val bw = px(size.width + SHADOW_SIDE_DP * 2).roundToInt().coerceAtLeast(1)
        val bh = px(size.height + SHADOW_TOP_DP + SHADOW_BOTTOM_DP).roundToInt().coerceAtLeast(1)
        bw.toLong() * bh.toLong() * 4L
    }
    val budget = min(MAX_QUEUE_BYTES, extraBitmapBytes)
    return if (bytes <= budget) 1f else sqrt(budget / bytes)
}

// ---------- Dibujo

private fun WidgetScene.backlogBackground(name: String, cover: Bitmap?, coverWidth: Float): Bitmap =
    card(palette.surface.toArgb()) { width, height ->
        val coverArea = RectF(0f, 0f, px(coverWidth), height)
        if (cover != null) {
            val blurred = cover.blurred()
            drawCropped(blurred, RectF(0f, 0f, width, height), paint = blurPaint())
            drawVeil(this, blurred, width, height, textStart = coverArea.right / width)
            drawBorder(this, width, height)
            drawCropped(cover, coverArea)
        } else {
            drawGlow(this, width, height)
            drawRect(coverArea, Paint().apply { color = palette.accentSoft.toArgb() })
            drawInitial(name, coverArea, palette.accentLine.toArgb())
            drawBorder(this, width, height)
        }
    }

private fun WidgetScene.narrowBacklogBackground(
    name: String, cover: Bitmap?, pad: Float, tileWidth: Float, tileHeight: Float,
): Bitmap = card(palette.surface.toArgb()) { width, height ->
    val left = px(pad)
    val top = px(pad)
    val w = px(tileWidth)
    val h = px(tileHeight)
    val radius = px(9)
    if (cover != null) {
        val blurred = cover.blurred()
        drawCropped(blurred, RectF(0f, 0f, width, height), paint = blurPaint())
        drawVeil(this, blurred, width, height, textStart = (left / width).coerceIn(0f, 0.5f))
    } else {
        drawGlow(this, width, height)
    }
    drawBorder(this, width, height)
    val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66000000
        maskFilter = BlurMaskFilter(px(4).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
    }
    drawRoundRect(left, top + px(2), left + w, top + h + px(2), radius, radius, shadow)
    val artWidth = w.roundToInt().coerceAtLeast(1)
    val artHeight = h.roundToInt().coerceAtLeast(1)
    val tile = if (cover != null) {
        val cropped = createBitmap(artWidth, artHeight)
        Canvas(cropped).drawCropped(cover, RectF(0f, 0f, artWidth.toFloat(), artHeight.toFloat()))
        cropped.rounded(radius)
    } else {
        val blank = createBitmap(artWidth, artHeight)
        Canvas(blank).apply {
            drawColor(palette.accentSoft.toArgb())
            drawInitial(name, RectF(0f, 0f, artWidth.toFloat(), artHeight.toFloat()), palette.accentLine.toArgb())
        }
        blank.rounded(radius)
    }
    drawBitmap(tile, left, top, Paint(Paint.FILTER_BITMAP_FLAG))
}

private fun blurPaint() = Paint(Paint.FILTER_BITMAP_FLAG).apply {
    colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.3f) })
}

/**
 * Velo del color de la superficie, del 66 % a la izquierda al 88 % desde el 60 % del ancho. Sube lo necesario si la
 * carátula es tan clara u oscura que el texto apagado no llegaría a 4,5:1 desde [textStart] (0..1).
 */
private fun WidgetScene.drawVeil(canvas: Canvas, art: Bitmap, width: Float, height: Float, textStart: Float) {
    val surface = palette.surface.toArgb()
    val needed = veilNeeded(palette, art)
    val end = max(0.88f, needed)
    val progress = (textStart / 0.6f).coerceIn(0f, 0.9f)
    val start = max(0.66f, (needed - end * progress) / (1 - progress))
    canvas.drawRect(0f, 0f, width, height, Paint().apply {
        shader = LinearGradient(0f, 0f, width * 0.6f, 0f, surface.alpha(start), surface.alpha(end), Shader.TileMode.CLAMP)
    })
}

private fun veilNeeded(palette: LogrosPalette, art: Bitmap): Float {
    val pixels = IntArray(art.width * art.height)
    if (pixels.isEmpty()) return 0.66f
    art.getPixels(pixels, 0, art.width, 0, 0, art.width, art.height)
    var worst = ColorUtils.setAlphaComponent(pixels[0], 255)
    var worstLum = ColorUtils.calculateLuminance(worst)
    for (i in 1 until pixels.size) {
        val opaque = ColorUtils.setAlphaComponent(pixels[i], 255)
        val lum = ColorUtils.calculateLuminance(opaque)
        if (if (palette.isDark) lum > worstLum else lum < worstLum) {
            worst = opaque
            worstLum = lum
        }
    }
    val surface = palette.surface.toArgb()
    val text = palette.textMuted.toArgb()
    for (step in 66..98 step 2) {
        val veil = step / 100f
        if (ColorUtils.calculateContrast(text, ColorUtils.compositeColors(surface.alpha(veil), worst)) >= 4.5) {
            return veil
        }
    }
    return 1f
}

private fun WidgetScene.queueCover(name: String, cover: Bitmap?, size: WidgetBox, pixelScale: Float): Bitmap {
    val w = (px(size.width) * pixelScale).coerceAtLeast(1f)
    val h = (px(size.height) * pixelScale).coerceAtLeast(1f)
    val radius = px(9) * pixelScale
    val artWidth = w.roundToInt().coerceAtLeast(1)
    val artHeight = h.roundToInt().coerceAtLeast(1)
    val art = if (cover != null) {
        val cropped = createBitmap(artWidth, artHeight)
        Canvas(cropped).drawCropped(cover, RectF(0f, 0f, artWidth.toFloat(), artHeight.toFloat()))
        cropped.rounded(radius)
    } else {
        val blank = createBitmap(artWidth, artHeight)
        Canvas(blank).apply {
            drawColor(palette.surfaceRaised.toArgb())
            drawInitial(name, RectF(0f, 0f, artWidth.toFloat(), artHeight.toFloat()), palette.textMuted.toArgb())
        }
        blank.rounded(radius)
    }
    val left = px(SHADOW_SIDE_DP) * pixelScale
    val top = px(SHADOW_TOP_DP) * pixelScale
    val bottom = px(SHADOW_BOTTOM_DP) * pixelScale
    val out = createBitmap(
        (artWidth + left * 2).roundToInt().coerceAtLeast(1),
        (artHeight + top + bottom).roundToInt().coerceAtLeast(1),
    )
    out.density = (context.resources.displayMetrics.densityDpi * pixelScale).roundToInt().coerceAtLeast(1)
    val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66000000
        maskFilter = BlurMaskFilter((px(5) * pixelScale).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
    }
    val offsetY = px(2) * pixelScale
    Canvas(out).apply {
        drawRoundRect(left, top + offsetY, left + artWidth, top + artHeight + offsetY, radius, radius, shadow)
        drawBitmap(art, left, top, Paint(Paint.FILTER_BITMAP_FLAG))
    }
    return out
}

/** La inicial del juego, en el sitio de una carátula que falta. */
private fun Canvas.drawInitial(name: String, area: RectF, color: Int) {
    val initial = name.firstOrNull(Char::isLetterOrDigit)?.uppercase() ?: "?"
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = min(area.width(), area.height()) * 0.5f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    drawText(initial, area.centerX(), area.centerY() - (paint.ascent() + paint.descent()) / 2, paint)
}

// ---------- Texto

private fun WidgetScene.textPaint(sp: Int, title: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
    textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp.toFloat(), context.resources.displayMetrics)
    typeface = Typeface.create(if (title) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
    if (title) letterSpacing = -0.013f
}

/** Alto en dp de una línea sin el margen de la fuente, con 1 px de margen frente al redondeo del lanzador. */
private fun WidgetScene.lineHeight(paint: Paint): Float = paint.fontMetricsInt.let { (it.descent - it.ascent + 1) / px(1) }

private class BacklogTextFit(val label: Boolean, val platforms: Boolean, val more: Boolean, val titleSp: Int, val titleLines: Int)

/**
 * Elige, midiendo, el nombre más grande que cabe entero (hasta 3 líneas) junto a lo demás. Si no cabe todo se quita, por
 * este orden: los que quedan en la cola, el rótulo (si hay iconos de plataforma) y las plataformas.
 */
private fun WidgetScene.fitBacklogText(
    spec: BacklogSpec, name: String, hasPlatforms: Boolean, hasMore: Boolean, width: Float, free: Float,
): BacklogTextFit {
    val line = lineHeight(textPaint(LABEL_SP))
    val platformsHeight = if (hasPlatforms) LOGO_DP.toFloat() else line
    val sizes = (spec.title downTo spec.minTitle).toList()
    val pixels = px(width).toInt().coerceAtLeast(1)
    val words = name.split(' ').filter(String::isNotEmpty)
    val titles = sizes.map { sp ->
        val paint = textPaint(sp, title = true)
        val layout = StaticLayout.Builder.obtain(name, 0, name.length, paint, pixels)
            .setIncludePad(false).setUseLineSpacingFromFallbacks(true)
            .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED).build()
        layout to words.all { paint.measureText(it) <= pixels }
    }
    val options = buildList {
        if (hasMore) add(BacklogTextFit(label = true, platforms = true, more = true, 0, 0))
        add(BacklogTextFit(label = true, platforms = true, more = false, 0, 0))
        if (hasPlatforms) add(BacklogTextFit(label = false, platforms = true, more = false, 0, 0))
        add(BacklogTextFit(label = true, platforms = false, more = false, 0, 0))
        add(BacklogTextFit(label = false, platforms = false, more = false, 0, 0))
    }
    for (option in options) {
        val rest = (if (option.label) line + spec.titleTop else 0f) +
            (if (option.platforms) spec.titleBottom + platformsHeight else 0f) +
            (if (option.more) (spec.moreTop ?: 0) + line else 0f)
        for ((i, sp) in sizes.withIndex()) {
            val (layout, wholeWords) = titles[i]
            val smallest = i == sizes.lastIndex
            val lines = layout.lineCount
            // Solo en el tamaño menor se acepta cortar el nombre, y nunca a 1 línea solo por mantener «más en la cola».
            if (!smallest && (lines > 3 || !wholeWords)) continue
            val minLines = if (option.more) min(lines, 2) else 1
            val shown = if (smallest) min(lines, 3) downTo minLines else lines..lines
            val fitting = shown.firstOrNull { rest + layout.getLineTop(it) / px(1) <= free } ?: continue
            return BacklogTextFit(option.label, option.platforms, option.more, sp, fitting)
        }
    }
    return BacklogTextFit(label = false, platforms = false, more = false, spec.minTitle, 1)
}

private fun RemoteViews.backlogText(
    scene: WidgetScene, spec: BacklogSpec, data: BacklogWidgetData, textWidth: Float, freeHeight: Float,
) {
    val hasPlatforms = data.next.platforms.isNotEmpty()
    val fit = scene.fitBacklogText(
        spec, data.next.name, hasPlatforms = hasPlatforms, hasMore = spec.moreTop != null && data.waiting > 0,
        width = textWidth, free = freeHeight,
    )
    val text = scene.palette.text.toArgb()
    val muted = scene.palette.textMuted.toArgb()
    val paint = scene.textPaint(LABEL_SP)

    /** El primero de [options], de más largo a más corto, que cabe en una línea. */
    fun put(viewId: Int, vararg options: String) {
        setTextViewText(viewId, options.firstOrNull { paint.measureText(it) <= scene.px(textWidth) } ?: options.last())
        setTextColor(viewId, muted)
    }
    fun string(id: Int, vararg args: Any) = scene.context.getString(id, *args)

    put(R.id.widget_backlog_label, string(R.string.widget_backlog_next), string(R.string.widget_backlog_next_short))
    show(R.id.widget_backlog_label, fit.label)

    val logos = ((textWidth + LOGO_GAP_DP) / (LOGO_DP + LOGO_GAP_DP)).toInt().coerceIn(0, PLATFORM_VIEWS.size)
    val visiblePlatforms = if (fit.platforms) data.next.platforms.take(logos) else emptyList()
    val showPlatforms = visiblePlatforms.isNotEmpty()
    val showUndecided = fit.platforms && !hasPlatforms

    setTextViewText(R.id.widget_backlog_title, data.next.name)
    setTextColor(R.id.widget_backlog_title, text)
    setTextViewTextSize(R.id.widget_backlog_title, TypedValue.COMPLEX_UNIT_SP, fit.titleSp.toFloat())
    setInt(R.id.widget_backlog_title, "setMaxLines", fit.titleLines)
    setViewPadding(
        R.id.widget_backlog_title, 0, if (fit.label) scene.px(spec.titleTop).roundToInt() else 0, 0,
        if (showPlatforms || showUndecided) scene.px(spec.titleBottom).roundToInt() else 0,
    )
    setOnClickPendingIntent(R.id.widget_backlog_title, scene.gameLink(data.next))

    show(R.id.widget_backlog_platforms, showPlatforms)
    PLATFORM_VIEWS.forEachIndexed { i, viewId ->
        val platform = visiblePlatforms.getOrNull(i)
        show(viewId, platform != null)
        if (platform != null) {
            setPlatformIcon(viewId, platform, text)
            setContentDescription(viewId, BacklogPlatforms.label(platform))
        } else {
            setImageViewResource(viewId, 0)
            setContentDescription(viewId, null)
        }
    }
    put(
        R.id.widget_backlog_undecided,
        string(R.string.widget_backlog_undecided), string(R.string.widget_backlog_undecided_short),
    )
    show(R.id.widget_backlog_undecided, showUndecided)

    val more = listOf(R.string.widget_backlog_more, R.string.widget_backlog_more_short, R.string.widget_backlog_more_shortest)
        .drop(if (data.waiting == 1) 1 else 0).map { string(it, data.waiting) }
    put(R.id.widget_backlog_more, *more.toTypedArray())
    setViewPadding(R.id.widget_backlog_more, 0, scene.px(spec.moreTop ?: 0).roundToInt(), 0, 0)
    show(R.id.widget_backlog_more, fit.more)
}
