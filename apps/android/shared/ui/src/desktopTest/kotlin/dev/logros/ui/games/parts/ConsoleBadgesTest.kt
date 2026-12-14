package dev.logros.ui.games.parts

import dev.logros.core.model.Platform
import kotlin.test.Test
import kotlin.test.assertEquals

class ConsoleBadgesTest {
    @Test fun catalogNamesGetShortLabelsAndIcons() {
        val badges = consoleBadges(Platform.STEAM, "PC (Microsoft Windows), Nintendo Switch, Nintendo Switch 2, Steam, iOS, Android")
        assertEquals(
            listOf(
                ConsoleBadge("PC", "pc"),
                ConsoleBadge("Nintendo Switch", "switch"),
                ConsoleBadge("Nintendo Switch 2", "switch2"),
                ConsoleBadge("Steam", "steam"),
                ConsoleBadge("Móvil", "mobile"),
            ),
            badges,
        )
    }

    /** Mac y Linux llevan el dibujo del PC, pero siguen siendo chips aparte. */
    @Test fun macAndLinuxShareThePcArtWithoutMerging() {
        val badges = consoleBadges(Platform.STEAM, "PC (Microsoft Windows), Mac, Linux")
        assertEquals(listOf("PC", "Mac", "Linux"), badges.map { it.label })
        assertEquals(listOf("pc", null, null), badges.map { it.icon })
        assertEquals(listOf("pc", "pc", "pc"), badges.map { it.art })
    }

    @Test fun unknownPlatformHasNoIconOrArt() {
        val badge = consoleBadges(Platform.STEAM, "Google Stadia").single()
        assertEquals(ConsoleBadge("Google Stadia", null, null), badge)
    }
}
