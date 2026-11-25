package dev.logros.ui.home

import dev.logros.core.metrics.isCompleted
import dev.logros.core.metrics.meanCompletion
import dev.logros.core.model.Account
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.data.repo.GameListEntry
import dev.logros.data.repo.SyncError
import dev.logros.data.repo.SyncErrorKind
import dev.logros.ui.games.formatThousands
import dev.logros.ui.sync.percentLabel
import dev.logros.ui.sync.platformLabel
import kotlin.math.roundToInt
import kotlin.time.Instant

data class HomeKpis(val meanCompletion: String, val platinumOrFull: String, val completed: String, val totalUnlocks: String)

data class ProfileCardUi(val platform: Platform, val username: String, val avatarUrl: String?, val line: String)

data class RecentTileUi(
    val key: GameKey,
    val title: String,
    val coverUrl: String?,
    val platform: Platform,
    val caption: String,
    val percent: Double?,
)

data class SyncAlertUi(val platform: Platform, val message: String)

data class HomeUi(
    val name: String?,
    val avatarUrl: String?,
    val statusText: String,
    val backgroundVideoUrl: String?,
    val backgroundImageUrl: String?,
    val kpis: HomeKpis,
    val profiles: List<ProfileCardUi>,
    val recent: List<RecentTileUi>,
    val alerts: List<SyncAlertUi>,
)

/** Orden de plataformas en el Inicio. */
private val PLATFORM_ORDER = listOf(Platform.PSN, Platform.STEAM, Platform.RETROACHIEVEMENTS, Platform.XBOX)

private const val RECENT_LIMIT = 12

/** La cuenta que da nombre y avatar a la app: la primera en el orden PSN, Steam, RA, Xbox. */
fun mainIdentity(accounts: List<Account>): Account? =
    PLATFORM_ORDER.firstNotNullOfOrNull { p -> accounts.firstOrNull { it.platform == p } }

fun syncAgo(last: Instant?, now: Instant): String {
    if (last == null) return "sin sincronizar"
    val seconds = (now - last).inWholeSeconds
    val minutes = seconds / 60
    val hours = minutes / 60
    val days = hours / 24
    return when {
        seconds < 60 -> "un momento"
        minutes < 60 -> "$minutes min"
        hours < 24 -> "$hours h"
        days == 1L -> "1 día"
        else -> "$days días"
    }
}

private fun statusText(count: Int, last: Instant?, now: Instant): String {
    val plural = if (count == 1) "1 plataforma" else "$count plataformas"
    return if (last == null) "$plural · sin sincronizar" else "$plural · sincronizado hace ${syncAgo(last, now)}"
}

private fun isFull(e: GameListEntry) = e.base.total > 0 && e.base.earned == e.base.total

private fun kpis(games: List<GameListEntry>): HomeKpis {
    val mean = meanCompletion(games.map { it.base })
    val platinumOrFull = games.count { it.platinumAt != null || isCompleted(it.base, false, it.raAward?.kind) }
    val completed = games.count { isFull(it) && it.dlc.earned == it.dlc.total }
    val unlocks = games.sumOf { it.base.earned + it.dlc.earned }
    return HomeKpis(
        meanCompletion = mean?.let { "${it.roundToInt()}%" } ?: "—",
        platinumOrFull = formatThousands(platinumOrFull),
        completed = formatThousands(completed),
        totalUnlocks = formatThousands(unlocks),
    )
}

private fun profileLine(account: Account, games: List<GameListEntry>): String {
    val mine = games.filter { it.game.key.platform == account.platform }
    fun stat(key: String) = account.nativeStats[key]?.toIntOrNull()?.let { formatThousands(it) }
    val parts = when (account.platform) {
        Platform.PSN -> listOf(
            stat("level")?.let { "Nivel $it" },
            stat("platinum")?.let { "◆ $it" },
        )
        Platform.STEAM -> listOf(
            stat("level")?.let { "Nivel $it" },
            "${formatThousands(mine.count { isFull(it) })} al 100%",
        )
        Platform.RETROACHIEVEMENTS -> listOf(
            stat("TotalPoints")?.let { "$it pts" },
            "${formatThousands(mine.count { it.raAward?.kind == RaAwardKind.MASTERED })} masterizados",
        )
        Platform.XBOX -> listOf(
            stat("gamerscore")?.let { "$it G" },
            "${formatThousands(mine.count { isCompleted(it.base, it.platinumAt != null, it.raAward?.kind) })} completos",
        )
    }
    return parts.filterNotNull().joinToString(" · ")
}

private fun alertMessage(platform: Platform, error: SyncError): String = when (error.kind) {
    SyncErrorKind.UNAUTHORIZED -> error.message ?: "Vuelve a vincular ${platformLabel(platform)}."
    else -> "No se pudo sincronizar ${platformLabel(platform)}."
}

fun buildHomeUi(
    accounts: List<Account>,
    games: List<GameListEntry>,
    syncStates: Map<Platform, Instant>,
    errors: Map<Platform, SyncError>,
    now: Instant,
): HomeUi {
    val ordered = PLATFORM_ORDER.mapNotNull { p -> accounts.firstOrNull { it.platform == p } }
    val identity = mainIdentity(accounts)
    val steam = ordered.firstOrNull { it.platform == Platform.STEAM }
    return HomeUi(
        name = identity?.username,
        avatarUrl = identity?.avatarUrl,
        statusText = statusText(ordered.size, syncStates.values.maxOrNull(), now),
        backgroundVideoUrl = steam?.nativeStats?.get("backgroundMp4"),
        backgroundImageUrl = steam?.nativeStats?.get("backgroundImage"),
        kpis = kpis(games),
        profiles = ordered.map { ProfileCardUi(it.platform, it.username, it.avatarUrl, profileLine(it, games)) },
        recent = games.filter { it.lastActivityAt != null }.take(RECENT_LIMIT).map { e ->
            RecentTileUi(
                key = e.game.key,
                title = e.game.title,
                coverUrl = e.game.coverUrl,
                platform = e.game.key.platform,
                caption = "${e.game.subPlatform ?: platformLabel(e.game.key.platform)} · ${percentLabel(e.base.percent)}",
                percent = e.base.percent,
            )
        },
        alerts = PLATFORM_ORDER.mapNotNull { p -> errors[p]?.let { SyncAlertUi(p, alertMessage(p, it)) } },
    )
}
