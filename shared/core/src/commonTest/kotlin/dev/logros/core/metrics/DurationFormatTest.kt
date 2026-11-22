package dev.logros.core.metrics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class DurationFormatTest {

    @Test
    fun semanasYDias() {
        assertEquals("3 semanas, 2 días", formatDurationEs(23.days))
    }

    @Test
    fun mesYSemanas() {
        assertEquals("1 mes, 3 semanas", formatDurationEs(51.days))
    }

    @Test
    fun unDia() {
        assertEquals("1 día", formatDurationEs(1.days))
    }

    @Test
    fun horas() {
        assertEquals("5 horas", formatDurationEs(5.hours))
    }

    @Test
    fun menosDeUnaHora() {
        assertEquals("menos de 1 hora", formatDurationEs(20.minutes))
    }
}
