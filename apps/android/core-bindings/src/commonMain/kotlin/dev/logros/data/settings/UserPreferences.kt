package dev.logros.data.settings

import dev.logros.core.model.Platform
import kotlinx.coroutines.flow.Flow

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

/** Preferencias de comportamiento del usuario; valores corruptos vuelven al valor por defecto. */
interface UserPreferencesRepository {
    val syncInterval: Flow<SyncInterval>
    val primaryPlatform: Flow<Platform?>
    val steamShowcaseGameIds: Flow<List<String>>
    val preferences: Flow<UserPreferences>

    suspend fun setSyncInterval(interval: SyncInterval)
    suspend fun setPrimaryPlatform(platform: Platform?)
    suspend fun setSteamShowcase(gameIds: List<String>)
    suspend fun clearSteamShowcase()
}
