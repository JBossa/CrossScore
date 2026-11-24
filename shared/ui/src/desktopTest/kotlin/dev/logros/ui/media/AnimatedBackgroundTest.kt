package dev.logros.ui.media

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class AnimatedBackgroundTest {
    @Test fun sinVideoNiImagenMuestraElDegradado() = runComposeUiTest {
        setContent { AnimatedBackground(videoUrl = null, imageUrl = null, cache = null) }
        onNodeWithTag("background-gradient").assertExists()
    }
}
