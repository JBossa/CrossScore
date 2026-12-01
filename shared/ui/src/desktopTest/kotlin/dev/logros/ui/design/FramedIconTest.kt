package dev.logros.ui.design

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import dev.logros.core.model.Platform
import dev.logros.ui.theme.LogrosTheme
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class FramedIconTest {
    @Test
    fun showsPlatformTabAndTitleDescription() = runComposeUiTest {
        setContent { LogrosTheme(dark = false) { FramedIcon(Platform.PSN, null, "Hollow Knight") } }
        onNodeWithContentDescription("PSN").assertExists()
        onNodeWithContentDescription("Hollow Knight").assertExists()
    }

    @Test
    fun withoutImageShowsInitial() = runComposeUiTest {
        setContent { LogrosTheme(dark = false) { FramedIcon(Platform.PSN, null, "Hollow Knight") } }
        onNodeWithText("H").assertExists()
    }

    @Test
    fun blankTitleDoesNotCrash() = runComposeUiTest {
        setContent { LogrosTheme(dark = false) { FramedIcon(Platform.XBOX, null, "") } }
        onNodeWithContentDescription("Xbox").assertExists()
    }
}
