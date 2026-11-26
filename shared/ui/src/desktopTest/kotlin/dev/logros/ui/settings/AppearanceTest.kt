package dev.logros.ui.settings

import dev.logros.data.settings.InMemorySettingsStore
import dev.logros.ui.theme.AccentColor
import dev.logros.ui.theme.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class AppearanceTest {
    @Test
    fun defaultsWhenEmpty() = runBlocking {
        assertEquals(Appearance(ThemeMode.SYSTEM, AccentColor.MORADO), Appearance())
        assertEquals(Appearance(), AppearanceRepository(InMemorySettingsStore()).appearance.first())
    }

    @Test
    fun unknownStoredValuesFallBackToDefaults() = runBlocking {
        val store = InMemorySettingsStore()
        store.put("appearance.mode", "MAGENTA")
        store.put("appearance.accent", "")
        assertEquals(Appearance(), AppearanceRepository(store).appearance.first())
    }

    @Test
    fun setAccentPersists() = runBlocking {
        val store = InMemorySettingsStore()
        val repo = AppearanceRepository(store)
        repo.setAccent(AccentColor.AZUL)
        assertEquals("AZUL", store.observe("appearance.accent").first())
        assertEquals(AccentColor.AZUL, repo.appearance.first().accent)
    }
}
