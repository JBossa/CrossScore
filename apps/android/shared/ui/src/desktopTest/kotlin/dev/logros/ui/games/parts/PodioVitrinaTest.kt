package dev.logros.ui.games.parts

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.runComposeUiTest
import dev.logros.ui.games.PodioUi
import dev.logros.ui.theme.LogrosTheme
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class PodioVitrinaTest {
    @Test
    fun cadaEscalonDiceSuCantidadYQueCuenta() = runComposeUiTest {
        setContent { LogrosTheme(dark = true) { PodioVitrina(PodioUi(juegos = 1180, subsets = 55)) } }
        onNodeWithContentDescription("1.180 Al 100 %, juegos completos").assertExists()
        onNodeWithContentDescription("55 Subsets, DLC incluidos").assertExists()
    }
}
