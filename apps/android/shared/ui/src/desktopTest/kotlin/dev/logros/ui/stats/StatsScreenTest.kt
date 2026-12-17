package dev.logros.ui.stats

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import dev.logros.core.model.Account
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.BASE_GROUP_ID
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.core.model.Unlock
import dev.logros.core.rust.testing.openTestCore
import dev.logros.data.repo.AchievementRepository
import dev.logros.ui.stats.parts.ActivityRange
import dev.logros.ui.stats.parts.statsHourBarTag
import dev.logros.ui.stats.parts.statsMonthBarTag
import dev.logros.ui.stats.parts.statsRangeTag
import dev.logros.ui.theme.LogrosTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class StatsScreenTest {
    private val now = Instant.parse("2026-04-10T12:00:00Z")
    private val t1 = Instant.parse("2026-01-12T10:00:00Z")
    private val t2 = Instant.parse("2026-03-20T14:00:00Z")

    private val fixedClock = object : Clock {
        override fun now(): Instant = now
    }

    private fun seedRepo(repo: AchievementRepository): GameKey {
        val psnGame = GameKey(Platform.PSN, "psn-1")
        val steamGame = GameKey(Platform.STEAM, "steam-1")
        runBlocking {
            repo.upsertAccount(Account(Platform.PSN, "p", "JBossa", null, emptyMap()))
            repo.upsertAccount(Account(Platform.STEAM, "s", "JBoss", null, emptyMap()))
            val p1 = Achievement(AchievementKey(psnGame, "p1"), BASE_GROUP_ID, "Platino Astro", "Consigue todos los trofeos.", null, Tier.PLATINUM, null, 2.5, false, 1)
            val p2 = Achievement(AchievementKey(psnGame, "p2"), BASE_GROUP_ID, "Oro Astro", "d", null, Tier.GOLD, null, 18.0, false, 2)
            repo.saveGameDetail(
                Game(psnGame, "Astro Bot", null, null, "PS5", null, null),
                listOf(AchievementGroup(psnGame, BASE_GROUP_ID, "Base", true)),
                listOf(p1, p2),
                listOf(Unlock(p1.key, t2, null), Unlock(p2.key, t1, null)),
                t2,
                t2,
            )
            val s1 = Achievement(AchievementKey(steamGame, "s1"), BASE_GROUP_ID, "Escape", "d", null, null, null, 45.0, false, 1)
            repo.saveGameDetail(
                Game(steamGame, "Hades", null, null, null, null, null),
                listOf(AchievementGroup(steamGame, BASE_GROUP_ID, "Base", true)),
                listOf(s1),
                listOf(Unlock(s1.key, t1, null)),
                t1,
                t1,
            )
        }
        return psnGame
    }

    @Test
    fun emptyDatabaseShowsEmptyMessage() = openTestCore().use { core ->
        runComposeUiTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val vm = StatsViewModel(core.achievements, scope, fixedClock, TimeZone.UTC)
                setContent { LogrosTheme { StatsScreen(vm, onOpenGame = {}, zone = TimeZone.UTC) } }
                waitUntil(timeoutMillis = 10_000) {
                    onAllNodesWithText(STATS_EMPTY_TEXT).fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithText(STATS_EMPTY_TEXT).assertIsDisplayed()
            } finally {
                runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            }
        }
    }

    @Test
    fun filtersByPlatformSwitchesRangeAndOpensRareAchievement() = openTestCore().use { core ->
        val psnGame = seedRepo(core.achievements)
        runComposeUiTest {
            val opened = mutableListOf<GameKey>()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val vm = StatsViewModel(core.achievements, scope, fixedClock, TimeZone.UTC)
                setContent { LogrosTheme { StatsScreen(vm, onOpenGame = { opened += it }, zone = TimeZone.UTC) } }

                waitUntil(timeoutMillis = 10_000) {
                    onAllNodesWithText("Actividad en el tiempo").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithText("Estadísticas").assertIsDisplayed()
                onNodeWithText("Juegos por plataforma").assertExists()

                // Selector de rango y barra interactiva estilo Tiempo en pantalla.
                onNodeWithTag(statsRangeTag(ActivityRange.SIX_MONTHS)).performScrollTo().performClick()
                onNodeWithTag(statsMonthBarTag(0)).performScrollTo().performClick()
                waitUntil(timeoutMillis = 10_000) {
                    onAllNodesWithText("Enero 2026: 2 logros · 1 completado").fetchSemanticsNodes().isNotEmpty()
                }

                // Tarjeta de actividad por hora del día: 2 logros a las 10:00Z y 1 a las 14:00Z.
                onNodeWithText("Actividad por hora del día").performScrollTo().assertIsDisplayed()
                onNodeWithText("10:00 a. m. – 11:00 a. m. (2 · 67%)").assertIsDisplayed()
                onNodeWithTag(statsHourBarTag(14)).performScrollTo().performClick()
                waitUntil(timeoutMillis = 10_000) {
                    onAllNodesWithText("2:00 p. m. – 3:00 p. m.: 1 logro (33,3%)").fetchSemanticsNodes().isNotEmpty()
                }

                // Filtro por plataforma PSN cambia la distribución a subplataforma y muestra evolución PSN.
                onNodeWithTag(statsFilterTag(Platform.PSN)).performScrollTo().performClick()
                waitUntil(timeoutMillis = 10_000) {
                    onAllNodesWithText("Juegos por consola / subplataforma").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithText("Evolución de nivel PSN").performScrollTo().assertIsDisplayed()

                onNode(hasText("Platino Astro") and hasText("2,5% · Ultra raro")).performScrollTo().performClick()
                waitUntil(timeoutMillis = 10_000) {
                    onAllNodesWithText("Consigue todos los trofeos.").fetchSemanticsNodes().isNotEmpty()
                }
                assertEquals(emptyList(), opened)
                onNodeWithText("Ver juego").performClick()
                assertEquals(listOf(psnGame), opened)
            } finally {
                runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            }
        }
    }
}
