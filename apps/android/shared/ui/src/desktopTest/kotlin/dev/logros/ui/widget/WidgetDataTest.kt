package dev.logros.ui.widget

import dev.logros.core.art.GameArt
import dev.logros.core.metrics.Progress
import dev.logros.core.metrics.StatsHighlights
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.data.repo.GameListEntry
import dev.logros.data.repo.RecentUnlock
import dev.logros.ui.backlog.BacklogEntry
import dev.logros.ui.backlog.BacklogTitle
import dev.logros.ui.home.PlatformSummaryUi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class WidgetDataTest {
    private val now = Instant.fromEpochSeconds(1_000_000)

    private fun entry(
        title: String,
        platform: Platform = Platform.PSN,
        base: Progress = Progress(5, 51),
        dlc: Progress = Progress(0, 0),
        lastActivityAt: Instant? = now,
    ) = GameListEntry(
        game = Game(GameKey(platform, title), title, "cover-$title", null, null, null, null),
        hasDetail = true, base = base, dlc = dlc, dlcGroups = 0, earnedByTier = emptyMap(),
        points = null, platinumAt = null, firstUnlockAt = null, lastBaseUnlockAt = null,
        raAward = null, lastActivityAt = lastActivityAt,
    )

    @Test
    fun actividad_usa_el_ultimo_juego_jugado_y_los_ultimos_logros() {
        val ronin = entry("Ronin")
        val unlocks = List(5) { i ->
            RecentUnlock(
                ronin.game.key, "Ronin", "Logro $i", "icono-$i", Tier.BRONZE, null, now - 2.hours,
                AchievementKey(ronin.game.key, "$i"),
            )
        }
        val data = activityWidgetData(
            listOf(entry("Sin jugar", lastActivityAt = null), entry("Anterior", lastActivityAt = now - 3.hours), ronin),
            mapOf(ronin.game.key to GameArt(1, null, "logo", "vertical")), unlocks, now,
        )!!

        assertEquals("Ronin", data.title)
        assertEquals("5 de 51 trofeos", data.progressText)
        assertEquals(5f / 51, data.fraction)
        assertFalse(data.completed)
        assertNull(data.heroUrl)
        assertEquals("cover-Ronin", data.imageUrl)
        assertEquals(listOf("Logro 0", "Logro 1", "Logro 2"), data.unlocks.map { it.name })
        assertEquals("Hace 2 h", data.unlocks.first().agoText)
    }

    @Test
    fun actividad_completa_suma_los_dlc() {
        assertTrue(activityWidgetData(listOf(entry("A", base = Progress(5, 5))), emptyMap(), emptyList(), now)!!.completed)
        val pending = activityWidgetData(
            listOf(entry("A", Platform.STEAM, Progress(5, 5), Progress(1, 3))), emptyMap(), emptyList(), now,
        )!!
        assertEquals("6 de 8 logros", pending.progressText)
    }

    @Test
    fun actividad_sin_logros_no_tiene_barra_y_sin_juegos_no_hay_datos() {
        val data = activityWidgetData(listOf(entry("A", base = Progress(0, 0))), emptyMap(), emptyList(), now)!!
        assertNull(data.fraction)
        assertEquals("0 trofeos", data.progressText)
        assertNull(activityWidgetData(listOf(entry("A", lastActivityAt = null)), emptyMap(), emptyList(), now))
    }

    @Test
    fun estadisticas_separa_los_datos_de_cada_plataforma_y_no_redondea_a_100() {
        val stats = StatsHighlights(
            277, 240, 101, 101, 0, 6116, 6116, 0, 99.7, null, 41, null, null, emptyList(),
        )
        val data = statsWidgetData(
            listOf(PlatformSummaryUi(Platform.PSN, "Juan", null, "Nivel 396 · ◆ 92", 0.73f)), stats,
            listOf(
                entry("Completo", base = Progress(10, 10)),
                entry("DLC pendiente", base = Progress(5, 5), dlc = Progress(1, 2)),
                entry("Sin detalle", Platform.RETROACHIEVEMENTS, Progress(8, 8)).copy(hasDetail = false),
                entry("Sin logros", base = Progress(0, 0)),
            ),
        )
        assertEquals("1", data.completedGames)
        assertEquals(99, data.meanPercent)
        assertEquals("6.116", data.totalUnlocks)
        assertEquals(listOf("Nivel 396", "92 platinos"), data.platforms.single().lines)
        assertEquals(73, data.platforms.single().percent)
    }

    @Test
    fun backlog_recupera_la_caratula_y_respeta_la_plataforma_elegida() {
        val key = GameKey(Platform.PSN, "1")
        val title = BacklogTitle(1, "Juego", steamAppId = 17u)
        val entry = BacklogEntry(title, trackedKey = key)
        val data = backlogWidgetData(
            listOf(entry, entry.copy(plannedPlatform = "Xbox")), mapOf(key to GameArt(1, null, null, "vertical")),
        )!!
        assertEquals("vertical", data.next.coverUrl)
        assertEquals(setOf(Platform.PSN, Platform.STEAM), data.next.platforms.toSet())
        assertEquals(listOf(Platform.XBOX), data.queue.single().platforms)
    }

    @Test
    fun backlog_separa_el_siguiente_de_la_cola() {
        fun game(i: Int, planned: String? = null) =
            BacklogEntry(BacklogTitle(i.toLong(), "Juego $i", platforms = listOf("PlayStation 5", "PlayStation 4", "Steam", "Nintendo Switch")), planned)

        val data = backlogWidgetData(listOf(game(1)) + List(6) { game(it + 2, "Steam") })!!
        assertEquals("Juego 1", data.next.name)
        assertEquals(setOf(Platform.PSN, Platform.STEAM), data.next.platforms.toSet())
        assertEquals(2, data.next.platforms.size)
        assertEquals(listOf("Juego 2", "Juego 3", "Juego 4", "Juego 5"), data.queue.map { it.name })
        assertEquals(listOf(Platform.STEAM), data.queue.first().platforms)
        assertEquals(6, data.waiting)
        assertNull(backlogWidgetData(emptyList()))
    }

    @Test
    fun vitrina_filtra_al_100_ordena_recientes_y_cuenta_por_plataforma() {
        val g1 = entry("Until Dawn", Platform.PSN, Progress(20, 20))
        val g2 = entry("Mafia", Platform.PSN, Progress(30, 30), Progress(5, 5))
        val dlcPendiente = entry("Falta DLC", Platform.PSN, Progress(10, 10), Progress(1, 3))
        val raSinDetalle = entry("RA", Platform.RETROACHIEVEMENTS, Progress(8, 8)).copy(hasDetail = false)
        val g3 = entry("Metro", Platform.STEAM, Progress(12, 12))
        val g4 = entry("Jet Set Radio", Platform.STEAM, Progress(10, 10))
        val g5 = entry("Tormented Souls", Platform.XBOX, Progress(15, 15))
        val g6 = entry("Sexto", Platform.XBOX, Progress(10, 10))

        val data = showcaseWidgetData(
            platforms = listOf(
                PlatformSummaryUi(Platform.PSN, "Juan", "av-psn", "", 0.73f),
                PlatformSummaryUi(Platform.STEAM, "SteamUser", null, "", 0.53f),
                PlatformSummaryUi(Platform.RETROACHIEVEMENTS, "RaUser", null, "", 0f),
                PlatformSummaryUi(Platform.XBOX, "XboxUser", null, "", 0.30f),
            ),
            games = listOf(g1, dlcPendiente, g2, raSinDetalle, g3, g4, g5, g6),
            art = mapOf(
                g1.game.key to GameArt(1, null, null, "portrait-full", "portrait-thumb"),
                g2.game.key to GameArt(2, null, null, "portrait-only", null),
            ),
        )

        assertEquals(6, data.total)
        assertEquals("6", data.totalText)
        assertEquals(listOf("Until Dawn", "Mafia", "Metro", "Jet Set Radio", "Tormented Souls"), data.games.map { it.title })
        assertEquals("portrait-thumb", data.games[0].coverUrl)
        assertEquals("cover-Until Dawn", data.games[0].fallbackCoverUrl)
        assertEquals("portrait-only", data.games[1].coverUrl)
        assertEquals("cover-Mafia", data.games[1].fallbackCoverUrl)
        assertEquals("cover-Metro", data.games[2].coverUrl)
        assertNull(data.games[2].fallbackCoverUrl)
        assertEquals(listOf(2, 2, 0, 2), data.platforms.map { it.completed })
        assertEquals(listOf("2", "2", "0", "2"), data.platforms.map { it.completedText })
    }
}
