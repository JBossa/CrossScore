package dev.logros.ui.home.parts

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.ui.home.ActivityRowUi
import dev.logros.ui.home.FeaturedUi
import dev.logros.ui.home.HomeKpis
import dev.logros.ui.home.HomeActivityDay
import dev.logros.ui.home.NextGoalUi
import dev.logros.ui.home.PlatformSummaryUi
import dev.logros.ui.home.RecentTileUi
import dev.logros.ui.theme.AccentColor
import dev.logros.ui.theme.LogrosTheme
import dev.logros.ui.theme.contrastRatio
import kotlinx.datetime.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class HomePartsTest {
    private val key = GameKey(Platform.STEAM, "43110")
    private val title = "Metro 2033 Redux"

    private fun featured() = FeaturedUi(key, title, Platform.STEAM, null, null, 37.0, "37% · 19/51")

    private fun ComposeUiTest.hero(
        dark: Boolean = true,
        accent: AccentColor = AccentColor.MORADO,
        onOpen: () -> Unit = {},
    ) {
        setContent {
            LogrosTheme(dark = dark, accent = accent) {
                FeaturedHero(
                    item = featured(),
                    greeting = "Hola, JBossa100",
                    status = "4 plataformas · sincronizado hace 3 min",
                    fallbackVideoUrl = null,
                    fallbackImageUrl = null,
                    cache = null,
                    onOpen = onOpen,
                    modifier = Modifier.size(1000.dp, 320.dp).testTag("hero"),
                )
            }
        }
        waitForIdle()
    }

    @Test
    fun heroShowsLogoOrTitleAndProgress() = runComposeUiTest {
        var opened = 0
        hero(onOpen = { opened++ })
        onNodeWithText(title).assertIsDisplayed()
        onNodeWithText("Sigue jugando").assertIsDisplayed()
        onNodeWithText("37% · 19/51").assertIsDisplayed()
        onNodeWithText("Hola, JBossa100").assertIsDisplayed()
        onNodeWithText("4 plataformas · sincronizado hace 3 min").assertIsDisplayed()
        onNodeWithText("Ver logros").assertIsDisplayed().assertHasClickAction().performClick()
        assertEquals(1, opened)
    }

    /**
     * Sin panorámica ni fondo de Steam queda el degradado del acento: el título se lee (≥ 4,5:1) sobre el centro del
     * degradado y sobre lo que tiene detrás a cada lado, en cada modo y acento.
     */
    @Test
    fun heroWithoutArtShowsTitleOnGradient() {
        for (dark in listOf(true, false)) {
            for (accent in AccentColor.entries) {
                runComposeUiTest {
                    hero(dark, accent)
                    val node = onNodeWithText(title).assertIsDisplayed()
                    val img = onNodeWithTag("hero").captureToImage().toPixelMap()
                    val heroBounds = onNodeWithTag("hero").fetchSemanticsNode().boundsInRoot
                    val b = node.fetchSemanticsNode().boundsInRoot.translate(-heroBounds.left, -heroBounds.top)
                    val y = b.center.y.roundToInt()
                    val gap = with(density) { 4.dp.roundToPx() }
                    val before = img[b.left.roundToInt() - gap, y]
                    val after = img[b.right.roundToInt() + gap, y]
                    val center = img[img.width / 2, img.height / 2]
                    val ink = inkOf(img, b.left.roundToInt(), b.top.roundToInt(), b.right.roundToInt(), b.bottom.roundToInt(), before)
                    val tag = "dark=$dark accent=$accent"
                    for ((name, bg) in listOf("centro" to center, "antes" to before, "después" to after)) {
                        val r = contrastRatio(ink, bg)
                        assertTrue(r >= 4.5f, "título/$name $tag ratio=$r")
                    }
                    // Hay degradado: arriba a la derecha (donde iría el arte) el acento se nota sobre el fondo.
                    val glow = img[(img.width * 0.85f).roundToInt(), (img.height * 0.2f).roundToInt()]
                    assertTrue(contrastRatio(glow, before) > 1.25f, "sin degradado $tag: $glow vs $before")
                }
            }
        }
    }

    /** El color del texto: el píxel del rectángulo del título más distinto del fondo que tiene detrás. */
    private fun inkOf(img: PixelMap, left: Int, top: Int, right: Int, bottom: Int, bg: Color): Color {
        var best = bg
        var bestRatio = 1f
        for (x in left until right) for (y in top until bottom) {
            val c = img[x, y]
            val r = contrastRatio(c, bg)
            if (r > bestRatio) {
                bestRatio = r
                best = c
            }
        }
        return best
    }

    @Test
    fun progressCardShowsKpis() = runComposeUiTest {
        setContent {
            LogrosTheme(dark = true) {
                ProgressCard(HomeKpis("60%", "113", "99", "6.038", meanPercent = 60.0), List(12) { it }, Modifier.width(1100.dp))
            }
        }
        listOf("Completado medio", "Platinos / 100%", "Completados", "Logros totales").forEach {
            onNodeWithText(it).assertIsDisplayed()
        }
        listOf("60%", "113", "99", "6.038").forEach { onNodeWithText(it).assertIsDisplayed() }
    }

    @Test
    fun progressChartSwitchesToDaysAndDescribesSelectedCount() = runComposeUiTest {
        setContent {
            LogrosTheme {
                ProgressCard(
                    HomeKpis("60%", "113", "99", "6.038", meanPercent = 60.0),
                    List(12) { 0 },
                    Modifier.width(300.dp),
                    daily = List(7) { HomeActivityDay(LocalDate(2026, 12, it + 1), it) },
                )
            }
        }
        onNodeWithContentDescription("Mostrar 7 días").assertIsDisplayed().performClick()
        onNodeWithContentDescription("Actividad (7 días)").assertIsDisplayed()
        onNodeWithContentDescription("2/12/2026 · 1 logro").assertIsDisplayed().performClick()
        onNodeWithText("1 logro · 2/12/2026").assertIsDisplayed()
    }

    @Test
    fun chartHasTwelveBars() = runComposeUiTest {
        setContent { LogrosTheme(dark = true) { ActivityChart(List(12) { it }, Modifier.size(300.dp, 100.dp)) } }
        repeat(12) { onNodeWithTag("activity-bar-$it").assertExists() }
        onNodeWithTag("activity-bar-12").assertDoesNotExist()
        onNodeWithContentDescription("Actividad (12 semanas)").assertExists()
        // Altura proporcional: la semana con 6 desbloqueos mide 6/11 de la de 11.
        val h6 = onNodeWithTag("activity-bar-6").fetchSemanticsNode().size.height.toFloat()
        val h11 = onNodeWithTag("activity-bar-11").fetchSemanticsNode().size.height.toFloat()
        assertTrue(abs(h6 / h11 - 6f / 11f) < 0.03f, "h6=$h6 h11=$h11")
    }

    @Test
    fun activityRowShowsPoints() = runComposeUiTest {
        val row = ActivityRowUi(
            id = "STEAM:43110:Superviviente:1", key = key, name = "Superviviente", iconUrl = null,
            gameAndPlatform = "Metro 2033 Redux · Xbox", pointsText = "+50 G", agoText = "hace 10 min",
        )
        var opened: ActivityRowUi? = null
        setContent {
            LogrosTheme(dark = true) { ActivityList(listOf(row), onOpen = { opened = it }, modifier = Modifier.width(520.dp)) }
        }
        onNodeWithText("+50 G").assertIsDisplayed()
        onNodeWithText("hace 10 min").assertIsDisplayed()
        onNodeWithText("Superviviente").assertIsDisplayed()
        onNodeWithText("Metro 2033 Redux · Xbox").assertIsDisplayed().performClick()
        assertEquals(row, opened)
    }

    @Test
    fun nextGoalEmptyText() = runComposeUiTest {
        setContent { LogrosTheme(dark = true) { NextGoalCard(null, onOpen = {}, modifier = Modifier.width(480.dp)) } }
        onNodeWithText("Sin objetivos pendientes").assertIsDisplayed().assertHasNoClickAction()
    }

    @Test
    fun nextGoalShowsTextAndOpens() = runComposeUiTest {
        var opened = 0
        val goal = NextGoalUi(key, title, null, "Te faltan 2 logros para completar $title", 0.96f)
        setContent { LogrosTheme(dark = true) { NextGoalCard(goal, onOpen = { opened++ }, modifier = Modifier.width(480.dp)) } }
        onNodeWithText("Te faltan 2 logros para completar $title").assertIsDisplayed().performClick()
        assertEquals(1, opened)
    }

    @Test
    fun portraitCardShowsTitleCaptionAndIsTwoByThree() = runComposeUiTest {
        var opened = 0
        val tile = RecentTileUi(key, title, null, Platform.STEAM, "Steam · 37%", 37.0)
        setContent {
            LogrosTheme(dark = true) {
                PortraitCard(tile, onClick = { opened++ }, modifier = Modifier.width(150.dp).testTag("card"))
            }
        }
        onNodeWithText("Steam · 37%").assertIsDisplayed()
        onNodeWithTag("card").assertHasClickAction().performClick()
        assertEquals(1, opened)
        val art = onNodeWithTag(PORTRAIT_ART_TAG, useUnmergedTree = true).fetchSemanticsNode().size
        assertTrue(abs(art.height.toFloat() / art.width - 1.5f) < 0.02f, "portada ${art.width}x${art.height}")
    }

    @Test
    fun platformSummaryShowsEachAccountInOrder() = runComposeUiTest {
        var opened: Platform? = null
        val items = listOf(
            PlatformSummaryUi(Platform.PSN, "JBossa100", null, "Nivel 393 · ◆ 113", 0.6f),
            PlatformSummaryUi(Platform.STEAM, "JBøss", null, "Nivel 18 · 40 al 100%", 0.4f),
        )
        setContent {
            LogrosTheme(dark = true) {
                PlatformSummary(items, onOpen = { opened = it }, modifier = Modifier.width(520.dp))
            }
        }
        onNodeWithText("JBossa100").assertIsDisplayed()
        onNodeWithText("Nivel 393 · ◆ 113").assertIsDisplayed()
        val psn = onNodeWithText("JBossa100").fetchSemanticsNode().boundsInRoot
        val steam = onNodeWithText("JBøss").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(psn.left < steam.left, "PSN va antes que Steam")
        onNodeWithText("JBøss").performClick()
        assertEquals(Platform.STEAM, opened)
    }
}
