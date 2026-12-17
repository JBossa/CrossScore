package dev.logros.ui.games

import dev.logros.core.art.GameArt
import dev.logros.core.metrics.Progress
import dev.logros.core.metrics.Rank
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.data.repo.GameListEntry
import dev.logros.data.repo.GameGroupProgress
import dev.logros.ui.sync.platformLabel
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

class GameListLogicTest {
    private fun entry(
        title: String,
        base: Progress = Progress(0, 10),
        dlc: Progress = Progress(0, 0),
        dlcGroups: Int = 0,
        platform: Platform = Platform.STEAM,
        platinumAt: Instant? = null,
        raAward: RaGameAward? = null,
    ) = GameListEntry(
        game = Game(GameKey(platform, title), title, null, null, null, null, null),
        hasDetail = true, base = base, dlc = dlc, dlcGroups = dlcGroups, earnedByTier = emptyMap(),
        points = null, platinumAt = platinumAt, firstUnlockAt = null, lastBaseUnlockAt = null,
        raAward = raAward, lastActivityAt = null,
    )

    private fun titles(l: List<GameListEntry>) = l.map { it.game.title }

    @Test
    fun filtersSplitCompletedInProgressAndNotStarted() {
        val done = entry("done", Progress(10, 10))
        val beaten = entry("beaten", Progress(10, 10), raAward = RaGameAward(RaAwardKind.BEATEN_SOFTCORE, Instant.fromEpochSeconds(5)))
        val prog = entry("prog", Progress(3, 10))
        val none = entry("none", Progress(0, 10))
        val dlcOnly = entry("dlcOnly", Progress(0, 10), Progress(1, 2), 1)
        val all = listOf(done, beaten, prog, none, dlcOnly)
        fun f(x: GameFilter) = titles(applyQuery(all, GameListQuery(filter = x)))
        assertEquals(listOf("done", "beaten", "prog", "none", "dlcOnly"), f(GameFilter.ALL))
        assertEquals(listOf("done"), f(GameFilter.COMPLETED))
        assertEquals(listOf("none"), f(GameFilter.NOT_STARTED))
        assertEquals(listOf("beaten", "prog", "dlcOnly"), f(GameFilter.IN_PROGRESS))
    }

    /** Como `is_fully_completed` del core: en RA un base masterizado no depende de sus subsets. */
    @Test
    fun raMasterizadoConSubsetsSinTerminarCuentaComoCompletado() {
        val at = Instant.fromEpochSeconds(5)
        val ra = Platform.RETROACHIEVEMENTS
        val masterizado = entry("masterizado", Progress(10, 10), Progress(1, 6), 2, ra, raAward = RaGameAward(RaAwardKind.MASTERED, at))
        val revisado = entry("revisado", Progress(9, 10), Progress(0, 3), 1, ra, raAward = RaGameAward(RaAwardKind.COMPLETED, at))
        val sinPremio = entry("sinPremio", Progress(10, 10), Progress(0, 3), 1, ra)
        val steam = entry("steam", Progress(10, 10), Progress(1, 2), 1)
        val all = listOf(masterizado, revisado, sinPremio, steam)
        assertEquals(listOf("masterizado", "revisado"), titles(applyQuery(all, GameListQuery(filter = GameFilter.COMPLETED))))
        assertEquals(listOf("sinPremio", "steam"), titles(applyQuery(all, GameListQuery(filter = GameFilter.IN_PROGRESS))))
    }

    @Test
    fun percentSortPutsUnknownLast() {
        val all = listOf(entry("zero", Progress(0, 0)), entry("b", Progress(5, 10)), entry("a", Progress(5, 10)), entry("top", Progress(9, 10)))
        assertEquals(listOf("top", "a", "b", "zero"), titles(applyQuery(all, GameListQuery(sort = GameSort.PERCENT))))
    }

    @Test
    fun searchMatchesEveryTermIgnoringAccentsAndRespectsPlatform() {
        val all = listOf(entry("Pokémon Edición Roja"), entry("Pokémon Edición Azul"),
            entry("Pokémon Edición Roja", platform = Platform.RETROACHIEVEMENTS))
        val query = GameListQuery(platform = Platform.RETROACHIEVEMENTS, search = " roja  POKEMON ")
        assertEquals(listOf(all[2]), applyQuery(all, query))
    }

    @Test
    fun progressIncludesNamedSubsetsForSortingFilteringAndDisplay() {
        val partial = entry("Sonic", base = Progress(10, 10), dlc = Progress(0, 10), dlcGroups = 1,
            platform = Platform.RETROACHIEVEMENTS).copy(groupProgress = listOf(
            GameGroupProgress("base", "Base", true, Progress(10, 10)),
            GameGroupProgress("extra", "Desafíos", false, Progress(0, 10)),
        ))
        val other = entry("Otro", Progress(6, 10))
        assertEquals(listOf(other, partial), applyQuery(listOf(partial, other), GameListQuery(sort = GameSort.PERCENT)))
        assertEquals(emptyList(), applyQuery(listOf(partial), GameListQuery(filter = GameFilter.COMPLETED)))
        assertEquals("10/20", toRowUi(partial).progressText)
        assertEquals(listOf("Juego base", "Desafíos"), toRowUi(partial).progressSegments.map { it.name })
    }

    @Test
    fun hallOfFameUsesAllAchievements() {
        val master = RaGameAward(RaAwardKind.MASTERED, Instant.fromEpochSeconds(5))
        val partial = entry("Subset pendiente", Progress(10, 10), Progress(2, 30), 2,
            Platform.RETROACHIEVEMENTS, raAward = master)
        val allSubsets = partial.copy(dlc = Progress(30, 30))
        val plainComplete = entry("Sin extras", Progress(10, 10))
        val partialBase = entry("Base pendiente", Progress(4, 10))
        val unknown = entry("Sin logros", Progress(0, 0))
        val summaryOnly = entry("Resumen RA", Progress(10, 10), platform = Platform.RETROACHIEVEMENTS,
            raAward = master).copy(hasDetail = false)
        val games = listOf(partial, plainComplete, partialBase, unknown, summaryOnly)
        val hall = GameListQuery(hallOfFame = true)

        assertEquals(listOf(plainComplete), applyQuery(games, hall))
        assertEquals(listOf(allSubsets), applyQuery(listOf(allSubsets, plainComplete),
            hall.copy(platform = Platform.RETROACHIEVEMENTS)))
        assertEquals(30.0, toRowUi(partial, useGlobalProgress = true).percent)
        assertEquals(false, toRowUi(partial, useGlobalProgress = true).completed)
        assertNull(toRowUi(summaryOnly, useGlobalProgress = true).percent)
    }

    @Test
    fun vitrinaConservaPlataformaYOrdenDeLosSubsets() {
        for (plataforma in Platform.entries) {
            val juego = entry("Juego", Progress(10, 10), Progress(3, 3), 3, plataforma).copy(groupProgress = listOf(
                GameGroupProgress("0", "Base", true, Progress(10, 10)),
                GameGroupProgress("1", "Zeta", false, Progress(1, 1)),
                GameGroupProgress("2", "Alfa", false, Progress(1, 1)),
                GameGroupProgress("3", "Beta", false, Progress(1, 1)),
            ))
            val fila = toRowUi(juego, useGlobalProgress = true)
            assertEquals(plataforma, fila.platform)
            assertEquals("Juego · Completado en ${platformLabel(plataforma)} · Subsets completados: Zeta, Alfa, Beta", fila.descripcionVitrina())
            assertEquals(listOf("Zeta", "Alfa", "Beta"), fila.sellosDeVitrina(3).visibles.map { it.name })
            val (visibles, restantes) = fila.sellosDeVitrina(2)
            assertEquals(listOf("Zeta"), visibles.map { it.name })
            assertEquals(2, restantes)
        }
    }

    @Test
    fun podioCuentaJuegosCompletosYSubsetsDeTodasLasPlataformas() {
        fun grupo(id: String, progreso: Progress) = GameGroupProgress(id, id, id == "0", progreso)
        // Base completa con un DLC a medias y otro hecho: suma un subset, pero el juego no está al 100 %.
        val conDlcAMedias = entry("Con un DLC a medias", Progress(10, 10), Progress(1, 4), 2, Platform.PSN).copy(
            groupProgress = listOf(grupo("0", Progress(10, 10)), grupo("1", Progress(1, 1)), grupo("2", Progress(0, 3))))
        val completo = entry("Completo", Progress(5, 5), Progress(2, 2), 1, Platform.PSN).copy(
            groupProgress = listOf(grupo("0", Progress(5, 5)), grupo("1", Progress(2, 2))))
        val aMedias = entry("A medias", Progress(1, 5), Progress(2, 2), 1, Platform.PSN).copy(
            groupProgress = listOf(grupo("0", Progress(1, 5)), grupo("1", Progress(2, 2))))
        val otra = entry("Otra", Progress(3, 3), Progress(0, 0), 0, Platform.STEAM)
        val juegos = listOf(conDlcAMedias, completo, aMedias, otra)

        assertEquals(PodioUi(juegos = 2, subsets = 3), podio(juegos))
        assertEquals(true, podio(emptyList()).vacio)
    }

    @Test
    fun vitrinaReservaElUltimoEspacioParaLosSubsetsRestantes() {
        val resumen = entry("Juego", Progress(10, 10), Progress(8, 8), 8)
        val grupos = listOf(GameGroupProgress("0", "Base", true, Progress(10, 10))) + (1..8).map { numero ->
            GameGroupProgress("$numero", "Subset $numero", false, Progress(1, 1))
        }
        val fila = toRowUi(resumen.copy(groupProgress = grupos), useGlobalProgress = true)
        assertEquals(SellosVitrina(emptyList(), 0), fila.sellosDeVitrina(0))
        assertEquals(SellosVitrina(emptyList(), 8), fila.sellosDeVitrina(1))
        assertEquals(5, fila.sellosDeVitrina(6).visibles.size)
        assertEquals(3, fila.sellosDeVitrina(6).restantes)

        val agregado = toRowUi(resumen, useGlobalProgress = true).sellosDeVitrina(6)
        assertEquals("8 DLC", agregado.visibles.single().name)
        assertEquals(0, agregado.restantes)
        val sinSubsets = toRowUi(resumen.copy(dlc = Progress(0, 0), dlcGroups = 0), useGlobalProgress = true)
        assertEquals(SellosVitrina(emptyList(), 0), sinSubsets.sellosDeVitrina(6))
    }

    @Test
    fun alphaSortIgnoresCase() {
        val all = listOf(entry("beta"), entry("Alfa"), entry("charlie"))
        assertEquals(listOf("Alfa", "beta", "charlie"), titles(applyQuery(all, GameListQuery(sort = GameSort.ALPHA))))
    }

    @Test
    fun recentKeepsRepositoryOrder() {
        val all = listOf(entry("c"), entry("a"), entry("b"))
        assertEquals(listOf("c", "a", "b"), titles(applyQuery(all, GameListQuery())))
    }

    @Test
    fun sortCycles() {
        assertEquals(GameSort.PERCENT, GameSort.RECENT.next())
        assertEquals(GameSort.ALPHA, GameSort.PERCENT.next())
        assertEquals(GameSort.RECENT, GameSort.ALPHA.next())
    }

    @Test
    fun platformFilter() {
        val all = listOf(entry("s", platform = Platform.STEAM), entry("p", platform = Platform.PSN))
        assertEquals(listOf("p"), titles(applyQuery(all, GameListQuery(platform = Platform.PSN))))
    }

    @Test
    fun rowWithoutAchievementsShowsDash() {
        val row = toRowUi(entry("x", Progress(0, 0)))
        assertEquals("—", row.progressText)
        assertNull(row.rank)
        assertNull(row.percent)
    }

    @Test
    fun rowProgressAndRank() {
        val row = toRowUi(entry("x", Progress(10, 10)))
        assertEquals("10/10", row.progressText)
        assertEquals(Rank.S, row.rank)
    }

    @Test
    fun filaConPlatinoYDlcCompletosMuestraCompletadoTotal() {
        val día = 86_400_000L
        val entrada = entry("Reanimal", Progress(4, 4), Progress(2, 2), dlcGroups = 1, platform = Platform.PSN).copy(
            firstUnlockAt = Instant.fromEpochMilliseconds(día),
            platinumAt = Instant.fromEpochMilliseconds(11 * día),
            lastBaseUnlockAt = Instant.fromEpochMilliseconds(11 * día),
            lastUnlockAt = Instant.fromEpochMilliseconds(21 * día),
        )

        assertEquals("Completado en 2 semanas, 6 días", toRowUi(entrada).completionText)
    }

    @Test
    fun filaDeRetroAchievementsSinPremioNoMuestraCompletadoTotal() {
        val día = 86_400_000L
        val entrada = entry("Sonic", Progress(2, 2), platform = Platform.RETROACHIEVEMENTS).copy(
            firstUnlockAt = Instant.fromEpochMilliseconds(día),
            lastBaseUnlockAt = Instant.fromEpochMilliseconds(2 * día),
            lastUnlockAt = Instant.fromEpochMilliseconds(2 * día),
        )

        assertNull(toRowUi(entrada).completionText)
    }

    @Test
    fun filaMuestraSoloTiempoDeJuegoPositivo() {
        val entrada = entry("Reanimal")
        for ((minutos, esperado) in listOf(
            null to null, -1 to null, 0 to null,
            1 to "1 min jugados", 2 to "2 min jugados", 59 to "59 min jugados",
            60 to "1,0 h jugadas", 2538 to "42,3 h jugadas",
        )) {
            val fila = toRowUi(entrada.copy(game = entrada.game.copy(playtimeMinutes = minutos)))
            assertEquals(esperado, fila.playtimeText)
        }
    }

    @Test
    fun rowDlcText() {
        assertNull(toRowUi(entry("x")).dlcText)
        assertEquals("1 DLC · 1/2", toRowUi(entry("x", dlc = Progress(1, 2), dlcGroups = 1)).dlcText)
        assertEquals("2 DLC · 3/6", toRowUi(entry("x", dlc = Progress(3, 6), dlcGroups = 2)).dlcText)
    }

    private fun art(thumb: String?, portrait: String?) = GameArt(1, null, null, portrait, thumb)

    @Test
    fun rowUsesThumbThenPortrait() {
        val e = entry("x")
        assertEquals("t", toRowUi(e, art("t", "p")).coverArtUrl)
        assertEquals("p", toRowUi(e, art(null, "p")).coverArtUrl)
        assertNull(toRowUi(e, null).coverArtUrl)
    }

    @Test
    fun platformCaption() {
        assertEquals("Steam · 37%", toRowUi(entry("x", Progress(37, 100))).platformCaption)
        assertEquals("Steam", toRowUi(entry("x", Progress(0, 0))).platformCaption)
    }

    @Test
    fun chipsOnlyLinked() {
        assertEquals(listOf(null, Platform.PSN, Platform.STEAM), linkedPlatformChips(listOf(Platform.STEAM, Platform.PSN)))
    }

    @Test
    fun libraryTimeBreakdownIncludesCompletionPlatinumActiveSpanAndLastPlayed() {
        val start = Instant.parse("2025-05-01T12:00:00Z")
        val platAt = start + 6.days
        val end = start + 14.days
        val psnCompleted = GameListEntry(
            game = Game(GameKey(Platform.PSN, "g1"), "Juego", null, null, null, end, 900),
            hasDetail = true, base = Progress(30, 30), dlc = Progress(10, 10), dlcGroups = 1,
            earnedByTier = emptyMap(), points = null, platinumAt = platAt,
            firstUnlockAt = start, lastBaseUnlockAt = platAt, raAward = null, lastActivityAt = end,
            lastUnlockAt = end,
        )
        val completed = libraryTimeBreakdown(psnCompleted, TimeZone.UTC, paceText = "2,9 / día")
        assertEquals(CompletionKind.ALL, completed.primaryCompletion?.kind)
        assertEquals(CompletionKind.PLATINUM, completed.secondaryCompletion?.kind)
        assertNull(completed.activeSpanText)
        assertEquals("2,9 / día", completed.paceText)
        assertEquals("1/5/2025 · 12:00 p. m.", completed.firstUnlockText)
        assertEquals("15/5/2025 · 12:00 p. m.", completed.lastUnlockText)
        assertNull(completed.lastPlayedText)

        val steamActive = GameListEntry(
            game = Game(GameKey(Platform.STEAM, "g2"), "SteamGame", null, null, null, end, 120),
            hasDetail = true, base = Progress(4, 10), dlc = Progress(0, 0), dlcGroups = 0,
            earnedByTier = emptyMap(), points = null, platinumAt = null,
            firstUnlockAt = start, lastBaseUnlockAt = platAt, raAward = null, lastActivityAt = end,
            lastUnlockAt = platAt,
        )
        val active = libraryTimeBreakdown(steamActive, TimeZone.UTC)
        assertNull(active.primaryCompletion)
        assertEquals("6 días", active.activeSpanText)
        assertEquals("15/5/2025 · 12:00 p. m.", active.lastPlayedText)
    }
}
