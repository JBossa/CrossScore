package dev.logros.ui.shell

import dev.logros.core.model.Account
import dev.logros.core.model.Platform
import dev.logros.ui.nav.Section
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class ShellLogicTest {
    private val all = Section.entries.toSet()

    @Test fun stepSectionSkipsDisabled() {
        assertEquals(Section.SETTINGS, stepSection(Section.GAMES, setOf(Section.HOME, Section.GAMES, Section.SETTINGS), 1))
        assertNull(stepSection(Section.HOME, all, -1))
        assertNull(stepSection(Section.SETTINGS, all, 1))
        assertEquals(Section.GAMES, stepSection(Section.SETTINGS, setOf(Section.HOME, Section.GAMES, Section.SETTINGS), -1))
        assertEquals(Section.HALL_OF_FAME, stepSection(Section.GAMES, all, 1))
        assertEquals(Section.BACKLOG, stepSection(Section.HALL_OF_FAME, all, 1))
        assertEquals(Section.TIER_LISTS, stepSection(Section.BACKLOG, all, 1))
        assertEquals(Section.STATS, stepSection(Section.TIER_LISTS, all, 1))
        assertEquals(Section.PROFILES, stepSection(Section.STATS, all, 1))
    }

    @Test fun sectionLabelsAndTags() {
        assertEquals(
            listOf("Inicio", "Juegos", "Vitrina", "Backlog", "Tier lists", "Estadísticas", "Perfiles", "Ajustes"),
            Section.entries.map(::sectionLabel),
        )
        assertEquals("sidebar-PROFILES", sidebarTag(Section.PROFILES))
        assertEquals("sidebar-profile-STEAM", sidebarProfileTag(Platform.STEAM))
    }

    @Test fun shellStatusPrefersTransient() {
        val now = Instant.fromEpochMilliseconds(100_000_000)
        assertEquals("Sincronizando…", shellStatus("Sincronizando…", now - 1.minutes, now))
        assertEquals("Sincronizado hace 5 min", shellStatus(null, now - 5.minutes, now))
        assertNull(shellStatus(null, null, now))
    }

    @Test fun syncDotFollowsSyncingErrorsAndLastSync() {
        val at = Instant.fromEpochMilliseconds(100_000_000)
        assertEquals(SyncDot.SYNCING, syncDotOf(syncing = true, hasErrors = true, lastSync = at))
        assertEquals(SyncDot.ERROR, syncDotOf(syncing = false, hasErrors = true, lastSync = at))
        assertEquals(SyncDot.OK, syncDotOf(syncing = false, hasErrors = false, lastSync = at))
        assertEquals(SyncDot.NEVER, syncDotOf(syncing = false, hasErrors = false, lastSync = null))
    }

    @Test fun sidebarProfilesInPlatformOrder() {
        fun account(p: Platform) = Account(p, "id-${p.name}", "user-${p.name}", "https://a/${p.name}", emptyMap())
        val accounts = listOf(Platform.XBOX, Platform.RETROACHIEVEMENTS, Platform.STEAM, Platform.PSN).map(::account)
        assertEquals(
            listOf(Platform.PSN, Platform.STEAM, Platform.RETROACHIEVEMENTS, Platform.XBOX).map {
                SidebarProfile(it, "user-${it.name}", "https://a/${it.name}")
            },
            sidebarProfiles(accounts),
        )
        assertEquals(emptyList(), sidebarProfiles(emptyList()))
    }
}
