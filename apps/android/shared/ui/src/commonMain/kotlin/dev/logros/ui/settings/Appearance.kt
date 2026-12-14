package dev.logros.ui.settings

import dev.logros.data.settings.SettingsStore
import dev.logros.ui.theme.AccentColor
import dev.logros.ui.theme.DefaultAccent
import dev.logros.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

data class Appearance(
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val accent: AccentColor = DefaultAccent,
)

/** Apariencia elegida, guardada como el `name` de cada enum; un valor desconocido vuelve al predeterminado. */
class AppearanceRepository(private val store: SettingsStore) {
    val appearance: Flow<Appearance> = combine(
        store.observe(KEY_MODE),
        store.observe(KEY_ACCENT),
    ) { mode, accent ->
        Appearance(
            mode = ThemeMode.entries.firstOrNull { it.name == mode } ?: ThemeMode.SYSTEM,
            accent = AccentColor.entries.firstOrNull { it.name == accent } ?: DefaultAccent,
        )
    }.distinctUntilChanged()

    suspend fun setMode(m: ThemeMode) = store.put(KEY_MODE, m.name)
    suspend fun setAccent(a: AccentColor) = store.put(KEY_ACCENT, a.name)

    private companion object {
        const val KEY_MODE = "appearance.mode"
        const val KEY_ACCENT = "appearance.accent"
    }
}
