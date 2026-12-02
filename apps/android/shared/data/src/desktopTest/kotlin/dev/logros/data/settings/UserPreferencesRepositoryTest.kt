package dev.logros.data.settings

import dev.logros.core.model.Platform
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UserPreferencesRepositoryTest {

    @Test
    fun defaultsWhenStoreIsEmpty() = runTest {
        val repo = UserPreferencesRepository(InMemorySettingsStore())
        assertEquals(SyncInterval.HOURS_2, repo.syncInterval.first())
        assertNull(repo.primaryPlatform.first())
        assertEquals(emptyList(), repo.steamShowcaseGameIds.first())
        assertEquals(UserPreferences(), repo.preferences.first())
    }

    @Test
    fun persistsAndReadsEachPreference() = runTest {
        val store = InMemorySettingsStore()
        val repo = UserPreferencesRepository(store)

        repo.setSyncInterval(SyncInterval.MINUTES_30)
        repo.setPrimaryPlatform(Platform.XBOX)
        repo.setSteamShowcase(listOf("620", "400"))

        assertEquals(SyncInterval.MINUTES_30, repo.syncInterval.first())
        assertEquals(Platform.XBOX, repo.primaryPlatform.first())
        assertEquals(listOf("620", "400"), repo.steamShowcaseGameIds.first())
        assertEquals(
            UserPreferences(
                syncInterval = SyncInterval.MINUTES_30,
                primaryPlatform = Platform.XBOX,
                steamShowcaseGameIds = listOf("620", "400"),
            ),
            repo.preferences.first(),
        )

        repo.setSyncInterval(SyncInterval.MANUAL)
        assertEquals(SyncInterval.MANUAL, repo.syncInterval.first())
        assertNull(repo.syncInterval.first().minutes)

        repo.setPrimaryPlatform(null)
        assertNull(repo.primaryPlatform.first())
        assertNull(store.observe(UserPreferencesRepository.KEY_PRIMARY_PLATFORM).first())

        repo.clearSteamShowcase()
        assertEquals(emptyList(), repo.steamShowcaseGameIds.first())
        assertNull(store.observe(UserPreferencesRepository.KEY_STEAM_SHOWCASE).first())
    }

    @Test
    fun setSteamShowcaseNormalizesDeduplicatesAndCapsToFour() = runTest {
        val store = InMemorySettingsStore()
        val repo = UserPreferencesRepository(store)

        repo.setSteamShowcase(listOf(" 10 ", "", "   ", "20", "10", "30", "40", "50"))
        assertEquals(listOf("10", "20", "30", "40"), repo.steamShowcaseGameIds.first())

        repo.setSteamShowcase(listOf("", "   "))
        assertEquals(emptyList(), repo.steamShowcaseGameIds.first())
        assertNull(store.observe(UserPreferencesRepository.KEY_STEAM_SHOWCASE).first())
    }

    @Test
    fun toleratesCorruptValuesInSettingsStore() = runTest {
        val store = InMemorySettingsStore()
        store.put(UserPreferencesRepository.KEY_SYNC_INTERVAL, "EVERY_SECOND")
        store.put(UserPreferencesRepository.KEY_PRIMARY_PLATFORM, "NINTENDO")
        store.put(UserPreferencesRepository.KEY_STEAM_SHOWCASE, "{not-a-json-array")

        val repo = UserPreferencesRepository(store)
        assertEquals(SyncInterval.HOURS_2, repo.syncInterval.first())
        assertNull(repo.primaryPlatform.first())
        assertEquals(emptyList(), repo.steamShowcaseGameIds.first())
        assertEquals(UserPreferences(), repo.preferences.first())

        // JSON válido pero de tipo incorrecto
        store.put(UserPreferencesRepository.KEY_STEAM_SHOWCASE, """{"a":1}""")
        assertEquals(emptyList(), repo.steamShowcaseGameIds.first())

        // JSON con duplicados, espacios y más de 4 elementos
        store.put(UserPreferencesRepository.KEY_STEAM_SHOWCASE, """[" 1 ","","1","2","3","4","5"]""")
        assertEquals(listOf("1", "2", "3", "4"), repo.steamShowcaseGameIds.first())
    }
}
