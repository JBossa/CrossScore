package dev.logros.ui.games.catalog

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.logros.core.metrics.Progress
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.rust.testing.openTestCore
import dev.logros.data.secrets.InMemorySecretStore
import dev.logros.data.settings.InMemorySettingsStore
import dev.logros.ui.games.GameDetailScreen
import dev.logros.ui.games.GameDetailViewModel
import dev.logros.ui.games.parts.DETAIL_GUIDES_BUTTON_TAG
import dev.logros.ui.games.parts.GUIDES_SHEET_TAG
import dev.logros.ui.games.parts.PSNP_LINK_SHEET_TAG
import dev.logros.ui.theme.LogrosTheme
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodedPath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class GameGuidesTest {
    @Test
    fun titleCleaningAndMatchingHandleEditionsTrademarksAndRejectFalsePositives() {
        assertEquals("Mafia: The Old Country", GameGuideRules.cleanTitleForSearch("Mafia: The Old Country™"))
        assertEquals("Persona 5 Royal", GameGuideRules.cleanTitleForSearch("Persona®5 Royal (PS5)"))
        assertEquals("ELDEN RING", GameGuideRules.cleanTitleForSearch("ELDEN RING PS4 & PS5"))
        assertEquals("Final Fantasy VII", GameGuideRules.cleanTitleForSearch("Final Fantasy VII [Subset - Bonus]"))

        assertTrue(GameGuideRules.isNonCommercialRetroTitle(Platform.RETROACHIEVEMENTS, "~Hack~ Super Mario 64 Star Road"))
        assertFalse(GameGuideRules.isNonCommercialRetroTitle(Platform.RETROACHIEVEMENTS, "Final Fantasy VII [Subset - Bonus]"))

        assertEquals(100, GameGuideRules.titleMatchScore("Mafia: The Old Country", "Mafia: The Old Country"))
        assertEquals(100, GameGuideRules.titleMatchScore("Elden Ring", "ELDEN RING PS4 & PS5"))
        assertEquals(100, GameGuideRules.titleMatchScore("God of War 3", "God of War® III"))
        assertEquals(100, GameGuideRules.titleMatchScore("God of War Ragnarök", "God of War Ragnarok"))
        assertEquals(90, GameGuideRules.titleMatchScore("Sekiro: Shadows Die Twice", "Sekiro™: Shadows Die Twice - GOTY Edition"))
        assertEquals(90, GameGuideRules.titleMatchScore("Hollow Knight", "Hollow Knight Voidheart Edition"))
        assertEquals(90, GameGuideRules.titleMatchScore("Persona 5 Royal", "Persona®5 Royal Ultimate Edition"))
        assertEquals(90, GameGuideRules.titleMatchScore("The Witcher 3: Wild Hunt", "The Witcher 3: Wild Hunt — Remastered"))
        assertEquals(85, GameGuideRules.titleMatchScore("Sekiro™: Shadows Die Twice - Edición Juego del Año", "Sekiro: Shadows Die Twice"))

        assertEquals(0, GameGuideRules.titleMatchScore("Hollow Knight", "Hollow Knight: Silksong"))
        assertEquals(0, GameGuideRules.titleMatchScore("Metal Gear Solid 4", "METAL GEAR SOLID V: GROUND ZEROES"))
        assertEquals(0, GameGuideRules.titleMatchScore("Mafia: The Old Country", "Mafia: The Old Country - Man of Honor"))
        assertEquals(0, GameGuideRules.titleMatchScore("The Legend of Zelda: Ocarina of Time", "The Legend of Heroes: Trails of Cold Steel"))
        assertEquals(0, GameGuideRules.titleMatchScore("Bloodborne", "Bloodborne Official Digital Guide"))
        assertEquals(0, GameGuideRules.titleMatchScore("Bloodborne", "Bloodborne™ Original Soundtrack"))

        assertEquals("https://www.powerpyx.com/?s=Hell+Is+Us", GameGuideRules.powerPyxSearchUrl("Hell Is Us"))
        assertEquals("https://www.powerpyx.com/?s=Mafia+The+Old+Country", GameGuideRules.powerPyxSearchUrl("Mafia: The Old Country™"))
        assertEquals("https://www.powerpyx.com/?s=Persona+5+Royal", GameGuideRules.powerPyxSearchUrl("Persona®5 Royal (PS5)"))
        assertEquals("https://www.powerpyx.com/?s=God+of+War+Ragnar%C3%B6k", GameGuideRules.powerPyxSearchUrl("God of War Ragnarök"))
        assertEquals("https://www.powerpyx.com/?s=A+%26+B", GameGuideRules.powerPyxSearchUrl("A & B"))

        assertTrue(GameGuideRules.isXboxAchievementPlatform("Xbox 360"))
        assertTrue(GameGuideRules.isXboxAchievementPlatform("Xbox One"))
        assertTrue(GameGuideRules.isXboxAchievementPlatform("Xbox Series X|S"))
        assertTrue(GameGuideRules.isXboxAchievementPlatform("X360"))
        assertFalse(GameGuideRules.isXboxAchievementPlatform("Xbox"))
        assertFalse(GameGuideRules.isXboxAchievementPlatform("PlayStation 2"))
        assertFalse(GameGuideRules.isXboxAchievementPlatform("Nintendo Switch"))
    }

    @Test
    fun psnProfilesUrlNormalizationValidatesHostSchemeAndPath() {
        assertEquals(
            "https://psnprofiles.com/guides/35693-mafia-the-old-country",
            GameGuideRules.tryNormalizePsnProfilesUrl("https://psnprofiles.com/guides/35693-mafia-the-old-country"),
        )
        assertEquals(
            "https://psnprofiles.com/guide/7962-red-dead-redemption-2-trophy-guide",
            GameGuideRules.tryNormalizePsnProfilesUrl("  www.psnprofiles.com/guide/7962-red-dead-redemption-2-trophy-guide "),
        )
        assertEquals(
            "https://psnprofiles.com/guides/35693-mafia-the-old-country",
            GameGuideRules.tryNormalizePsnProfilesUrl("psnprofiles.com/guides/35693-mafia-the-old-country"),
        )

        assertNull(GameGuideRules.tryNormalizePsnProfilesUrl(""))
        assertNull(GameGuideRules.tryNormalizePsnProfilesUrl("https://psnprofiles.com/"))
        assertNull(GameGuideRules.tryNormalizePsnProfilesUrl("http://psnprofiles.com/guides/123-game"))
        assertNull(GameGuideRules.tryNormalizePsnProfilesUrl("https://evil.example/guides/123-game"))
        assertNull(GameGuideRules.tryNormalizePsnProfilesUrl("https://user:pass@psnprofiles.com/guides/123-game"))
        assertNull(GameGuideRules.tryNormalizePsnProfilesUrl("https://psnprofiles.com/guides/123 game"))
    }

    @Test
    fun resolvesSteamAndPsnCrossPlatformWithoutFetchingSteamCommunityAndCachesWithTtl() = runBlocking {
        var requests = 0
        var now = Instant.parse("2026-12-09T12:00:00Z")
        val clock = object : Clock {
            override fun now(): Instant = now
        }
        HttpClient(MockEngine { request ->
            requests++
            when (request.url.host) {
                "store.steampowered.com" -> respond(
                    """{"total":2,"items":[{"type":"app","id":1941540,"name":"Mafia: The Old Country"},{"type":"app","id":4492700,"name":"Mafia: The Old Country - Man of Honor"}]}""",
                )
                "store.playstation.com" -> respond(
                    """{"links":[{"name":"Mafia: The Old Country","game_contentType":"Full Game","playable_platform":["PS5"]}]}""",
                )
                else -> error("Unexpected host: ${request.url}")
            }
        }).use { http ->
            val catalog = GameGuidesCatalog(http, InMemorySettingsStore(), clock = clock)
            val key = GameKey(Platform.XBOX, "mafia-xbox")
            val guides = catalog.getGuides(key, "Mafia: The Old Country", null, null)

            val steam = assertNotNull(guides.steam)
            assertEquals(1941540u, steam.appId)
            assertEquals(
                "https://steamcommunity.com/app/1941540/guides/?searchText=&browsefilter=toprated&browsesort=creationorder&requiredtags%5B%5D=-1",
                steam.url,
            )
            assertEquals("Guías de la comunidad", steam.subtitle)

            val psn = assertNotNull(guides.psnProfiles)
            assertFalse(psn.isCustomDirectUrl)
            assertEquals("https://psnprofiles.com/search/guides?q=Mafia%3A%20The%20Old%20Country", psn.url)
            assertEquals("Buscar guías por nombre", psn.subtitle)
            val powerPyx = assertNotNull(guides.powerPyx)
            assertEquals("https://www.powerpyx.com/?s=Mafia+The+Old+Country", powerPyx.url)
            assertEquals("Buscar guías y coleccionables", powerPyx.subtitle)
            assertEquals(2, requests)

            // Cache hit avoids network requests.
            assertEquals(guides, catalog.getGuides(key, "Mafia: The Old Country", null, null))
            assertEquals(2, requests)

            // Custom direct PSNProfiles link overrides search without network.
            val direct = "https://psnprofiles.com/guides/35693-mafia-the-old-country"
            val overridden = catalog.getGuides(key, "Mafia: The Old Country", null, direct)
            val customPsn = assertNotNull(overridden.psnProfiles)
            assertTrue(customPsn.isCustomDirectUrl)
            assertEquals(direct, customPsn.url)
            assertEquals(powerPyx, overridden.powerPyx)
            assertEquals(2, requests)

            // Expired cache refreshes cleanly.
            now += 8.days
            catalog.getGuides(key, "Mafia: The Old Country", null, null)
            assertEquals(4, requests)
        }
    }

    @Test
    fun nativeSteamAndPsnGamesSkipRedundantStoreAndCommunityRequests() = runBlocking {
        val requestedHosts = mutableListOf<String>()
        HttpClient(MockEngine { request ->
            requestedHosts += request.url.host
            when (request.url.host) {
                "store.steampowered.com" -> respond("""{"total":1,"items":[{"type":"app","id":3144450,"name":"Laundry Simulator 2026"}]}""")
                "store.playstation.com" -> respond("""{"links":[]}""")
                else -> error("Unexpected host: ${request.url}")
            }
        }).use { http ->
            val catalog = GameGuidesCatalog(http, InMemorySettingsStore())

            val psnGuides = catalog.getGuides(GameKey(Platform.PSN, "NPWR50000_00"), "Laundry Simulator 2026", null, null)
            assertNotNull(psnGuides.psnProfiles)
            assertEquals(3144450u, psnGuides.steam?.appId)
            assertEquals("https://www.powerpyx.com/?s=Laundry+Simulator+2026", psnGuides.powerPyx?.url)
            assertEquals(listOf("store.steampowered.com"), requestedHosts)

            requestedHosts.clear()
            val steamGuides = catalog.getGuides(GameKey(Platform.STEAM, "620"), "Portal 2", null, null)
            assertEquals(620u, steamGuides.steam?.appId)
            assertNull(steamGuides.psnProfiles)
            assertEquals("https://www.powerpyx.com/?s=Portal+2", steamGuides.powerPyx?.url)
            assertEquals(listOf("store.playstation.com"), requestedHosts)
        }
    }

    @Test
    fun exclusiveAndHackTitlesReturnEmptyGuides() = runBlocking {
        var requests = 0
        HttpClient(MockEngine { request ->
            requests++
            when (request.url.host) {
                "store.steampowered.com" -> respond("""{"total":0,"items":[]}""")
                "store.playstation.com" -> respond("""{"links":[{"name":"The Legend of Heroes: Trails of Cold Steel","game_contentType":"Full Game","playable_platform":["PS4™"]}]}""")
                else -> error("Unexpected host: ${request.url}")
            }
        }).use { http ->
            val catalog = GameGuidesCatalog(http, InMemorySettingsStore())
            val zelda = catalog.getGuides(GameKey(Platform.RETROACHIEVEMENTS, "10001"), "The Legend of Zelda: Ocarina of Time", null, null)
            assertFalse(zelda.hasAny)
            assertNull(zelda.powerPyx)

            val beforeHack = requests
            val hack = catalog.getGuides(GameKey(Platform.RETROACHIEVEMENTS, "10002"), "~Hack~ Super Mario 64 Star Road", null, null)
            assertFalse(hack.hasAny)
            assertNull(hack.powerPyx)
            assertEquals(beforeHack, requests)
        }
    }

    @Test
    fun igdbGuideHintsSupplySteamIdAndPlayStationPresenceWithZeroStoreCalls() = runBlocking {
        HttpClient(MockEngine { request ->
            when {
                request.url.host == "id.twitch.tv" -> respond("""{"access_token":"tok","expires_in":3600}""")
                request.url.host == "api.igdb.com" && request.url.encodedPath.endsWith("games") -> respond(
                    """[{"id":777,"platforms":[{"name":"PlayStation 3","abbreviation":"PS3"}],"external_games":[{"external_game_source":1,"uid":"211420"}]}]""",
                )
                else -> error("No store/community request expected, got: ${request.url}")
            }
        }).use { http ->
            val igdb = IgdbCatalog(http, InMemorySecretStore())
            igdb.connect("client", "secret")
            val catalog = GameGuidesCatalog(http, InMemorySettingsStore(), igdb)
            val guides = catalog.getGuides(GameKey(Platform.XBOX, "ds-360"), "Dark Souls (Localized)", 777L, null)
            assertNotNull(guides.psnProfiles)
            assertEquals(211420u, guides.steam?.appId)
            assertEquals("Guías de la comunidad", guides.steam?.subtitle)
            assertEquals("https://www.powerpyx.com/?s=Dark+Souls+%28Localized%29", guides.powerPyx?.url)
        }
    }

    @Test
    fun xboxOnlyGamesProvidePowerPyxGuidesEvenWithoutSteamOrPlayStation() = runBlocking {
        HttpClient(MockEngine { request ->
            when (request.url.host) {
                "store.steampowered.com" -> respond("""{"total":0,"items":[]}""")
                "store.playstation.com" -> respond("""{"links":[]}""")
                else -> error("Unexpected host: ${request.url}")
            }
        }).use { http ->
            val catalog = GameGuidesCatalog(http, InMemorySettingsStore())
            val key = GameKey(Platform.XBOX, "forza-6")
            val immediate = GameGuidesCatalog.buildImmediate(key, "Forza Horizon 6", null)
            assertNull(immediate.steam)
            assertNull(immediate.psnProfiles)
            assertEquals("https://www.powerpyx.com/?s=Forza+Horizon+6", immediate.powerPyx?.url)

            val resolved = catalog.getGuides(key, "Forza Horizon 6", null, null)
            assertNull(resolved.steam)
            assertNull(resolved.psnProfiles)
            assertEquals("https://www.powerpyx.com/?s=Forza+Horizon+6", resolved.powerPyx?.url)

            val backlogImmediate = GameGuidesCatalog.buildImmediateForBacklog(
                title = "Forza Horizon 6",
                platforms = listOf("Xbox Series X|S"),
            )
            assertNull(backlogImmediate.steam)
            assertNull(backlogImmediate.psnProfiles)
            assertEquals("https://www.powerpyx.com/?s=Forza+Horizon+6", backlogImmediate.powerPyx?.url)

            val backlogResolved = catalog.getBacklogGuides(
                backlogId = 9900L,
                title = "Forza Horizon 6",
                platforms = listOf("Xbox Series X|S"),
            )
            assertEquals("https://www.powerpyx.com/?s=Forza+Horizon+6", backlogResolved.powerPyx?.url)
        }
    }

    @Test
    fun transientStoreErrorDoesNotPoisonCache() = runBlocking {
        var psStoreCalls = 0
        HttpClient(MockEngine { request ->
            when (request.url.host) {
                "store.playstation.com" -> {
                    psStoreCalls++
                    if (psStoreCalls == 1) respond("", HttpStatusCode.ServiceUnavailable)
                    else respond("""{"links":[{"name":"Portal 2","game_contentType":"Full Game","playable_platform":["PS3™"]}]}""")
                }
                else -> error("Unexpected request: ${request.url}")
            }
        }).use { http ->
            val catalog = GameGuidesCatalog(http, InMemorySettingsStore())
            val key = GameKey(Platform.STEAM, "620")
            val first = catalog.getGuides(key, "Portal 2", null, null)
            assertEquals(620u, first.steam?.appId)
            assertNull(first.psnProfiles)

            val second = catalog.getGuides(key, "Portal 2", null, null)
            assertEquals(620u, second.steam?.appId)
            assertNotNull(second.psnProfiles)
            assertEquals(2, psStoreCalls)
        }
    }

    @Test
    fun gameDetailScreenShowsGuidesSheetOpensUrlsAndSavesCustomPsnProfilesLink() = openTestCore().use { core ->
        val key = GameKey(Platform.XBOX, "mafia-xbox")
        runBlocking {
            core.achievements.saveGameSummary(
                Game(key, "Mafia: The Old Country", null, null, "Xbox Series X|S", null, null),
                null,
                Instant.fromEpochMilliseconds(5_000_000),
                Progress(3, 51),
            )
        }
        HttpClient(MockEngine { request ->
            when (request.url.host) {
                "store.steampowered.com" -> respond("""{"total":1,"items":[{"type":"app","id":1941540,"name":"Mafia: The Old Country"}]}""")
                "store.playstation.com" -> respond("""{"links":[{"name":"Mafia: The Old Country","game_contentType":"Full Game","playable_platform":["PS5"]}]}""")
                else -> error("Unexpected request: ${request.url}")
            }
        }).use { http ->
            val guidesCatalog = GameGuidesCatalog(http, InMemorySettingsStore())
            val openedUris = mutableListOf<String>()
            val uriHandler = object : UriHandler {
                override fun openUri(uri: String) {
                    openedUris += uri
                }
            }
            runComposeUiTest {
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
                try {
                    val vm = GameDetailViewModel(
                        repo = core.achievements,
                        key = key,
                        scope = scope,
                        zone = TimeZone.UTC,
                        gamepad = false,
                        guidesCatalog = guidesCatalog,
                    )
                    setContent {
                        CompositionLocalProvider(LocalUriHandler provides uriHandler) {
                            LogrosTheme {
                                Box(Modifier.size(960.dp, 540.dp)) {
                                    GameDetailScreen(vm, onBack = {})
                                }
                            }
                        }
                    }
                    waitUntil(timeoutMillis = 10_000) {
                        onAllNodesWithTag(DETAIL_GUIDES_BUTTON_TAG).fetchSemanticsNodes().isNotEmpty()
                    }
                    onNodeWithTag(DETAIL_GUIDES_BUTTON_TAG).performClick()
                    waitUntil(timeoutMillis = 10_000) {
                        onAllNodesWithTag(GUIDES_SHEET_TAG).fetchSemanticsNodes().isNotEmpty() &&
                            onAllNodesWithText("Guías de la comunidad").fetchSemanticsNodes().isNotEmpty()
                    }
                    onNodeWithText("PSNProfiles").assertIsDisplayed()
                    onNodeWithText("Buscar guías por nombre").assertIsDisplayed()
                    onNodeWithText("PowerPyx").assertIsDisplayed()
                    onNodeWithText("Buscar guías y coleccionables").assertIsDisplayed()
                    onNodeWithText("Guías de Steam").assertIsDisplayed().performClick()
                    assertEquals(
                        listOf("https://steamcommunity.com/app/1941540/guides/?searchText=&browsefilter=toprated&browsesort=creationorder&requiredtags%5B%5D=-1"),
                        openedUris,
                    )
                    onNodeWithText("PowerPyx").performClick()
                    assertEquals("https://www.powerpyx.com/?s=Mafia+The+Old+Country", openedUris.last())

                    onNodeWithText("Enlazar URL directa de PSNProfiles").performClick()
                    waitUntil(timeoutMillis = 10_000) {
                        onAllNodesWithTag(PSNP_LINK_SHEET_TAG).fetchSemanticsNodes().isNotEmpty()
                    }
                    onNodeWithText("Enlace directo de PSNProfiles").performTextInput("https://psnprofiles.com/guides/35693-mafia-the-old-country")
                    onNodeWithText("Guardar enlace").performClick()
                    waitUntil(timeoutMillis = 10_000) {
                        onAllNodesWithText("Enlace directo guardado").fetchSemanticsNodes().isNotEmpty()
                    }
                    onNodeWithText("PSNProfiles").performClick()
                    assertEquals("https://psnprofiles.com/guides/35693-mafia-the-old-country", openedUris.last())
                    onNodeWithText("PowerPyx").assertIsDisplayed()
                } finally {
                    runBlocking { scope.coroutineContext.job.cancelAndJoin() }
                }
            }
        }
    }

    @Test
    fun gameDetailScreenHidesGuidesPillWhenGameDoesNotExistOnSteamOrPlayStation() = openTestCore().use { core ->
        val key = GameKey(Platform.RETROACHIEVEMENTS, "10001")
        runBlocking {
            core.achievements.saveGameSummary(
                Game(key, "The Legend of Zelda: Ocarina of Time", null, null, "Nintendo 64", null, null),
                null,
                Instant.fromEpochMilliseconds(5_000_000),
                Progress(1, 50),
            )
        }
        HttpClient(MockEngine { request ->
            when (request.url.host) {
                "store.steampowered.com" -> respond("""{"total":0,"items":[]}""")
                "store.playstation.com" -> respond("""{"links":[]}""")
                else -> error("Unexpected request: ${request.url}")
            }
        }).use { http ->
            val guidesCatalog = GameGuidesCatalog(http, InMemorySettingsStore())
            runComposeUiTest {
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
                try {
                    val vm = GameDetailViewModel(
                        repo = core.achievements,
                        key = key,
                        scope = scope,
                        zone = TimeZone.UTC,
                        gamepad = false,
                        guidesCatalog = guidesCatalog,
                    )
                    setContent {
                        LogrosTheme {
                            Box(Modifier.size(960.dp, 540.dp)) {
                                GameDetailScreen(vm, onBack = {})
                            }
                        }
                    }
                    waitUntil(timeoutMillis = 10_000) {
                        onAllNodesWithText("The Legend of Zelda: Ocarina of Time").fetchSemanticsNodes().isNotEmpty() &&
                            !vm.guidesLoading.value &&
                            onAllNodesWithTag(DETAIL_GUIDES_BUTTON_TAG).fetchSemanticsNodes().isEmpty()
                    }
                    onNodeWithTag(DETAIL_GUIDES_BUTTON_TAG).assertDoesNotExist()
                } finally {
                    runBlocking { scope.coroutineContext.job.cancelAndJoin() }
                }
            }
        }
    }

    @Test
    fun backlogGuidesResolveFromMetadataTrackedKeysFallbackCacheAndCustomPsnLink() = runBlocking {
        var requests = 0
        val requestedHosts = mutableListOf<String>()
        HttpClient(MockEngine { request ->
            requests++
            requestedHosts += request.url.host
            when (request.url.host) {
                "store.steampowered.com" -> respond("""{"total":1,"items":[{"type":"app","id":1941540,"name":"Mafia: The Old Country"}]}""")
                "store.playstation.com" -> respond("""{"links":[{"name":"Mafia: The Old Country","game_contentType":"Full Game","playable_platform":["PS5"]}]}""")
                else -> error("Unexpected host: ${request.url}")
            }
        }).use { http ->
            val settings = InMemorySettingsStore()
            val catalog = GameGuidesCatalog(http, settings)

            // Known Steam AppID + PlayStation trophy platform avoid network calls completely.
            val immediate = GameGuidesCatalog.buildImmediateForBacklog(
                title = "Portal 2",
                platforms = listOf("PC (Microsoft Windows)", "PlayStation 3"),
                steamAppId = 620u,
            )
            assertEquals(620u, immediate.steam?.appId)
            assertEquals("https://psnprofiles.com/search/guides?q=Portal%202", immediate.psnProfiles?.url)
            assertEquals("https://www.powerpyx.com/?s=Portal+2", immediate.powerPyx?.url)

            val known = catalog.getBacklogGuides(
                backlogId = 25L,
                title = "Portal 2",
                platforms = listOf("PlayStation 3", "Steam"),
                steamAppId = 620u,
            )
            assertEquals(620u, known.steam?.appId)
            assertNotNull(known.psnProfiles)
            assertEquals("https://www.powerpyx.com/?s=Portal+2", known.powerPyx?.url)
            assertEquals(0, requests)

            // Non-trophy PlayStation platform (PS2) does not falsely assert PSNProfiles immediately.
            val ps2Only = GameGuidesCatalog.buildImmediateForBacklog(
                title = "Classic Title",
                platforms = listOf("PlayStation 2"),
            )
            assertFalse(ps2Only.hasAny)

            // Missing metadata falls back to Steam and PlayStation stores and caches the lookup.
            val resolved = catalog.getBacklogGuides(
                backlogId = 9001L,
                title = "Mafia: The Old Country",
                platforms = listOf("Xbox Series X|S"),
            )
            assertEquals(1941540u, resolved.steam?.appId)
            assertNotNull(resolved.psnProfiles)
            assertEquals("https://www.powerpyx.com/?s=Mafia+The+Old+Country", resolved.powerPyx?.url)
            assertEquals(2, requests)

            val cached = catalog.getBacklogGuides(
                backlogId = 9001L,
                title = "Mafia: The Old Country",
                platforms = listOf("Xbox Series X|S"),
            )
            assertEquals(resolved, cached)
            assertEquals(2, requests)

            // Manual negative-ID PSN backlog entry skips PlayStation Store and only checks Steam Store.
            requestedHosts.clear()
            val manualPsn = catalog.getBacklogGuides(
                backlogId = -42L,
                title = "Mafia: The Old Country",
                platforms = listOf("PlayStation"),
                trackedKey = GameKey(Platform.PSN, "NPWR12345_00"),
            )
            assertNotNull(manualPsn.psnProfiles)
            assertEquals(1941540u, manualPsn.steam?.appId)
            assertEquals(listOf("store.steampowered.com"), requestedHosts)

            // Non-commercial RetroAchievements hack skips store lookups cleanly.
            val requestsBeforeHack = requests
            val hack = catalog.getBacklogGuides(
                backlogId = -99L,
                title = "~Hack~ Super Mario 64 Star Road",
                trackedKey = GameKey(Platform.RETROACHIEVEMENTS, "10002"),
            )
            assertFalse(hack.hasAny)
            assertEquals(requestsBeforeHack, requests)

            // Custom PSNProfiles URL persists, normalizes, rejects invalid input, and clears cleanly.
            assertFailsWith<IllegalArgumentException> {
                catalog.saveCustomPsnProfilesUrlForBacklog(9001L, "https://evil.example/guides/1")
            }
            catalog.saveCustomPsnProfilesUrlForBacklog(9001L, " www.psnprofiles.com/guides/35693-mafia-the-old-country ")
            assertEquals(
                "https://psnprofiles.com/guides/35693-mafia-the-old-country",
                catalog.observeCustomPsnProfilesUrlForBacklog(9001L).first(),
            )
            catalog.saveCustomPsnProfilesUrlForBacklog(9001L, null)
            assertNull(catalog.observeCustomPsnProfilesUrlForBacklog(9001L).first())
        }
    }
}
