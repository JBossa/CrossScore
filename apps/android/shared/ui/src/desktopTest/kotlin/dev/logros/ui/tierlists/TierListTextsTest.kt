package dev.logros.ui.tierlists

import dev.logros.core.model.Platform
import dev.logros.data.repo.TierListSource
import dev.logros.data.repo.TierListSourceKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TierListTextsTest {
    @Test fun emptyStates() {
        assertEquals("La tier list ya no existe.", TierListTexts.missing)
        assertEquals("No hay juegos para añadir.", TierListTexts.addGameEmpty("  "))
        assertEquals("Ningún juego coincide con tu búsqueda.", TierListTexts.addGameEmpty("Portal"))
    }

    @Test fun sourceLabelOmitsPlatformWhenAll() {
        assertEquals("Jugados", TierListTexts.sourceLabel(TierListSource(TierListSourceKind.PLAYED)))
    }

    @Test fun sourceLabelJoinsPlatform() {
        val source = TierListSource(TierListSourceKind.PLATINUM, Platform.PSN)
        assertEquals("Platinos · PlayStation", TierListTexts.sourceLabel(source))
    }

    @Test fun countLabelZeroTotal() {
        assertEquals("Sin juegos todavía", TierListTexts.countLabel(0, 0))
        assertEquals("2 de 5 clasificados", TierListTexts.countLabel(2, 5))
    }

    @Test fun skippedMessageSingularAndPlural() {
        assertEquals("1 juego no está en este dispositivo y se omitió.", TierListTexts.skippedMessage(1))
        assertEquals("2 juegos no están en este dispositivo y se omitieron.", TierListTexts.skippedMessage(2))
    }

    @Test fun usesDarkTextForDefaultPalette() {
        for (color in listOf("#FF7F7F", "#FFBF7F", "#FFDF7F", "#BFFF7F", "#7FBFFF")) {
            assertTrue(TierListTexts.usesDarkText(color), color)
        }
        assertFalse(TierListTexts.usesDarkText("#1E1B2E"))
    }
}
