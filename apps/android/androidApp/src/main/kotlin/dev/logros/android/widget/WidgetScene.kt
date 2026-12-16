package dev.logros.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import dev.logros.android.R
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.ui.media.WidgetImages
import dev.logros.ui.nav.Dest
import dev.logros.ui.settings.Appearance
import dev.logros.ui.settings.HomeWidget
import dev.logros.ui.theme.LogrosPalette
import dev.logros.ui.theme.ThemeMode
import dev.logros.ui.theme.paletteFor
import kotlin.math.max
import kotlin.math.sqrt

/** Las tres composiciones de cada widget. */
internal enum class WidgetFormat { LARGE, MEDIUM, SMALL }

/** El hueco que da el lanzador, en dp. */
internal data class WidgetBox(val width: Int, val height: Int) {
    val format: WidgetFormat = when {
        height < 150 -> WidgetFormat.SMALL
        width >= 560 -> WidgetFormat.LARGE
        else -> WidgetFormat.MEDIUM
    }
}

/** Los huecos en horizontal y en vertical; iguales si el lanzador no los distingue o no los dice. */
internal fun widgetBoxes(options: Bundle): Pair<WidgetBox, WidgetBox> {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        @Suppress("DEPRECATION")
        val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            .orEmpty().filter { it.width >= 1 && it.height >= 1 }
        if (sizes.isNotEmpty()) {
            fun SizeF.box() = WidgetBox(width.toInt(), height.toInt())
            return sizes.maxBy { it.width / it.height }.box() to sizes.minBy { it.width / it.height }.box()
        }
    }
    fun size(key: String, fallback: Int) = options.getInt(key).takeIf { it > 0 } ?: fallback
    val landscape = WidgetBox(
        size(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 400), size(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 190),
    )
    val portrait = WidgetBox(
        size(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 340), size(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 190),
    )
    return landscape to portrait
}

/** Todo lo que necesita un widget para dibujarse: el hueco, la paleta del tema elegido y de dónde salen las imágenes. */
internal class WidgetScene(
    val context: Context,
    val box: WidgetBox,
    val palette: LogrosPalette,
    val images: WidgetImages,
) {
    val format: WidgetFormat get() = box.format

    /** Para lo que siempre va sobre arte oscuro, también con el tema claro (como el destacado de Inicio). */
    val stage: LogrosPalette = paletteFor(dark = true, accent = palette.accent)

    private val density = context.resources.displayMetrics.density

    // Android cuenta las dos orientaciones juntas. Cada una reserva media pantalla
    // para el fondo y un cuarto para avatares, logotipos o carátulas.
    private val screenPixels = context.resources.displayMetrics.run { widthPixels.toFloat() * heightPixels }
    val cardScale = minOf(
        1f, 1_700f / max(px(box.width), px(box.height)),
        sqrt(0.5f * screenPixels / (px(box.width) * px(box.height))),
    )
    val extraBitmapBytes = screenPixels // ¼ de pantalla × 4 bytes por píxel ARGB

    /** Radio de la tarjeta: el del sistema, que desde Android 12 recorta el widget. */
    val cornerRadius: Float = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.resources.getDimension(android.R.dimen.system_app_widget_background_radius)
    } else {
        24 * density
    }

    fun px(dp: Number): Float = dp.toFloat() * density

    fun views(layout: Int): RemoteViews = RemoteViews(context.packageName, layout)

    fun link(dest: Dest): PendingIntent = widgetLink(context, dest)

    fun sync(widget: HomeWidget): PendingIntent = widgetSync(context, widget)
}

internal fun appearancePalette(context: Context, appearance: Appearance): LogrosPalette {
    val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
    val dark = when (appearance.mode) {
        ThemeMode.SYSTEM -> night == Configuration.UI_MODE_NIGHT_YES
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    return paletteFor(dark, appearance.accent)
}

@DrawableRes
internal fun platformIcon(platform: Platform): Int = when (platform) {
    Platform.PSN -> R.drawable.ic_widget_playstation
    Platform.STEAM -> R.drawable.ic_widget_steam
    Platform.RETROACHIEVEMENTS -> R.drawable.ic_widget_retroachievements
    Platform.XBOX -> R.drawable.ic_widget_xbox
}

/** Pone el logotipo: los de una tinta toman [color]; el de RetroAchievements conserva los suyos. */
internal fun RemoteViews.setPlatformIcon(viewId: Int, platform: Platform, color: Int) {
    // El tinte pertenece al icono, así una vista reutilizada no tiñe RetroAchievements.
    val icon = Icon.createWithResource(getPackage(), platformIcon(platform))
    if (platform != Platform.RETROACHIEVEMENTS) icon.setTint(color)
    setImageViewIcon(viewId, icon)
}

@DrawableRes
internal fun trophyIcon(tier: Tier): Int = when (tier) {
    Tier.PLATINUM -> R.drawable.widget_trophy_platino
    Tier.GOLD -> R.drawable.widget_trophy_oro
    Tier.SILVER -> R.drawable.widget_trophy_plata
    Tier.BRONZE -> R.drawable.widget_trophy_bronce
}

internal fun RemoteViews.show(viewId: Int, visible: Boolean) =
    setViewVisibility(viewId, if (visible) View.VISIBLE else View.GONE)
