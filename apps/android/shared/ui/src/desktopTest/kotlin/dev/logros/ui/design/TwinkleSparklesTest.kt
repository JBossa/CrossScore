package dev.logros.ui.design

import kotlin.random.Random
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
        val direction = flareDirection(40f)
        assertEquals(1f, direction.getDistance(), 1e-5f)
        assertTrue(direction.x > 0f && direction.y > 0f)
        assertTrue(FlareGhosts.any { it.first < 0f } && FlareGhosts.any { it.first > 0f })
        // Los grandes, hacia arriba a la izquierda; los pequeños, abajo a la derecha.
        assertTrue(FlareGhosts.filter { it.first < 0f }.minOf { it.second } > FlareGhosts.filter { it.first > 0f }.maxOf { it.second })
    }

    @Test
    fun eachFlareTiltsItsOwnWay() {
        val random = Random(7)
        val diagonals = List(200) { randomFlareDiagonal(random) }
        // Dentro del rango o de su reflejo, y de los dos lados.
        assertTrue(diagonals.all { it in FlareDiagonals || (180f - it) in FlareDiagonals })
        assertTrue(diagonals.any { it < 90f } && diagonals.any { it > 90f })
        // Reflejada, la diagonal baja hacia la izquierda.
        val mirrored = flareDirection(180f - 40f)
        assertTrue(mirrored.x < 0f && mirrored.y > 0f)
        assertTrue(FlareSizes.start < 1f && FlareSizes.endInclusive > 1f)
        assertTrue(FlareDurationsMs.first < FlareDurationsMs.last)
    }
}
