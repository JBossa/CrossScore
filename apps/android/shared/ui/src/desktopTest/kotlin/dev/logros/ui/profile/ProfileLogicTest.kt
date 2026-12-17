package dev.logros.ui.profile

import dev.logros.core.art.GameArt
import dev.logros.core.metrics.Progress
import dev.logros.core.model.Account
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.Tier
import dev.logros.data.repo.GameListEntry
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Instant

class ProfileLogicTest {
    private val zone = TimeZone.UTC
    private val t0 = Instant.parse("2026-11-19T12:00:00Z")

    private fun entry(
        title: String,
        platform: Platform = Platform.STEAM,
        base: Progress = Progress(0, 10),
        dlc: Progress = Progress(0, 0),
        platinumAt: Instant? = null,
        raAward: RaGameAward? = null,
        lastActivityAt: Instant? = null,
        subPlatform: String? = null,
        playtime: Int? = null,
        lastPlayedAt: Instant? = null,
        rare: Int = 0,
        meanRarity: Double? = null,
        subsetRaAwards: List<RaGameAward> = emptyList(),
    ) = GameListEntry(
        game = Game(GameKey(platform, title), title, "cover-$title", null, subPlatform, lastPlayedAt, playtime),
        hasDetail = true, base = base, dlc = dlc, dlcGroups = 0, earnedByTier = emptyMap(),
        points = null, platinumAt = platinumAt, firstUnlockAt = null, lastBaseUnlockAt = null,
        raAward = raAward, lastActivityAt = lastActivityAt, rareEarned = rare, meanRarity = meanRarity,
        subsetRaAwards = subsetRaAwards,
    )

    private fun account(p: Platform, stats: Map<String, String> = emptyMap()) =
        Account(p, "id", "user", "avatar", stats)

    @Test
    fun steamStatsAndXp() {
        val games = listOf(
            entry("a", base = Progress(5, 10)),
            entry("b", base = Progress(10, 10)),
            entry("c", base = Progress(0, 10)),
        )
        val ui = buildProfileUi(
            account(
                Platform.STEAM,
                mapOf(
                    "level" to "18", "xpNeeded" to "500", "badgeCount" to "12", "playtime2WeeksMinutes" to "1914",
                    "backgroundMp4" to "bg.mp4", "backgroundImage" to "bg.jpg",
                ),
            ),
            games, zone,
        )
        assertIs<ProfileUi.Steam>(ui)
        assertEquals(Platform.STEAM, ui.platform)
        assertEquals(18, ui.level)
        assertEquals("500 XP para el 19", ui.xpText)
        assertEquals("Insignias · 12", ui.badgesText)
        assertEquals("bg.mp4", ui.videoUrl)
        assertEquals("bg.jpg", ui.imageUrl)
        assertEquals(
            listOf(
                StatUi("3", "Juegos"),
                StatUi("1", "Al 100%"),
                StatUi("75%", "Media de obtención"),
                StatUi("31,9 h", "Últimas 2 semanas"),
            ),
            ui.stats,
        )
    }

    @Test
    fun steamCountsAllGroupsForCompletionAndKeepsBaseShowcase() {
        val game = entry("DLC", base = Progress(10, 10), dlc = Progress(1, 2), lastActivityAt = t0)
        val ui = assertIs<ProfileUi.Steam>(buildProfileUi(account(Platform.STEAM), listOf(game), zone))
        assertEquals(StatUi("0", "Al 100%"), ui.stats[1])
        assertEquals("11/12 logros", ui.recent.single().progress)
        assertEquals("DLC", ui.showcase.single().title)
    }

    @Test
    fun psnRowsIncludeDlcAndStopAtTheMaximumLevel() {
        val game = entry("DLC", Platform.PSN, Progress(10, 10), Progress(1, 2), lastActivityAt = t0)
        val account = account(Platform.PSN, mapOf("level" to "999", "levelProgress" to "0"))
        val ui = assertIs<ProfileUi.Psn>(buildProfileUi(account, listOf(game), zone))
        assertEquals(100, ui.levelProgress)
        assertEquals("Nivel máximo", ui.progressText)
        assertEquals("11/12", ui.recent.single().progress)
        assertNull(ui.recent.single().extra)
    }

    @Test
    fun actividadPsnMuestraCompletadoTotalSinPlatino() {
        val último = Instant.parse("2026-12-09T12:00:00Z")
        val juego = entry("DLC", Platform.PSN, Progress(10, 10), Progress(2, 2), lastActivityAt = último).copy(
            firstUnlockAt = t0,
            lastBaseUnlockAt = Instant.parse("2026-11-29T12:00:00Z"),
            lastUnlockAt = último,
        )
        val perfil = buildProfileUi(account(Platform.PSN), listOf(juego), zone)

        assertEquals("Completado en 2 semanas, 6 días", perfil.recent.single().extra)
    }

    @Test
    fun steamShowcaseOrdersByRarity() {
        val games = listOf(
            entry("common", base = Progress(10, 10), rare = 0, meanRarity = 40.0),
            entry("unknown", base = Progress(10, 10), meanRarity = null),
            entry("rare", base = Progress(10, 10), dlc = Progress(2, 5), rare = 23, meanRarity = 5.0),
            entry("mid", base = Progress(10, 10), rare = 1, meanRarity = 20.0),
            entry("extra", base = Progress(10, 10), meanRarity = 50.0),
            entry("partial", base = Progress(9, 10), meanRarity = 1.0),
        )
        val ui = buildProfileUi(account(Platform.STEAM), games, zone) as ProfileUi.Steam
        assertEquals(listOf("rare", "mid", "common", "extra"), ui.showcase.map { it.title })
        assertEquals("12 logros · 23 raros", ui.showcase[0].caption)
        assertEquals("10 logros · 1 raro", ui.showcase[1].caption)
        assertEquals("10 logros", ui.showcase[2].caption)
        assertEquals("cover-rare", ui.showcase[0].coverUrl)
    }

    @Test
    fun steamWithoutNativeStats() {
        val ui = buildProfileUi(account(Platform.STEAM), emptyList(), zone) as ProfileUi.Steam
        assertNull(ui.level)
        assertNull(ui.xpText)
        assertNull(ui.badgesText)
        assertNull(ui.videoUrl)
        assertNull(ui.imageUrl)
        assertEquals(emptyList(), ui.showcase)
        assertEquals(
            listOf(StatUi("0", "Juegos"), StatUi("0", "Al 100%"), StatUi("—", "Media de obtención"), StatUi("—", "Últimas 2 semanas")),
            ui.stats,
        )
    }

    @Test
    fun psnLevelAndTrophies() {
        val games = listOf(entry("a", Platform.PSN, platinumAt = t0), entry("b", Platform.PSN))
        val ui = buildProfileUi(
            account(Platform.PSN, mapOf("level" to "300", "levelProgress" to "42", "platinum" to "7", "silver" to "20", "bronze" to "3")),
            games, zone,
        ) as ProfileUi.Psn
        assertEquals(300, ui.level)
        assertEquals(42, ui.levelProgress)
        assertEquals("42% para el 301", ui.progressText)
        assertEquals(mapOf(Tier.PLATINUM to 7, Tier.SILVER to 20, Tier.BRONZE to 3), ui.trophies)
        assertEquals(
            listOf(
                StatUi("2", "Juegos"),
                StatUi("7", "Platinos"),
                StatUi("30", "Trofeos totales"),
                StatUi("—", "Media de obtención"),
            ),
            ui.stats,
        )

        val bare = buildProfileUi(account(Platform.PSN), games, zone) as ProfileUi.Psn
        assertNull(bare.progressText)
        assertEquals(emptyMap(), bare.trophies)
        assertEquals(StatUi("1", "Platinos"), bare.stats[1])
    }

    @Test
    fun raPointsAndBeaten() {
        val games = listOf(
            entry("m", Platform.RETROACHIEVEMENTS, raAward = RaGameAward(RaAwardKind.MASTERED, t0)),
            entry("c", Platform.RETROACHIEVEMENTS, raAward = RaGameAward(RaAwardKind.COMPLETED, t0)),
            entry("bs", Platform.RETROACHIEVEMENTS, raAward = RaGameAward(RaAwardKind.BEATEN_SOFTCORE, t0)),
            entry("bh", Platform.RETROACHIEVEMENTS, raAward = RaGameAward(RaAwardKind.BEATEN_HARDCORE, t0)),
        )
        val ui = buildProfileUi(
            account(Platform.RETROACHIEVEMENTS, mapOf("TotalPoints" to "18611", "TotalSoftcorePoints" to "120")),
            games, zone,
        ) as ProfileUi.Ra
        assertEquals("Terminados (beaten): 2", ui.beatenText)
        assertEquals(
            listOf(
                StatUi("18.611", "Puntos (hardcore)"), StatUi("120", "Puntos (softcore)"),
                StatUi("1", "Masterizados"), StatUi("1", "Completados"),
            ),
            ui.stats,
        )
        val bare = buildProfileUi(account(Platform.RETROACHIEVEMENTS), emptyList(), zone) as ProfileUi.Ra
        assertEquals("—", bare.stats[0].value)
        assertEquals("Terminados (beaten): 0", bare.beatenText)
    }

    @Test
    fun raMasterizadosYCompletadosSumanSubsetsYBeatenSoloElBase() {
        val games = listOf(
            entry(
                "pokemon", Platform.RETROACHIEVEMENTS, raAward = RaGameAward(RaAwardKind.BEATEN_HARDCORE, t0),
                subsetRaAwards = listOf(
                    RaGameAward(RaAwardKind.MASTERED, t0), RaGameAward(RaAwardKind.COMPLETED, t0),
                    RaGameAward(RaAwardKind.BEATEN_HARDCORE, t0),
                ),
            ),
            entry(
                "zelda", Platform.RETROACHIEVEMENTS, raAward = RaGameAward(RaAwardKind.MASTERED, t0),
                subsetRaAwards = listOf(RaGameAward(RaAwardKind.MASTERED, t0)),
            ),
            // Sin premio en el base, pero con un subset masterizado.
            entry("mario", Platform.RETROACHIEVEMENTS, subsetRaAwards = listOf(RaGameAward(RaAwardKind.MASTERED, t0))),
        )
        val ui = buildProfileUi(account(Platform.RETROACHIEVEMENTS), games, zone) as ProfileUi.Ra
        assertEquals(StatUi("4", "Masterizados"), ui.stats[2])
        assertEquals(StatUi("1", "Completados"), ui.stats[3])
        assertEquals("Terminados (beaten): 1", ui.beatenText)
    }

    @Test
    fun xboxGamerscoreAndCompleted() {
        val games = listOf(entry("a", Platform.XBOX, Progress(10, 10)), entry("b", Platform.XBOX, Progress(3, 10)))
        val ui = buildProfileUi(account(Platform.XBOX, mapOf("gamerscore" to "12345")), games, zone) as ProfileUi.Xbox
        assertEquals(
            listOf(
                StatUi("12.345", "Gamerscore"),
                StatUi("1", "Juegos completados"),
                StatUi("2", "Juegos"),
                StatUi("65%", "Media de obtención"),
            ),
            ui.stats,
        )
        val bare = buildProfileUi(account(Platform.XBOX), games, zone)
        assertEquals("—", bare.stats[0].value)
    }

    @Test
    fun recentActivityRows() {
        val steam = (1..10).map { entry("g$it", lastActivityAt = Instant.fromEpochSeconds(1_000L * it), base = Progress(it, 10)) } +
            entry("never")
        val ui = buildProfileUi(account(Platform.STEAM), steam, zone)
        assertEquals((10 downTo 3).map { "g$it" }, ui.recent.map { it.title })

        val full = entry(
            "full", base = Progress(49, 49), lastActivityAt = t0, playtime = 1032, lastPlayedAt = t0, rare = 21,
        )
        val row = buildProfileUi(account(Platform.STEAM), listOf(full), zone).recent.single()
        assertEquals("17,2 h · última sesión 19/11/2026 · 12:00 p. m.", row.detail)
        assertEquals("49/49 logros", row.progress)
        assertEquals("21 raros", row.extra)
        val oneRare = buildProfileUi(account(Platform.STEAM), listOf(full.copy(rareEarned = 1)), zone).recent.single()
        assertEquals("1 raro", oneRare.extra)

        val bare = entry("bare", base = Progress(1, 2), dlc = Progress(1, 3), lastActivityAt = t0)
        val bareRow = buildProfileUi(account(Platform.STEAM), listOf(bare), zone).recent.single()
        assertEquals("", bareRow.detail)
        assertEquals("2/5 logros", bareRow.progress)
        assertNull(bareRow.extra)

        val psn = entry("p", Platform.PSN, Progress(3, 10), lastActivityAt = t0, subPlatform = "PS5")
        val psnRow = buildProfileUi(account(Platform.PSN), listOf(psn), zone).recent.single()
        assertEquals("PS5", psnRow.detail)
        assertEquals("3/10", psnRow.progress)
        assertNull(psnRow.extra)
        assertEquals(30.0, psnRow.percent)
    }

    @Test
    fun artPrefersPortraitThumbAndPrimaryStatMatchesPlatform() {
        val g1 = entry("done", Platform.STEAM, base = Progress(10, 10), lastActivityAt = t0)
        val g2 = entry("full", Platform.STEAM, base = Progress(10, 10), lastActivityAt = t0)
        val art = mapOf(
            g1.game.key to GameArt(1L, "h1", "l1", "p1", "thumb1"),
            g2.game.key to GameArt(2L, "h2", "l2", "p2", null),
        )
        val steam = buildProfileUi(account(Platform.STEAM, mapOf("level" to "42")), listOf(g1, g2), zone, art) as ProfileUi.Steam
        assertEquals(StatUi("42", "Nivel de Steam"), steam.primaryStat)
        assertEquals("thumb1", steam.showcase.first { it.key == g1.game.key }.coverArtUrl)
        assertEquals("p2", steam.showcase.first { it.key == g2.game.key }.coverArtUrl)
        assertEquals("thumb1", steam.recent.first { it.key == g1.game.key }.coverArtUrl)
        assertEquals(100.0, steam.recent.first { it.key == g1.game.key }.percent)

        val psn = buildProfileUi(account(Platform.PSN, mapOf("level" to "393")), emptyList(), zone)
        assertEquals(StatUi("393", "Nivel de trofeos"), psn.primaryStat)
        val ra = buildProfileUi(account(Platform.RETROACHIEVEMENTS, mapOf("TotalPoints" to "18611")), emptyList(), zone)
        assertEquals(StatUi("18.611", "Puntos (hardcore)"), ra.primaryStat)
        val xbox = buildProfileUi(account(Platform.XBOX, mapOf("gamerscore" to "12345")), emptyList(), zone)
        assertEquals(StatUi("12.345", "Gamerscore"), xbox.primaryStat)
    }

    @Test
    fun eligibleSteamShowcaseGamesFiltersAndSorts() {
        val games = listOf(
            entry("common", Platform.STEAM, base = Progress(10, 10), meanRarity = 40.0),
            entry("unknown", Platform.STEAM, base = Progress(10, 10), meanRarity = null),
            entry("rare", Platform.STEAM, base = Progress(10, 10), meanRarity = 5.0),
            entry("partial", Platform.STEAM, base = Progress(9, 10), meanRarity = 1.0),
            entry("empty", Platform.STEAM, base = Progress(0, 0), meanRarity = 2.0),
            entry("psn", Platform.PSN, base = Progress(10, 10), meanRarity = 1.0),
        )
        assertEquals(
            listOf("rare", "common", "unknown"),
            eligibleSteamShowcaseGames(games).map { it.game.title },
        )
    }

    @Test
    fun steamShowcaseUsesPreferredOrderAndIgnoresInvalidOrIncomplete() {
        val games = listOf(
            entry("common", base = Progress(10, 10), meanRarity = 40.0),
            entry("rare", base = Progress(10, 10), meanRarity = 5.0),
            entry("mid", base = Progress(10, 10), meanRarity = 20.0),
            entry("partial", base = Progress(9, 10), meanRarity = 1.0),
            entry("extra", base = Progress(10, 10), meanRarity = 50.0),
            entry("fifth", base = Progress(10, 10), meanRarity = 60.0),
        )
        val ui = buildProfileUi(
            account(Platform.STEAM),
            games,
            zone,
            preferredShowcaseIds = listOf("common", "missing", "partial", "extra", "mid", "rare", "fifth"),
        ) as ProfileUi.Steam
        assertEquals(listOf("common", "extra", "mid", "rare"), ui.showcase.map { it.title })
    }

    @Test
    fun steamShowcaseFallsBackToAutoWhenPreferredEmptyOrGone() {
        val games = listOf(
            entry("common", base = Progress(10, 10), meanRarity = 40.0),
            entry("rare", base = Progress(10, 10), meanRarity = 5.0),
            entry("partial", base = Progress(5, 10), meanRarity = 1.0),
        )
        val autoEmpty = buildProfileUi(account(Platform.STEAM), games, zone, preferredShowcaseIds = emptyList()) as ProfileUi.Steam
        val autoGone = buildProfileUi(
            account(Platform.STEAM), games, zone, preferredShowcaseIds = listOf("deleted", "partial"),
        ) as ProfileUi.Steam
        assertEquals(listOf("rare", "common"), autoEmpty.showcase.map { it.title })
        assertEquals(listOf("rare", "common"), autoGone.showcase.map { it.title })
    }

    @Test
    fun allGamesIncludesUnplayedAndExceedsRecentLimit() {
        val games = (1..10).map { entry("g$it", Platform.PSN, lastActivityAt = Instant.fromEpochSeconds(1_000L * it), base = Progress(it, 10)) } +
            entry("sin-actividad", Platform.PSN, lastActivityAt = null, base = Progress(0, 10))
        val ui = buildProfileUi(account(Platform.PSN), games, zone)
        assertEquals(8, ui.recent.size)
        assertEquals(10, ui.recentAll.size)
        assertEquals(11, ui.allGames.size)
        assertEquals("g10", ui.allGames.first().title)
        assertEquals("sin-actividad", ui.allGames.last().title)
        assertEquals(5, takeRecent(ui.recentAll, 5).size)
        assertEquals(10, takeRecent(ui.recentAll, 20).size)
        assertEquals(10, takeRecent(ui.recentAll, null).size)
    }

    @Test
    fun genericActivityIncludesPlaytimeTextWhenAvailable() {
        val psn = entry("p", Platform.PSN, Progress(3, 10), lastActivityAt = t0, subPlatform = "PS5", playtime = 150)
        val row = buildProfileUi(account(Platform.PSN), listOf(psn), zone).recent.single()
        assertEquals("2,5 h jugadas", row.playtimeText)
    }
}
