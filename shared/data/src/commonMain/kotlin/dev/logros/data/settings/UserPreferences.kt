package dev.logros.data.settings

import dev.logros.core.model.Platform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

const val MAX_STEAM_SHOWCASE = 4

enum class SyncInterval(val minutes: Long?) {
    MINUTES_30(30),
    HOURS_1(60),
    HOURS_2(120),
    HOURS_6(360),
    HOURS_12(720),
    MANUAL(null),
}

data class UserPreferences(
    val syncInterval: SyncInterval = SyncInterval.HOURS_2,
    /** `null` = orden automático (PSN, Steam, RA, Xbox). */
    val primaryPlatform: Platform? = null,
    /** Lista ordenada de externalId de juegos de Steam (máx. 4); vacía = modo automático por rareza. */
    val steamShowcaseGameIds: List<String> = emptyList(),
)

/** Preferencias de comportamiento del usuario sobre [SettingsStore]; valores corruptos vuelven al valor por defecto. */
class UserPreferencesRepository(private val store: SettingsStore) {
    private val listSerializer = ListSerializer(String.serializer())

    val syncInterval: Flow<SyncInterval> = store.observe(KEY_SYNC_INTERVAL)
        .map { raw -> SyncInterval.entries.firstOrNull { it.name == raw } ?: SyncInterval.HOURS_2 }
        .distinctUntilChanged()

    val primaryPlatform: Flow<Platform?> = store.observe(KEY_PRIMARY_PLATFORM)
        .map { raw -> Platform.entries.firstOrNull { it.name == raw } }
        .distinctUntilChanged()

    val steamShowcaseGameIds: Flow<List<String>> = store.observe(KEY_STEAM_SHOWCASE)
        .map { raw -> decodeShowcase(raw) }
        .distinctUntilChanged()

    val preferences: Flow<UserPreferences> = combine(
        syncInterval,
        primaryPlatform,
        steamShowcaseGameIds,
    ) { interval, primary, showcase ->
        UserPreferences(
            syncInterval = interval,
            primaryPlatform = primary,
            steamShowcaseGameIds = showcase,
        )
    }.distinctUntilChanged()

    suspend fun setSyncInterval(interval: SyncInterval) {
        store.put(KEY_SYNC_INTERVAL, interval.name)
    }

    suspend fun setPrimaryPlatform(platform: Platform?) {
        store.put(KEY_PRIMARY_PLATFORM, platform?.name)
    }

    suspend fun setSteamShowcase(gameIds: List<String>) {
        val normalized = normalizeShowcase(gameIds)
        if (normalized.isEmpty()) {
            store.put(KEY_STEAM_SHOWCASE, null)
        } else {
            store.put(KEY_STEAM_SHOWCASE, Json.encodeToString(listSerializer, normalized))
        }
    }

    suspend fun clearSteamShowcase() {
        store.put(KEY_STEAM_SHOWCASE, null)
    }

    private fun decodeShowcase(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            normalizeShowcase(Json.decodeFromString(listSerializer, raw))
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun normalizeShowcase(gameIds: List<String>): List<String> =
        gameIds.map(String::trim).filter(String::isNotEmpty).distinct().take(MAX_STEAM_SHOWCASE)

    internal companion object {
        const val KEY_SYNC_INTERVAL = "sync.interval"
        const val KEY_PRIMARY_PLATFORM = "profile.primary_platform"
        const val KEY_STEAM_SHOWCASE = "profile.steam.showcase"
    }
}
