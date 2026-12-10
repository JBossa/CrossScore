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
import dev.logros.core.metrics.Progress
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.ui.games.GameLibraryEdition
import dev.logros.ui.games.GameProgressSegment
import dev.logros.ui.games.GameRowUi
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
    fun librarySelectionShowsIndividualGroupsAndRecordedTimeForRelatedEditions() = runComposeUiTest {
        val selected = GameRowUi(
            key = game, title = "Aventura", coverUrl = null, coverArtUrl = null, platform = Platform.PSN,
            subPlatform = "PS5", percent = 50.0, progressText = "8/16", earnedByTier = emptyMap(),
            pointsText = null, rank = null, completionText = null, dlcText = "1 DLC", platformCaption = "PSN",
            progressSegments = listOf(
                GameProgressSegment("Juego base", true, Progress(6, 10)),
                GameProgressSegment("Expansión", false, Progress(2, 6)),
            ),
        )
        val content = CompanionContent(
            overview = overview, libraryGame = selected,
            catalogPlatforms = listOf("PS5", "PC", "Xbox Series X|S", "Nintendo Switch", "PS4", "Xbox One"),
            libraryEditions = listOf(
                GameLibraryEdition(game, "PS5", "4 h jugadas"),
                GameLibraryEdition(GameKey(Platform.STEAM, "edition"), "PC", "2 h jugadas"),
            ),
        )
        setContent { Box(Modifier.size(538.dp, 444.dp)) { CompanionScreen(content) } }
        onNodeWithText("Selección").assertIsSelected()
        onNodeWithText("Expansión").assertIsDisplayed()
        onNodeWithText("Xbox Series X|S").assertIsDisplayed()
        val time = onNodeWithText("4 h jugadas").assertIsDisplayed()
        val timeBounds = time.getUnclippedBoundsInRoot()
        onNodeWithText("2 h jugadas").assertIsDisplayed()
        val platforms = onNodeWithText("Plataformas").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(timeBounds.bottom < platforms.top)
        onNodeWithText("Nintendo Switch").assertDoesNotExist()
        onNodeWithText("Ver 3 más").performClick()
        onNodeWithText("Nintendo Switch").assertIsDisplayed()
        assertEquals(timeBounds, time.getUnclippedBoundsInRoot())
        onNodeWithText("Ver menos").performClick()
        onNodeWithText("Nintendo Switch").assertDoesNotExist()
    }

    @Test
    fun librarySelectionWithoutGroupsAlignsPlaytimeWithProgressAndPrioritizesOwnedPlatforms() = runComposeUiTest {
        val selected = GameRowUi(
            key = game, title = "Red Dead Redemption 2", coverUrl = null, coverArtUrl = null, platform = Platform.PSN,
            subPlatform = "PS4", percent = 0.0, progressText = "0/52", earnedByTier = emptyMap(),
            pointsText = null, rank = null, completionText = null, dlcText = null, platformCaption = "PSN",
            playtimeText = "25 min jugados",
        )
        val content = CompanionContent(
            overview = overview, libraryGame = selected,
            catalogPlatforms = listOf("Google Stadia", "PC (Microsoft Windows)", "PlayStation 4", "Xbox One", "Xbox Series X|S"),
            libraryEditions = listOf(GameLibraryEdition(game, "PS4", "25 min jugados")),
        )
        setContent { Box(Modifier.size(538.dp, 444.dp)) { CompanionScreen(content) } }
        val time = onNodeWithText("25 min jugados").assertIsDisplayed()
        val timeBounds = time.getUnclippedBoundsInRoot()
        val progressBounds = onNodeWithText("Progreso").assertIsDisplayed().getUnclippedBoundsInRoot()
        val platformsBounds = onNodeWithText("Plataformas").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(timeBounds.right < progressBounds.left)
        assertTrue(timeBounds.bottom < platformsBounds.top)
        assertTrue(progressBounds.bottom < platformsBounds.top)
        onNodeWithText("PlayStation 4").assertIsDisplayed()
        onNodeWithText("Xbox One").assertDoesNotExist()
        onNodeWithText("Ver 2 más").performClick()
        onNodeWithText("Xbox One").assertIsDisplayed()
        assertEquals(timeBounds, time.getUnclippedBoundsInRoot())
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
