package dev.logros.connectors.steamgriddb

import kotlin.test.Test
import kotlin.test.assertEquals

class TitleCleanerTest {
    @Test
    fun cleans() {
        val cases = mapOf(
            "~Hack~ Super Mario World [Subset - Bonus]" to "Super Mario World",
            "Marvel's Spider-Man 2™" to "Marvel's Spider-Man 2",
            "Like a Dragon: Pirate Yakuza in Hawaii - PS5" to "Like a Dragon: Pirate Yakuza in Hawaii",
            "DEAD OR ALIVE 5 PLUS (PS4)" to "DEAD OR ALIVE 5 PLUS",
            "  Metro   2033  " to "Metro 2033",
            "Some Game PS5" to "Some Game",
            "™" to "",
            "Fate/Stay Night" to "Fate Stay Night",
            "Doom / Doom II" to "Doom Doom II",
            "Half-Life 2 (PC)" to "Half-Life 2",
            "Some Game™ (PC)" to "Some Game",
        )
        cases.forEach { (input, expected) -> assertEquals(expected, cleanTitleForSearch(input), input) }
    }
}
