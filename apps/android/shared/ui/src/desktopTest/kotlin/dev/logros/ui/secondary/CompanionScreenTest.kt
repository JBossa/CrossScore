package dev.logros.ui.secondary

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.ui.home.ActivityRowUi
import dev.logros.ui.home.HomeKpis
import dev.logros.ui.home.HomeUi
import dev.logros.ui.home.PlatformSummaryUi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CompanionScreenTest {
    private val game = GameKey(Platform.PSN, "fixture")
    private val overview = HomeUi(
        statusText = "1 plataforma",
        backgroundVideoUrl = null,
        backgroundImageUrl = null,
        kpis = HomeKpis("60%", "8", "6", "100", 60.0),
        recent = emptyList(),
        alerts = emptyList(),
        activity = (1..6).map {
            ActivityRowUi("unlock-$it", game, "Desbloqueo $it", null, "Juego · PSN", null, "hace 1 h")
        },
        platforms = listOf(PlatformSummaryUi(Platform.PSN, "Jugador", null, "PSN", 0.6f)),
    )

    @Test
    fun dashboardUsesTwoPanesAndKeepsNavigationVisibleWhileBrowsingActivity() = runComposeUiTest {
        setContent {
            Box(Modifier.size(538.dp, 444.dp)) { CompanionScreen(CompanionContent(overview = overview)) }
        }
        val metrics = onNodeWithText("Progreso medio").assertIsDisplayed().getUnclippedBoundsInRoot()
        val activity = onNodeWithText("Actividad reciente").assertIsDisplayed().getUnclippedBoundsInRoot()
        val tab = onNodeWithText("Actividad").assertIsDisplayed()
        val tabBounds = tab.getUnclippedBoundsInRoot()
        assertTrue(metrics.right < activity.left)
        assertTrue(activity.bottom < tabBounds.top)
        onNodeWithText("Selección").assertDoesNotExist()
        onNodeWithText("Desbloqueo 5").assertDoesNotExist()
        tab.performClick()
        tab.assertIsSelected()
        onNodeWithText("Desbloqueo 6").performScrollTo().assertIsDisplayed()
        assertEquals(tabBounds, tab.getUnclippedBoundsInRoot())
    }

    @Test
    fun detailStartsOnSelectionAndActivityRemainsReachable() = runComposeUiTest {
        setContent {
            Box(Modifier.size(380.dp, 430.dp)) {
                CompanionScreen(CompanionContent(overview = overview, detailKey = game))
            }
        }
        onNodeWithText("Selección").assertIsSelected()
        onNodeWithText("Cargando juego…").assertIsDisplayed()
        val activity = onNodeWithText("Actividad").assertIsDisplayed()
        activity.performClick()
        activity.assertIsSelected()
        onNodeWithText("Desbloqueo 1").assertIsDisplayed()
        onNodeWithText("Selección").performClick()
        onNodeWithText("Cargando juego…").assertIsDisplayed()
    }
}
