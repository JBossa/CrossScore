package dev.logros.android.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.os.Build
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.edit
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.logros.android.R
import dev.logros.core.log.AppLog
import dev.logros.data.art.GameArtRepository
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.settings.SettingsStore
import dev.logros.ui.backlog.BacklogStore
import dev.logros.ui.home.buildHomeUi
import dev.logros.ui.media.WidgetImages
import dev.logros.ui.nav.Dest
import dev.logros.ui.settings.AppearanceRepository
import dev.logros.ui.settings.HomeWidget
import dev.logros.ui.stats.StatsViewModel
import dev.logros.ui.theme.LogrosPalette
import dev.logros.ui.widget.WIDGET_QUEUE
import dev.logros.ui.widget.WIDGET_UNLOCKS
import dev.logros.ui.widget.activityWidgetData
import dev.logros.ui.widget.backlogWidgetData
import dev.logros.ui.widget.showcaseWidgetData
import dev.logros.ui.widget.statsWidgetData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import kotlin.time.Clock

/** Dibuja un widget en un hueco concreto. */
private typealias WidgetRenderer = suspend (WidgetScene) -> RemoteViews

class WidgetRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val repo: AchievementRepository by inject()
    private val art: GameArtRepository by inject()
    private val images: WidgetImages by inject()
    private val backlogStore: BacklogStore by inject()
    private val settings: SettingsStore by inject()

    override suspend fun doWork(): Result {
        val manager = AppWidgetManager.getInstance(applicationContext)
        val installed = HomeWidget.entries.associateWith { manager.getAppWidgetIds(it.provider(applicationContext)) }
        var pending = false
        try {
            val palette = appearancePalette(applicationContext, AppearanceRepository(settings).appearance.first())
            for ((kind, ids) in installed) {
                val previews = previewDue(applicationContext, kind)
                if (ids.isEmpty() && !previews) continue
                // Un widget que falla no deja sin actualizar a los demás.
                try {
                    val renderer = renderer(kind)
                    if (renderer == null) {
                        pending = true
                        continue
                    }
                    for (id in ids) {
                        val (landscape, portrait) = widgetBoxes(manager.getAppWidgetOptions(id))
                        val views = renderer(scene(landscape, palette))
                        manager.updateAppWidget(
                            id, if (portrait == landscape) views else RemoteViews(views, renderer(scene(portrait, palette))),
                        )
                    }
                    if (previews && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                        val box = if (kind == HomeWidget.STATS || kind == HomeWidget.SHOWCASE) STATS_PREVIEW_BOX else PREVIEW_BOX
                        val preview = renderer(scene(box, palette))
                        val provider = kind.provider(applicationContext)
                        val category = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
                        // Sin datos se conserva la muestra ilustrada del selector.
                        if (preview.layoutId == R.layout.widget_message) {
                            manager.removeWidgetPreview(provider, category)
                        } else if (!manager.setWidgetPreview(provider, category, preview)) {
                            // Si Android limita la publicación, no se reenvían los otros dos widgets.
                            continue
                        }
                        applicationContext.getSharedPreferences(PREVIEW_PREFS, Context.MODE_PRIVATE).edit {
                            putLong(kind.name, System.currentTimeMillis())
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    pending = true
                    AppLog.error("widget", "No se pudo actualizar el widget ${kind.title}", e)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            pending = true
            AppLog.error("widget", "No se pudieron actualizar los widgets de inicio", e)
        }
        return when {
            !pending -> Result.success()
            runAttemptCount < 2 -> Result.retry()
            else -> Result.failure()
        }
    }

    private fun scene(box: WidgetBox, palette: LogrosPalette) = WidgetScene(applicationContext, box, palette, images)

    /** Lee los datos una vez y devuelve cómo dibujarlos; null si aún no están listos. */
    private suspend fun renderer(kind: HomeWidget): WidgetRenderer? = when (kind) {
        HomeWidget.ACTIVITY -> {
            val data = activityWidgetData(
                repo.observeGameList().first(), art.observeArt().first(),
                repo.observeRecentUnlocks(WIDGET_UNLOCKS).first(), Clock.System.now(),
            )
            when {
                data != null -> ({ renderActivity(it, data) })
                repo.observeAccounts().first().isEmpty() -> linkAccount
                else -> message("Sin actividad reciente", "Aquí verás el último juego que juegues", Dest.Home)
            }
        }
        HomeWidget.STATS -> {
            val games = repo.observeGameList().first()
            val home = buildHomeUi(
                accounts = repo.observeAccounts().first(), games = games,
                syncStates = emptyMap(), errors = emptyMap(), now = Clock.System.now(),
            )
            if (home.platforms.isEmpty()) linkAccount
            else highlights()?.let { stats ->
                val data = statsWidgetData(home.platforms, stats, games)
                ({ renderStats(it, data) })
            }
        }
        HomeWidget.SHOWCASE -> {
            val games = repo.observeGameList(includeGroupProgress = true).first()
            val home = buildHomeUi(
                accounts = repo.observeAccounts().first(), games = games,
                syncStates = emptyMap(), errors = emptyMap(), now = Clock.System.now(),
            )
            if (home.platforms.isEmpty()) linkAccount
            else {
                val data = showcaseWidgetData(home.platforms, games, art.observeArt().first())
                ({ renderShowcase(it, data) })
            }
        }
        HomeWidget.BACKLOG -> {
            val entries = backlogStore.entries.first()
            val needsArt = entries.take(WIDGET_QUEUE + 1).any { it.trackedKey != null && it.game.coverUrl.isNullOrBlank() }
            val data = backlogWidgetData(entries, if (needsArt) art.observeArt().first() else emptyMap())
            if (data != null) ({ renderBacklog(it, data) })
            else message("Tu backlog está vacío", "Agrega lo próximo que quieras jugar", Dest.Backlog())
        }
    }

    private suspend fun highlights() = currentCoroutineContext().let { context ->
        val scope = CoroutineScope(context + SupervisorJob(context[Job]))
        try {
            withTimeoutOrNull(15_000) { StatsViewModel(repo, scope).report.filterNotNull().first() }?.highlights
        } finally {
            scope.cancel()
        }
    }

    private val linkAccount = message("Vincula una cuenta", "Abre Ajustes para empezar", Dest.Settings)

    private fun message(title: String, caption: String, target: Dest): WidgetRenderer = { scene ->
        scene.views(R.layout.widget_message).apply {
            setImageViewBitmap(R.id.widget_bg, scene.card(scene.palette.surface.toArgb()) { w, h ->
                scene.drawGlow(this, w, h)
                scene.drawBorder(this, w, h)
            })
            setTextViewText(R.id.widget_title, title)
            setTextColor(R.id.widget_title, scene.palette.text.toArgb())
            setTextViewText(R.id.widget_caption, caption)
            setTextColor(R.id.widget_caption, scene.palette.textMuted.toArgb())
            show(R.id.widget_caption, scene.box.height >= 120 && scene.box.width >= 200)
            setOnClickPendingIntent(android.R.id.background, scene.link(target))
        }
    }
}

private val PREVIEW_BOX = WidgetBox(406, 238)
private val STATS_PREVIEW_BOX = WidgetBox(430, 258)
private const val PREVIEW_PREFS = "widgets"
private const val PREVIEW_EVERY_MS = 24 * 60 * 60 * 1000L

/** Desde Android 15 el selector enseña el widget con los datos del usuario; se renueva una vez al día. */
internal fun previewsDue(context: Context): Boolean = HomeWidget.entries.any { previewDue(context, it) }

private fun previewDue(context: Context, kind: HomeWidget): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return false
    val last = context.getSharedPreferences(PREVIEW_PREFS, Context.MODE_PRIVATE).getLong(kind.name, 0)
    return System.currentTimeMillis() - last !in 0..PREVIEW_EVERY_MS
}

/** Al desvincular una cuenta no se conserva su avatar ni sus juegos en el selector. */
internal fun invalidateWidgetPreviews(context: Context, vararg kinds: HomeWidget) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
    context.getSharedPreferences(PREVIEW_PREFS, Context.MODE_PRIVATE).edit { kinds.forEach { remove(it.name) } }
    val manager = AppWidgetManager.getInstance(context)
    for (kind in kinds) {
        try {
            manager.removeWidgetPreview(kind.provider(context), AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)
        } catch (e: RuntimeException) {
            AppLog.error("widget", "No se pudo retirar la vista previa de ${kind.title}", e)
        }
    }
}
