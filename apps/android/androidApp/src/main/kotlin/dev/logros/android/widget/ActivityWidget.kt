package dev.logros.android.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import dev.logros.android.R
import dev.logros.ui.nav.Dest
import dev.logros.ui.settings.HomeWidget
import dev.logros.ui.widget.ActivityWidgetData
import dev.logros.ui.widget.WidgetUnlock
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Texto secundario y pista de la barra sobre el arte: algo más claros que los de la paleta. */
private const val MUTED_ON_ART = 0xFFB9C3C8.toInt()
private const val TRACK_ON_ART = 0x33FFFFFF

/** Sello (42) y su separación. */
private const val SEAL_SPACE = 54

/** Logotipo de plataforma (16) y su separación. */
private const val PLATFORM_SPACE = 24

/** Lo que asoma el trofeo por fuera del icono, a la derecha y abajo. */
private const val TROPHY_RIGHT = 6
private const val TROPHY_BOTTOM = 5

private val unlockViews = listOf(R.id.widget_activity_unlock_1, R.id.widget_activity_unlock_2, R.id.widget_activity_unlock_3)
private val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

/** El último juego con actividad sobre su propio arte, siempre oscuro, como el destacado de Inicio. */
internal suspend fun renderActivity(scene: WidgetScene, data: ActivityWidgetData): RemoteViews = coroutineScope {
    val plan = scene.activityPlan(data)
    val background = async { scene.activityBackground(data, plan) }
    val logo = async {
        scene.images.load(
            data.logoUrl,
            scene.px(plan.logoWidth).roundToInt().coerceAtLeast(1),
            scene.px(plan.logoHeight).roundToInt().coerceAtLeast(1),
            fit = true,
        )?.let { scene.fitLogo(it, plan.logoWidth, plan.logoHeight) }
    }
    val icons = data.unlocks.take(plan.unlocks).map { async { scene.unlockIcon(it, plan.iconSize) } }

    scene.views(plan.layout).apply {
        setImageViewBitmap(R.id.widget_bg, background.await())
        setOnClickPendingIntent(android.R.id.background, scene.link(Dest.GameDetail(data.key)))
        setPadding(scene, R.id.widget_activity_head, plan.head)
        setPadding(scene, R.id.widget_activity_foot, plan.foot)
        setHeadline(scene, data.title, logo.await(), plan)
        setProgress(scene, data, plan.progress)
        if (plan.stacked) {
            show(R.id.widget_activity_sync, plan.sync)
            setOnClickPendingIntent(R.id.widget_activity_sync, scene.sync(HomeWidget.ACTIVITY))
            setUnlocks(scene, data.unlocks, icons.awaitAll(), plan)
        }
    }
}

// --- Reparto del hueco (todo en dp) ---

private class Insets(val left: Int, val top: Int, val right: Int, val bottom: Int)

/** El avance en el pie. [width] es el de la barra y, como mínimo, el del texto. */
private class ProgressPlan(val textSize: Int, val platform: Boolean, val seal: Boolean, val text: Boolean, val width: Int) {
    val total: Int get() = width + if (seal) SEAL_SPACE else 0
}

private class ActivityPlan(
    val format: WidgetFormat,
    val layout: Int,
    val head: Insets,
    val foot: Insets,
    val headWidth: Int,
    val headHeight: Int,
    val logoWidth: Int,
    val logoHeight: Int,
    val titleSize: Int,
    val progress: ProgressPlan,
    val unlocks: Int = 0,
    val iconSize: Int = 0,
    /** En LARGE, lo que sobra a la izquierda de los logros para que queden pegados a la derecha. */
    val unlocksStart: Int = 0,
    val sync: Boolean = false,
) {
    /** El pie va debajo del título y no a su lado. */
    val stacked: Boolean get() = layout != R.layout.widget_activity_small
}

private fun WidgetScene.activityPlan(data: ActivityWidgetData): ActivityPlan = when (format) {
    WidgetFormat.LARGE -> largePlan(data)
    WidgetFormat.MEDIUM -> mediumPlan(data)
    WidgetFormat.SMALL -> smallPlan(data)
}

private fun WidgetScene.largePlan(data: ActivityWidgetData): ActivityPlan {
    val room = (box.width - 24 - 20).coerceAtLeast(1)
    val icon = 48
    val latest = data.unlocks.firstOrNull()
    val nameWidth = latest?.let { min(180, max(textWidth(it.name, 14), textWidth(it.agoText, 13, Typeface.DEFAULT))) } ?: 0

    /** Lo que ocupan [n] logros si el texto del primero mide [text]. */
    fun unlocksWidth(n: Int, text: Int) = if (n <= 0) 0 else icon + 10 + text + if (n > 1) 16 + (n - 1) * icon + (n - 2) * 10 else 0

    var progress = progressPlan(data, room, minWidth = 196)
    var unlocks = 0
    if (latest != null) {
        val tight = progressPlan(data, room, minWidth = 130)
        val textFloor = min(nameWidth, 120)
        // Antes de quitar un logro se acorta la barra.
        search@ for (n in data.unlocks.size.coerceAtMost(unlockViews.size) downTo 1) {
            for (option in listOf(progress, tight)) {
                if (option.total + 20 + unlocksWidth(n, textFloor) <= room) {
                    progress = option
                    unlocks = n
                    break@search
                }
            }
        }
    }
    val unlocksStart = (room - progress.total - unlocksWidth(unlocks, nameWidth)).coerceAtLeast(20)

    val progressH = max(if (progress.seal) 42 else 0, progressHeight(progress, data))
    val textH = if (unlocks > 0) 2 * lineHeight(14) + 1 + lineHeight(13) else 0
    val footHeight = max(progressH, if (unlocks > 0) max(icon + 2 * TROPHY_BOTTOM, textH) else 0)
    val footBottom = (42 - footHeight / 2).coerceAtLeast(8)
    val visualTop = max(progressH, if (unlocks > 0) max(icon + TROPHY_BOTTOM, textH) else 0)
    val top = if (box.height < 190) 14 else 22
    val bottom = footBottom + visualTop + if (box.height < 190) 10 else 18
    val headHeight = (box.height - top - bottom).coerceAtLeast(16)
    val headWidth = min(room - 50, max(350, (box.width * 0.45f).toInt()))
        .coerceAtMost((box.width * 0.6f).toInt()).coerceAtLeast(16)
    val logoHeight = min(headHeight, max(104, headHeight / 2)).coerceAtMost(140).coerceAtLeast(1)
    return ActivityPlan(
        format, R.layout.widget_activity_large,
        head = Insets(24, top, (box.width - 24 - headWidth).coerceAtLeast(0), bottom),
        foot = Insets(24, 0, if (unlocks > 0) 20 - TROPHY_RIGHT else 20, footBottom),
        headWidth, headHeight,
        logoWidth = min(headWidth, logoHeight * 250 / 104).coerceAtLeast(1), logoHeight = logoHeight,
        titleSize = 30, progress = progress,
        unlocks = unlocks, iconSize = icon, unlocksStart = unlocksStart, sync = true,
    )
}

private fun WidgetScene.mediumPlan(data: ActivityWidgetData): ActivityPlan {
    val room = (box.width - 20 - 18).coerceAtLeast(1)
    val icon = 42
    val narrow = box.width < 220
    // En un hueco estrecho el botón no cabe al lado del título: va encima o, sin altura, se quita.
    val sync = !narrow || box.height >= 200
    val progress = progressPlan(data, room, minWidth = 130)
    val unlocks = ((room - progress.total - 20 + 12) / (icon + 12)).coerceIn(0, min(data.unlocks.size, unlockViews.size))

    val progressH = max(if (progress.seal) 42 else 0, progressHeight(progress, data))
    val footHeight = if (unlocks > 0) max(progressH, icon + 2 * TROPHY_BOTTOM) else progressH
    val anchor = if (box.height < 180) 14 + footHeight / 2 else 39
    val footBottom = (anchor - footHeight / 2).coerceAtLeast(8)
    val visualTop = if (unlocks > 0) max(progressH, icon + TROPHY_BOTTOM) else progressH
    val top = if (narrow && sync) 50 else if (box.height < 190) 14 else 22
    val bottom = footBottom + visualTop + if (box.height < 210) 10 else 24
    val headHeight = (box.height - top - bottom).coerceAtLeast(16)
    val headWidth = (if (narrow) room else min(box.width - 20 - 56, max(230, (box.width * 0.57f).toInt()))).coerceAtLeast(16)
    val logoHeight = min(headHeight, max(78, headHeight * 2 / 5)).coerceAtMost(110).coerceAtLeast(1)
    return ActivityPlan(
        format, R.layout.widget_activity_medium,
        head = Insets(20, top, (box.width - 20 - headWidth).coerceAtLeast(0), bottom),
        foot = Insets(20, 0, if (unlocks > 0) 18 - TROPHY_RIGHT else 18, footBottom),
        headWidth, headHeight,
        logoWidth = min(headWidth, logoHeight * 190 / 78).coerceAtLeast(1), logoHeight = logoHeight,
        titleSize = 25, progress = progress, unlocks = unlocks, iconSize = icon, sync = sync,
    )
}

private fun WidgetScene.smallPlan(data: ActivityWidgetData): ActivityPlan {
    val room = (box.width - 40).coerceAtLeast(1)
    val headFloor = 96
    // Al lado del título si le queda sitio; el sello es lo primero que sobra.
    val beside = listOf(true, false)
        .map { seal -> progressPlan(data, Int.MAX_VALUE, minWidth = 118, allowSeal = seal) }
        .firstOrNull { room - it.total - 16 >= headFloor }
    if (beside != null) {
        val headWidth = (room - beside.total - 16).coerceAtLeast(16)
        val headHeight = (box.height - 28).coerceAtLeast(16)
        val logoHeight = min(headHeight, max(64, box.height / 2)).coerceAtMost(84).coerceAtLeast(1)
        return ActivityPlan(
            format, R.layout.widget_activity_small,
            head = Insets(20, 14, (box.width - 20 - headWidth).coerceAtLeast(0), 14),
            foot = Insets(0, 0, 20, 0),
            headWidth, headHeight,
            logoWidth = min(headWidth, logoHeight * 140 / 64).coerceAtLeast(1), logoHeight = logoHeight,
            titleSize = 22, progress = beside,
        )
    }
    // Estrecho: el avance va debajo; sin altura para el texto, queda solo la barra (si el juego tiene logros).
    val stackedRoom = (box.width - 32).coerceAtLeast(16)
    val full = progressPlan(data, stackedRoom, minWidth = 118, allowSeal = false, text = true)
    val barOnly = progressPlan(data, stackedRoom, minWidth = 118, allowSeal = false, text = false)
    val minTitleHeight = if (data.fraction != null) 34 else lineHeight(14)
    val stacked = if (data.fraction == null || box.height - 12 - 12 - progressHeight(full, data) - 8 >= minTitleHeight) {
        full
    } else {
        barOnly
    }
    val bottom = 12 + progressHeight(stacked, data) + 8
    val headHeight = (box.height - 12 - bottom).coerceAtLeast(16)
    val logoHeight = headHeight.coerceAtMost(84).coerceAtLeast(1)
    return ActivityPlan(
        format, R.layout.widget_activity_medium,
        head = Insets(16, 12, 16, bottom),
        foot = Insets(16, 0, 16, 12),
        headWidth = stackedRoom, headHeight = headHeight,
        logoWidth = min(stackedRoom, logoHeight * 140 / 64).coerceAtLeast(1), logoHeight = logoHeight,
        titleSize = 20, progress = stacked,
    )
}

/** El avance con todo lo que quepa en [room]: cede primero el sello, luego el tamaño y al final el logotipo. */
private fun WidgetScene.progressPlan(
    data: ActivityWidgetData, room: Int, minWidth: Int, allowSeal: Boolean = true, text: Boolean = true,
): ProgressPlan {
    val safeRoom = room.coerceAtLeast(1)
    if (!text) return ProgressPlan(13, platform = false, seal = false, text = false, width = safeRoom)
    val seal = allowSeal && data.completed
    fun option(size: Int, platform: Boolean, seal: Boolean) = ProgressPlan(
        size, platform, seal, text = true,
        width = textWidth(data.progressText, size) + if (platform) PLATFORM_SPACE else 0,
    )
    val options = listOf(option(15, true, seal), option(15, true, false), option(13, true, false), option(13, false, false))
    val best = options.firstOrNull { it.total <= safeRoom } ?: options.last()
    val free = (safeRoom - if (best.seal) SEAL_SPACE else 0).coerceAtLeast(1)
    // Si va a quedar solo en la fila, la barra la llena.
    val width = if (safeRoom < 220) free else max(best.width, minWidth).coerceAtMost(free)
    return ProgressPlan(best.textSize, best.platform, best.seal, text = true, width = width.coerceAtLeast(1))
}

private fun WidgetScene.progressHeight(progress: ProgressPlan, data: ActivityWidgetData): Int {
    val text = if (progress.text) max(16, lineHeight(progress.textSize)) else 0
    val bar = if (data.fraction != null) 6 else 0
    return text + bar + if (progress.text && data.fraction != null) 8 else 0
}

// --- Medida de los textos, con la letra del sistema ---

private fun WidgetScene.textPx(sp: Int): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp.toFloat(), context.resources.displayMetrics)

private fun WidgetScene.textPaint(sp: Int, face: Typeface) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
    textSize = textPx(sp)
    typeface = face
}

/** Con dos puntos de margen: el lanzador puede redondear distinto. */
private fun WidgetScene.textWidth(text: String, sp: Int, face: Typeface = medium): Int =
    ceil(textPaint(sp, face).measureText(text) / px(1)).toInt() + 2

private fun WidgetScene.lineHeight(sp: Int): Int = ceil(textPx(sp) * 1.20f / px(1)).toInt()

/** El mayor tamaño con el que el título cabe en dos líneas sin partir palabras, y las líneas que admite el hueco. */
private fun WidgetScene.fitTitle(title: String, plan: ActivityPlan): Pair<Int, Int> {
    val width = px(plan.headWidth).toInt().coerceAtLeast(1)
    val height = px(plan.headHeight)
    val words = title.split(' ')
    for (size in plan.titleSize downTo 14) {
        val paint = textPaint(size, medium).apply { letterSpacing = -0.013f }
        if (words.any { paint.measureText(it) > width }) continue
        val layout = StaticLayout.Builder.obtain(title, 0, title.length, paint, width)
            .setIncludePad(false).setUseLineSpacingFromFallbacks(true)
            .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED).build()
        if (layout.lineCount <= 2 && layout.height <= height) return size to 2
    }
    return 14 to if (px(2 * lineHeight(14)) <= height) 2 else 1
}

/** Copia escalada del logo dentro de su hueco en píxeles exactos, sin mutar la caché de Coil. */
private fun WidgetScene.fitLogo(bitmap: Bitmap, maxWidthDp: Int, maxHeightDp: Int): Bitmap {
    val maxW = px(maxWidthDp).coerceAtLeast(1f)
    val maxH = px(maxHeightDp).coerceAtLeast(1f)
    val scale = min(maxW / bitmap.width.coerceAtLeast(1), maxH / bitmap.height.coerceAtLeast(1))
    val w = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
    val h = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
    return createBitmap(w, h).apply {
        density = Bitmap.DENSITY_NONE
        Canvas(this).drawBitmap(bitmap, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
    }
}

// --- Contenido ---

private fun RemoteViews.setPadding(scene: WidgetScene, viewId: Int, insets: Insets) = setViewPadding(
    viewId, scene.px(insets.left).roundToInt(), scene.px(insets.top).roundToInt(),
    scene.px(insets.right).roundToInt(), scene.px(insets.bottom).roundToInt(),
)

private fun RemoteViews.setHeadline(scene: WidgetScene, title: String, logo: Bitmap?, plan: ActivityPlan) {
    show(R.id.widget_activity_logo, logo != null)
    show(R.id.widget_activity_title, logo == null)
    if (logo != null) {
        setImageViewBitmap(R.id.widget_activity_logo, logo)
        setContentDescription(R.id.widget_activity_logo, title)
    } else {
        setImageViewResource(R.id.widget_activity_logo, 0)
        setContentDescription(R.id.widget_activity_logo, null)
        val (size, lines) = scene.fitTitle(title, plan)
        setTextViewText(R.id.widget_activity_title, title)
        setTextViewTextSize(R.id.widget_activity_title, TypedValue.COMPLEX_UNIT_SP, size.toFloat())
        setInt(R.id.widget_activity_title, "setMaxLines", lines)
        setTextColor(R.id.widget_activity_title, scene.stage.text.toArgb())
    }
}

private fun RemoteViews.setProgress(scene: WidgetScene, data: ActivityWidgetData, progress: ProgressPlan) {
    val text = scene.stage.text.toArgb()
    val fraction = data.fraction
    show(R.id.widget_activity_seal, progress.seal)
    show(R.id.widget_activity_progress_row, progress.text)
    setViewPadding(R.id.widget_activity_progress_row, 0, 0, 0, if (fraction != null) scene.px(8).roundToInt() else 0)
    show(R.id.widget_activity_platform, progress.platform)
    setPlatformIcon(R.id.widget_activity_platform, data.key.platform, text)
    setTextViewText(R.id.widget_activity_progress, data.progressText)
    setTextViewTextSize(R.id.widget_activity_progress, TypedValue.COMPLEX_UNIT_SP, progress.textSize.toFloat())
    setTextColor(R.id.widget_activity_progress, text)
    show(R.id.widget_activity_bar, fraction != null)
    if (fraction != null) {
        val bar = scene.bar(
            progress.width.coerceAtLeast(1), 6, fraction, scene.stage.accentLine.toArgb(), TRACK_ON_ART, foil = data.completed,
        ).apply { density = Bitmap.DENSITY_NONE }
        setImageViewBitmap(R.id.widget_activity_bar, bar)
    } else {
        setImageViewResource(R.id.widget_activity_bar, 0)
    }
}

private fun RemoteViews.setUnlocks(scene: WidgetScene, unlocks: List<WidgetUnlock>, icons: List<Bitmap>, plan: ActivityPlan) {
    show(R.id.widget_activity_unlocks, icons.isNotEmpty())
    unlockViews.forEachIndexed { i, view ->
        val icon = icons.getOrNull(i)
        show(view, icon != null)
        if (icon != null) {
            setImageViewBitmap(view, icon)
            setContentDescription(view, unlocks[i].name)
            setOnClickPendingIntent(view, scene.link(Dest.GameDetail(unlocks[i].key)))
        } else {
            setImageViewResource(view, 0)
            setContentDescription(view, null)
        }
    }
    if (plan.format == WidgetFormat.LARGE && icons.isNotEmpty()) {
        val latest = unlocks.first()
        setViewPadding(R.id.widget_activity_unlocks, scene.px(plan.unlocksStart).roundToInt(), 0, 0, 0)
        setTextViewText(R.id.widget_activity_unlock_name, latest.name)
        setTextColor(R.id.widget_activity_unlock_name, scene.stage.text.toArgb())
        setTextViewText(R.id.widget_activity_unlock_ago, latest.agoText)
        setTextColor(R.id.widget_activity_unlock_ago, MUTED_ON_ART)
        setOnClickPendingIntent(R.id.widget_activity_unlock_text, scene.link(Dest.GameDetail(latest.key)))
    }
}

/** El icono con su trofeo. Lleva arriba el mismo aire que el trofeo ocupa abajo, para centrarse por el icono. */
private suspend fun WidgetScene.unlockIcon(unlock: WidgetUnlock, size: Int): Bitmap {
    val side = px(size).roundToInt().coerceAtLeast(1)
    val art = images.load(unlock.iconUrl, side, side)
    val out = createBitmap(
        px(size + TROPHY_RIGHT).roundToInt().coerceAtLeast(1),
        px(size + 2 * TROPHY_BOTTOM).roundToInt().coerceAtLeast(1),
    ).apply { density = Bitmap.DENSITY_NONE }
    val canvas = Canvas(out)
    val top = px(TROPHY_BOTTOM)
    val radius = px(11)
    val edge = px(size)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    if (art != null) {
        canvas.drawBitmap(tile(art, size, size, 11), 0f, top, null)
    } else {
        paint.color = stage.surfaceRaised.toArgb()
        canvas.drawRoundRect(0f, top, edge, top + edge, radius, radius, paint)
        val inset = edge * 0.28f
        canvas.drawIcon(this, platformIcon(unlock.key.platform), RectF(inset, top + inset, edge - inset, top + edge - inset))
    }
    val half = px(0.5f)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = px(1)
    paint.color = Color.WHITE.alpha(0.18f)
    canvas.drawRoundRect(half, top + half, edge - half, top + edge - half, radius - half, radius - half, paint)

    unlock.tier?.let { tier ->
        val disc = px(24)
        val left = out.width - disc
        val discTop = out.height - disc
        paint.style = Paint.Style.FILL
        paint.color = stage.background.toArgb()
        canvas.drawCircle(left + disc / 2, discTop + disc / 2, disc / 2, paint)
        val inset = px(3)
        canvas.drawIcon(this, trophyIcon(tier), RectF(left + inset, discTop + inset, left + disc - inset, discTop + disc - inset))
    }
    return out
}

private fun Canvas.drawIcon(scene: WidgetScene, resource: Int, target: RectF) {
    val icon = ContextCompat.getDrawable(scene.context, resource) ?: return
    icon.setBounds(target.left.roundToInt(), target.top.roundToInt(), target.right.roundToInt(), target.bottom.roundToInt())
    icon.draw(this)
}

// --- Fondo ---

private suspend fun WidgetScene.activityBackground(data: ActivityWidgetData, plan: ActivityPlan): Bitmap {
    val large = format == WidgetFormat.LARGE
    // card() reduce los huecos enormes: no hace falta más imagen que esa.
    fun side(dp: Float) = (px(dp) * cardScale).roundToInt().coerceAtLeast(1)
    val hero = images.load(data.heroUrl, side(box.width.toFloat()), side(box.height.toFloat()))
    val squareShare = if (large) 0.74f else 0.86f
    val square = if (hero != null) null else images.load(data.imageUrl, side(box.width * squareShare), side(box.height.toFloat()))
    val glare = (hero ?: square)?.glare() ?: 0f

    return card(stage.background.toArgb()) { w, h ->
        when {
            hero != null -> drawCropped(
                hero, RectF(0f, 0f, w, h),
                focusX = if (format == WidgetFormat.MEDIUM) 0.68f else 0.5f,
                focusY = if (format == WidgetFormat.SMALL) 0.6f else 0.5f,
            )
            square != null -> {
                drawCropped(square.blurred(), RectF(0f, 0f, w, h), paint = Paint().apply {
                    alpha = 191
                    colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.2f) })
                })
                drawFaded(square, RectF(w * (1 - squareShare), 0f, w, h))
            }
        }
        if (hero != null || square != null) drawVeils(w, h, stage.background.toArgb(), format, plan.stacked, glare)
        drawGlow(this, w, h, if (hero != null || square != null) 0.14f else 0.34f)
        if (data.completed) drawFoilFrame(this, w, h)
    }
}

/** [bitmap] llenando [target] y fundido por la izquierda. */
private fun Canvas.drawFaded(bitmap: Bitmap, target: RectF) {
    saveLayer(target, null)
    // En panorámico conserva el centro de la escena, por debajo del rótulo de la portada.
    val crop = target.width() * bitmap.height / (target.height() * bitmap.width)
    drawCropped(bitmap, target, focusY = if (crop > 2f) 0.63f else 0.48f)
    drawRect(target, Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        shader = LinearGradient(
            target.left, 0f, target.left + target.width() * 0.22f, 0f, Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP,
        )
    })
    restore()
}

/** Los velos que dan contraste a la izquierda y al pie; con arte claro ([glare] 1) son más densos. */
private fun Canvas.drawVeils(w: Float, h: Float, color: Int, format: WidgetFormat, stacked: Boolean, glare: Float) {
    fun veil(vertical: Boolean, stops: FloatArray, dark: FloatArray, bright: FloatArray) {
        val colors = IntArray(stops.size) { color.alpha(dark[it] + (bright[it] - dark[it]) * glare) }
        drawRect(0f, 0f, w, h, Paint().apply {
            shader = LinearGradient(0f, 0f, if (vertical) 0f else w, if (vertical) h else 0f, colors, stops, Shader.TileMode.CLAMP)
        })
    }
    when {
        format == WidgetFormat.LARGE -> {
            veil(false, floatArrayOf(0f, 0.29f, 0.55f, 0.72f), floatArrayOf(0.84f, 0.56f, 0.08f, 0f), floatArrayOf(0.92f, 0.80f, 0.28f, 0.04f))
            veil(true, floatArrayOf(0.56f, 0.80f, 1f), floatArrayOf(0f, 0.32f, 0.76f), floatArrayOf(0f, 0.72f, 0.87f))
        }
        stacked -> {
            veil(false, floatArrayOf(0f, 0.44f, 0.80f), floatArrayOf(0.78f, 0.34f, 0f), floatArrayOf(0.90f, 0.71f, 0.10f))
            veil(true, floatArrayOf(0.55f, 0.80f, 1f), floatArrayOf(0f, 0.38f, 0.82f), floatArrayOf(0f, 0.72f, 0.90f))
        }
        else -> veil(false, floatArrayOf(0f, 0.50f, 1f), floatArrayOf(0.74f, 0.23f, 0.42f), floatArrayOf(0.87f, 0.61f, 0.72f))
    }
}

/** 0 si el arte es oscuro, 1 si tiene zonas claras donde va el texto blanco (todo menos la esquina superior derecha). */
private fun Bitmap.glare(): Float {
    val small = scale(8, 4)
    var brightest = 0.0
    for (y in 0 until small.height) for (x in 0 until if (y < 2) 6 else 8) {
        brightest = max(brightest, ColorUtils.calculateLuminance(small.getPixel(x, y) or Color.BLACK))
    }
    return ((brightest.toFloat() - 0.12f) / 0.30f).coerceIn(0f, 1f)
}
