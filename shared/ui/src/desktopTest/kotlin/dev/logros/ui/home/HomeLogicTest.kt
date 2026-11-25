package dev.logros.ui.home

import dev.logros.core.metrics.Progress
import dev.logros.core.model.Account
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.data.repo.GameListEntry
import dev.logros.data.repo.SyncError
import dev.logros.data.repo.SyncErrorKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class HomeLogicTest {
    private val now = Instant.fromEpochSeconds(1_000_000)

    private fun entry(
        title: String,
        platform: Platform = Platform.STEAM,
        base: Progress = Progress(0, 10),
        dlc: Progress = Progress(0, 0),
        platinumAt: Instant? = null,
        raAward: RaGameAward? = null,
        lastActivityAt: Instant? = null,
        subPlatform: String? = null,
    ) = GameListEntry(
        game = Game(GameKey(platform, title), title, "cover-$title", null, subPlatform, null, null),
        hasDetail = true, base = base, dlc = dlc, dlcGroups = 0, earnedByTier = emptyMap(),
        points = null, platinumAt = platinumAt, firstUnlockAt = null, lastBaseUnlockAt = null,
        raAward = raAward, lastActivityAt = lastActivityAt,
    )

    private fun account(p: Platform, name: String = p.name, stats: Map<String, String> = emptyMap()) =
        Account(p, "id-$name", name, "avatar-$name", stats)

    private fun build(
        accounts: List<Account> = emptyList(),
        games: List<GameListEntry> = emptyList(),
        sync: Map<Platform, Instant> = emptyMap(),
        errors: Map<Platform, SyncError> = emptyMap(),
    ) = buildHomeUi(accounts, games, sync, errors, now)

    @Test
    fun kpisFollowDefinitions() {
        val games = listOf(
            entry("psn", Platform.PSN, Progress(5, 10), platinumAt = now),
            entry("ra", Platform.RETROACHIEVEMENTS, Progress(10, 10), raAward = RaGameAward(RaAwardKind.MASTERED, now)),
            entry("steam", Platform.STEAM, Progress(10, 10), Progress(1, 4)),
            entry("none", Platform.STEAM, Progress(0, 10)),
        )
        val k = build(games = games).kpis
        // porcentajes 50, 100, 100 (el de 0 no cuenta) -> 83,33
        assertEquals("83%", k.meanCompletion)
        assertEquals("3", k.platinumOrFull)
        assertEquals("1", k.completed)
        assertEquals("26", k.totalUnlocks)
    }

    @Test
    fun noAccounts() {
        val ui = build()
        assertNull(ui.name)
        assertNull(ui.avatarUrl)
        assertEquals("—", ui.kpis.meanCompletion)
        assertEquals("0", ui.kpis.platinumOrFull)
        assertEquals("0", ui.kpis.completed)
        assertEquals("0", ui.kpis.totalUnlocks)
        assertEquals(emptyList(), ui.profiles)
        assertEquals(emptyList(), ui.recent)
        assertEquals(emptyList(), ui.alerts)
        assertEquals("0 plataformas · sin sincronizar", ui.statusText)
    }

    @Test
    fun identityPrefersPsn() {
        val ui = build(accounts = listOf(account(Platform.XBOX, "x"), account(Platform.PSN, "p"), account(Platform.STEAM, "s")))
        assertEquals("p", ui.name)
        assertEquals("avatar-p", ui.avatarUrl)
        assertEquals(listOf(Platform.PSN, Platform.STEAM, Platform.XBOX), ui.profiles.map { it.platform })
    }

    @Test
    fun identityFallsBackInOrder() {
        assertEquals("s", build(accounts = listOf(account(Platform.XBOX, "x"), account(Platform.RETROACHIEVEMENTS, "r"), account(Platform.STEAM, "s"))).name)
        assertEquals("r", build(accounts = listOf(account(Platform.XBOX, "x"), account(Platform.RETROACHIEVEMENTS, "r"))).name)
        assertEquals("x", build(accounts = listOf(account(Platform.XBOX, "x"))).name)
    }

    @Test
    fun backgroundsComeFromSteam() {
        val ui = build(
            accounts = listOf(
                account(Platform.STEAM, stats = mapOf("backgroundMp4" to "v.mp4", "backgroundImage" to "i.jpg", "backgroundWebm" to "v.webm")),
            ),
        )
        assertEquals("v.mp4", ui.backgroundVideoUrl)
        assertEquals("i.jpg", ui.backgroundImageUrl)
        assertNull(build().backgroundVideoUrl)
    }

    @Test
    fun profileLinesPerPlatform() {
        val accounts = listOf(
            account(Platform.PSN, stats = mapOf("level" to "393", "platinum" to "90")),
            account(Platform.STEAM, stats = mapOf("level" to "18")),
            account(Platform.RETROACHIEVEMENTS, stats = mapOf("TotalPoints" to "2140")),
            account(Platform.XBOX, stats = mapOf("gamerscore" to "18611")),
        )
        val games = buildList {
            repeat(11) { add(entry("s$it", Platform.STEAM, Progress(10, 10))) }
            repeat(4) { add(entry("r$it", Platform.RETROACHIEVEMENTS, Progress(5, 10), raAward = RaGameAward(RaAwardKind.MASTERED, now))) }
            repeat(9) { add(entry("x$it", Platform.XBOX, Progress(10, 10))) }
        }
        val lines = build(accounts, games).profiles.associate { it.platform to it.line }
        assertEquals("Nivel 393 · ◆ 90", lines[Platform.PSN])
        assertEquals("Nivel 18 · 11 al 100%", lines[Platform.STEAM])
        assertEquals("2.140 pts · 4 masterizados", lines[Platform.RETROACHIEVEMENTS])
        assertEquals("18.611 G · 9 completos", lines[Platform.XBOX])

        val empty = build(Platform.entries.map { account(it) }, games).profiles.associate { it.platform to it.line }
        assertEquals("", empty[Platform.PSN])
        assertEquals("11 al 100%", empty[Platform.STEAM])
        assertEquals("4 masterizados", empty[Platform.RETROACHIEVEMENTS])
        assertEquals("9 completos", empty[Platform.XBOX])
    }

    @Test
    fun recentTakesTwelveWithActivity() {
        val t = Instant.fromEpochSeconds(5)
        val games = listOf(entry("noact")) +
            (1..14).map { entry("g$it", lastActivityAt = t, base = Progress(1, 7), subPlatform = if (it == 1) "PS5" else null) }
        val recent = build(games = games).recent
        assertEquals(12, recent.size)
        assertEquals("g1", recent.first().title)
        assertEquals("g12", recent.last().title)
        assertEquals("PS5 · 14%", recent.first().caption)
        assertEquals("Steam · 14%", recent[1].caption)
        assertEquals("cover-g1", recent.first().coverUrl)
    }

    @Test
    fun alertsForEachError() {
        val errors = mapOf(
            Platform.XBOX to SyncError(SyncErrorKind.NETWORK, null, now),
            Platform.RETROACHIEVEMENTS to SyncError(SyncErrorKind.UNAUTHORIZED, null, now),
            Platform.PSN to SyncError(SyncErrorKind.UNAUTHORIZED, "Token caducado.", now),
            Platform.STEAM to SyncError(SyncErrorKind.RATE_LIMITED, null, now),
        )
        assertEquals(
            listOf(
                SyncAlertUi(Platform.PSN, "Token caducado."),
                SyncAlertUi(Platform.STEAM, "No se pudo sincronizar Steam."),
                SyncAlertUi(Platform.RETROACHIEVEMENTS, "Vuelve a vincular RA."),
                SyncAlertUi(Platform.XBOX, "No se pudo sincronizar Xbox."),
            ),
            build(errors = errors).alerts,
        )
    }

    @Test
    fun syncAgoBuckets() {
        fun ago(s: Long) = syncAgo(now - s.seconds, now)
        assertEquals("un momento", ago(30))
        assertEquals("5 min", ago(300))
        assertEquals("2 h", ago(7200))
        assertEquals("1 día", ago(86_400))
        assertEquals("3 días", ago(3 * 86_400))
        assertEquals("sin sincronizar", syncAgo(null, now))
        assertEquals("un momento", ago(-100))
    }

    @Test
    fun statusTextPluralization() {
        val one = build(accounts = listOf(account(Platform.PSN)), sync = mapOf(Platform.PSN to now - 300.seconds))
        assertEquals("1 plataforma · sincronizado hace 5 min", one.statusText)
        val two = build(
            accounts = listOf(account(Platform.PSN), account(Platform.STEAM)),
            sync = mapOf(Platform.PSN to now - 7200.seconds, Platform.STEAM to now - 60.seconds),
        )
        assertEquals("2 plataformas · sincronizado hace 1 min", two.statusText)
        assertEquals("2 plataformas · sin sincronizar", build(accounts = listOf(account(Platform.PSN), account(Platform.STEAM))).statusText)
    }

    @Test
    fun mainIdentityPrefersPsn() {
        assertEquals(Platform.PSN, mainIdentity(listOf(account(Platform.STEAM), account(Platform.PSN)))?.platform)
        assertEquals(Platform.XBOX, mainIdentity(listOf(account(Platform.XBOX)))?.platform)
        assertNull(mainIdentity(emptyList()))
    }
}
