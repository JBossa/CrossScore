package dev.logros.ui.games.parts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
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
import dev.logros.ui.games.DetailOptions
import dev.logros.ui.games.buildDetailUi
import dev.logros.ui.theme.LogrosTheme
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class DetailSheetTest {
    private val bogota = TimeZone.of("America/Bogota")
    private val first = Instant.parse("2026-08-02T02:00:00Z")
    private val last = Instant.parse("2026-08-18T02:00:00Z")

    private fun detail(
        platform: Platform = Platform.PSN,
        times: List<Instant> = listOf(first, last),
        award: RaGameAward? = null,
        hayPendiente: Boolean = false,
    ) = GameKey(platform, "juego").let { game ->
        val total = times.size + if (hayPendiente) 1 else 0
        val achievements = (0 until total).map { i ->
            val tier = if (platform == Platform.PSN && i == 1) Tier.PLATINUM else null
            Achievement(AchievementKey(game, "a$i"), "base", "Logro $i", "", null, tier, null, null, false, i)
        }
        val data = GameDetailData(
            game = Game(game, "Juego", null, null, null, null, null),
            accountName = null, raAward = award, hasDetail = true,
            groups = listOf(AchievementGroup(game, "base", "Base", true)),
            achievements = achievements,
            unlocks = achievements.zip(times).associate { (a, at) -> a.key to Unlock(a.key, at, null) },
        )
        buildDetailUi(data, DetailOptions(), bogota, gamepad = true)
    }

    @Test
    fun sheetOpensAndDismissesWithBack() = runComposeUiTest {
        val ui = detail()
        var visible by mutableStateOf(false)
        var dismissals = 0
        setContent {
            LogrosTheme(dark = true) {
                DetailsSheet(ui.header, ui.chart, { dismissals++; visible = false }, visible, ui.metrics, ui.rarestEarned, bogota)
            }
        }
        onNodeWithTag("detail-sheet").assertDoesNotExist()
        for (key in listOf(Key.Escape, Key.ButtonB)) {
            runOnIdle { visible = true }
            onNodeWithText("Avance en el tiempo").assertIsDisplayed()
            onNodeWithText("Primer logro").assertIsDisplayed()
            onNodeWithText("1/8/2026 · 9:00 p. m.").assertIsDisplayed()
            onAllNodesWithText("Platino").onFirst().assertIsDisplayed()
            onNodeWithText("17/8/2026 · 9:00 p. m.").assertIsDisplayed()
            onNodeWithContentDescription("2 logros con fecha").assertIsDisplayed()
            onNodeWithText("1 ago").assertIsDisplayed()
            onNodeWithText("17 ago").assertIsDisplayed()
            onNodeWithText("Cerrar").assertIsFocused().performKeyInput { pressKey(key) }
            onNodeWithTag("detail-sheet").assertDoesNotExist()
        }
        assertEquals(2, dismissals)
    }

    @Test
    fun touchInsideKeepsSheetAndScrimDismissesWithoutClickingThrough() = runComposeUiTest {
        val ui = detail()
        var visible by mutableStateOf(true)
        var backgroundClicks = 0
        setContent {
            LogrosTheme(dark = false) {
                Box(Modifier.fillMaxSize().clickable { backgroundClicks++ }) { Text("Fondo") }
                DetailsSheet(ui.header, ui.chart, { visible = false }, visible, ui.metrics, ui.rarestEarned, bogota)
            }
        }
        onNodeWithText("Avance en el tiempo").performTouchInput { click() }
        onNodeWithTag("detail-sheet").assertIsDisplayed()
        val dialog = onNode(isDialog())
        val bounds = onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Métricas")).getUnclippedBoundsInRoot()
        val window = dialog.getUnclippedBoundsInRoot()
        assertTrue(bounds.height <= window.height * 0.70f + 1.dp)
        assertTrue(bounds.bottom >= window.bottom - 1.dp)
        dialog.performTouchInput { click(topCenter) }
        onNodeWithTag("detail-sheet").assertDoesNotExist()
        assertEquals(0, backgroundClicks)
    }

    @Test
    fun raAwardHasItsOwnDateEvenWithoutADatedUnlock() = runComposeUiTest {
        val ui = detail(Platform.RETROACHIEVEMENTS, listOf(UNKNOWN_UNLOCK_TIME), RaGameAward(RaAwardKind.MASTERED, last))
        setContent { LogrosTheme(dark = false) { DetailsSheet(ui.header, ui.chart, {}, true, zone = bogota) } }
        onNodeWithText("Primer logro").assertIsDisplayed()
        onNodeWithText("Fecha desconocida").assertIsDisplayed()
        onNodeWithText("Masterizado").assertIsDisplayed()
        onNodeWithText("17/8/2026 · 9:00 p. m.").assertIsDisplayed()
        onNodeWithText("Sin logros con fecha").assertIsDisplayed()
    }

    @Test
    fun unknownPlatinumDateIsNeverTakenFromOtherUnlocks() = runComposeUiTest {
        val ui = detail(times = listOf(first, UNKNOWN_UNLOCK_TIME), hayPendiente = true)
        setContent { LogrosTheme(dark = true) { DetailsSheet(ui.header, ui.chart, {}, true, zone = bogota) } }
        onNodeWithText("Platino").assertIsDisplayed()
        onNodeWithText("Fecha desconocida").assertIsDisplayed()
        onAllNodesWithText("1/8/2026 · 9:00 p. m.").assertCountEquals(1)
        onNodeWithContentDescription("1 logro con fecha").assertIsDisplayed()
    }
}
