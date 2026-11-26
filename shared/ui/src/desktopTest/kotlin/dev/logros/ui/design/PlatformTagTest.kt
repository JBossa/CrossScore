package dev.logros.ui.design

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import dev.logros.core.model.Platform
import dev.logros.ui.theme.LogrosTheme
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class PlatformTagTest {
    @Test
    fun showsBadgeAndDescription() = runComposeUiTest {
        setContent { LogrosTheme(dark = true) { PlatformTag(Platform.STEAM) } }
        onNodeWithText("ST").assertExists()
        onNodeWithContentDescription("Steam").assertExists()
    }
}
