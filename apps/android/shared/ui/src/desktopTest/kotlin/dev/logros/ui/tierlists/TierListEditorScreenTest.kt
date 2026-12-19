package dev.logros.ui.tierlists

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.rust.testing.openTestCore
import dev.logros.data.repo.TierListSource
import dev.logros.data.repo.TierListSourceKind
import dev.logros.ui.games.GameListViewModel
import dev.logros.ui.theme.LogrosTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class TierListEditorScreenTest {
    @Test fun dragFromTrayAndOpenGameFromMoveSheet() = openTestCore().use { core ->
        val key = GameKey(Platform.STEAM, "1")
        val id = runBlocking {
            core.achievements.saveGameSummary(Game(key, "Prueba", null, null, null, null, 5), null, null)
            core.tierLists.create("Jugados", TierListSource(TierListSourceKind.PLAYED))
        }
        runDesktopComposeUiTest(840, 540) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val vm = TierListEditorViewModel(id, core.tierLists, scope)
                val library = GameListViewModel(core.achievements, core.art, scope)
                var opened: GameKey? = null
                setContent {
                    LogrosTheme { TierListEditorScreen(vm, library, {}, { opened = it }) }
                }
                waitUntil(timeoutMillis = 10_000) { onAllNodesWithContentDescription("Prueba").fetchSemanticsNodes().isNotEmpty() }
                val tile = onNodeWithContentDescription("Prueba")
                mainClock.autoAdvance = false
                tile.performTouchInput { down(center) }
                mainClock.advanceTimeBy(900)
                tile.performTouchInput { up() }
                mainClock.autoAdvance = true
                onNodeWithText("Abrir ficha").assertDoesNotExist()
                val target = onNodeWithText("S").fetchSemanticsNode().boundsInRoot.center
                val start = tile.fetchSemanticsNode().boundsInRoot.center
                mainClock.autoAdvance = false
                tile.performTouchInput { down(center) }
                mainClock.advanceTimeBy(900)
                tile.performTouchInput {
                    moveBy((target - start) / 2f)
                    moveBy((target - start) / 2f)
                    up()
                }
                mainClock.autoAdvance = true
                waitUntil(timeoutMillis = 10_000) { vm.state.value.tiers.first().games.isNotEmpty() }
                onNodeWithText("Sin clasificar (0)").assertIsDisplayed()
                tile.performClick()
                onNodeWithText("Sin clasificar").performScrollTo().performClick()
                waitUntil(timeoutMillis = 10_000) { vm.state.value.unranked.isNotEmpty() }
                tile.performClick()
                onNodeWithText("Abrir ficha").performScrollTo().performClick()
                runOnIdle { assertEquals(key, opened) }
            } finally {
                runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            }
        }
    }
}
