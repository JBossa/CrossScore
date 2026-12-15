package dev.logros.ui.home

import dev.logros.core.model.AchievementKey

import dev.logros.core.art.GameArt
import dev.logros.core.metrics.Progress
import dev.logros.core.model.Account
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.Tier
import dev.logros.data.repo.RecentUnlock
import kotlinx.datetime.TimeZone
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
        subsetRaAwards: List<RaGameAward> = emptyList(),
    ) = GameListEntry(
        game = Game(GameKey(platform, title), title, "cover-$title", null, subPlatform, null, null),
        hasDetail = true, base = base, dlc = dlc, dlcGroups = 0, earnedByTier = emptyMap(),
        points = null, platinumAt = platinumAt, firstUnlockAt = null, lastBaseUnlockAt = null,
        raAward = raAward, lastActivityAt = lastActivityAt, subsetRaAwards = subsetRaAwards,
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
        assertEquals(83.33, k.meanPercent!!, 0.01)
        assertEquals("3", k.platinumOrFull)
        assertEquals("1", k.completed)
        assertEquals("26", k.totalUnlocks)
    }

    /** Como `is_fully_completed` del core: en RA los subsets sin terminar no quitan el completado del base. */
    @Test
    fun raConSubsetsSinTerminarSigueCompletoSiElBaseEstaMasterizado() {
        val masterizado = entry(
            "ra", Platform.RETROACHIEVEMENTS, Progress(10, 10), Progress(1, 5),
            raAward = RaGameAward(RaAwardKind.MASTERED, now),
        )
        val completado = entry(
            "ra2", Platform.RETROACHIEVEMENTS, Progress(8, 10), Progress(0, 3),
            raAward = RaGameAward(RaAwardKind.COMPLETED, now),
        )
        val batido = entry(
            "ra3", Platform.RETROACHIEVEMENTS, Progress(10, 10), Progress(3, 3),
            raAward = RaGameAward(RaAwardKind.BEATEN_HARDCORE, now),
        )
        val sinPremio = entry("ra4", Platform.RETROACHIEVEMENTS, Progress(10, 10), Progress(0, 2))
        val steamConDlc = entry("steam", Platform.STEAM, Progress(10, 10), Progress(1, 4))
        val games = listOf(masterizado, completado, batido, sinPremio, steamConDlc)

        assertEquals(listOf(true, true, false, false, false), games.map { it.isFullyCompleted() })
        assertEquals("2", build(games = games).kpis.completed)
        assertNull(nextGoal(listOf(masterizado, completado), emptyMap()))
    }

    @Test
    fun raMasterizadosDelPerfilSumanSubsets() {
        val games = listOf(
            entry(
                "r1", Platform.RETROACHIEVEMENTS, raAward = RaGameAward(RaAwardKind.MASTERED, now),
                subsetRaAwards = listOf(RaGameAward(RaAwardKind.MASTERED, now), RaGameAward(RaAwardKind.COMPLETED, now)),
            ),
            entry(
                "r2", Platform.RETROACHIEVEMENTS, raAward = RaGameAward(RaAwardKind.BEATEN_HARDCORE, now),
                subsetRaAwards = listOf(RaGameAward(RaAwardKind.MASTERED, now)),
            ),
        )
        val line = build(listOf(account(Platform.RETROACHIEVEMENTS)), games).platforms
            .single { it.platform == Platform.RETROACHIEVEMENTS }.line
        assertEquals("3 masterizados", line)
    }

    /** En el Inicio lleva el estilo de completado el juego completado del todo (DLC incluidos) o con el platino. */
    @Test
    fun recentAndFeaturedMarkFullyCompletedGames() {
        val games = listOf(
            entry("done", base = Progress(10, 10), lastActivityAt = now),
            entry("dlc", base = Progress(10, 10), dlc = Progress(1, 2), lastActivityAt = now - 1.seconds),
            entry("plat", Platform.PSN, Progress(40, 41), platinumAt = now, lastActivityAt = now - 2.seconds),
        )
        val ui = build(listOf(account(Platform.STEAM), account(Platform.PSN)), games)
        assertEquals(listOf(true, false, true), ui.recent.map { it.completed })
        assertEquals(ui.recent.map { it.completed }, ui.featured.map { it.completed })
    }

    @Test
    fun featuredRecentAndNextGoalUseAllAchievementGroups() {
        val game = entry("DLC", base = Progress(10, 10), dlc = Progress(1, 2), lastActivityAt = now)
        val ui = build(listOf(account(Platform.STEAM)), listOf(game))

        assertEquals("92% · 11/12", ui.featured.single().progressText)
        assertEquals("Steam · 92%", ui.recent.single().caption)
        val goal = checkNotNull(ui.nextGoal)
        assertEquals("Te falta 1 logro para completar DLC", goal.text)
        assertEquals(11f / 12f, goal.fraction)
        assertEquals("cover-DLC", goal.portraitUrl)
        assertEquals("0 al 100%", ui.platforms.single().line)
    }

    @Test
    fun dailyCountsUseLocalDatesAndIgnoreFutureUnlocks() {
        val midnightInBogota = Instant.parse("2026-12-07T05:00:00Z")
        val times = listOf(
            Instant.parse("2026-12-01T04:59:59Z"),
            Instant.parse("2026-12-01T05:00:00Z"),
            midnightInBogota - 1.seconds,
            midnightInBogota,
            midnightInBogota + 1.seconds,
        )

        val days = dailyCounts(times, midnightInBogota, TimeZone.of("America/Bogota"))
        assertEquals(listOf(1, 0, 0, 0, 0, 1, 1), days.map { it.unlocks })
        assertEquals("2026-12-01", days.first().date.toString())
        assertEquals("2026-12-07", days.last().date.toString())
    }

    @Test
    fun noAccounts() {
        val ui = build()
        assertNull(ui.greeting)
        assertEquals("—", ui.kpis.meanCompletion)
        assertNull(ui.kpis.meanPercent)
        assertEquals("0", ui.kpis.platinumOrFull)
        assertEquals("0", ui.kpis.completed)
        assertEquals("0", ui.kpis.totalUnlocks)
        assertEquals(emptyList(), ui.platforms)
        assertEquals(emptyList(), ui.recent)
        assertEquals(emptyList(), ui.alerts)
        assertEquals("0 plataformas · sin sincronizar", ui.statusText)
    }

    @Test
    fun identityPrefersPsn() {
        val ui = build(accounts = listOf(account(Platform.XBOX, "x"), account(Platform.PSN, "p"), account(Platform.STEAM, "s")))
        assertEquals("Hola, p", ui.greeting)
        assertEquals("avatar-p", ui.platforms.first().avatarUrl)
        assertEquals(listOf(Platform.PSN, Platform.STEAM, Platform.XBOX), ui.platforms.map { it.platform })
    }

    @Test
    fun identityFallsBackInOrder() {
        assertEquals("Hola, s", build(accounts = listOf(account(Platform.XBOX, "x"), account(Platform.RETROACHIEVEMENTS, "r"), account(Platform.STEAM, "s"))).greeting)
        assertEquals("Hola, r", build(accounts = listOf(account(Platform.XBOX, "x"), account(Platform.RETROACHIEVEMENTS, "r"))).greeting)
        assertEquals("Hola, x", build(accounts = listOf(account(Platform.XBOX, "x"))).greeting)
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
        val lines = build(accounts, games).platforms.associate { it.platform to it.line }
        assertEquals("Nivel 393 · ◆ 90", lines[Platform.PSN])
        assertEquals("Nivel 18 · 11 al 100%", lines[Platform.STEAM])
        assertEquals("2.140 pts · 4 masterizados", lines[Platform.RETROACHIEVEMENTS])
        assertEquals("18.611 G · 9 completos", lines[Platform.XBOX])

        val empty = build(Platform.entries.map { account(it) }, games).platforms.associate { it.platform to it.line }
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

    @Test
    fun mainIdentityRespectsPreferredAndFallsBackWhenMissing() {
        val accounts = listOf(account(Platform.PSN, "psn"), account(Platform.STEAM, "steam"), account(Platform.XBOX, "xbox"))
        assertEquals(Platform.XBOX, mainIdentity(accounts, preferred = Platform.XBOX)?.platform)
        assertEquals(Platform.STEAM, mainIdentity(accounts, preferred = Platform.STEAM)?.platform)
        // Si la preferida no está vinculada, vuelve al orden automático (PSN primero).
        assertEquals(Platform.PSN, mainIdentity(accounts, preferred = Platform.RETROACHIEVEMENTS)?.platform)
        assertEquals(Platform.PSN, mainIdentity(accounts, preferred = null)?.platform)
        val ui = buildHomeUi(accounts, emptyList(), emptyMap(), emptyMap(), now, preferredPrimary = Platform.XBOX)
        assertEquals("Hola, xbox", ui.greeting)
    }

    private fun art(hero: String) = GameArt(1, hero, "logo-$hero", "por-$hero", "thumb-$hero")

    @Test
    fun weeklyCountsGroupsByMondayWeeks() {
        val zone = TimeZone.UTC
        // 2026-11-26 es jueves; su semana empieza el lunes 2026-11-23.
        val nowT = Instant.parse("2026-11-26T12:00:00Z")
        val sunday = Instant.parse("2026-11-22T23:00:00Z")
        val monday = Instant.parse("2026-11-23T00:30:00Z")
        val counts = weeklyCounts(listOf(sunday, monday, monday, nowT), nowT, zone)
        assertEquals(12, counts.size)
        assertEquals(1, counts[10])
        assertEquals(3, counts[11])
        assertEquals(4, counts.sum())
        // Fuera de las 12 semanas: no cuenta.
        assertEquals(0, weeklyCounts(listOf(Instant.parse("2026-01-01T00:00:00Z")), nowT, zone).sum())
    }

    @Test
    fun featuredTakesFiveMostRecentWithArt() {
        val games = (1..7).map { entry("g$it", Platform.STEAM, Progress(it, 20), lastActivityAt = now - it.seconds) }
        val artMap = mapOf(games[0].game.key to art("a"), games[2].game.key to art("c"))
        val f = buildHomeUi(emptyList(), games, emptyMap(), emptyMap(), now, artMap).featured
        assertEquals(listOf("g1", "g2", "g3", "g4", "g5"), f.map { it.title })
        assertEquals("a", f[0].heroUrl)
        assertNull(f[1].heroUrl)
        assertEquals("c", f[2].heroUrl)
        assertEquals("logo-c", f[2].logoUrl)
        assertEquals("5% · 1/20", f[0].progressText)
    }

    @Test
    fun featuredProgressTextWithoutTotal() {
        val games = listOf(entry("g", base = Progress(3, 0), lastActivityAt = now))
        assertEquals("3 logros", build(games = games).featured.single().progressText)
    }

    @Test
    fun nextGoalPicksFewestRemaining() {
        val games = listOf(
            entry("Dieciocho", base = Progress(18, 20), lastActivityAt = now),
            entry("Nueve", base = Progress(9, 10), lastActivityAt = now - 5.seconds),
        )
        val g = nextGoal(games, mapOf(games[1].game.key to art("n")))!!
        assertEquals("Te falta 1 logro para completar Nueve", g.text)
        assertEquals(0.9f, g.fraction, 0.001f)
        assertEquals("thumb-n", g.portraitUrl)
        assertEquals("Te faltan 2 logros para completar Dieciocho", nextGoal(games.take(1), emptyMap())!!.text)
    }

    @Test
    fun nextGoalTieGoesToMostRecent() {
        val games = listOf(
            entry("Reciente", base = Progress(8, 10), lastActivityAt = now),
            entry("Viejo", base = Progress(18, 20), lastActivityAt = now - 9.seconds),
        )
        assertEquals("Reciente", nextGoal(games, emptyMap())!!.title)
    }

    @Test
    fun nextGoalNoneWhenAllCompleteOrUnstarted() {
        val games = listOf(entry("lleno", base = Progress(10, 10)), entry("nada", base = Progress(0, 10)))
        assertNull(nextGoal(games, emptyMap()))
        assertNull(build(games = games).nextGoal)
    }

    /** Un juego ya completo (premio de RA completado o masterizado, o platino) no es un objetivo. */
    @Test
    fun nextGoalSkipsCompletedGames() {
        val games = listOf(
            entry("Masterizado", Platform.RETROACHIEVEMENTS, Progress(9, 10), raAward = RaGameAward(RaAwardKind.MASTERED, now)),
            entry("Completado", Platform.RETROACHIEVEMENTS, Progress(8, 10), raAward = RaGameAward(RaAwardKind.COMPLETED, now)),
            entry("Platino", Platform.PSN, Progress(40, 41), platinumAt = now),
            entry("Batido", Platform.RETROACHIEVEMENTS, Progress(6, 10), raAward = RaGameAward(RaAwardKind.BEATEN_HARDCORE, now)),
            entry("Lejano", Platform.STEAM, Progress(1, 10)),
        )
        assertEquals("Batido", nextGoal(games, emptyMap())!!.title)
        assertNull(nextGoal(games.take(3), emptyMap()))
    }

    @Test
    fun pointsTextPerPlatform() {
        assertEquals("+50 G", pointsText(Platform.XBOX, null, 50))
        assertEquals("+10 pts", pointsText(Platform.RETROACHIEVEMENTS, null, 10))
        assertEquals("Oro", pointsText(Platform.PSN, Tier.GOLD, null))
        assertEquals("Platino", pointsText(Platform.PSN, Tier.PLATINUM, null))
        assertNull(pointsText(Platform.STEAM, null, 5))
    }

    @Test
    fun platformSummaryOrderAndCompletion() {
        val accounts = listOf(
            account(Platform.XBOX), account(Platform.RETROACHIEVEMENTS), account(Platform.STEAM), account(Platform.PSN),
        )
        val games = listOf(
            entry("a", Platform.STEAM, Progress(5, 10)),
            entry("b", Platform.STEAM, Progress(10, 10)),
            entry("c", Platform.PSN, Progress(1, 4)),
        )
        val p = build(accounts, games).platforms
        assertEquals(listOf(Platform.PSN, Platform.STEAM, Platform.RETROACHIEVEMENTS, Platform.XBOX), p.map { it.platform })
        assertEquals(0.75f, p[1].completion, 0.001f)
        assertEquals(0.25f, p[0].completion, 0.001f)
        assertEquals(0f, p[2].completion, 0.001f)
    }

    @Test
    fun greetingAndActivity() {
        assertNull(build().greeting)
        val key = GameKey(Platform.XBOX, "x")
        val logro = AchievementKey(key, "id-logro")
        val ui = buildHomeUi(
            listOf(account(Platform.PSN, "Juan")), emptyList(), emptyMap(), emptyMap(), now,
            unlocks = listOf(RecentUnlock(key, "Halo", "Logro", "i", null, 50, now - 120.seconds, logro)),
        )
        assertEquals("Hola, Juan", ui.greeting)
        val row = ui.activity.single()
        assertEquals("+50 G", row.pointsText)
        assertEquals("hace 2 min", row.agoText)
        assertEquals("Halo · Xbox", row.gameAndPlatform)
        assertEquals("XBOX:x:id-logro:${(now - 120.seconds).toEpochMilliseconds()}", row.id)
        assertEquals(logro, row.logro.clave)
    }

    /** Cada fila de actividad tiene un id propio (clave de las listas), aunque coincidan juego, nombre y hora. */
    @Test
    fun activityIdsAreUnique() {
        val key = GameKey(Platform.PSN, "g")
        val steam = GameKey(Platform.STEAM, "g")
        val at = now - 60.seconds
        val repetido = RecentUnlock(key, "Juego", "Mismo", null, Tier.BRONZE, null, at, AchievementKey(key, "id1"))
        val ui = buildHomeUi(
            emptyList(), emptyList(), emptyMap(), emptyMap(), now,
            unlocks = listOf(
                repetido, repetido,
                repetido.copy(key = AchievementKey(key, "id2"), tier = Tier.SILVER),
                repetido.copy(game = steam, key = AchievementKey(steam, "id1"), tier = null),
            ),
        )
        val ids = ui.activity.map { it.id }
        assertEquals(ids.size, ids.toSet().size, "ids repetidos: $ids")
        assertEquals("PSN:g:id1:${at.toEpochMilliseconds()}", ids[0])
        assertEquals("PSN:g:id1:${at.toEpochMilliseconds()}#2", ids[1])
        assertEquals("PSN:g:id2:${at.toEpochMilliseconds()}", ids[2])
    }
}
