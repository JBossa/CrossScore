package dev.logros.ui.games

import dev.logros.core.art.GameArt
import dev.logros.core.metrics.Progress
import dev.logros.core.metrics.Rank
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.Tier
import dev.logros.core.model.UNKNOWN_UNLOCK_TIME
import dev.logros.core.model.Unlock
import dev.logros.data.repo.GameDetailData
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class GameDetailLogicTest {
    private val zone = TimeZone.UTC
    private val psn = GameKey(Platform.PSN, "NPWR1")

    private fun ach(
        game: GameKey, id: String, group: String, order: Int, tier: Tier?, percent: Double?,
        hidden: Boolean = false, points: Int? = null,
    ) = Achievement(
        AchievementKey(game, id), group, "name-$id", "desc-$id", null, tier, points, percent, hidden, order,
    )

    private fun unlock(a: Achievement, at: Instant, hardcore: Instant? = null) = a.key to Unlock(a.key, at, hardcore)

    private val plat = ach(psn, "plat", "base", 0, Tier.PLATINUM, 4.1)
    private val gold = ach(psn, "gold", "base", 1, Tier.GOLD, 30.0)
    private val silver = ach(psn, "silver", "base", 2, Tier.SILVER, 60.0, hidden = true)
    private val bronze = ach(psn, "bronze", "base", 3, Tier.BRONZE, null)
    private val dlc1 = ach(psn, "dlc1", "001", 4, Tier.GOLD, 2.0)
    private val dlc2 = ach(psn, "dlc2", "001", 5, Tier.BRONZE, 50.0)

    private val platAt = Instant.parse("2026-08-17T12:38:00Z")
    private val goldAt = Instant.parse("2026-08-01T10:00:00Z")
    private val dlcAt = Instant.parse("2026-07-26T10:00:00Z")

    private fun psnData(
        achievements: List<Achievement> = listOf(plat, gold, silver, bronze, dlc1, dlc2),
        unlocks: Map<AchievementKey, Unlock> = mapOf(
            unlock(plat, platAt), unlock(gold, goldAt), unlock(bronze, UNKNOWN_UNLOCK_TIME), unlock(dlc1, dlcAt),
        ),
        hasDetail: Boolean = true,
    ) = GameDetailData(
        game = Game(psn, "Dark Souls", "cover", null, "PS4", null, null),
        accountName = "JBossa100",
        raAward = null,
        hasDetail = hasDetail,
        groups = listOf(
            AchievementGroup(psn, "base", "Base", true),
            AchievementGroup(psn, "001", "Artorias", false),
        ),
        achievements = achievements,
        unlocks = unlocks,
    )

    private fun ui(
        data: GameDetailData = psnData(),
        options: DetailOptions = DetailOptions(),
        gamepad: Boolean = true,
    ) = buildDetailUi(data, options, zone, gamepad)

    private fun ids(u: DetailUi) = u.rows.map { it.key.externalId }

    @Test
    fun tabsBaseFirstWithProgress() {
        val u = ui()
        assertEquals(listOf("Juego base", "Artorias"), u.tabs.map { it.title })
        assertEquals(Progress(3, 4), u.tabs[0].progress)
        assertEquals(Progress(1, 2), u.tabs[1].progress)
    }

    @Test
    fun dateSortPutsUnknownAfterDatedAndLockedLast() {
        assertEquals(listOf("plat", "gold", "bronze", "silver"), ids(ui()))
    }

    @Test
    fun raritySortPutsUnknownLast() {
        val u = ui(options = DetailOptions(sort = AchievementSort.RARITY))
        assertEquals(listOf("plat", "gold", "silver", "bronze"), ids(u))
    }

    @Test
    fun typeSortOrdersTiers() {
        val noTier = ach(psn, "none", "base", 4, null, null)
        val gold2 = ach(psn, "gold2", "base", 5, Tier.GOLD, 10.0, points = 90)
        val gold3 = ach(psn, "gold3", "base", 6, Tier.GOLD, 10.0, points = 15)
        val data = psnData(achievements = listOf(noTier, bronze, gold3, silver, gold2, gold, plat), unlocks = emptyMap())
        val u = ui(data, DetailOptions(sort = AchievementSort.TYPE))
        assertEquals(listOf("plat", "gold2", "gold3", "gold", "silver", "bronze", "none"), ids(u))
    }

    @Test
    fun sortNextCycles() {
        assertEquals(AchievementSort.RARITY, AchievementSort.DATE.next())
        assertEquals(AchievementSort.TYPE, AchievementSort.RARITY.next())
        assertEquals(AchievementSort.DATE, AchievementSort.TYPE.next())
    }

    @Test
    fun hideEarnedLeavesOnlyLocked() {
        assertEquals(listOf("silver"), ids(ui(options = DetailOptions(hideEarned = true))))
        val allEarned = psnData(unlocks = mapOf(
            unlock(plat, platAt), unlock(gold, goldAt), unlock(silver, goldAt), unlock(bronze, goldAt),
        ))
        assertTrue(ui(allEarned, DetailOptions(hideEarned = true)).rows.isEmpty())
    }

    @Test
    fun hiddenLockedIsMaskedUntilRevealed() {
        val masked = ui().rows.single { it.key.externalId == "silver" }
        assertTrue(masked.masked)
        assertEquals("Logro oculto", masked.name)
        assertEquals("Pulsa A para revelarlo", masked.description)
        val pc = ui(gamepad = false).rows.single { it.key.externalId == "silver" }
        assertEquals("Pulsa Enter para revelarlo", pc.description)
        val shown = ui(options = DetailOptions(revealed = setOf(silver.key))).rows.single { it.key.externalId == "silver" }
        assertFalse(shown.masked)
        assertEquals("name-silver", shown.name)
        assertEquals("desc-silver", shown.description)
    }

    @Test
    fun earnedHiddenIsNeverMasked() {
        val data = psnData(unlocks = mapOf(unlock(silver, goldAt)))
        val r = ui(data).rows.single { it.key.externalId == "silver" }
        assertFalse(r.masked)
        assertEquals("name-silver", r.name)
    }

    @Test
    fun rarestEarnedLooksAtAllTabs() {
        val u = ui()
        assertEquals("dlc1", u.rarestEarned?.key?.externalId)
        assertEquals("2,0% · Ultra raro", u.rarestEarned?.rarityText)
        assertNull(ui(psnData(unlocks = emptyMap())).rarestEarned)
    }

    @Test
    fun chartSkipsUnknownDates() {
        val u = ui()
        assertEquals(listOf(dlcAt, goldAt, platAt), u.chart.map { it.at })
        assertEquals(listOf(1, 2, 3), u.chart.map { it.cumulative })
    }

    @Test
    fun headerShowsPlatinumDates() {
        val h = ui().header
        assertEquals("Platino en 3 semanas, 1 día", h.completionText)
        assertEquals("Primer trofeo 26/7/2026 · 10:00 a. m. · Platino 17/8/2026 · 12:38 p. m.", h.datesText)
        assertEquals(Rank.B, h.rank)
        assertEquals(Progress(3, 4), h.base)
        assertEquals(Progress(4, 6), h.total)
        assertEquals("PS4 · JBossa100", h.subtitle)
        assertEquals(mapOf(Tier.PLATINUM to 1, Tier.GOLD to 2, Tier.BRONZE to 1), h.earnedByTier)
        assertNull(h.pointsText)
    }

    @Test
    fun headerCarriesArt() {
        val h = buildDetailUi(psnData(), DetailOptions(), zone, true, GameArt(1, "h", "l", "p")).header
        assertEquals("h", h.heroUrl)
        assertEquals("l", h.logoUrl)
        assertEquals(200.0 / 3, h.percent!!, 0.0001)
        assertEquals("p", h.coverArtUrl)
        val none = ui().header
        assertNull(none.heroUrl)
        assertNull(none.logoUrl)
    }

    @Test
    fun cabeceraConDlcCompletoUsaLaÚltimaFechaConocidaDeCualquierGrupo() {
        val fechaInicial = Instant.parse("2026-08-01T10:00:00Z")
        val fechaPlatino = Instant.parse("2026-08-11T10:00:00Z")
        val fechaFinal = Instant.parse("2026-08-21T10:00:00Z")
        val datos = psnData(unlocks = mapOf(
            unlock(gold, fechaInicial), unlock(silver, fechaInicial),
            unlock(plat, fechaPlatino), unlock(bronze, fechaPlatino),
            unlock(dlc1, fechaFinal), unlock(dlc2, UNKNOWN_UNLOCK_TIME),
        ))

        val cabecera = ui(datos).header
        assertEquals("Completado en 2 semanas, 6 días", cabecera.completionText)
        assertEquals("Platino en 1 semana, 3 días", cabecera.secondaryCompletionText)
        assertEquals(DetailMilestone("Completado", "21/8/2026 · 10:00 a. m."), cabecera.milestone)
        assertEquals("Primer trofeo 1/8/2026 · 10:00 a. m. · Completado 21/8/2026 · 10:00 a. m.", cabecera.datesText)
    }

    @Test
    fun cabeceraConPlatinoSinFechaConservaElTextoDeRespaldo() {
        val datos = psnData(unlocks = mapOf(unlock(plat, UNKNOWN_UNLOCK_TIME)))
        val cabecera = ui(datos).header

        assertEquals("Platino obtenido", cabecera.completionText)
        assertNull(cabecera.secondaryCompletionText)
    }

    @Test
    fun cabeceraMuestraSoloTiempoDeJuegoPositivo() {
        val datos = psnData()
        for ((minutos, esperado) in listOf(
            null to null, -1 to null, 0 to null,
            1 to "1 min", 2 to "2 min", 59 to "59 min", 60 to "1,0 h", 2538 to "42,3 h",
        )) {
            val cabecera = ui(datos.copy(game = datos.game.copy(playtimeMinutes = minutos))).header
            assertEquals(esperado, cabecera.playtimeText)
        }
    }

    @Test
    fun headerWithFirstUnlockButNoCompletion() {
        val h = ui(psnData(unlocks = mapOf(unlock(dlc1, dlcAt)))).header
        assertNull(h.completionText)
        assertEquals("Primer trofeo 26/7/2026 · 10:00 a. m.", h.datesText)
        val none = ui(psnData(unlocks = emptyMap())).header
        assertNull(none.datesText)
    }

    @Test
    fun raHardcoreFlag() {
        val ra = GameKey(Platform.RETROACHIEVEMENTS, "1")
        val a = ach(ra, "a", "base", 0, null, 10.0, points = 10)
        val b = ach(ra, "b", "base", 1, null, 10.0, points = 5)
        val data = GameDetailData(
            game = Game(ra, "Sonic", null, null, null, null, null),
            accountName = null, raAward = null, hasDetail = true,
            groups = listOf(AchievementGroup(ra, "base", "Base", true)),
            achievements = listOf(a, b),
            unlocks = mapOf(unlock(a, goldAt, hardcore = goldAt), unlock(b, platAt)),
        )
        val u = ui(data)
        assertTrue(u.rows.single { it.key.externalId == "a" }.hardcore)
        assertFalse(u.rows.single { it.key.externalId == "b" }.hardcore)
        assertEquals("10 pts", u.rows.single { it.key.externalId == "a" }.pointsText)
        assertEquals("15/15 pts", u.header.pointsText)
        assertEquals(Progress(1, 2), u.header.hardcore)
        assertEquals(1, u.tabs.single().hardcoreEarned)
        assertEquals("", u.header.subtitle)
        assertEquals("Primer logro 1/8/2026 · 10:00 a. m. · 100% base 17/8/2026 · 12:38 p. m.", u.header.datesText)
        assertEquals("100% base", u.header.milestone?.label)
        assertEquals("100% base en 2 semanas, 2 días", u.header.completionText)
        assertNull(u.header.secondaryCompletionText)
    }

    /** Un subset masterizado sigue completado aunque una revisión haya añadido logros que faltan. */
    @Test
    fun pestañasDeRaUsanElPremioDeCadaConjunto() {
        val ra = GameKey(Platform.RETROACHIEVEMENTS, "515")
        val base = ach(ra, "1", "base", 0, null, null, points = 5)
        val revisado1 = ach(ra, "2101", "set:21", 1, null, null, points = 5)
        val revisado2 = ach(ra, "2102", "set:21", 2, null, null, points = 5)
        val pendiente = ach(ra, "2201", "set:22", 3, null, null, points = 5)
        val completo = ach(ra, "2301", "set:23", 4, null, null, points = 5)
        val data = GameDetailData(
            game = Game(ra, "Pokémon Emerald", null, null, null, null, null),
            accountName = null,
            raAward = RaGameAward(RaAwardKind.BEATEN_HARDCORE, goldAt),
            hasDetail = true,
            groups = listOf(
                AchievementGroup(ra, "base", "Base", true),
                AchievementGroup(ra, "set:21", "Specialty", false),
                AchievementGroup(ra, "set:22", "Exclusive", false),
                AchievementGroup(ra, "set:23", "Bonus", false),
            ),
            achievements = listOf(base, revisado1, revisado2, pendiente, completo),
            unlocks = mapOf(unlock(base, goldAt), unlock(revisado1, goldAt), unlock(completo, goldAt)),
            // Una clave del base no debe usarse: el base toma su premio de raAward.
            groupAwards = mapOf(
                "set:21" to RaGameAward(RaAwardKind.MASTERED, goldAt),
                "base" to RaGameAward(RaAwardKind.MASTERED, goldAt),
            ),
        )
        val tabs = ui(data).tabs
        assertEquals(listOf("base", "set:21", "set:22", "set:23"), tabs.map { it.groupId })
        assertEquals(RaGameAward(RaAwardKind.BEATEN_HARDCORE, goldAt), tabs[0].raAward)
        assertEquals(RaGameAward(RaAwardKind.MASTERED, goldAt), tabs[1].raAward)
        assertNull(tabs[2].raAward)
        assertNull(tabs[3].raAward)
        assertEquals(Progress(1, 2), tabs[1].progress)
        // Base 1/1 (completo por progreso), set:21 por premio, set:22 sin terminar, set:23 por progreso.
        assertEquals(listOf(true, true, false, true), tabs.map { it.completed })

        val baseMasterizadoRevisado = data.copy(
            raAward = RaGameAward(RaAwardKind.MASTERED, goldAt),
            achievements = data.achievements + ach(ra, "2", "base", 5, null, null),
        )
        val tabBase = ui(baseMasterizadoRevisado).tabs[0]
        assertEquals(Progress(1, 2), tabBase.progress)
        assertTrue(tabBase.completed)
    }

    @Test
    fun pestañasFueraDeRaIgnoranGroupAwards() {
        val tabs = ui(psnData().copy(groupAwards = mapOf("001" to RaGameAward(RaAwardKind.MASTERED, goldAt)))).tabs
        assertNull(tabs[1].raAward)
        assertFalse(tabs[1].completed)
    }

    @Test
    fun cabeceraSinDlcNiPlatinoMuestraHitoCompletado() {
        for (plataforma in listOf(Platform.STEAM, Platform.XBOX)) {
            val juego = GameKey(plataforma, "1")
            val a = ach(juego, "a", "base", 0, null, null)
            val b = ach(juego, "b", "base", 1, null, null)
            val datos = GameDetailData(
                game = Game(juego, "Juego completo", null, null, null, null, null),
                accountName = null, raAward = null, hasDetail = true,
                groups = listOf(AchievementGroup(juego, "base", "Base", true)),
                achievements = listOf(a, b),
                unlocks = mapOf(unlock(a, goldAt), unlock(b, platAt)),
            )

            val cabecera = ui(datos).header
            assertEquals("Completado en 2 semanas, 2 días", cabecera.completionText)
            assertEquals(DetailMilestone("Completado", "17/8/2026 · 12:38 p. m."), cabecera.milestone)
            assertEquals("Primer logro 1/8/2026 · 10:00 a. m. · Completado 17/8/2026 · 12:38 p. m.", cabecera.datesText)
        }
    }

    @Test
    fun xboxPointsAndNoRarity() {
        val xb = GameKey(Platform.XBOX, "1")
        val a = ach(xb, "a", "base", 0, null, null, points = 10)
        val data = GameDetailData(
            game = Game(xb, "Halo", null, null, null, null, null),
            accountName = "me", raAward = null, hasDetail = true,
            groups = listOf(AchievementGroup(xb, "base", "Base", true)),
            achievements = listOf(a), unlocks = emptyMap(),
        )
        val r = ui(data).rows.single()
        assertEquals("—", r.rarityText)
        assertEquals("10 G", r.pointsText)
        assertNull(r.timeText)
        assertEquals("0/10 G", ui(data).header.pointsText)
        assertEquals("me", ui(data).header.subtitle)
    }

    @Test
    fun withoutDetailHasNoTabs() {
        val u = ui(psnData(achievements = emptyList(), unlocks = emptyMap(), hasDetail = false), DetailOptions(tab = 3))
        assertFalse(u.hasDetail)
        assertTrue(u.tabs.isEmpty())
        assertTrue(u.rows.isEmpty())
        assertEquals(0, u.selectedTab)
    }

    /** Solo resumen: el encabezado usa sus contadores (como la fila de la lista), no 0/0. */
    @Test
    fun withoutDetailHeaderUsesSummaryCounts() {
        val data = psnData(achievements = emptyList(), unlocks = emptyMap(), hasDetail = false)
        val u = ui(data.copy(summary = Progress(4, 10)))
        assertEquals(Progress(4, 10), u.header.base)
        assertEquals("10", u.header.totalText)
        assertEquals(Rank.C, u.header.rank)
        // Sin contadores (o total desconocido): "—" y sin rango, como en la lista.
        val none = ui(data)
        assertEquals(Progress(0, 0), none.header.base)
        assertEquals("—", none.header.totalText)
        assertNull(none.header.rank)
        assertEquals("—", ui(data.copy(summary = Progress(3, 0))).header.totalText)
        // Con detalle manda el detalle aunque el resumen diga otra cosa.
        assertEquals(Progress(3, 4), ui(psnData().copy(summary = Progress(1, 99))).header.base)
    }

    @Test
    fun tabIndexIsClamped() {
        assertEquals(1, ui(options = DetailOptions(tab = 9)).selectedTab)
        assertEquals(0, ui(options = DetailOptions(tab = -2)).selectedTab)
        assertEquals(listOf("dlc1", "dlc2"), ids(ui(options = DetailOptions(tab = 1))))
    }

    @Test
    fun metricsSummaryComputesBreakdownsAxesAndHiddenState() {
        val u = ui()
        assertEquals(listOf(silver.key), u.unearnedHiddenKeys)
        assertFalse(u.allHiddenRevealed)
        assertTrue(ui(options = DetailOptions(revealed = setOf(silver.key))).allHiddenRevealed)

        val m = u.metrics
        assertEquals(4, m.totalEarned)
        assertEquals(6, m.totalAchievements)
        assertEquals(3, m.datedUnlocks)
        assertEquals(1, m.undatedUnlocks)
        assertEquals("26 jul", m.chartStartLabel)
        assertEquals("17 ago", m.chartEndLabel)
        assertEquals(6, m.chartMaxY)
        assertEquals(1, m.unknownRarityEarned)
        assertEquals(1, m.unknownRarityTotal)
        assertEquals(4, m.tierBreakdown.size)
        assertTrue(m.rarityBreakdown.isNotEmpty())
        assertTrue(m.paceText != null)
    }

    @Test
    fun sameDayUnlocksPreserveTimeOfDayInMilestonesAndAxes() {
        val morning = Instant.parse("2026-08-01T09:15:00Z")
        val evening = Instant.parse("2026-08-01T21:45:00Z")
        val data = psnData(unlocks = mapOf(unlock(gold, morning), unlock(dlc1, evening)))
        val detail = ui(data)

        assertEquals("1/8/2026 · 9:15 a. m.", detail.header.firstUnlockText)
        assertEquals("1/8/2026 · 9:45 p. m.", detail.metrics.lastUnlockText)
        assertEquals("1 ago 9:15 a. m.", detail.metrics.chartStartLabel)
        assertEquals("9:45 p. m.", detail.metrics.chartEndLabel)
    }
}
