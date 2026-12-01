package dev.logros.ui.design

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.ui.theme.LogrosTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class PlatformTagTest {
    @Test
    fun showsVectorBadgeAndDescriptionForEveryPlatform() = runComposeUiTest {
        setContent {
            LogrosTheme(dark = true) {
                PlatformTag(Platform.STEAM)
            }
        }
        onNodeWithTag(platformTagTestTag(Platform.STEAM)).assertExists()
        onNodeWithContentDescription("Steam").assertExists()
        // Todos los logotipos y trofeos vectoriales se construyen sin error y con nombres distintos.
        assertEquals(4, Platform.entries.map { platformLogoVector(it).name }.toSet().size)
        assertEquals(4, Tier.entries.map { trophyTierVector(it).name }.toSet().size)
    }

    @Test
    fun trophyTierBadgeExposesTierDescription() = runComposeUiTest {
        setContent { LogrosTheme(dark = true) { TrophyTierBadge(Tier.PLATINUM) } }
        onNodeWithContentDescription("Platino").assertExists()
    }
}
