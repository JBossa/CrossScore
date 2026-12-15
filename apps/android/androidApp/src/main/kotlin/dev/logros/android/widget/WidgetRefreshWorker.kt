package dev.logros.android.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.view.View
import android.widget.RemoteViews
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.logros.android.R
import dev.logros.core.log.AppLog
import dev.logros.core.metrics.StatsHighlights
import dev.logros.data.art.GameArtRepository
import dev.logros.data.repo.AchievementRepository
import dev.logros.ui.backlog.BacklogStore
import dev.logros.ui.home.HomeUi
import dev.logros.ui.home.buildHomeUi
import dev.logros.ui.media.WidgetImages
import dev.logros.ui.nav.Dest
import dev.logros.ui.settings.HomeWidget
import dev.logros.ui.stats.StatsViewModel
import dev.logros.ui.sync.percentLabel
import dev.logros.ui.sync.platformLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import kotlin.time.Clock

class WidgetRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val repo: AchievementRepository by inject()
    private val art: GameArtRepository by inject()
    private val images: WidgetImages by inject()
    private val backlogStore: BacklogStore by inject()

    override suspend fun doWork(): Result {
        val manager = AppWidgetManager.getInstance(applicationContext)
        val installed = HomeWidget.entries.associateWith { manager.getAppWidgetIds(it.provider(applicationContext)) }
            .filterValues { it.isNotEmpty() }
        if (installed.isEmpty()) return Result.success()

        val workerContext = currentCoroutineContext()
        val scope = CoroutineScope(workerContext + SupervisorJob(workerContext[Job]))
        return try {
            val home = if (installed.keys.any { it != HomeWidget.BACKLOG }) {
                buildHomeUi(
                    accounts = repo.observeAccounts().first(),
                    games = repo.observeGameList().first(),
                    syncStates = emptyMap(),
                    errors = emptyMap(),
                    now = Clock.System.now(),
                    art = if (HomeWidget.ACTIVITY in installed) art.observeArt().first() else emptyMap(),
                    unlocks = if (HomeWidget.ACTIVITY in installed) repo.observeRecentUnlocks(3).first() else emptyList(),
                )
            } else null
            var retryStats = false
            for ((kind, ids) in installed) {
                val summary = when (kind) {
                    HomeWidget.ACTIVITY -> activity(requireNotNull(home))
                    HomeWidget.STATS -> {
                        val activeHome = requireNotNull(home)
                        if (activeHome.platforms.isEmpty()) linkAccounts()
                        else {
                            val report = withTimeoutOrNull(15_000) {
                                StatsViewModel(repo, scope).report.filterNotNull().first()
                            }
                            if (report == null) {
                                retryStats = true
                                continue
                            }
                            stats(activeHome, report.highlights)
                        }
                    }
                    HomeWidget.BACKLOG -> backlog()
                }
                for (id in ids) {
                    val minHeight = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
                    manager.updateAppWidget(id, render(kind, summary, minHeight))
                }
            }
            when {
                !retryStats -> Result.success()
                runAttemptCount < 2 -> Result.retry()
                else -> Result.failure()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("widget", "No se pudieron actualizar los widgets de inicio", e)
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        } finally {
            scope.cancel()
        }
    }

    private suspend fun render(kind: HomeWidget, data: WidgetSummary, minHeight: Int): RemoteViews = coroutineScope {
        val context = applicationContext
        val pkg = context.packageName
        val link = widgetLink(context, data.target)
        val rowCount = if (minHeight <= 0) 2 else ((minHeight - 85) / 42).coerceIn(0, 6)
        val rows = data.rows.take(rowCount)
        val thumbnails = (listOf(data.imageUrl) + rows.map { it.imageUrl }).filterNotNull().distinct()
            .map { url -> async { url to images.thumbnail(url) } }.awaitAll().toMap()
        RemoteViews(pkg, R.layout.widget_summary).apply {
            setTextViewText(R.id.widget_title, "CrossScore · ${kind.title}")
            setTextViewText(R.id.widget_headline, data.headline)
            setTextViewText(R.id.widget_caption, data.caption)
            setViewVisibility(R.id.widget_caption, if (data.caption.isEmpty()) View.GONE else View.VISIBLE)
            setOnClickPendingIntent(R.id.widget_root, link)
            setOnClickPendingIntent(R.id.widget_headline, widgetLink(context, data.headlineTarget ?: data.target))
            val cover = thumbnails[data.imageUrl]
            setViewVisibility(R.id.widget_cover, if (cover == null) View.GONE else View.VISIBLE)
            cover?.let {
                setImageViewBitmap(R.id.widget_cover, it)
                setOnClickPendingIntent(R.id.widget_cover, widgetLink(context, data.headlineTarget ?: data.target))
            }
            setViewVisibility(R.id.widget_sync, if (kind != HomeWidget.BACKLOG && data.target != Dest.Settings) View.VISIBLE else View.GONE)
            setOnClickPendingIntent(R.id.widget_sync, widgetSync(context, kind))
            // El completado medio global va cromado; RemoteViews no cambia el dibujo de una barra, así que hay dos.
            val bar = if (kind == HomeWidget.STATS) R.id.widget_progress_chrome else R.id.widget_progress
            setViewVisibility(R.id.widget_progress, View.GONE)
            setViewVisibility(R.id.widget_progress_chrome, View.GONE)
            data.progress?.let {
                setViewVisibility(bar, View.VISIBLE)
                setProgressBar(bar, 10_000, (it * 100).toInt().coerceIn(0, 10_000), false)
                setContentDescription(bar, "Progreso: ${percentLabel(it)}")
            }
            removeAllViews(R.id.widget_rows)
            for (row in rows) {
                val item = RemoteViews(pkg, R.layout.widget_row).apply {
                    setTextViewText(R.id.widget_row_name, row.name)
                    setTextViewText(R.id.widget_row_caption, row.caption)
                    setViewVisibility(R.id.widget_row_caption, if (row.caption.isEmpty()) View.GONE else View.VISIBLE)
                    thumbnails[row.imageUrl]?.let {
                        setImageViewBitmap(R.id.widget_row_image, it)
                        setViewVisibility(R.id.widget_row_image, View.VISIBLE)
                    }
                    setOnClickPendingIntent(R.id.widget_row, widgetLink(context, row.target))
                }
                addView(R.id.widget_rows, item)
            }
        }
    }

    private fun activity(home: HomeUi): WidgetSummary {
        if (home.platforms.isEmpty()) return linkAccounts()
        val feature = home.featured.firstOrNull()
        val goal = home.nextGoal?.takeUnless { it.key == feature?.key }
        return WidgetSummary(
            target = Dest.Home,
            headline = feature?.title ?: "Sin actividad reciente",
            headlineTarget = feature?.key?.let { Dest.GameDetail(it) },
            caption = feature?.let { "${platformLabel(it.platform)} · ${it.progressText}" }.orEmpty(),
            progress = feature?.percent,
            imageUrl = home.recent.firstOrNull { it.key == feature?.key }?.let { it.portraitUrl ?: it.coverUrl },
            rows = buildList {
                if (goal != null) add(WidgetRow("Próxima meta", goal.text, Dest.GameDetail(goal.key), goal.portraitUrl))
                home.activity.forEach { item ->
                    add(WidgetRow(item.name, item.gameAndPlatform, Dest.GameDetail(item.key), item.iconUrl))
                }
            },
        )
    }

    private fun stats(home: HomeUi, stats: StatsHighlights): WidgetSummary = WidgetSummary(
        target = Dest.Stats,
        headline = "${stats.totalUnlocks} logros · ${stats.completedGames} juegos al 100 %",
        caption = "${stats.startedGames} de ${stats.totalGames} iniciados · Racha de ${stats.longestStreakDays} días",
        progress = stats.meanCompletion,
        rows = home.platforms.map {
            WidgetRow(platformLabel(it.platform), "${it.line} · ${percentLabel(it.completion * 100.0)}", Dest.Profile(it.platform), it.avatarUrl)
        },
    )

    private fun linkAccounts() = WidgetSummary(Dest.Settings, "Vincula una cuenta", "Abre Ajustes para empezar")

    private suspend fun backlog(): WidgetSummary {
        val target = Dest.Backlog()
        val plan = backlogStore.nextToPlay()
        val next = plan.rows.firstOrNull()
            ?: return WidgetSummary(target, "Tu backlog está vacío", "Abre CrossScore para agregar juegos")
        return WidgetSummary(
            target = target,
            headline = next.name,
            caption = "Siguiente por jugar · ${next.platformText}",
            imageUrl = next.coverUrl,
            rows = plan.rows.drop(1).map { row ->
                WidgetRow("${row.rank}. ${row.name}", row.platformText, target, row.coverUrl)
            } + listOfNotNull(plan.moreText?.let { WidgetRow(it, "", target) }),
        )
    }
}

private data class WidgetSummary(
    val target: Dest,
    val headline: String,
    val caption: String = "",
    val headlineTarget: Dest? = null,
    val progress: Double? = null,
    val imageUrl: String? = null,
    val rows: List<WidgetRow> = emptyList(),
)

private data class WidgetRow(val name: String, val caption: String, val target: Dest, val imageUrl: String? = null)
