package dev.logros.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import android.widget.Toast
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import dev.logros.android.R
import dev.logros.android.sync.SyncWorker
import dev.logros.ui.settings.HomeWidget

class ActivityWidgetProvider : HomeWidgetProvider()
class StatsWidgetProvider : HomeWidgetProvider()
class ShowcaseWidgetProvider : HomeWidgetProvider()
class BacklogWidgetProvider : HomeWidgetProvider()

abstract class HomeWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == WIDGET_SYNC_ACTION) {
            SyncWorker.requestFromWidget(context)
            Toast.makeText(context, R.string.widget_sync_queued, Toast.LENGTH_SHORT).show()
        } else {
            super.onReceive(context, intent)
        }
    }
    override fun onUpdate(context: Context, manager: AppWidgetManager, widgetIds: IntArray) {
        scheduleWidgetRefresh(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        scheduleWidgetRefresh(context)
    }
}

private const val WIDGET_SYNC_ACTION = "dev.logros.android.SYNC_WIDGET"

internal fun widgetSync(context: Context, widget: HomeWidget): PendingIntent = PendingIntent.getBroadcast(
    context,
    0,
    Intent(WIDGET_SYNC_ACTION).setComponent(widget.provider(context)),
    PendingIntent.FLAG_IMMUTABLE,
)

internal fun HomeWidget.provider(context: Context): ComponentName = ComponentName(
    context,
    when (this) {
        HomeWidget.ACTIVITY -> ActivityWidgetProvider::class.java
        HomeWidget.STATS -> StatsWidgetProvider::class.java
        HomeWidget.SHOWCASE -> ShowcaseWidgetProvider::class.java
        HomeWidget.BACKLOG -> BacklogWidgetProvider::class.java
    },
)

internal fun pinHomeWidget(context: Context, widget: HomeWidget): Boolean {
    val manager = AppWidgetManager.getInstance(context)
    if (!manager.isRequestPinAppWidgetSupported) return false
    return try {
        val layout = when (widget) {
            HomeWidget.ACTIVITY -> R.layout.widget_preview_activity
            HomeWidget.STATS -> R.layout.widget_preview_stats
            HomeWidget.SHOWCASE -> R.layout.widget_preview_showcase
            HomeWidget.BACKLOG -> R.layout.widget_preview_backlog
        }
        val extras = Bundle().apply {
            putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, RemoteViews(context.packageName, layout))
        }
        manager.requestPinAppWidget(widget.provider(context), extras, null)
    } catch (_: IllegalStateException) {
        false
    }
}

internal fun scheduleWidgetRefresh(context: Context) {
    val manager = AppWidgetManager.getInstance(context)
    if (!previewsDue(context) && HomeWidget.entries.none { manager.getAppWidgetIds(it.provider(context)).isNotEmpty() }) return
    WorkManager.getInstance(context).enqueueUniqueWork(
        "crossscore-widgets",
        ExistingWorkPolicy.REPLACE,
        OneTimeWorkRequestBuilder<WidgetRefreshWorker>().build(),
    )
}
