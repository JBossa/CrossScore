package dev.logros.ui.games.parts

import androidx.compose.foundation.layout.Row
import androidx.compose.ui.platform.testTag

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.logros.core.metrics.Progress
import dev.logros.core.metrics.Rank
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.ui.games.AchievementRowUi
import dev.logros.ui.games.DetailHeader
import dev.logros.ui.games.DetailTab
import dev.logros.ui.games.achievementRowTag
import dev.logros.ui.games.rarityLabel
import dev.logros.ui.theme.AccentColor
import dev.logros.ui.theme.LogrosTheme
import dev.logros.ui.theme.paletteFor
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DetailPartsTest {
    private val game = GameKey(Platform.PSN, "1")
    private val gold = AchievementRowUi(
        key = AchievementKey(game, "oro"), name = "El último guardián", description = "Llega a la cima.",
        iconUrl = null, tier = Tier.GOLD, pointsText = null, earned = true, hardcore = false,
        timeText = "17/8/2026 · 12:38 p. m.", rarityText = rarityLabel(2.0), masked = false, rarityPercent = 2.0,
    )
    private val header = DetailHeader(
        title = "Shadow of the Colossus", platform = Platform.PSN, subtitle = "PS4 · Wander",
        coverUrl = null, heroUrl = null, logoUrl = null, percent = 100.0, base = Progress(16, 16),
        totalText = "16", earnedByTier = mapOf(Tier.GOLD to 4), pointsText = null,
        completionText = "Platino en 3 días", datesText = null, rank = Rank.S,
    )

    @Test
    fun heroShowsLogoOrTitleAndPills() = runComposeUiTest {
        setContent { LogrosTheme(dark = false) { DetailHero(header, Modifier.size(750.dp, 156.dp)) } }
        listOf(header.title, "100%", "S", "Platino en 3 días").forEach {
            onNodeWithText(it).assertIsDisplayed()
        }
        onNodeWithContentDescription("Oro: 4").assertIsDisplayed()
    }

    @Test
    fun cabeceraMuestraCompletadoPlatinoYTiempoDeJuego() = runComposeUiTest {
        val juegoCompleto = header.copy(
            completionText = "Completado en 2 semanas, 6 días",
            secondaryCompletionText = "Platino en 1 semana, 3 días",
            playtimeText = "42,3 h",
        )
        setContent { LogrosTheme { DetailHero(juegoCompleto, Modifier.size(750.dp, 156.dp)) } }

        onNodeWithText("Completado en 2 semanas, 6 días").assertIsDisplayed()
        onNodeWithText("Platino en 1 semana, 3 días").assertIsDisplayed()
        onNodeWithText("42,3 h de juego").assertIsDisplayed()
    }

    @Test
    fun tabsShowProgressSelectionAndActivate() = runComposeUiTest {
        var chosen = -1
        val tabs = listOf(DetailTab("base", "Juego base", Progress(3, 5)), DetailTab("dlc", "Epílogo", Progress(0, 2)))
        setContent { LogrosTheme(dark = true) { DetailTabs(tabs, 0, { chosen = it }) } }
        onNodeWithText("Juego base 3/5").assertIsDisplayed().assertIsSelected()
        onNodeWithText("Epílogo 0/2").performClick()
        assertEquals(1, chosen)
    }

    private fun Color.near(other: Color) =
        abs(red - other.red) < 0.04f && abs(green - other.green) < 0.04f && abs(blue - other.blue) < 0.04f

    @Test
    fun earnedBordersFollowTier() = runComposeUiTest {
        fun other(platform: Platform, id: String) = gold.copy(key = AchievementKey(GameKey(platform, "1"), id), tier = null)
        val steam = other(Platform.STEAM, "steam")
        val xbox = other(Platform.XBOX, "xbox")
        val hardcore = other(Platform.RETROACHIEVEMENTS, "hc").copy(hardcore = true)
        val softcore = other(Platform.RETROACHIEVEMENTS, "sc")
        val locked = gold.copy(key = AchievementKey(game, "bloqueado"), earned = false)
        val rows = listOf(gold, steam, xbox, hardcore, softcore, locked)
        val p = paletteFor(dark = true, accent = AccentColor.MORADO)
        setContent {
            LogrosTheme(dark = true) {
                Row {
                    rows.forEach { AchievementBadge(it, 48.dp, Modifier.testTag(achievementRowTag(it.key))) }
                }
            }
        }
        fun rim(row: AchievementRowUi): Color {
            val pixels = onNodeWithTag(achievementRowTag(row.key)).captureToImage().toPixelMap()
            return pixels[with(density) { 1.dp.roundToPx() }, pixels.height / 2]
        }
        for ((row, color) in listOf(gold to p.gold, steam to p.earnedRim, xbox to p.earnedRim, hardcore to p.gold, softcore to p.silver)) {
            assertTrue(rim(row).near(color), "Borde de ${row.key}: ${rim(row)}")
        }
        assertTrue(rim(locked).near(p.track))
    }

    @Test
    fun cellAcceptsExternalFocusAndKeyboardActivation() = runComposeUiTest {
        val requester = FocusRequester()
        var focused = false
        var activated: AchievementRowUi? = null
        setContent {
            LogrosTheme(dark = true) {
                AchievementGrid(listOf(gold), null, rememberLazyGridState(), { _, _ ->
                    Modifier.focusRequester(requester).onFocusChanged { focused = it.isFocused }
                }, { activated = it }, Modifier.size(160.dp, 120.dp))
            }
        }
        runOnIdle { requester.requestFocus() }
        onNodeWithTag(achievementRowTag(gold.key)).assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        assertTrue(focused)
        assertEquals(gold, activated)
    }

    @Test
    fun maskedAchievementHidesNameInPanel() = runComposeUiTest {
        var revealed = false
        setContent {
            LogrosTheme(dark = true) {
                AchievementPanel(gold.copy(masked = true, earned = false, hidden = true), Modifier.size(300.dp, 310.dp), onReveal = { revealed = true })
            }
        }
        onNodeWithText("Logro oculto").assertIsDisplayed()
        onNodeWithText(gold.name).assertDoesNotExist()
        onNodeWithText(gold.description).assertDoesNotExist()
        onNodeWithTag(DETAIL_REVEAL_BUTTON_TAG).performClick()
        assertTrue(revealed)
    }

    @Test
    fun revealedHiddenUnearnedAchievementOffersHideButton() = runComposeUiTest {
        var toggled = false
        setContent {
            LogrosTheme(dark = true) {
                AchievementPanel(
                    gold.copy(masked = false, earned = false, hidden = true, timeText = null),
                    Modifier.size(300.dp, 310.dp),
                    onReveal = { toggled = true },
                )
            }
        }
        onNodeWithText(gold.name).assertIsDisplayed()
        onNodeWithTag(DETAIL_HIDE_BUTTON_TAG).assertIsDisplayed().performClick()
        assertTrue(toggled)
    }

    @Test
    fun panelShowsDateAndRarity() = runComposeUiTest {
        setContent { LogrosTheme(dark = false) { AchievementPanel(gold, Modifier.size(300.dp, 275.dp)) } }
        listOf(gold.name, gold.description, "Oro", "17/8/2026 · 12:38 p. m.", "2,0% · Ultra raro").forEach {
            onNodeWithText(it).assertIsDisplayed()
        }
    }

    @Test
    fun compactPanelKeepsDateDescriptionAndRarityInside68dp() = runComposeUiTest {
        setContent {
            LogrosTheme(dark = true) {
                AchievementPanel(gold, Modifier.size(520.dp, 68.dp), compact = true)
            }
        }
        val panel = onNodeWithTag("detail-panel").getUnclippedBoundsInRoot()
        for (value in listOf(gold.name, gold.description, "Oro", gold.timeText!!, "2,0% · Ultra raro")) {
            val bounds = onNodeWithText(value).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue(bounds.top >= panel.top && bounds.bottom <= panel.bottom, "$value: $bounds / $panel")
        }
    }
}
