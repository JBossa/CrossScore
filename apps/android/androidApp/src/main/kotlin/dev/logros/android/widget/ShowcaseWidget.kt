package dev.logros.android.widget

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import dev.logros.android.R
import dev.logros.ui.nav.Dest
import dev.logros.ui.settings.HomeWidget
import dev.logros.ui.sync.platformLabel
import dev.logros.ui.theme.lineOf
import dev.logros.ui.widget.ShowcaseWidgetData
import dev.logros.ui.widget.WidgetShowcaseGame
import dev.logros.ui.widget.WidgetShowcasePlatform
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Vitrina de coleccionista adaptable: fondo atmosférico teñido por el último juego al 100 %, marco fino de foil,
 * abanico/tríptico de portadas con profundidad sobre una repisa luminosa y bandeja translúcida inferior con las
 * plataformas vinculadas.
 */
internal suspend fun renderShowcase(scene: WidgetScene, data: ShowcaseWidgetData): RemoteViews {
    val renderer = ShowcaseRenderer(scene, data)
    return when (scene.format) {
        WidgetFormat.LARGE -> renderer.large()
        WidgetFormat.MEDIUM -> renderer.medium()
        WidgetFormat.SMALL -> renderer.small()
    }
}

private class ShowcasePlan(
    val minScale: Float,
    val covers: Int,
    val accounts: Boolean = true,
    val dockHorizontal: Boolean = true,
    val counts: Boolean = true,
    val subsets: Boolean = false,
    val shortUnit: Boolean = false,
)

private class FanSlot(
    val gameIndex: Int,
    val cardW: Float,
    val cardH: Float,
    val angleDeg: Float,
    val isHero: Boolean,
    val leftDp: Float,
    val bottomDp: Float,
    val slotW: Float,
    val slotH: Float,
)

private class FanLayout(val slots: List<FanSlot>, val width: Float, val height: Float)

private class ShowcaseRenderer(private val scene: WidgetScene, private val data: ShowcaseWidgetData) {
    private val w = scene.box.width.toFloat()
    private val h = scene.box.height.toFloat()
    private val games = data.games
    private val accounts = data.platforms
    private val metrics = scene.context.resources.displayMetrics
    private val boldPaint = Paint().apply { typeface = Typeface.create("sans-serif", Typeface.BOLD) }
    private val mediumPaint = Paint().apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val regularPaint = Paint().apply { typeface = Typeface.create("sans-serif", Typeface.NORMAL) }

    private val unitFull = scene.context.getString(
        if (data.total == 1) R.string.widget_showcase_completed_one else R.string.widget_showcase_completed,
    )
    private val unitShort = scene.context.getString(R.string.widget_showcase_completed_short)
    private val subsetsLabel = if (data.subsets > 0) {
        scene.context.getString(
            if (data.subsets == 1) R.string.widget_showcase_subsets_one else R.string.widget_showcase_subsets,
            data.subsetsText,
        )
    } else null

    private val maxScale = (h / 258f).coerceIn(0.95f, 1.15f)
    private val strong get() = scene.palette.text.toArgb()
    private val muted get() = scene.palette.textMuted.toArgb()
    private val pillBg get() = if (scene.palette.isDark) R.drawable.widget_showcase_pill_dark else R.drawable.widget_showcase_pill_light
    private val dockBg get() = if (scene.palette.isDark) R.drawable.widget_showcase_dock_dark else R.drawable.widget_showcase_dock_light
    private val shelfRes get() = if (scene.palette.isDark) R.drawable.widget_showcase_shelf_dark else R.drawable.widget_showcase_shelf_light

    suspend fun large(): RemoteViews {
        if (h >= 200f) return twoRow(maxCovers = min(5, max(3, games.size)))
        return oneRow()
    }

    suspend fun medium(): RemoteViews {
        if (w < 250f && h >= w) return narrow()
        return twoRow(maxCovers = min(3, max(1, games.size)))
    }

    /** Vitrina principal de dos filas: escenario con monumento + tríptico/abanico arriba, bandeja de cristal abajo. */
    private suspend fun twoRow(maxCovers: Int): RemoteViews = coroutineScope {
        val side = if (w < 340f) 11f else if (w >= 560f) 16f else 13f
        val padTop = if (h < 195f) 8f else 10f
        val padBottom = if (h < 195f) 8f else 10f
        val room = w - side * 2
        val wide = w >= 560f
        val heroBaseH = if (wide) 126f else 118f
        val dockAvatarH = if (wide) 36f else 33f
        val stackAvatarH = 40f

        fun unitFor(plan: ShowcasePlan) = if (plan.shortUnit) unitShort else unitFull

        fun totalBlockW(plan: ShowcasePlan, s: Float): Float {
            val numW = textWidth(data.totalText, 54f * s, boldPaint)
            val unitW = textWidth(unitFor(plan), small(13f, s), mediumPaint)
            val subW = if (plan.subsets && subsetsLabel != null) {
                textWidth(subsetsLabel, small(11f, s), mediumPaint) + 28f
            } else 0f
            return maxOf(numW, unitW, subW) + 6f
        }

        fun totalBlockH(plan: ShowcasePlan, s: Float): Float {
            val base = textHeight(54f * s, boldPaint) + 3f + textHeight(small(13f, s), mediumPaint)
            val sub = if (plan.subsets && subsetsLabel != null) 7f + textHeight(small(11f, s), mediumPaint) + 6f else 0f
            return base + sub + 12f
        }

        fun dockHeight(plan: ShowcasePlan, s: Float): Float {
            if (!plan.accounts || accounts.isEmpty()) return 0f
            val inner = if (plan.dockHorizontal) {
                max(dockAvatarH * s, countRowHeight(small(14.5f, s)))
            } else {
                stackAvatarH * s + if (plan.counts) COUNT_GAP + countRowHeight(small(12.5f, s)) else 0f
            }
            return inner + 12f
        }

        fun accountsFit(plan: ShowcasePlan, s: Float): Boolean {
            if (!plan.accounts || accounts.isEmpty()) return true
            val dockInnerW = room - 12f
            val cell = dockInnerW / accounts.size
            return if (plan.dockHorizontal) {
                accounts.all { dockAvatarH * s + 6f + ICON_WIDTH + textWidth(it.completedText, small(14.5f, s), boldPaint) + 4f <= cell }
            } else {
                accounts.all {
                    stackAvatarH * s + 4f <= cell && (!plan.counts || countWidth(it, small(12.5f, s)) + 4f <= cell)
                }
            }
        }

        val desiredCovers = min(maxCovers, games.size)
        val hasSubsets = subsetsLabel != null
        val plans = buildList {
            if (desiredCovers > 0) {
                for (c in desiredCovers downTo 1) {
                    if (hasSubsets) add(ShowcasePlan(0.76f, covers = c, dockHorizontal = true, subsets = true))
                    add(ShowcasePlan(0.72f, covers = c, dockHorizontal = true))
                    if (hasSubsets) add(ShowcasePlan(0.68f, covers = c, dockHorizontal = false, subsets = true))
                    add(ShowcasePlan(0.64f, covers = c, dockHorizontal = false))
                    add(ShowcasePlan(0.60f, covers = c, dockHorizontal = false, shortUnit = true))
                }
                add(ShowcasePlan(0.56f, covers = min(desiredCovers, 2), dockHorizontal = false, counts = false, shortUnit = true))
                add(ShowcasePlan(0.52f, covers = min(desiredCovers, 2), accounts = false, shortUnit = true))
            } else {
                if (hasSubsets) add(ShowcasePlan(0.80f, covers = 0, dockHorizontal = true, subsets = true))
                add(ShowcasePlan(0.74f, covers = 0, dockHorizontal = true))
                add(ShowcasePlan(0.66f, covers = 0, dockHorizontal = false))
                add(ShowcasePlan(0.56f, covers = 0, accounts = false, shortUnit = true))
            }
        }

        val galleryTopPad = if (h < 220f) 22f else 20f
        val galleryBottomPad = if (h < 220f) 8f else 12f
        val (plan, s) = fit(plans) { plan, s ->
            val shown = min(plan.covers, games.size)
            val fan = if (shown > 0) buildFan(shown, heroBaseH * s) else null
            val galleryW = fan?.width ?: min(120f, room * 0.46f)
            val galleryH = if (fan != null) galleryTopPad + fan.height + SHELF_HEIGHT + galleryBottomPad else 60f
            val dockH = dockHeight(plan, s)
            val dockGap = if (dockH > 0f) 6f else 0f
            val stageH = max(totalBlockH(plan, s), galleryH)
            accountsFit(plan, s) &&
                totalBlockW(plan, s) + 10f + galleryW <= room &&
                padTop + stageH + dockGap + dockH + padBottom <= h
        } ?: return@coroutineScope narrow()

        val shown = min(plan.covers, games.size)
        val fan = if (shown > 0) buildFan(shown, heroBaseH * s) else null
        val showAccounts = plan.accounts && accounts.isNotEmpty()
        val showSubsets = plan.subsets && subsetsLabel != null

        val backdropDeferred = async { loadBackdrop() }
        val fanDeferred = async { fan?.let { loadFanBitmaps(it) } }
        val avatarsDeferred = async {
            if (!showAccounts) emptyList()
            else {
                val avSize = if (plan.dockHorizontal) dockAvatarH * s else stackAvatarH * s
                avatars(avSize, 2.2f * s)
            }
        }
        val backdrop = backdropDeferred.await()
        val fanBitmaps = fanDeferred.await()
        val avatarBitmaps = avatarsDeferred.await()

        val leftW = totalBlockW(plan, s)
        val spareLeft = ((room - leftW - (fan?.width ?: 120f) - 10f) * 0.35f).coerceIn(0f, 18f)

        base(R.layout.widget_showcase_medium, backdrop).apply {
            pad(R.id.showcase_content, side, padTop, side, padBottom)
            pad(R.id.showcase_total_box, spareLeft, 8f, spareLeft * 0.4f, 0f)
            setTotalBlock(54f * s, small(13f, s), unitFor(plan), if (showSubsets) small(11f, s) else null, hasSubsetsView = true)

            pad(R.id.showcase_covers_area, 8f, galleryTopPad, 2f, galleryBottomPad)
            setGallery(fan, fanBitmaps, small(12.5f, s))

            show(R.id.showcase_dock, showAccounts)
            if (showAccounts) {
                setInt(R.id.showcase_dock, "setBackgroundResource", dockBg)
                pad(R.id.showcase_dock, 6f, 5f, 6f, 5f)
                setAccounts(avatarBitmaps, plan.dockHorizontal, if (plan.counts) small(if (plan.dockHorizontal) 14.5f else 12.5f, s) else null)
            } else {
                removeAllViews(R.id.showcase_accounts)
            }
            setSync()
        }
    }

    /** Fila panorámica para huecos anchos y bajos (ej. 620×170). */
    private suspend fun oneRow(): RemoteViews = coroutineScope {
        val side = if (w < 640f) 14f else 18f
        val room = w - side * 2
        val heroBaseH = min(124f, h - 24f).coerceAtLeast(72f)
        val avatarBase = if (accounts.size > 2) 42f else 50f

        fun totalW(plan: ShowcasePlan, s: Float): Float {
            val numW = textWidth(data.totalText, 44f * s, boldPaint)
            val unitW = textWidth(if (plan.shortUnit) unitShort else unitFull, small(12.5f, s), mediumPaint)
            val subW = if (plan.subsets && subsetsLabel != null) textWidth(subsetsLabel, small(10.5f, s), mediumPaint) + 26f else 0f
            return maxOf(numW, unitW, subW)
        }
        fun totalH(plan: ShowcasePlan, s: Float): Float {
            val base = textHeight(44f * s, boldPaint) + 2f + textHeight(small(12.5f, s), mediumPaint)
            val sub = if (plan.subsets && subsetsLabel != null) 6f + textHeight(small(10.5f, s), mediumPaint) + 6f else 0f
            return base + sub
        }
        fun dockCellH(plan: ShowcasePlan, s: Float) = if (!plan.accounts || accounts.isEmpty()) 0f
            else avatarBase * s + (if (plan.counts) COUNT_GAP + countRowHeight(small(12.5f, s)) else 0f) + 14f
        fun syncReserve(plan: ShowcasePlan, s: Float): Float {
            if (!plan.accounts || accounts.isEmpty()) return 0f
            val top = (h - dockCellH(plan, s)) / 2f
            return if (top < SYNC_CLEARANCE) (SYNC_CLEARANCE - side).coerceAtLeast(0f) else 0f
        }

        val maxCovers = min(4, games.size)
        val hasSubsets = subsetsLabel != null
        val plans = buildList {
            for (c in maxCovers downTo 0) {
                if (hasSubsets) add(ShowcasePlan(0.76f, covers = c, dockHorizontal = false, subsets = true))
                add(ShowcasePlan(0.74f, covers = c, dockHorizontal = false))
                add(ShowcasePlan(0.68f, covers = c, dockHorizontal = false, shortUnit = true))
            }
            add(ShowcasePlan(0.60f, covers = min(maxCovers, 3), accounts = false, shortUnit = true))
        }

        val (plan, s) = fit(plans, max = 1f) { plan, s ->
            val shown = min(plan.covers, games.size)
            val fan = if (shown > 0) buildFan(shown, heroBaseH * s) else null
            val cellW = if (plan.accounts && accounts.isNotEmpty()) {
                accounts.maxOf { max(avatarBase * s + 6f, if (plan.counts) countWidth(it, small(12.5f, s)) + 6f else 0f) }
            } else 0f
            val dockW = if (plan.accounts && accounts.isNotEmpty()) 14f + cellW * accounts.size + 12f + syncReserve(plan, s) else 0f
            val neededW = totalW(plan, s) + (if (fan != null) 14f + fan.width else 0f) + dockW
            val neededH = maxOf(totalH(plan, s), if (fan != null) fan.height + SHELF_HEIGHT else 0f, dockCellH(plan, s))
            neededW <= room && neededH <= h - 14f
        } ?: return@coroutineScope twoRow(maxCovers = min(3, games.size))

        val shown = min(plan.covers, games.size)
        val fan = if (shown > 0) buildFan(shown, heroBaseH * s) else null
        val showAccounts = plan.accounts && accounts.isNotEmpty()
        val showSubsets = plan.subsets && subsetsLabel != null

        val backdropDeferred = async { loadBackdrop() }
        val fanDeferred = async { fan?.let { loadFanBitmaps(it) } }
        val avatarsDeferred = async { if (showAccounts) avatars(avatarBase * s, 2.2f * s) else emptyList() }
        val backdrop = backdropDeferred.await()
        val fanBitmaps = fanDeferred.await()
        val avatarBitmaps = avatarsDeferred.await()

        base(R.layout.widget_showcase_large, backdrop).apply {
            pad(R.id.showcase_content, side, 0f, side, 0f)
            setTotalBlock(44f * s, small(12.5f, s), if (plan.shortUnit) unitShort else unitFull,
                if (showSubsets) small(10.5f, s) else null, hasSubsetsView = true)
            pad(R.id.showcase_covers_area, 14f * s, 0f, if (showAccounts) 12f * s else 0f, 0f)
            setGallery(fan, fanBitmaps, small(12f, s))
            show(R.id.showcase_dock, showAccounts)
            if (showAccounts) {
                setInt(R.id.showcase_dock, "setBackgroundResource", dockBg)
                pad(R.id.showcase_dock, 6f, 6f, 6f + syncReserve(plan, s), 6f)
                setAccounts(avatarBitmaps, horizontal = false, if (plan.counts) small(12.5f, s) else null)
            } else {
                removeAllViews(R.id.showcase_accounts)
            }
            setSync()
        }
    }

    /** Vertical para huecos estrechos (ej. 180×240): sello + total arriba, tríptico en abanico al centro, dock abajo. */
    private suspend fun narrow(): RemoteViews = coroutineScope {
        val side = if (w < 170f) 10f else 12f
        val padV = if (h < 180f) 10f else 12f
        val room = w - side * 2
        val count = accounts.size
        fun avatar(s: Float) = if (count == 0) 0f else floor(min(32f * s, (room - 14f - 5f * (count - 1)) / count))
        fun seal(s: Float) = 32f * s
        fun topWidth(plan: ShowcasePlan, s: Float): Float {
            val unit = if (plan.shortUnit) unitShort else unitFull
            val textW = max(textWidth(data.totalText, 30f * s, boldPaint), textWidth(unit, small(11.5f, s), mediumPaint))
            return seal(s) + 6f + textW
        }
        fun topHeight(s: Float) = max(seal(s), textHeight(30f * s, boldPaint) + 2f + textHeight(small(11.5f, s), mediumPaint))

        fun fanFor(covers: Int, s: Float): FanLayout? {
            if (covers <= 0) return null
            val probe = buildFan(covers, 90f * s)
            val fitScale = min(1f, room / probe.width)
            return buildFan(covers, 90f * s * fitScale)
        }

        val maxCovers = min(3, games.size)
        val plans = buildList {
            if (maxCovers > 0) {
                for (c in maxCovers downTo 1) {
                    add(ShowcasePlan(0.76f, covers = c))
                    add(ShowcasePlan(0.66f, covers = c, shortUnit = true))
                }
                add(ShowcasePlan(0.56f, covers = min(maxCovers, 2), accounts = false, shortUnit = true))
            } else {
                add(ShowcasePlan(0.76f, covers = 0))
                add(ShowcasePlan(0.64f, covers = 0, shortUnit = true))
                add(ShowcasePlan(0.54f, covers = 0, accounts = false, shortUnit = true))
            }
        }

        val (plan, s) = fit(plans, max = 1f) { plan, s ->
            val shown = min(plan.covers, games.size)
            val fan = fanFor(shown, s)
            val coverOk = fan == null || fan.height >= 48f
            val avOk = !plan.accounts || count == 0 || avatar(s) >= 18f
            val coversH = if (fan != null) fan.height + SHELF_HEIGHT + 8f else 28f
            val dockH = if (plan.accounts && count > 0) avatar(s) + 12f + 6f else 0f
            coverOk && avOk && topWidth(plan, s) <= w - side - SYNC_EDGE &&
                padV * 2 + topHeight(s) + coversH + dockH <= h
        } ?: (plans.last() to plans.last().minScale)

        val shown = min(plan.covers, games.size)
        val fan = fanFor(shown, s)
        val showAccounts = plan.accounts && count > 0 && avatar(s) >= 18f
        val avSize = if (showAccounts) avatar(s) else 0f
        val coversH = if (fan != null) fan.height + SHELF_HEIGHT + 8f else 28f
        val spare = h - padV * 2 - topHeight(s) - coversH - if (showAccounts) avSize + 14f else 0f
        val miniCounts = showAccounts && miniCountsFit(avSize, spare)

        val backdropDeferred = async { loadBackdrop() }
        val fanDeferred = async { fan?.let { loadFanBitmaps(it) } }
        val avatarsDeferred = async { if (showAccounts) avatars(avSize, 2f * s) else emptyList() }
        val backdrop = backdropDeferred.await()
        val fanBitmaps = fanDeferred.await()
        val avatarBitmaps = avatarsDeferred.await()

        base(R.layout.widget_showcase_narrow, backdrop).apply {
            pad(R.id.showcase_content, side, padV, side, padV)
            pad(R.id.showcase_total_box, 0f, 0f, (SYNC_EDGE - side).coerceAtLeast(0f), 0f)
            setSeal(seal(s))
            setTotalBlock(30f * s, small(11.5f, s), if (plan.shortUnit) unitShort else unitFull, null)
            setGallery(fan, fanBitmaps, small(11.5f, s))

            show(R.id.showcase_dock, showAccounts)
            removeAllViews(R.id.showcase_accounts)
            if (showAccounts) {
                setInt(R.id.showcase_dock, "setBackgroundResource", dockBg)
                pad(R.id.showcase_dock, 6f, 5f, 6f, 5f)
                accounts.forEachIndexed { i, account ->
                    addView(
                        R.id.showcase_accounts,
                        miniAvatar(account, avatarBitmaps[i], miniCounts, end = if (i < accounts.lastIndex) 5f else 0f),
                    )
                }
            }
            setSync()
        }
    }

    /** Franja baja (h < 150 dp): sello + total a la izquierda y mini abanico holográfico a la derecha. */
    suspend fun small(): RemoteViews = coroutineScope {
        val grow = (h / 110f).coerceIn(0.85f, 1.25f)
        val side = if (w < 250f) 12f else 16f
        val room = w - side * 2
        val heroH = min(84f * grow, h - 18f).coerceAtLeast(46f)
        val sealSize = min(46f * grow, h - 22f).coerceAtLeast(28f)
        val numberSp = 28f * grow
        val unitSp = small(12.5f, grow.coerceAtMost(1.1f))

        fun leftWidth(shortUnit: Boolean): Float {
            val unit = if (shortUnit) unitShort else unitFull
            return sealSize + 8f + max(textWidth(data.totalText, numberSp, boldPaint), textWidth(unit, unitSp, mediumPaint))
        }

        var shortUnit = false
        var leftW = leftWidth(false)
        var rightRoom = (room - leftW - 10f).coerceAtLeast(0f)
        fun bestFan(availW: Float): FanLayout? {
            for (c in min(5, games.size) downTo 1) {
                val f = buildFan(c, heroH)
                if (f.width <= availW) return f
            }
            return null
        }
        var fan = bestFan(rightRoom)
        if ((fan == null || (games.size >= 3 && fan.slots.size < 3)) && games.isNotEmpty()) {
            val shortLeft = leftWidth(true)
            val shortRight = (room - shortLeft - 10f).coerceAtLeast(0f)
            val betterFan = bestFan(shortRight)
            if (betterFan != null && (fan == null || betterFan.slots.size > fan.slots.size)) {
                shortUnit = true
                leftW = shortLeft
                rightRoom = shortRight
                fan = betterFan
            }
        }

        val avSize = min(38f * grow, h - 26f).coerceAtLeast(22f)
        val showAccounts = fan == null && accounts.isNotEmpty() && rightRoom >= avSize * accounts.size + 6f * (accounts.size - 1)
        val backdropDeferred = async { loadBackdrop() }
        val fanDeferred = async { fan?.let { loadFanBitmaps(it) } }
        val avatarsDeferred = async { if (showAccounts) avatars(avSize, 2.2f) else emptyList() }
        val backdrop = backdropDeferred.await()
        val fanBitmaps = fanDeferred.await()
        val avatarBitmaps = avatarsDeferred.await()

        base(R.layout.widget_showcase_small, backdrop).apply {
            pad(R.id.showcase_content, side, 0f, side, 0f)
            setSeal(sealSize)
            setTotalBlock(numberSp, unitSp, if (shortUnit) unitShort else unitFull, null)

            if (fan != null && fanBitmaps != null) {
                show(R.id.showcase_covers, true)
                show(R.id.showcase_accounts, false)
                removeAllViews(R.id.showcase_accounts)
                populateFan(fan, fanBitmaps)
            } else {
                show(R.id.showcase_covers, false)
                removeAllViews(R.id.showcase_covers)
                show(R.id.showcase_accounts, showAccounts)
                removeAllViews(R.id.showcase_accounts)
                if (showAccounts) {
                    val miniCounts = miniCountsFit(avSize, h - 14f - avSize)
                    accounts.forEachIndexed { i, account ->
                        addView(
                            R.id.showcase_accounts,
                            miniAvatar(account, avatarBitmaps[i], miniCounts, end = if (i < accounts.lastIndex) 6f else 0f),
                        )
                    }
                }
            }
        }
    }

    // ---------- Geometría del abanico de coleccionista

    private fun buildFan(count: Int, heroH: Float): FanLayout {
        val heroW = heroH * COVER_RATIO
        // Ordenados de atrás hacia adelante: la portada #1 siempre queda arriba en primer plano.
        data class Spec(val index: Int, val scale: Float, val angle: Float, val offsetX: Float, val liftY: Float)
        val specs = when (count) {
            1 -> listOf(Spec(0, 1.00f, 0f, 0f, 0f))
            2 -> listOf(
                Spec(1, 0.88f, -5.5f, -heroW * 0.44f, 2f),
                Spec(0, 1.00f, 0f, heroW * 0.28f, 0f),
            )
            3 -> listOf(
                Spec(1, 0.855f, -6f, -heroW * 0.84f, 3f),
                Spec(2, 0.855f, 6f, heroW * 0.84f, 3f),
                Spec(0, 1.00f, 0f, 0f, 0f),
            )
            4 -> listOf(
                Spec(2, 0.80f, -6.5f, -heroW * 1.24f, 4f),
                Spec(3, 0.80f, 6.5f, heroW * 1.24f, 4f),
                Spec(1, 0.90f, 2.5f, heroW * 0.46f, 2f),
                Spec(0, 1.00f, 0f, -heroW * 0.38f, 0f),
            )
            else -> listOf(
                Spec(3, 0.76f, -8f, -heroW * 1.56f, 5f),
                Spec(4, 0.76f, 8f, heroW * 1.56f, 5f),
                Spec(1, 0.88f, -4f, -heroW * 0.80f, 2.5f),
                Spec(2, 0.88f, 4f, heroW * 0.80f, 2.5f),
                Spec(0, 1.00f, 0f, 0f, 0f),
            )
        }

        val raw = specs.map { spec ->
            val cw = heroW * spec.scale
            val ch = heroH * spec.scale
            val hero = spec.index == 0
            val rad = abs(spec.angle) * PI / 180.0
            val rotW = (cw * cos(rad) + ch * sin(rad)).toFloat()
            val rotH = (cw * sin(rad) + ch * cos(rad)).toFloat()
            val padSide = if (hero) HERO_SHADOW_SIDE else WING_SHADOW_SIDE
            val padTop = if (hero) HERO_SHADOW_TOP else WING_SHADOW_TOP
            val padBottom = if (hero) HERO_SHADOW_BOTTOM else WING_SHADOW_BOTTOM
            val slotW = rotW + padSide * 2
            val slotH = rotH + padTop + padBottom
            val left = spec.offsetX - slotW / 2f
            FanSlot(spec.index, cw, ch, spec.angle, hero, left, spec.liftY, slotW, slotH)
        }
        val minLeft = raw.minOf { it.leftDp }
        val normalized = raw.map {
            FanSlot(it.gameIndex, it.cardW, it.cardH, it.angleDeg, it.isHero, it.leftDp - minLeft, it.bottomDp, it.slotW, it.slotH)
        }
        val totalW = normalized.maxOf { it.leftDp + it.slotW }
        val totalH = normalized.maxOf { it.bottomDp + it.slotH }
        return FanLayout(normalized, totalW, totalH)
    }

    // ---------- Piezas

    private fun base(layout: Int, backdrop: Bitmap?) = scene.views(layout).apply {
        setImageViewBitmap(R.id.widget_bg, showcaseCard(backdrop))
        setOnClickPendingIntent(android.R.id.background, scene.link(Dest.HallOfFame))
    }

    private fun showcaseCard(backdrop: Bitmap?): Bitmap {
        val isDark = scene.palette.isDark
        val surface = if (isDark) 0xFF13181C.toInt() else 0xFFF5F7FA.toInt()
        return scene.card(surface) { width, height ->
            if (backdrop != null) {
                val blurred = backdrop.blurred()
                val satPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                    colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.25f) })
                    alpha = if (isDark) 118 else 52
                }
                drawCropped(blurred, RectF(0f, 0f, width, height), paint = satPaint)
                drawRect(0f, 0f, width, height, Paint().apply {
                    shader = LinearGradient(
                        0f, height * 0.35f, width, height * 0.65f,
                        intArrayOf(
                            surface.alpha(if (isDark) 0.94f else 0.95f),
                            surface.alpha(if (isDark) 0.80f else 0.87f),
                            surface.alpha(if (isDark) 0.54f else 0.72f),
                        ),
                        floatArrayOf(0f, 0.46f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                })
            }
            scene.drawGlow(this, width, height, strength = if (isDark) 0.28f else 0.16f)
            // Foco suave de galería detrás del abanico de portadas.
            val spotX = width * 0.71f
            val spotY = height * 0.44f
            val spotR = max(width * 0.42f, height * 0.52f).coerceAtLeast(1f)
            val spotColor = if (isDark) 0xFFD8E4F0.toInt() else 0xFFFFFFFF.toInt()
            drawRect(0f, 0f, width, height, Paint().apply {
                shader = RadialGradient(
                    spotX, spotY, spotR,
                    spotColor.alpha(if (isDark) 0.15f else 0.48f),
                    spotColor.alpha(0f),
                    Shader.TileMode.CLAMP,
                )
            })
            scene.drawBorder(this, width, height)
        }
    }

    private fun RemoteViews.setSync() {
        setImageViewIcon(R.id.showcase_sync, Icon.createWithResource(scene.context, R.drawable.ic_widget_sync).setTint(muted))
        setOnClickPendingIntent(R.id.showcase_sync, scene.sync(HomeWidget.SHOWCASE))
    }

    private fun RemoteViews.setSeal(size: Float) {
        val seal = BitmapFactory.decodeResource(scene.context.resources, R.drawable.widget_seal)
        setImageViewBitmap(R.id.showcase_seal, ring(size, size * 0.1f, null, seal))
    }

    private fun RemoteViews.setTotalBlock(
        numberSp: Float,
        unitSp: Float,
        unitText: String,
        subsetsSp: Float?,
        hasSubsetsView: Boolean = false,
    ) {
        setText(R.id.showcase_total, data.totalText, numberSp, strong)
        setText(R.id.showcase_unit, unitText, unitSp, muted)
        pad(R.id.showcase_unit, 0f, 2f, 0f, 0f)
        setContentDescription(R.id.showcase_total_box, text(R.string.widget_showcase_open, data.totalText, unitFull))
        setOnClickPendingIntent(R.id.showcase_total_box, scene.link(Dest.HallOfFame))

        if (!hasSubsetsView) return
        if (subsetsSp != null && subsetsLabel != null) {
            show(R.id.showcase_subsets_pill, true)
            setInt(R.id.showcase_subsets_pill, "setBackgroundResource", pillBg)
            setText(R.id.showcase_subsets, subsetsLabel, subsetsSp, muted)
        } else {
            show(R.id.showcase_subsets_pill, false)
        }
    }

    private fun RemoteViews.setGallery(fan: FanLayout?, bitmaps: List<Bitmap>?, emptySp: Float) {
        val showCovers = fan != null && !bitmaps.isNullOrEmpty()
        show(R.id.showcase_empty, !showCovers)
        show(R.id.showcase_gallery, showCovers)
        if (!showCovers) {
            removeAllViews(R.id.showcase_covers)
            setText(R.id.showcase_empty, text(R.string.widget_showcase_empty), emptySp, muted)
            return
        }
        setImageViewResource(R.id.showcase_shelf, shelfRes)
        populateFan(fan, bitmaps)
    }

    private fun RemoteViews.populateFan(fan: FanLayout, bitmaps: List<Bitmap>) {
        removeAllViews(R.id.showcase_covers)
        fan.slots.forEachIndexed { idx, slot ->
            val game = games[slot.gameIndex]
            addView(
                R.id.showcase_covers,
                scene.views(R.layout.widget_showcase_cover).apply {
                    pad(R.id.showcase_cover_slot, slot.leftDp, 0f, 0f, slot.bottomDp)
                    setImageViewBitmap(R.id.showcase_cover_image, bitmaps[idx])
                    setContentDescription(
                        R.id.showcase_cover_image,
                        text(R.string.widget_showcase_game, game.title, platformLabel(game.key.platform)),
                    )
                    setOnClickPendingIntent(R.id.showcase_cover_image, scene.link(Dest.GameDetail(game.key)))
                },
            )
        }
    }

    private fun RemoteViews.setAccounts(images: List<Bitmap>, horizontal: Boolean, countSp: Float?) {
        removeAllViews(R.id.showcase_accounts)
        if (accounts.isEmpty() || images.isEmpty()) return
        val layout = if (horizontal) R.layout.widget_showcase_account_dock else R.layout.widget_showcase_account
        accounts.forEachIndexed { i, account ->
            addView(
                R.id.showcase_accounts,
                scene.views(layout).apply {
                    setImageViewBitmap(R.id.showcase_account_avatar, images[i])
                    if (horizontal) {
                        setPlatformIcon(R.id.showcase_account_icon, account.platform, strong)
                        setText(
                            R.id.showcase_account_count,
                            account.completedText,
                            countSp ?: 14f,
                            if (account.completed > 0) strong else muted,
                        )
                    } else {
                        show(R.id.showcase_account_count_row, countSp != null)
                        if (countSp != null) {
                            pad(R.id.showcase_account_count_row, 0f, COUNT_GAP, 0f, 0f)
                            setPlatformIcon(R.id.showcase_account_icon, account.platform, strong)
                            setText(
                                R.id.showcase_account_count,
                                account.completedText,
                                countSp,
                                if (account.completed > 0) strong else muted,
                            )
                        }
                    }
                    setAccountLink(R.id.showcase_account, account)
                },
            )
        }
    }

    private fun miniAvatar(account: WidgetShowcasePlatform, image: Bitmap, showCount: Boolean, end: Float = 0f) =
        scene.views(R.layout.widget_showcase_avatar).apply {
            setImageViewBitmap(R.id.showcase_account_avatar, image)
            show(R.id.showcase_account_count, showCount)
            if (showCount) {
                setText(
                    R.id.showcase_account_count,
                    account.completedText,
                    MINI_COUNT_SP,
                    if (account.completed > 0) strong else muted,
                )
            }
            pad(R.id.showcase_account, 0f, 0f, end, 0f)
            setAccountLink(R.id.showcase_account, account)
        }

    private fun RemoteViews.setAccountLink(id: Int, account: WidgetShowcasePlatform) {
        val desc = text(
            if (account.completed == 1) R.string.widget_showcase_account_one else R.string.widget_showcase_account,
            platformLabel(account.platform), account.completedText,
        )
        setContentDescription(id, desc)
        setOnClickPendingIntent(id, scene.link(Dest.Profile(account.platform)))
    }

    // ---------- Bitmaps

    private suspend fun loadBackdrop(): Bitmap? {
        val first = games.firstOrNull() ?: return null
        val url = first.backdropUrl ?: return null
        return scene.images.load(url, 120, 120)
            ?: first.coverUrl?.takeIf { it != url }?.let { scene.images.load(it, 120, 120) }
    }

    private fun fanPixelScale(fan: FanLayout): Float {
        val bytes = fan.slots.sumOf { slot ->
            val bw = scene.px(slot.slotW).roundToInt().coerceAtLeast(1)
            val bh = scene.px(slot.slotH).roundToInt().coerceAtLeast(1)
            bw.toLong() * bh.toLong() * 4L
        }
        val budget = min(MAX_COVERS_BYTES, scene.extraBitmapBytes * 0.65f)
        return if (bytes <= budget) 1f else sqrt(budget / bytes)
    }

    private suspend fun loadFanBitmaps(fan: FanLayout): List<Bitmap> = coroutineScope {
        val pixelScale = fanPixelScale(fan)
        fan.slots.map { slot ->
            val game = games[slot.gameIndex]
            async {
                val reqW = (scene.px(slot.cardW) * pixelScale).roundToInt().coerceAtLeast(1)
                val reqH = (scene.px(slot.cardH) * pixelScale).roundToInt().coerceAtLeast(1)
                val raw = scene.images.load(game.coverUrl, reqW, reqH)
                    ?: game.fallbackCoverUrl?.let { scene.images.load(it, reqW, reqH) }
                foilCover(game.title, raw, slot, pixelScale)
            }
        }.awaitAll()
    }

    /** Carta vertical 2:3 rotada opcionalmente, con sombra de elevación, marco de foil y brillo holográfico en la #1. */
    private fun foilCover(title: String, cover: Bitmap?, slot: FanSlot, pixelScale: Float): Bitmap {
        val artW = (scene.px(slot.cardW) * pixelScale).roundToInt().coerceAtLeast(1)
        val artH = (scene.px(slot.cardH) * pixelScale).roundToInt().coerceAtLeast(1)
        val radius = scene.px(if (slot.isHero) 8f else 7f) * pixelScale
        val isDark = scene.palette.isDark

        // 1. Dibuja la carta recta (portada + velo de profundidad en alas + reflejo holo en la #1 + borde foil).
        val card = createBitmap(artW, artH)
        Canvas(card).apply {
            val rect = RectF(0f, 0f, artW.toFloat(), artH.toFloat())
            val inner = if (cover != null) {
                val cropped = createBitmap(artW, artH)
                Canvas(cropped).drawCropped(cover, rect)
                cropped.rounded(radius)
            } else {
                val blank = createBitmap(artW, artH)
                Canvas(blank).apply {
                    drawColor(scene.palette.surfaceRaised.toArgb())
                    drawInitial(title, rect, muted)
                }
                blank.rounded(radius)
            }
            drawBitmap(inner, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))

            if (!slot.isHero) {
                // Atenúa sutilmente las alas para dar profundidad a la carta principal.
                drawRoundRect(
                    rect, radius, radius,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (isDark) 0x26000000 else 0x10000000 },
                )
            } else {
                // Brillo diagonal holográfico sutil sobre la carta principal.
                drawRoundRect(
                    rect, radius, radius,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(
                            0f, 0f, artW.toFloat(), artH * 0.72f,
                            intArrayOf(0x00FFFFFF, 0x20FF8AD8, 0x36FFFFFF, 0x208BDDF8, 0x00FFFFFF),
                            floatArrayOf(0.08f, 0.30f, 0.44f, 0.58f, 0.78f),
                            Shader.TileMode.CLAMP,
                        )
                    },
                )
            }

            val stroke = (scene.px(if (slot.isHero) 2.2f else 1.5f) * pixelScale).coerceAtLeast(1f)
            val half = stroke / 2f
            drawRoundRect(
                half, half, artW - half, artH - half,
                (radius - half).coerceAtLeast(0f), (radius - half).coerceAtLeast(0f),
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = stroke
                    shader = foil(artW.toFloat(), artH.toFloat(), isDark)
                },
            )
        }

        // 2. Compone en el lienzo final con sombra de elevación y rotación limpia.
        val outW = (scene.px(slot.slotW) * pixelScale).roundToInt().coerceAtLeast(1)
        val outH = (scene.px(slot.slotH) * pixelScale).roundToInt().coerceAtLeast(1)
        val out = createBitmap(outW, outH)
        out.density = (metrics.densityDpi * pixelScale).roundToInt().coerceAtLeast(1)

        val padTop = scene.px(if (slot.isHero) HERO_SHADOW_TOP else WING_SHADOW_TOP) * pixelScale
        val padBottom = scene.px(if (slot.isHero) HERO_SHADOW_BOTTOM else WING_SHADOW_BOTTOM) * pixelScale
        val centerX = outW / 2f
        val centerY = padTop + (outH - padTop - padBottom) / 2f
        val blur = (scene.px(if (slot.isHero) 5f else 3f) * pixelScale).coerceAtLeast(1f)
        val shadowOffsetY = scene.px(if (slot.isHero) 2.5f else 1.5f) * pixelScale
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = when {
                slot.isHero && isDark -> 0xA8000000.toInt()
                slot.isHero -> 0x42000000
                isDark -> 0x6E000000
                else -> 0x2A000000
            }
            maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        }

        Canvas(out).apply {
            save()
            translate(centerX, centerY + shadowOffsetY)
            rotate(slot.angleDeg)
            drawRoundRect(-artW / 2f, -artH / 2f, artW / 2f, artH / 2f, radius, radius, shadowPaint)
            restore()

            save()
            translate(centerX, centerY)
            rotate(slot.angleDeg)
            drawBitmap(card, -artW / 2f, -artH / 2f, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            restore()
        }
        return out
    }

    private suspend fun avatars(size: Float, stroke: Float): List<Bitmap> = coroutineScope {
        val side = scene.px((size - stroke * 2).coerceAtLeast(1f)).roundToInt().coerceAtLeast(1)
        accounts.map { account ->
            async {
                val face = scene.images.load(account.avatarUrl, side, side) ?: initialAvatar(account, side)
                ring(size, stroke, scene.palette.lineOf(account.platform).toArgb(), face)
            }
        }.awaitAll()
    }

    private fun initialAvatar(account: WidgetShowcasePlatform, side: Int): Bitmap = createBitmap(side, side).also { out ->
        val letter = account.username.trim().ifEmpty { platformLabel(account.platform) }
            .let { it.substring(0, it.offsetByCodePoints(0, 1)) }.uppercase()
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = strong
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
            textSize = side * 0.46f
        }
        Canvas(out).apply {
            drawColor(scene.palette.accentSoft.toArgb())
            drawText(letter, side / 2f, side / 2f - (ink.ascent() + ink.descent()) / 2, ink)
        }
    }

    private fun Canvas.drawInitial(name: String, area: RectF, color: Int) {
        val letter = name.firstOrNull(Char::isLetterOrDigit)?.uppercase() ?: "?"
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = min(area.width(), area.height()) * 0.45f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        drawText(letter, area.centerX(), area.centerY() - (paint.ascent() + paint.descent()) / 2, paint)
    }

    private fun ring(size: Float, stroke: Float, color: Int?, center: Bitmap?): Bitmap =
        scene.ring(size.roundToInt().coerceAtLeast(1), stroke.coerceAtLeast(1f), 1f, color, center)
            .apply { density = metrics.densityDpi }

    // ---------- Utilidades de medida y texto

    private fun RemoteViews.setText(id: Int, value: CharSequence, size: Float, color: Int) {
        setTextViewText(id, value)
        setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(id, color)
    }

    private fun RemoteViews.pad(id: Int, left: Float, top: Float, right: Float, bottom: Float) = setViewPadding(
        id, scene.px(left).roundToInt(), scene.px(top).roundToInt(), scene.px(right).roundToInt(), scene.px(bottom).roundToInt(),
    )

    private fun fit(
        plans: List<ShowcasePlan>,
        max: Float = maxScale,
        fits: (ShowcasePlan, Float) -> Boolean,
    ): Pair<ShowcasePlan, Float>? {
        for (plan in plans) {
            var s = max
            while (s >= plan.minScale) {
                if (fits(plan, s)) return plan to s
                s -= 0.02f
            }
        }
        return null
    }

    private fun small(sp: Float, scale: Float) = max(sp * scale, min(sp, 11f))

    private fun pixels(sp: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics)

    private fun textWidth(value: String, sp: Float, paint: Paint = boldPaint): Float {
        paint.textSize = pixels(sp)
        return ceil(paint.measureText(value)) / metrics.density * 1.03f + 1f
    }

    private fun textHeight(sp: Float, paint: Paint = regularPaint): Float {
        paint.textSize = pixels(sp)
        val fm = paint.fontMetrics
        return ceil(fm.descent - fm.ascent) / metrics.density + 1f
    }

    private fun countRowHeight(sp: Float) = max(14f, textHeight(sp, mediumPaint))

    private fun countWidth(account: WidgetShowcasePlatform, sp: Float) =
        ICON_WIDTH + textWidth(account.completedText, sp, mediumPaint)

    private val miniCountHeight get() = textHeight(MINI_COUNT_SP, mediumPaint) + 2f

    private fun miniCountsFit(width: Float, availableHeight: Float) = availableHeight >= miniCountHeight &&
        accounts.all { textWidth(it.completedText, MINI_COUNT_SP, mediumPaint) <= width }

    private fun text(id: Int): String = scene.context.getString(id)

    private fun text(id: Int, vararg args: Any): String = scene.context.getString(id, *args)

    private companion object {
        const val COVER_RATIO = 2f / 3f
        const val HERO_SHADOW_SIDE = 6f
        const val HERO_SHADOW_TOP = 3f
        const val HERO_SHADOW_BOTTOM = 7f
        const val WING_SHADOW_SIDE = 4f
        const val WING_SHADOW_TOP = 2f
        const val WING_SHADOW_BOTTOM = 5f
        const val SHELF_HEIGHT = 4f
        const val SYNC_TOP_CLEARANCE = 24f
        const val MAX_COVERS_BYTES = 3_400_000f

        const val SYNC_EDGE = 48f
        const val SYNC_CLEARANCE = 52f
        const val COUNT_GAP = 4f
        const val MINI_COUNT_SP = 11f
        const val ICON_WIDTH = 14f + 5f
    }
}
