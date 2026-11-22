package dev.logros.core.metrics

import dev.logros.core.model.RaAwardKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetricsTest {

    @Test
    fun juegoSinLogrosNoTienePorcentaje() {
        assertNull(Progress(0, 0).percent)
    }

    @Test
    fun meanCompletionIgnoraGanadosCeroYSinLogros() {
        assertEquals(75.0, meanCompletion(listOf(Progress(1, 2), Progress(5, 5), Progress(0, 10), Progress(0, 0))))
    }

    @Test
    fun meanCompletionSinJuegosValidosEsNull() {
        assertNull(meanCompletion(listOf(Progress(0, 10))))
    }

    @Test
    fun completadoConTodosLosLogros() {
        assertTrue(isCompleted(Progress(10, 10), false, null))
    }

    @Test
    fun completadoConPlatino() {
        assertTrue(isCompleted(Progress(3, 10), true, null))
    }

    @Test
    fun completadoConPremioMastered() {
        assertTrue(isCompleted(Progress(8, 10), false, RaAwardKind.MASTERED))
    }

    @Test
    fun completadoConPremioCompleted() {
        assertTrue(isCompleted(Progress(8, 10), false, RaAwardKind.COMPLETED))
    }

    @Test
    fun beatenNoCuentaComoCompletado() {
        assertFalse(isCompleted(Progress(8, 10), false, RaAwardKind.BEATEN_HARDCORE))
    }

    @Test
    fun rangos() {
        assertEquals(Rank.S, rank(100.0))
        assertEquals(Rank.A, rank(80.0))
        assertEquals(Rank.B, rank(79.9))
        assertEquals(Rank.B, rank(60.0))
        assertEquals(Rank.C, rank(40.0))
        assertEquals(Rank.D, rank(20.0))
        assertEquals(Rank.E, rank(0.1))
        assertEquals(Rank.F, rank(0.0))
    }

    @Test
    fun rarezas() {
        assertEquals(Rarity.ULTRA_RARE, rarity(4.99))
        assertEquals(Rarity.VERY_RARE, rarity(5.0))
        assertEquals(Rarity.RARE, rarity(10.0))
        assertEquals(Rarity.UNCOMMON, rarity(20.0))
        assertEquals(Rarity.COMMON, rarity(50.0))
    }
}
