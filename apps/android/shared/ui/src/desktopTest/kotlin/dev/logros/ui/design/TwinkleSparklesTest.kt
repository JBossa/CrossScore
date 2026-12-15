package dev.logros.ui.design

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TwinkleSparklesTest {
    @Test
    fun twinkleBrightensAndFades() {
        assertEquals(0f, twinkleStrength(0f), 1e-6f)
        assertEquals(1f, twinkleStrength(0.5f), 1e-6f)
        assertEquals(0f, twinkleStrength(1f), 1e-6f)
        assertTrue(twinkleStrength(0.25f) in 0.6f..0.8f)
    }

    @Test
    fun zoneStaysInsideTheCardAndAboveTheFooter() {
        assertTrue(TwinkleZoneX.start > 0f && TwinkleZoneX.endInclusive < 1f)
        assertTrue(TwinkleZoneY.start > 0f && TwinkleZoneY.endInclusive <= 0.72f)
        assertTrue(TWINKLE_MIN_REST_MS < TWINKLE_MAX_REST_MS)
    }
}

class LensFlareTest {
    @Test
    fun flareFadesInHoldsAndFadesOut() {
        assertEquals(0f, flareOpacity(0f))
        assertEquals(1f, flareOpacity(0.25f), 1e-6f)
        assertEquals(0.9f, flareOpacity(0.65f), 1e-6f)
        assertEquals(0f, flareOpacity(1f))
        assertEquals(0.6f, flareScale(0f), 1e-6f)
        assertEquals(1f, flareScale(0.3f), 1e-6f)
        assertEquals(0.9f, flareScale(1f), 1e-6f)
    }

    @Test
    fun ghostsLieOnBothSidesOfTheDiagonal() {
        assertEquals(1f, FlareDirection.getDistance(), 1e-5f)
        assertTrue(FlareDirection.x > 0f && FlareDirection.y > 0f)
        assertTrue(FlareGhosts.any { it.first < 0f } && FlareGhosts.any { it.first > 0f })
        // Los grandes, hacia arriba a la izquierda; los pequeños, abajo a la derecha.
        assertTrue(FlareGhosts.filter { it.first < 0f }.minOf { it.second } > FlareGhosts.filter { it.first > 0f }.maxOf { it.second })
    }
}
