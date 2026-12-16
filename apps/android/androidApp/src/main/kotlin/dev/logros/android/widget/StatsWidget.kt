package dev.logros.android.widget

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.graphics.Paint
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import dev.logros.android.R
import dev.logros.ui.nav.Dest
import dev.logros.ui.settings.HomeWidget
import dev.logros.ui.sync.platformLabel
import dev.logros.ui.theme.lineOf
import dev.logros.ui.widget.StatsWidgetData
import dev.logros.ui.widget.WidgetPlatform
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * RemoteViews no deja medir ni recolocar nada en el lanzador, así que las medidas se deciden aquí: cada composición
 * prueba, de más a menos completa, qué cabe en el hueco con el tamaño de letra del sistema ([fit]).
 */
internal suspend fun renderStats(scene: WidgetScene, data: StatsWidgetData): RemoteViews {
    val stats = StatsRenderer(scene, data)
    return when (scene.format) {
        WidgetFormat.LARGE -> stats.large()
        WidgetFormat.MEDIUM -> stats.medium()
        WidgetFormat.SMALL -> stats.small()
    }
}

/** «6.306 logros», con [number] destacado al principio; [short] es lo mismo con menos palabras. */
private class StatsFact(val number: String, val full: String, val short: String = full) {
    fun text(short: Boolean) = if (short) this.short else full
}

/** Una composición posible: cuántos datos y textos lleva y hasta qué escala se puede encoger antes de pasar a la siguiente. */
private class StatsPlan(
    val minScale: Float,
    val facts: Int,
    val short: Boolean = false,
    /** Los datos propios de cada plataforma. */
    val lines: Boolean = false,
    /** Logotipo y porcentaje de cada cuenta. */
    val percents: Boolean = true,
    val avatars: Boolean = true,
)

private class StatsRenderer(private val scene: WidgetScene, private val data: StatsWidgetData) {
    private val w = scene.box.width.toFloat()
    private val h = scene.box.height.toFloat()
    private val accounts = data.platforms
    private val metrics = scene.context.resources.displayMetrics
    private val boldPaint = Paint().apply { typeface = Typeface.create("sans-serif", Typeface.BOLD) }
    private val mediumPaint = Paint().apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val regularPaint = Paint().apply { typeface = Typeface.create("sans-serif", Typeface.NORMAL) }
    private val unit = scene.context.getString(
        if (data.completedGames == "1") R.string.widget_stats_completed_one else R.string.widget_stats_completed,
    )
    private val shortUnit = scene.context.getString(R.string.widget_stats_completed_short)
    private val facts = listOf(
        StatsFact(data.totalUnlocks, text(
            if (data.totalUnlocks == "1") R.string.widget_stats_unlock else R.string.widget_stats_unlocks, data.totalUnlocks,
        )),
        fact(data.streakDays, R.string.widget_stats_streak_one, R.string.widget_stats_streak, R.string.widget_stats_streak_short),
        StatsFact(
            data.startedGames,
            text(
                if (data.startedGames == "1") R.string.widget_stats_started_one else R.string.widget_stats_started,
                data.startedGames, data.totalGames,
            ),
        ),
    )

    /** Los bocetos son de 238 dp de alto: en huecos más altos todo crece un poco sin pasar el límite de memoria. */
    private val maxScale = (h / 238f).coerceIn(1f, 1.15f)

    suspend fun large(): RemoteViews {
        val side = if (w < 680) 20f else 24f
        val avatarBase = if (accounts.size > 2) 76f else 92f
        fun percentTop(s: Float) = (9 * s).coerceIn(6f, 9f)
        fun percentBottom(plan: StatsPlan, s: Float) = if (plan.lines) (2 * s).coerceIn(1f, 2f) else 0f
        fun cellHeight(plan: StatsPlan, s: Float): Float {
            if (accounts.isEmpty()) return 0f
            val linesH = if (plan.lines) 2 * (1f + textHeight(small(12f, s))) else 0f
            return avatarBase * s + percentTop(s) + percentRowHeight(small(15f, s)) + percentBottom(plan, s) + linesH
        }
        fun accountsTop(cellHeight: Float) = if (h - cellHeight >= 44f) LARGE_ACCOUNTS_TOP else 0f
        // Sin sitio libre por encima, la última cuenta deja espacio al botón de sincronizar.
        fun syncReserve(cellHeight: Float): Float {
            if (accounts.isEmpty()) return 0f
            val top = (h - cellHeight + accountsTop(cellHeight)) / 2f
            return if (top < SYNC_CLEARANCE) (SYNC_CLEARANCE - side).coerceAtLeast(0f) else 0f
        }
        fun textsHeight(plan: StatsPlan, s: Float): Float {
            val number = small(46f, s)
            val factsH = if (plan.facts > 0) {
                val line = textHeight(small(14f, s), boldPaint)
                14 * s + line + (plan.facts - 1) * (6 * s + line)
            } else 0f
            return totalHeight(number, small(15f, s)) + factsH
        }

        val full = listOf(
            StatsPlan(0.84f, facts = 3, lines = true),
            StatsPlan(0.76f, facts = 3),
            StatsPlan(0.68f, facts = 3, short = true),
        )
        val tight = listOf(
            StatsPlan(0.62f, facts = 3, short = true),
            StatsPlan(0.56f, facts = 2, short = true),
        )
        // Con dos filas posibles, la composición mediana luce más que esta muy encogida.
        val (plan, s) = fit(if (h >= 190) full else full + tight) { plan, s ->
            val number = small(46f, s)
            val text = max(
                totalWidth(number, small(15f, s)),
                factsWidth(plan, small(14f, s)),
            )
            // Cada celda reparte el ancho en partes iguales (weight = 1), así que manda la más ancha.
            val cell = accounts.maxOfOrNull { account ->
                val lineWidth = if (plan.lines) {
                    account.lines.take(2).maxOfOrNull { textWidth(it, small(12f, s), regularPaint) } ?: 0f
                } else 0f
                max(max(avatarBase * s + 6f, percentWidth(account, small(15f, s)) + 4f), lineWidth + 4f)
            } ?: 0f
            val cellH = cellHeight(plan, s)
            val topPad = accountsTop(cellH)
            side * 2 + 168 * s + 26 * s + text + 20 * s + cell * accounts.size + syncReserve(cellH) <= w &&
                max(max(168 * s, textsHeight(plan, s)), cellH + topPad) <= h - 20f
        } ?: return medium()

        return base(R.layout.widget_stats_large).apply {
            pad(R.id.stats_content, side, 0f, side, 0f)
            pad(R.id.stats_text, 26 * s, 0f, 20 * s, 0f)
            val ring = 168 * s
            setMean(ring, 15 * s, 40 * s)
            val caption = ring >= 122f
            show(R.id.stats_percent_caption, caption)
            if (caption) {
                setTextColor(R.id.stats_percent_caption, muted)
                setTextViewTextSize(
                    R.id.stats_percent_caption, TypedValue.COMPLEX_UNIT_DIP, (13 * s * ringFontScale).coerceIn(10.5f, 15f),
                )
            }
            setTotal(small(46f, s), small(15f, s))
            setFacts(plan, small(14f, s), firstGap = 14 * s, gap = 6 * s)
            val cellH = cellHeight(plan, s)
            pad(R.id.stats_accounts, 0f, accountsTop(cellH), syncReserve(cellH), 0f)
            show(R.id.stats_accounts, accounts.isNotEmpty())
            setAccounts(avatarBase * s, 5 * s) { _, account ->
                accountColumn(
                    account, small(15f, s), if (plan.lines) small(12f, s) else null,
                    percentTop = percentTop(s), percentBottom = percentBottom(plan, s),
                )
            }
            setSync()
        }
    }

    suspend fun medium(): RemoteViews {
        if (w < 250 && h >= w) return narrow()
        val side = if (w < 340) 12f else 18f
        val room = w - side * 2
        val syncPad = (SYNC_EDGE - side).coerceAtLeast(0f)
        // Con una o dos cuentas sobra ancho: los textos van al lado del avatar en vez de debajo.
        val beside = accounts.size in 1..2
        val avatarBase = if (beside) 60f else 58f
        fun padV(s: Float) = (18 * s).coerceIn(12f, 18f)
        fun accountsSide(plan: StatsPlan, s: Float): Float {
            if ((beside && plan.percents) || accounts.size <= 1) return side
            // Compensa el margen lateral de las celdas iguales (weight = 1) para alinear los extremos con el anillo.
            return (side - (room / accounts.size - avatarBase * s) / 2f).coerceIn(6f, side)
        }
        fun totalRowHeight(s: Float) = totalHeight(40 * s, small(15f, s))
        fun topHeight(plan: StatsPlan, s: Float): Float {
            val factsH = if (plan.facts > 0) {
                val line = textHeight(small(13.5f, s), boldPaint)
                8 * s + line + (plan.facts - 1) * (5 * s + line)
            } else 0f
            return max(104 * s, totalRowHeight(s) + factsH)
        }
        fun bottomHeight(plan: StatsPlan, s: Float): Float {
            if (accounts.isEmpty()) return 0f
            return when {
                beside && plan.percents -> max(avatarBase * s, percentRowHeight(small(15f, s)))
                plan.percents -> avatarBase * s + PERCENT_GAP + percentRowHeight(small(13f, s))
                else -> avatarBase * s
            }
        }

        val (plan, s) = fit(
            listOf(
                StatsPlan(0.8f, facts = 2),
                StatsPlan(0.74f, facts = 2, short = true),
                StatsPlan(0.66f, facts = 1),
                StatsPlan(0.60f, facts = 0),
                StatsPlan(0.55f, facts = 0, percents = false),
            ),
        ) { plan, s ->
            val text = room - 104 * s - 16 * s
            val useRow = beside && plan.percents
            val cells = if (accounts.isEmpty()) {
                true
            } else if (useRow) {
                val cell = (room - BESIDE_ACCOUNT_GAP * (accounts.size - 1)) / accounts.size
                accounts.all { avatarBase * s + BESIDE_GAP + percentWidth(it, small(15f, s)) <= cell }
            } else {
                val accSide = accountsSide(plan, s)
                val cell = (w - accSide * 2) / accounts.size
                accounts.all {
                    avatarBase * s + 6f <= cell && (!plan.percents || percentWidth(it, small(13f, s)) + 4f <= cell)
                }
            }
            val fact1Space = if (padV(s) + totalRowHeight(s) + 8 * s < SYNC_EDGE) text - syncPad else text
            val fact1Ok = plan.facts == 0 || textWidth(facts[0].text(plan.short), small(13.5f, s), boldPaint) <= fact1Space
            cells && totalWidth(40 * s, small(15f, s)) + syncPad <= text &&
                fact1Ok && factsWidth(plan, small(13.5f, s)) <= text &&
                padV(s) * 2 + topHeight(plan, s) + 10 * s + bottomHeight(plan, s) <= h
        } ?: return narrow()

        return base(R.layout.widget_stats_medium).apply {
            // En huecos muy altos, las dos filas no se separan sin límite.
            val spare = h - padV(s) * 2 - topHeight(plan, s) - bottomHeight(plan, s)
            val vertical = padV(s) + max(0f, spare - 40f) / 2f
            pad(R.id.stats_content, 0f, vertical, 0f, vertical)
            pad(R.id.stats_top, side, 0f, side, 0f)
            pad(R.id.stats_text, 16 * s, 0f, 0f, 0f)
            pad(R.id.stats_total_row, 0f, 0f, syncPad, 0f)
            setMean(104 * s, 11 * s, 28 * s)
            setTotal(40 * s, small(15f, s))
            val fact1End = if (vertical + totalRowHeight(s) + 8 * s < SYNC_EDGE) syncPad else 0f
            setFacts(plan, small(13.5f, s), firstGap = 8 * s, gap = 5 * s, firstEnd = fact1End,
                rowWidth = room - 120 * s - fact1End)
            val accSide = accountsSide(plan, s)
            pad(R.id.stats_accounts, accSide, 0f, accSide, 0f)
            show(R.id.stats_accounts, accounts.isNotEmpty())
            if (beside && plan.percents) {
                val avatar = avatarBase * s
                val cellText = (room - BESIDE_ACCOUNT_GAP * (accounts.size - 1)) / accounts.size - avatar - BESIDE_GAP
                val free = (avatar - percentRowHeight(small(15f, s))).coerceAtLeast(0f)
                val lines = (free / (textHeight(small(12f, s)) + 1f)).toInt().coerceIn(0, 2)
                setAccounts(avatar, 4.5f * s) { i, account ->
                    accountRow(
                        account, small(15f, s), small(12f, s), lines, cellText,
                        startGap = if (i > 0) BESIDE_ACCOUNT_GAP / 2f else 0f,
                        endGap = if (i < accounts.lastIndex) BESIDE_ACCOUNT_GAP / 2f else 0f,
                    )
                }
            } else {
                setAccounts(avatarBase * s, 4 * s) { _, account ->
                    accountColumn(account, if (plan.percents) small(13f, s) else null, null, PERCENT_GAP, 0f)
                }
            }
            setSync()
        }
    }

    /** Dos columnas de iconos de ancho: todo en vertical, alineado a la izquierda. */
    private suspend fun narrow(): RemoteViews {
        val side = if (w < 170) 12f else 16f
        val vertical = if (h < 165) 10f else if (h < 190) 12f else 16f
        val room = w - side * 2
        val count = accounts.size
        fun avatar(s: Float) = if (count == 0) 0f else floor(min(42 * s, (room - 6 * (count - 1)) / count))
        fun totalRowHeight(s: Float) = totalHeight(32 * s, small(14f, s))
        fun height(plan: StatsPlan, s: Float): Float {
            val factsH = plan.facts * (textHeight(small(13f, s), boldPaint) + 3 * s)
            val avH = if (plan.avatars && count > 0) avatar(s) else 0f
            return 96 * s + 6 * s + totalRowHeight(s) + factsH + avH
        }

        val plans = listOf(
            StatsPlan(0.85f, facts = 2),
            StatsPlan(0.75f, facts = 2, short = true),
            StatsPlan(0.65f, facts = 1),
            StatsPlan(0.50f, facts = 0),
            StatsPlan(0.42f, facts = 0, avatars = false),
        )
        val (plan, s) = fit(plans) { plan, s ->
            val avOk = !plan.avatars || count == 0 || avatar(s) >= 20f
            val gap = if (plan.avatars && count > 0) 8 * s else 0f
            avOk && 96 * s <= w - side - SYNC_EDGE && totalWidth(32 * s, small(14f, s)) <= room &&
                factsWidth(plan, small(13f, s)) <= room && height(plan, s) + gap <= h - vertical * 2
        } ?: (plans.last() to plans.last().minScale)

        return base(R.layout.widget_stats_narrow).apply {
            val showAvatars = plan.avatars && count > 0 && avatar(s) >= 18f
            val avSize = if (showAvatars) avatar(s) else 0f
            val maxRing = (h - vertical * 2 - totalRowHeight(s) - 6 * s - avSize).coerceAtLeast(36f)
            val ring = min(96 * s, maxRing)
            val spare = h - vertical * 2 - height(plan, s)
            // El anillo puede ceder hasta un 15 % de su altura para mostrar los porcentajes.
            val percents = showAvatars && miniPercentsFit(avSize, spare + ring * 0.15f - 4f)
            val free = spare - if (percents) miniPercentHeight else 0f
            val ringSize = if (percents) ring - max(0f, 4f - free) else ring
            val padV = vertical + max(0f, free - 32f) / 2f
            pad(R.id.stats_content, side, padV, side, padV)
            pad(R.id.stats_text, 0f, 6 * s, 0f, 0f)
            setMean(ringSize, 10 * ringSize / 96f, 26 * ringSize / 96f)
            setTotal(32 * s, small(14f, s), withUnit = totalWidth(32 * s, small(14f, s)) <= room)
            setFacts(plan, small(13f, s), firstGap = 3 * s, gap = 3 * s)
            removeAllViews(R.id.stats_accounts)
            show(R.id.stats_accounts, showAvatars)
            if (showAvatars) {
                val images = avatars(avSize, 3 * s)
                accounts.forEachIndexed { i, account ->
                    addView(R.id.stats_accounts, miniAvatar(account, images[i], percents, end = if (i < accounts.lastIndex) 6f else 0f))
                }
            }
            setSync()
        }
    }

    suspend fun small(): RemoteViews {
        val grow = (h / 110f).coerceIn(1f, 1.3f)
        val side = if (w < 250) 12f else 18f
        val ringBase = min(70 * grow, h - 22f).coerceAtLeast(32f)
        val columns = when {
            accounts.isEmpty() -> 1
            w >= 560 -> accounts.size
            else -> (accounts.size + 1) / 2
        }
        val rows = accounts.chunked(columns)
        val avatarBase = if (rows.size > 1) min(38 * grow, (h - 28f) / 2f) else min(54 * grow, h - 26f)
        val textScale = (h / 110f).coerceIn(0.8f, 1.25f)
        fun number(s: Float) = 25 * textScale * s
        fun caption(s: Float) = small(12.5f, textScale.coerceAtMost(1.15f) * s)

        // En el formato mínimo la etiqueta del 100 % pasa debajo del sello y la cifra.
        val plans = listOf(
            StatsPlan(0.76f, facts = 1),
            StatsPlan(0.76f, facts = 0),
            StatsPlan(0.6f, facts = 0, avatars = false),
        )
        val (plan, s) = fit(plans, max = 1f) { plan, s ->
            val avOk = !plan.avatars || accounts.isEmpty() || avatarBase * s >= 18f
            val text = if (plan.facts > 0) {
                max(totalWidth(number(s), small(13f, s)), factsWidth(plan, caption(s)))
            } else {
                max(numberWidth(number(s)), textWidth(shortUnit, caption(s), mediumPaint))
            }
            val avatars = if (plan.avatars && accounts.isNotEmpty()) 12f + avatarBase * s * columns + 6f * (columns - 1) else 0f
            val topH = totalHeight(number(s), small(13f, s), withUnit = plan.facts > 0)
            val bottomH = textHeight(caption(s), if (plan.facts > 0) boldPaint else regularPaint)
            avOk && side * 2 + ringBase * s + 14 * s + text + avatars <= w &&
                topH + 3f + bottomH <= h - 14f
        } ?: (plans.last() to plans.last().minScale)

        return base(R.layout.widget_stats_small).apply {
            val showAvatars = plan.avatars && accounts.isNotEmpty() && avatarBase * s >= 18f
            pad(R.id.stats_content, side, 0f, side, 0f)
            pad(R.id.stats_text, 14 * s, 0f, if (showAvatars) 12f else 0f, 0f)
            setMean(ringBase * s, 8 * ringBase / 70f * s, 20 * ringBase / 70f * s)
            setTotal(number(s), small(13f, s), withUnit = plan.facts > 0)
            if (plan.facts > 0) {
                setFacts(plan, caption(s), firstGap = 3f, gap = 2f)
            } else {
                show(R.id.stats_fact_1, true)
                val room = w - side * 2 - (ringBase + 14) * s - if (showAvatars) 12f + avatarBase * s * columns + 6f * (columns - 1) else 0f
                val label = unit.replace('\n', ' ').takeIf { textWidth(it, caption(s), regularPaint) <= room } ?: shortUnit
                setText(R.id.stats_fact_1, label, caption(s), strong)
                pad(R.id.stats_fact_1, 0f, 2f, 0f, 0f)
            }
            for (row in AVATAR_ROWS) removeAllViews(row)
            show(R.id.stats_accounts, showAvatars)
            show(AVATAR_ROWS[1], showAvatars && rows.size > 1)
            if (showAvatars) {
                val cellHeight = (h - 12f - (rows.size - 1) * 6f) / rows.size
                val withText = min(avatarBase * s, cellHeight - miniPercentHeight)
                val percents = withText >= 22f && miniPercentsFit(withText, cellHeight - withText)
                val images = avatars(if (percents) withText else avatarBase * s, 3 * s)
                rows.take(AVATAR_ROWS.size).forEachIndexed { y, row ->
                    row.forEachIndexed { x, account ->
                        addView(
                            AVATAR_ROWS[y],
                            miniAvatar(
                                account, images[y * columns + x], percents,
                                end = if (x < row.lastIndex) 6f else 0f, top = if (y > 0) 6f else 0f,
                            ),
                        )
                    }
                }
            }
        }
    }

    // ---------- Piezas

    private val strong get() = scene.palette.text.toArgb()
    private val muted get() = scene.palette.textMuted.toArgb()

    private fun base(layout: Int) = scene.views(layout).apply {
        setImageViewBitmap(R.id.widget_bg, scene.card(scene.palette.surface.toArgb()) { width, height ->
            scene.drawGlow(this, width, height)
            scene.drawBorder(this, width, height)
        })
        setOnClickPendingIntent(android.R.id.background, scene.link(Dest.Stats))
    }

    private fun RemoteViews.setSync() {
        setImageViewIcon(R.id.stats_sync, Icon.createWithResource(scene.context, R.drawable.ic_widget_sync).setTint(muted))
        setOnClickPendingIntent(R.id.stats_sync, scene.sync(HomeWidget.STATS))
    }

    /** El texto del anillo va en dp: tiene que caber dentro, por grande que sea la letra del sistema. */
    private fun RemoteViews.setMean(size: Float, stroke: Float, textSize: Float) {
        val percent = data.meanPercent
        setImageViewBitmap(R.id.stats_ring, ring(size, stroke, percent ?: 0, color = null))
        setTextViewText(
            R.id.stats_percent,
            if (percent == null) "—" else SpannableString("$percent\u200A%").apply {
                setSpan(RelativeSizeSpan(0.5f), length - 2, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            },
        )
        setTextColor(R.id.stats_percent, strong)
        setTextViewTextSize(R.id.stats_percent, TypedValue.COMPLEX_UNIT_DIP, textSize * ringFontScale)
        setContentDescription(
            R.id.stats_percent,
            if (percent == null) text(R.string.widget_stats_mean_none) else text(R.string.widget_stats_mean, percent),
        )
    }

    private fun RemoteViews.setTotal(number: Float, unitSize: Float, withUnit: Boolean = true) {
        val seal = BitmapFactory.decodeResource(scene.context.resources, R.drawable.widget_seal)
        val size = sealSize(number)
        setImageViewBitmap(R.id.stats_seal, ring(size, size * 0.1f, 100, null, seal))
        setText(R.id.stats_total, data.completedGames, number, strong)
        show(R.id.stats_total_unit, withUnit)
        setText(R.id.stats_total_unit, unit, unitSize, strong)
        setContentDescription(R.id.stats_total_row, text(R.string.widget_stats_open_showcase, data.completedGames, unit.replace('\n', ' ')))
        setOnClickPendingIntent(R.id.stats_total_row, scene.link(Dest.HallOfFame))
    }

    private fun RemoteViews.setFacts(
        plan: StatsPlan, size: Float, firstGap: Float, gap: Float, firstEnd: Float = 0f, rowWidth: Float = 0f,
    ) {
        fun styled(fact: StatsFact) = SpannableString(fact.text(plan.short)).apply {
            setSpan(StyleSpan(Typeface.BOLD), 0, fact.number.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(strong), 0, fact.number.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val joined = plan.facts == 2 && rowWidth > 0 &&
            textWidth(facts.take(2).joinToString(" · ") { it.text(plan.short) }, size) <= rowWidth
        FACTS.forEachIndexed { i, id ->
            val visible = i < plan.facts && (!joined || i == 0)
            show(id, visible)
            if (!visible) return@forEachIndexed
            val label = if (joined) TextUtils.concat(styled(facts[0]), " · ", styled(facts[1])) else styled(facts[i])
            setText(id, label, size, muted)
            pad(id, 0f, if (i == 0) firstGap else gap, if (i == 0) firstEnd else 0f, 0f)
        }
    }

    /** Las cuentas en fila; cada celda ocupa su fracción del ancho (weight = 1) para no cortarse. */
    private suspend fun RemoteViews.setAccounts(
        avatar: Float, stroke: Float, cell: (Int, WidgetPlatform) -> RemoteViews,
    ) {
        removeAllViews(R.id.stats_accounts)
        if (accounts.isEmpty()) return
        val images = avatars(avatar, stroke)
        accounts.forEachIndexed { i, account ->
            addView(R.id.stats_accounts, cell(i, account).apply {
                setImageViewBitmap(R.id.stats_account_avatar, images[i])
                setAccountLink(R.id.stats_account, account)
            })
        }
    }

    /** Avatar con los textos debajo; sin [percentSize] o [lineSize], sin ellos. */
    private fun accountColumn(
        account: WidgetPlatform, percentSize: Float?, lineSize: Float?, percentTop: Float, percentBottom: Float,
    ) = scene.views(R.layout.widget_stats_account).apply {
        setPercent(account, percentSize, percentTop, percentBottom)
        setLines(if (lineSize == null) emptyList() else account.lines.take(2), lineSize ?: 12f)
    }

    /** Avatar con los textos al lado, en [width] dp. */
    private fun accountRow(
        account: WidgetPlatform, percentSize: Float, lineSize: Float, lines: Int, width: Float,
        startGap: Float, endGap: Float,
    ) = scene.views(R.layout.widget_stats_account_row).apply {
        pad(R.id.stats_account, startGap, 0f, endGap, 0f)
        setPercent(account, percentSize)
        setLines(account.lines.take(lines).filter { textWidth(it, lineSize, regularPaint) <= width }, lineSize)
    }

    private fun RemoteViews.setPercent(account: WidgetPlatform, size: Float?, topGap: Float = 0f, bottomGap: Float = 0f) {
        show(R.id.stats_account_percent_row, size != null)
        if (size == null) return
        pad(R.id.stats_account_percent_row, 0f, topGap, 0f, bottomGap)
        setPlatformIcon(R.id.stats_account_icon, account.platform, strong)
        setText(R.id.stats_account_percent, percentText(account), size, strong)
    }

    private fun RemoteViews.setLines(lines: List<String>, size: Float) {
        LINES.forEachIndexed { i, id ->
            val line = lines.getOrNull(i)
            show(id, line != null)
            if (line != null) setText(id, line, size, muted)
        }
    }

    private val miniPercentHeight get() = textHeight(MINI_PERCENT, mediumPaint) + 2f

    private fun miniPercentsFit(width: Float, availableHeight: Float) = availableHeight >= miniPercentHeight &&
        accounts.all { textWidth("${it.percent}%", MINI_PERCENT, mediumPaint) <= width }

    private fun miniAvatar(account: WidgetPlatform, image: Bitmap, percents: Boolean, end: Float = 0f, top: Float = 0f) =
        scene.views(R.layout.widget_stats_avatar).apply {
            setImageViewBitmap(R.id.stats_account_avatar, image)
            show(R.id.stats_account_percent, percents)
            if (percents) setText(R.id.stats_account_percent, "${account.percent}%", MINI_PERCENT, strong)
            pad(R.id.stats_account, 0f, top, end, 0f)
            setAccountLink(R.id.stats_account, account)
        }

    private fun RemoteViews.setAccountLink(id: Int, account: WidgetPlatform) {
        setContentDescription(id, text(R.string.widget_stats_account, platformLabel(account.platform), account.percent))
        setOnClickPendingIntent(id, scene.link(Dest.Profile(account.platform)))
    }

    /** Los avatares de todas las cuentas, en su orden, dentro de su anillo. */
    private suspend fun avatars(size: Float, stroke: Float): List<Bitmap> = coroutineScope {
        val side = scene.px((size - stroke * 2).coerceAtLeast(1f)).roundToInt().coerceAtLeast(1)
        accounts.map { account ->
            async {
                val face = scene.images.load(account.avatarUrl, side, side) ?: initial(account, side)
                ring(size, stroke, account.percent, scene.palette.lineOf(account.platform).toArgb(), face)
            }
        }.awaitAll()
    }

    private fun initial(account: WidgetPlatform, side: Int): Bitmap = createBitmap(side, side).also { out ->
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

    private fun ring(size: Float, stroke: Float, percent: Int, color: Int?, center: Bitmap? = null): Bitmap =
        scene.ring(size.roundToInt().coerceAtLeast(1), stroke.coerceAtLeast(1f), percent / 100f, color, center)
            .apply { density = metrics.densityDpi }

    private fun RemoteViews.setText(id: Int, value: CharSequence, size: Float, color: Int) {
        setTextViewText(id, value)
        setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(id, color)
    }

    private fun RemoteViews.pad(id: Int, left: Float, top: Float, right: Float, bottom: Float) = setViewPadding(
        id, scene.px(left).roundToInt(), scene.px(top).roundToInt(), scene.px(right).roundToInt(), scene.px(bottom).roundToInt(),
    )

    // ---------- Medidas, en dp

    /** El primer plan que cabe, a la mayor escala posible; null si no cabe ninguno. */
    private fun fit(
        plans: List<StatsPlan>, max: Float = maxScale, fits: (StatsPlan, Float) -> Boolean,
    ): Pair<StatsPlan, Float>? {
        for (plan in plans) {
            var s = max
            while (s >= plan.minScale) {
                if (fits(plan, s)) return plan to s
                s -= 0.02f
            }
        }
        return null
    }

    /** Lo pequeño encoge menos que lo demás, para que se siga leyendo. */
    private fun small(sp: Float, scale: Float) = max(sp * scale, min(sp, 11.5f))

    private fun pixels(sp: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics)

    private val ringFontScale = (pixels(20f) / metrics.density / 20).coerceIn(0.9f, 1.1f)

    private fun textWidth(value: String, sp: Float, paint: Paint = boldPaint): Float {
        paint.textSize = pixels(sp)
        return ceil(paint.measureText(value)) / metrics.density * 1.03f + 1f
    }

    private fun textHeight(sp: Float, paint: Paint = regularPaint): Float {
        paint.textSize = pixels(sp)
        val fm = paint.fontMetrics
        return ceil(fm.descent - fm.ascent) / metrics.density + 1f
    }

    private fun percentRowHeight(sp: Float) = max(14f, textHeight(sp, mediumPaint))

    private fun sealSize(number: Float) = (number * 1.3f).coerceAtLeast(18f)

    private fun numberWidth(number: Float) =
        sealSize(number) + UNIT_GAP + textWidth(data.completedGames, number, boldPaint)

    private fun totalWidth(number: Float, unitSize: Float) =
        numberWidth(number) + UNIT_GAP + unit.lines().maxOf { textWidth(it, unitSize, mediumPaint) }

    private fun totalHeight(number: Float, unitSize: Float, withUnit: Boolean = true) = maxOf(
        sealSize(number), textHeight(number, boldPaint), if (withUnit) 2 * textHeight(unitSize, mediumPaint) else 0f,
    )

    private fun factsWidth(plan: StatsPlan, size: Float) =
        facts.take(plan.facts).maxOfOrNull { textWidth(it.text(plan.short), size, boldPaint) } ?: 0f

    private fun percentText(account: WidgetPlatform) = "${account.percent}\u00A0%"

    private fun percentWidth(account: WidgetPlatform, size: Float) =
        ICON_WIDTH + textWidth(percentText(account), size, mediumPaint)

    // ---------- Textos

    private fun text(id: Int, vararg args: Any): String = scene.context.getString(id, *args)

    private fun fact(number: String, one: Int, many: Int, short: Int) =
        if (number == "1") StatsFact(number, text(one, number)) else StatsFact(number, text(many, number), text(short, number))

    private companion object {
        val FACTS = intArrayOf(R.id.stats_fact_1, R.id.stats_fact_2, R.id.stats_fact_3)
        val LINES = intArrayOf(R.id.stats_account_line_1, R.id.stats_account_line_2)
        val AVATAR_ROWS = intArrayOf(R.id.stats_avatars_1, R.id.stats_avatars_2)

        /** Margen (8 dp) y tamaño (40 dp) del botón de sincronizar desde la esquina superior derecha. */
        const val SYNC_EDGE = 48f
        const val SYNC_CLEARANCE = 52f
        const val LARGE_ACCOUNTS_TOP = 14f

        // Medidas fijas de los layouts.
        const val PERCENT_GAP = 6f
        const val MINI_PERCENT = 11f
        const val BESIDE_GAP = 10f
        const val BESIDE_ACCOUNT_GAP = 12f
        const val UNIT_GAP = 6f
        const val ICON_WIDTH = 14f + 5f
    }
}
