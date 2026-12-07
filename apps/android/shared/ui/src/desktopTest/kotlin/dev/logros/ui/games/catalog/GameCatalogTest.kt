package dev.logros.ui.games.catalog

import dev.logros.core.metrics.Progress
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.GameMetadata
import dev.logros.core.model.Platform
import dev.logros.core.model.Unlock
import dev.logros.core.rust.testing.openTestCore
import dev.logros.data.secrets.InMemorySecretStore
import dev.logros.data.settings.InMemorySettingsStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.encodedPath
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class GameCatalogTest {
    @Test
    fun steamIdLookupRetriesAuthorizationAndMapsCatalogFields() = runBlocking {
        var tokens = 0
        val queries = mutableListOf<String>()
        HttpClient(MockEngine { request ->
            if (request.url.host == "id.twitch.tv") {
                tokens++
                respond("""{"access_token":"token-$tokens","expires_in":3600}""")
            } else {
                queries += (request.body as TextContent).text
                when {
                    request.headers["Authorization"] == "Bearer token-1" -> respond("", HttpStatusCode.Unauthorized)
                    request.url.encodedPath.endsWith("external_games") -> respond("""[{"game":7},{"game":7}]""")
                    else -> respond("""[{
                        "id":7,"name":"Sonic","first_release_date":946684800,"summary":"A blue hedgehog.",
                        "cover":{"image_id":"co_7"},"screenshots":[{"image_id":"s1"},{"image_id":"../s2"}],
                        "involved_companies":[{"developer":true,"company":{"name":"Sonic Team"}}],
                        "external_games":[{"external_game_source":1,"uid":"42"}]
                    }]""")
                }
            }
        }).use { http ->
            val catalog = IgdbCatalog(http, InMemorySecretStore())
            assertFalse(catalog.isConfigured())
            catalog.connect("client", "secret")
            val result = assertNotNull(catalog.findBestMatch(GameKey(Platform.STEAM, "42"), "Localized title", null))
            assertEquals(7L, result.id)
            assertEquals(42u, result.steamAppId)
            assertEquals(listOf("Steam"), result.platforms)
            assertEquals("2000-01-01", result.metadata.releaseDate)
            assertEquals(listOf("Sonic Team"), result.metadata.developers)
            assertEquals(listOf("https://images.igdb.com/igdb/image/upload/t_screenshot_big/s1.jpg"), result.metadata.screenshots)
            assertEquals(2, tokens)
            assertTrue(queries.first().contains("uid = \"42\""))
            assertTrue(queries.last().contains("where id = 7"))
            catalog.disconnect()
            assertFalse(catalog.isConfigured())
        }
    }

    @Test
    fun mergePrefersNativeSummaryAndKeepsComplementaryScreenshots() {
        val screenshot = "https://example.com/shot.png"
        val native = GameMetadata(summary = "Resumen nativo", screenshots = listOf(screenshot, "file:///local.png"))
        val igdb = GameMetadata(igdbId = 42, summary = "English summary", genres = listOf("Platform"), screenshots = listOf(screenshot))
        val merged = combineCatalogInfo(native, igdb)
        assertEquals("Resumen nativo", merged.summary)
        assertEquals(listOf("Platform"), merged.genres)
        assertEquals(listOf(screenshot), merged.screenshots)
        assertFalse(merged.translateSummary)
        assertTrue(combineCatalogInfo(native, igdb, preferIgdb = true).translateSummary)
    }

    @Test
    fun remoteTranslationCachesHtmlDecodedTextAndRespectsUtf8Limit() = runBlocking {
        var requests = 0
        HttpClient(MockEngine { request ->
            requests++
            assertEquals("en|es", request.url.parameters["langpair"])
            assertEquals("A blue hedgehog.", request.url.parameters["q"])
            respond("""{"responseStatus":"200","responseData":{"translatedText":"Un erizo azul &amp; r&aacute;pido."}}""")
        }).use { http ->
            val translator = GameDescriptionTranslator(http, InMemorySettingsStore())
            assertEquals("Un erizo azul & rápido.", translator.getSpanish("A blue hedgehog."))
            assertEquals("Un erizo azul & rápido.", translator.getSpanish("A blue hedgehog."))
            assertEquals(1, requests)
        }
        val longWord = "🦔".repeat(140)
        val parts = translationSegments(longWord)
        assertEquals(longWord, parts.joinToString(""))
        assertTrue(parts.all { it.encodeToByteArray().size <= 500 })
    }

    @Test
    fun manualMatchPersistsToNativeStoreAndIsVisibleInGameDetail() = runBlocking {
        openTestCore().use { core ->
            HttpClient(MockEngine { error("The saved match should be read locally") }).use { http ->
                val settings = InMemorySettingsStore()
                val catalog = IgdbCatalog(http, InMemorySecretStore())
                val loader = GameCatalogLoader(core.achievements, settings, catalog, GameDescriptionTranslator(http, settings))
                val key = GameKey(Platform.STEAM, "42")
                core.achievements.saveGameSummary(Game(key, "Sonic", null, null, null, null, null), null, null, Progress(0, 5))
                val metadata = GameMetadata(igdbId = 7, coverUrl = "https://example.com/cover.png")
                loader.saveManualMatch(key, CatalogGame(7, "Sonic", metadata, emptyList()))
                assertEquals(metadata, loader.load(key, "Sonic", null))
                assertEquals(metadata, core.achievements.observeGameDetail(key).first()?.igdbMetadata)
                assertEquals("manual", loader.preference(key).first())
                assertEquals(metadata.coverUrl, loader.coverUrls.value[key])
            }
        }
    }

    @Test
    fun nativeLibraryExposesNamedRetroAchievementsSubsets() = runBlocking {
        openTestCore().use { core ->
            val key = GameKey(Platform.RETROACHIEVEMENTS, "42")
            val at = Instant.fromEpochSeconds(1_700_000_000)
            val base = Achievement(AchievementKey(key, "1"), "base", "Start", "", null, null, 10, null, false, 0)
            val extra = base.copy(key = AchievementKey(key, "2"), groupId = "extra", name = "Challenge")
            core.achievements.saveGameDetail(
                game = Game(key, "Sonic", null, null, "Mega Drive", null, null),
                groups = listOf(AchievementGroup(key, "base", "Base", true), AchievementGroup(key, "extra", "Remix", false)),
                achievements = listOf(base, extra),
                unlocks = listOf(Unlock(extra.key, at, at)),
                syncedAt = at,
                activityAt = at,
            )
            val row = core.achievements.observeGameList(includeGroupProgress = true).first().single()
            assertEquals(listOf("Base", "Remix"), row.groupProgress.map { it.name })
            assertEquals(listOf(Progress(0, 1), Progress(1, 1)), row.groupProgress.map { it.progress })
        }
    }
}
