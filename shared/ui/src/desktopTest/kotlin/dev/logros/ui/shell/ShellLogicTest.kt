package dev.logros.ui.shell

import dev.logros.ui.input.Hint
import dev.logros.ui.input.HintAction
import dev.logros.ui.nav.Section
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class ShellLogicTest {
    private val all = Section.entries.toSet()

    @Test fun stepSectionSkipsDisabled() {
        assertEquals(Section.ACCOUNTS, stepSection(Section.GAMES, setOf(Section.HOME, Section.GAMES, Section.ACCOUNTS), 1))
        assertNull(stepSection(Section.HOME, all, -1))
        assertNull(stepSection(Section.ACCOUNTS, all, 1))
        assertEquals(Section.GAMES, stepSection(Section.ACCOUNTS, setOf(Section.HOME, Section.GAMES, Section.ACCOUNTS), -1))
        assertEquals(Section.PROFILES, stepSection(Section.GAMES, all, 1))
    }

    @Test fun sectionLabels() {
        assertEquals(listOf("Inicio", "Juegos", "Perfiles", "Cuentas"), Section.entries.map(::sectionLabel))
        assertEquals("dock-PROFILES", dockTag(Section.PROFILES))
    }

    @Test fun formatClockUses12h() {
        val zone = TimeZone.UTC
        assertEquals("12:05 a. m. · 25/11", formatClock(LocalDateTime(2026, 11, 25, 0, 5).toInstant(zone), zone))
        assertEquals("1:40 p. m. · 25/11", formatClock(LocalDateTime(2026, 11, 25, 13, 40).toInstant(zone), zone))
        assertEquals("12:38 p. m. · 25/11", formatClock(LocalDateTime(2026, 11, 25, 12, 38).toInstant(zone), zone))
    }

    @Test fun shellStatusPrefersTransient() {
        val now = Instant.fromEpochMilliseconds(100_000_000)
        assertEquals("Sincronizando…", shellStatus("Sincronizando…", now - 1.minutes, now))
        assertEquals("Sincronizado hace 5 min", shellStatus(null, now - 5.minutes, now))
        assertNull(shellStatus(null, null, now))
    }

    @Test fun splitHintsPutsBackAndDetailsLeft() {
        val confirm = Hint(HintAction.CONFIRM, "Abrir")
        val back = Hint(HintAction.BACK, "Atrás")
        val sync = Hint(HintAction.SYNC, "Sincronizar")
        val details = Hint(HintAction.DETAILS, "Detalles")
        val (left, right) = splitHints(listOf(confirm, back, sync, details))
        assertEquals(listOf(back, details), left)
        assertEquals(listOf(confirm, sync), right)
    }
}
