package dev.logros.android.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import dev.logros.android.MainActivity
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.ui.nav.Dest

private const val WIDGET_ACTION = "dev.logros.android.OPEN_WIDGET_DESTINATION"

internal fun widgetLink(context: Context, dest: Dest): PendingIntent {
    val route = Uri.Builder().scheme("crossscore").authority("widget")
    when (dest) {
        Dest.Home -> route.appendPath("home")
        Dest.HallOfFame -> route.appendPath("showcase")
        Dest.Stats -> route.appendPath("stats")
        is Dest.Backlog -> route.appendPath("backlog")
        Dest.Settings -> route.appendPath("accounts")
        is Dest.Profile -> route.appendPath("profile").appendPath(dest.platform.name)
        is Dest.GameDetail -> route.appendPath("game").appendPath(dest.key.platform.name).appendPath(dest.key.externalId)
        else -> error("Destino de widget no admitido")
    }
    val intent = Intent(context, MainActivity::class.java).setAction(WIDGET_ACTION).setData(route.build())
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
}

internal fun Intent.widgetDestination(): Dest? {
    if (action != WIDGET_ACTION) return null
    val route = data?.takeIf { it.scheme == "crossscore" && it.authority == "widget" } ?: return null
    val segments = route.pathSegments
    val platform = segments.getOrNull(1)?.let { name -> Platform.entries.firstOrNull { it.name == name } }
    return when (segments.firstOrNull()) {
        "home" -> Dest.Home
        "showcase" -> Dest.HallOfFame
        "stats" -> Dest.Stats
        "backlog" -> Dest.Backlog()
        "accounts" -> Dest.Settings
        "profile" -> platform?.let { Dest.Profile(it) }
        "game" -> {
            val id = segments.getOrNull(2)?.takeIf(String::isNotBlank)
            if (platform != null && id != null) Dest.GameDetail(GameKey(platform, id)) else null
        }
        else -> null
    }
}
