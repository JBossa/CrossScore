package dev.logros.ui.home

import dev.logros.core.art.GameArt
import dev.logros.core.metrics.Progress
import dev.logros.core.metrics.isCompleted
import dev.logros.core.metrics.meanCompletion
import dev.logros.core.model.Account
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.Tier
import dev.logros.data.repo.RecentUnlock
import dev.logros.ui.games.AchievementDetailSource
import dev.logros.data.repo.GameListEntry
import dev.logros.data.repo.SyncError
import dev.logros.data.repo.SyncErrorKind
import dev.logros.ui.games.formatThousands
import dev.logros.ui.games.isDone
import dev.logros.ui.sync.percentLabel
import dev.logros.ui.sync.platformLabel
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt
import kotlin.time.Instant

/** [meanCompletion] es el texto («60%», «—»); [meanPercent], el mismo dato en número (0..100) para el anillo. */
data class HomeKpis(
    val meanCompletion: String,
    val platinumOrFull: String,
    val completed: String,
    val totalUnlocks: String,
    val meanPercent: Double?,
)

data class RecentTileUi(
    val key: GameKey,
    val title: String,
    val coverUrl: String?,
    val platform: Platform,
    val caption: String,
    val percent: Double?,
    val portraitUrl: String? = null,
    val completed: Boolean = false,
)

data class FeaturedUi(
    val key: GameKey,
    val title: String,
    val platform: Platform,
    val heroUrl: String?,
    val logoUrl: String?,
    val percent: Double?,
    val progressText: String,
    val completed: Boolean = false,
)

/** [id] es único en la lista (clave para las listas perezosas y el foco). */
data class ActivityRowUi(
    val id: String,
    val key: GameKey,
    val name: String,
    val iconUrl: String?,
    val gameAndPlatform: String,
    val pointsText: String?,
    val agoText: String,
    val logro: AchievementDetailSource,
)

data class PlatformSummaryUi(
    val platform: Platform,
    val username: String,
    val avatarUrl: String?,
    val line: String,
    val completion: Float,
)

data class NextGoalUi(val key: GameKey, val title: String, val portraitUrl: String?, val text: String, val fraction: Float)

data class HomeActivityDay(val date: LocalDate, val unlocks: Int)

data class SyncAlertUi(val platform: Platform, val message: String)

data class HomeUi(
    val statusText: String,
    val backgroundVideoUrl: String?,
    val backgroundImageUrl: String?,
    val kpis: HomeKpis,
    val recent: List<RecentTileUi>,
    val alerts: List<SyncAlertUi>,
    val featured: List<FeaturedUi> = emptyList(),
    val weeklyActivity: List<Int> = List(WEEKS) { 0 },
    val activity: List<ActivityRowUi> = emptyList(),
    val platforms: List<PlatformSummaryUi> = emptyList(),
    val nextGoal: NextGoalUi? = null,
    val greeting: String? = null,
    /** Posición del destacado activo dentro de [featured], sincronizada atómicamente con la lista. */
    val featuredIndex: Int = 0,
    /** Clave del juego destacado activo; `null` si [featured] está vacía. */
    val featuredKey: GameKey? = featured.getOrNull(featuredIndex)?.key,
    val dailyActivity: List<HomeActivityDay> = emptyList(),
)

/** Orden de plataformas en el Inicio. */
private val PLATFORM_ORDER = listOf(Platform.PSN, Platform.STEAM, Platform.RETROACHIEVEMENTS, Platform.XBOX)

private const val RECENT_LIMIT = 12
private const val FEATURED_LIMIT = 5
const val WEEKS = 12
const val ACTIVITY_DAYS = 7
const val ACTIVITY_LIMIT = 6

/** Desbloqueos por semana (lunes a domingo, en [zone]); el último valor es la semana de [now]. */
fun weeklyCounts(times: List<Instant>, now: Instant, zone: TimeZone, weeks: Int = WEEKS): List<Int> {
    val start = weeklyStart(now, zone, weeks)
    val counts = IntArray(weeks)
    for (t in times) {
        val day = start.daysUntil(t.toLocalDateTime(zone).date)
        if (day < 0) continue
        val index = day / 7
        if (index < weeks) counts[index]++
    }
    return counts.toList()
}

/** Lunes de la semana más antigua de la gráfica. */
private fun weeklyStart(now: Instant, zone: TimeZone, weeks: Int): LocalDate {
    val today = now.toLocalDateTime(zone).date
    val monday = today.minus(today.dayOfWeek.ordinal, DateTimeUnit.DAY)
    return monday.minus((weeks - 1) * 7, DateTimeUnit.DAY)
}

/** Primer instante de la gráfica: cota inferior para pedir los desbloqueos. */
fun weeklySince(now: Instant, zone: TimeZone, weeks: Int = WEEKS): Instant =
    weeklyStart(now, zone, weeks).atStartOfDayIn(zone)

internal fun dailyCounts(times: List<Instant>, now: Instant, zone: TimeZone): List<HomeActivityDay> {
    val start = now.toLocalDateTime(zone).date.minus(ACTIVITY_DAYS - 1, DateTimeUnit.DAY)
    val counts = IntArray(ACTIVITY_DAYS)
    for (time in times) {
        if (time > now) continue
        val day = start.daysUntil(time.toLocalDateTime(zone).date)
        if (day in counts.indices) counts[day]++
    }
    return counts.mapIndexed { day, count -> HomeActivityDay(start.plus(day, DateTimeUnit.DAY), count) }
}

/** Texto de puntos de un desbloqueo según la plataforma; Steam no muestra nada. */
fun pointsText(platform: Platform, tier: Tier?, points: Int?): String? = when (platform) {
    Platform.XBOX -> points?.let { "+$it G" }
    Platform.RETROACHIEVEMENTS -> points?.let { "+$it pts" }
    Platform.PSN -> tier?.let {
        when (it) {
            Tier.PLATINUM -> "Platino"
            Tier.GOLD -> "Oro"
            Tier.SILVER -> "Plata"
            Tier.BRONZE -> "Bronce"
        }
    }
    Platform.STEAM -> null
}

private fun GameArt.tile(): String? = portraitThumbUrl ?: portraitUrl

internal fun GameListEntry.totalProgress(): Progress =
    Progress(base.earned + dlc.earned, base.total + dlc.total)

/**
 * En RA los grupos no base son subsets con su propio premio: no condicionan el del juego base
 * (como `is_fully_completed` del core). En el resto, los DLC tienen que estar completos.
 */
internal fun GameListEntry.extrasDone(): Boolean =
    (raAward != null && game.key.platform == Platform.RETROACHIEVEMENTS) || dlc.earned >= dlc.total

internal fun GameListEntry.isFullyCompleted(): Boolean =
    extrasDone() && isCompleted(base, platinumAt != null, raAward?.kind)

/** Masterizados de RA como en la web: cada conjunto (base o subset) con ese premio suma uno. */
internal fun List<GameListEntry>.raAwardCount(vararg kinds: RaAwardKind, includeSubsets: Boolean = true): Int =
    sumOf { g ->
        val base = if (g.raAward?.kind?.let { it in kinds } == true) 1 else 0
        val subsets = if (includeSubsets) g.subsetRaAwards.count { it.kind in kinds } else 0
        base + subsets
    }

/**
 * Entre los juegos empezados y sin terminar, el que menos logros tiene por ganar; empate: el más reciente (primero).
 * Se incluyen los DLC. Con ellos completos, un platino o premio de RA puede completar la base.
 */
fun nextGoal(games: List<GameListEntry>, art: Map<GameKey, GameArt>): NextGoalUi? {
    val e = games
        .filterNot { it.isFullyCompleted() }
        .map { it to it.totalProgress() }
        .filter { (_, progress) -> progress.earned > 0 && progress.earned < progress.total }
        .minByOrNull { (_, progress) -> progress.total - progress.earned } ?: return null
    val (entry, progress) = e
    val left = progress.total - progress.earned
    val text = if (left == 1) "Te falta 1 logro para completar ${entry.game.title}"
    else "Te faltan $left logros para completar ${entry.game.title}"
    val cover = art[entry.game.key]?.tile() ?: entry.game.coverUrl
    return NextGoalUi(entry.game.key, entry.game.title, cover, text, progress.earned.toFloat() / progress.total)
}

/**
 * El id une plataforma, juego, clave del logro y hora; si se repite, lleva detrás `#2`, `#3`...
 */
private fun activityRows(unlocks: List<RecentUnlock>, now: Instant): List<ActivityRowUi> {
    val seen = mutableMapOf<String, Int>()
    return unlocks.map { u ->
        val base = "${u.game.platform.name}:${u.game.externalId}:${u.key.externalId}:${u.at.toEpochMilliseconds()}"
        val n = (seen[base] ?: 0) + 1
        seen[base] = n
        ActivityRowUi(
            id = if (n == 1) base else "$base#$n",
            key = u.game,
            name = u.name,
            iconUrl = u.iconUrl,
            gameAndPlatform = "${u.gameTitle} · ${platformLabel(u.game.platform)}",
            pointsText = pointsText(u.game.platform, u.tier, u.points),
            agoText = "hace ${syncAgo(u.at, now)}",
            logro = AchievementDetailSource(u.key, u.name, u.gameTitle, u.iconUrl, u.tier, u.points, u.at),
        )
    }
}

/** La cuenta que da nombre y avatar a la app: la preferida si está vinculada, o la primera en PSN, Steam, RA, Xbox. */
fun mainIdentity(accounts: List<Account>, preferred: Platform? = null): Account? =
    preferred?.let { p -> accounts.firstOrNull { it.platform == p } }
        ?: PLATFORM_ORDER.firstNotNullOfOrNull { p -> accounts.firstOrNull { it.platform == p } }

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

/** Igual que `is_fully_completed` del core: con premio de RA manda el premio; sin él, base y DLC completos. */
private fun isFullyCompletedLikeCore(e: GameListEntry): Boolean {
    val award = e.raAward ?: return isFull(e) && e.dlc.earned == e.dlc.total
    return (award.kind == RaAwardKind.COMPLETED || award.kind == RaAwardKind.MASTERED) && e.extrasDone()
}

private fun kpis(games: List<GameListEntry>): HomeKpis {
    val mean = meanCompletion(games.map { it.base })
    val platinumOrFull = games.count { it.platinumAt != null || isCompleted(it.base, false, it.raAward?.kind) }
    val completed = games.count(::isFullyCompletedLikeCore)
    val unlocks = games.sumOf { it.base.earned + it.dlc.earned }
    return HomeKpis(
        meanCompletion = mean?.let { "${it.roundToInt()}%" } ?: "—",
        platinumOrFull = formatThousands(platinumOrFull),
        completed = formatThousands(completed),
        totalUnlocks = formatThousands(unlocks),
        meanPercent = mean,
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
            "${formatThousands(mine.count { it.isFullyCompleted() })} al 100%",
        )
        Platform.RETROACHIEVEMENTS -> listOf(
            stat("TotalPoints")?.let { "$it pts" },
            "${formatThousands(mine.raAwardCount(RaAwardKind.MASTERED))} masterizados",
        )
        Platform.XBOX -> listOf(
            stat("gamerscore")?.let { "$it G" },
            "${formatThousands(mine.count { it.isFullyCompleted() })} completos",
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
    art: Map<GameKey, GameArt> = emptyMap(),
    unlocks: List<RecentUnlock> = emptyList(),
    weekly: List<Int> = List(WEEKS) { 0 },
    preferredPrimary: Platform? = null,
    daily: List<HomeActivityDay> = emptyList(),
): HomeUi {
    val ordered = PLATFORM_ORDER.mapNotNull { p -> accounts.firstOrNull { it.platform == p } }
    val identity = mainIdentity(accounts, preferredPrimary)
    val steam = ordered.firstOrNull { it.platform == Platform.STEAM }
    return HomeUi(
        statusText = statusText(ordered.size, syncStates.values.maxOrNull(), now),
        backgroundVideoUrl = steam?.nativeStats?.get("backgroundMp4"),
        backgroundImageUrl = steam?.nativeStats?.get("backgroundImage"),
        kpis = kpis(games),
        recent = games.filter { it.lastActivityAt != null }.take(RECENT_LIMIT).map { e ->
            val percent = e.totalProgress().percent
            RecentTileUi(
                key = e.game.key,
                title = e.game.title,
                coverUrl = e.game.coverUrl,
                platform = e.game.key.platform,
                caption = "${e.game.subPlatform ?: platformLabel(e.game.key.platform)} · ${percentLabel(percent)}",
                percent = percent,
                portraitUrl = art[e.game.key]?.tile(),
                completed = e.isDone(),
            )
        },
        alerts = PLATFORM_ORDER.mapNotNull { p -> errors[p]?.let { SyncAlertUi(p, alertMessage(p, it)) } },
        featured = games.filter { it.lastActivityAt != null }.take(FEATURED_LIMIT).map { e ->
            val a = art[e.game.key]
            val progress = e.totalProgress()
            FeaturedUi(
                key = e.game.key,
                title = e.game.title,
                platform = e.game.key.platform,
                heroUrl = a?.heroUrl,
                logoUrl = a?.logoUrl,
                percent = progress.percent,
                progressText = if (progress.total > 0) {
                    "${percentLabel(progress.percent)} · ${progress.earned}/${progress.total}"
                } else {
                    "${progress.earned} logros"
                },
                completed = e.isDone(),
            )
        },
        weeklyActivity = weekly,
        dailyActivity = daily,
        activity = activityRows(unlocks.take(ACTIVITY_LIMIT), now),
        platforms = ordered.map { acc ->
            val mean = meanCompletion(games.filter { it.game.key.platform == acc.platform }.map { it.base })
            PlatformSummaryUi(
                acc.platform, acc.username, acc.avatarUrl, profileLine(acc, games),
                ((mean ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f),
            )
        },
        nextGoal = nextGoal(games, art),
        greeting = identity?.let { "Hola, ${it.username}" },
    )
}
