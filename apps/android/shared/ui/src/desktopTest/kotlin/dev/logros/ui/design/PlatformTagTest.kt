package dev.logros.ui.design

import androidx.compose.foundation.layout.Row
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.ui.sync.platformLabel
import dev.logros.ui.theme.LogrosTheme
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class PlatformTagTest {
    @Test
    fun showsTheLogoAndDescriptionForEveryPlatform() = runComposeUiTest {
        setContent {
            LogrosTheme(dark = true) {
                Row { Platform.entries.forEach { PlatformTag(it) } }
            }
        }
        Platform.entries.forEach { platform ->
            onNodeWithTag(platformTagTestTag(platform)).assertExists()
            onNodeWithContentDescription(platformLabel(platform)).assertExists()
        }
    }

    @Test
    fun trophyTierBadgeExposesTierDescription() = runComposeUiTest {
        setContent { LogrosTheme(dark = true) { Row { Tier.entries.forEach { TrophyTierBadge(it) } } } }
        Tier.entries.forEach { onNodeWithContentDescription(trophyTierLabel(it)).assertExists() }
    }
}
