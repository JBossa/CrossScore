package dev.logros.ui.backlog

import dev.logros.core.metrics.Progress
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.rust.testing.openTestCore
import dev.logros.data.settings.InMemorySettingsStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BacklogStoreTest {
    @Test fun savesUpdatesAndRemovesGamesOutsideTheLibrary() = openTestCore().use { core ->
        runBlocking {
            val store = BacklogStore(core.settings)
            val portal = BacklogTitle(25, "Portal 2", null, "2011", listOf("Steam", "PlayStation 3"), 620u, "portal-2")
            val sekiro = BacklogTitle(76882, "Sekiro", null, "2019", listOf("Xbox One"), null, null)

            store.save(BacklogEntry(portal, "Steam"))
            store.save(BacklogEntry(sekiro, "Xbox"))
            store.save(BacklogEntry(portal, "PlayStation"))

            val reopened = BacklogStore(core.settings)
            val entries = reopened.load()
            assertEquals(2, entries.size)
            assertEquals(portal.id, entries[0].game.id)
            assertEquals("PlayStation", entries[0].plannedPlatform)
            assertEquals("PlayStation", entries[0].planText)
            assertEquals(sekiro.id, entries[1].game.id)
            assertEquals("Xbox", entries[1].plannedPlatform)

            reopened.remove(portal.id)
            val remaining = store.load()
            assertEquals(1, remaining.size)
            assertEquals(sekiro.id, remaining.single().game.id)
        }
    }

    @Test fun reorderPersistsCustomPriorityAndPreservesPositionOnEdit() = openTestCore().use { core ->
        runBlocking {
            val store = BacklogStore(core.settings)
            val a = BacklogTitle(1, "Juego A", null, "2024", listOf("PlayStation 5"))
            val b = BacklogTitle(2, "Juego B", null, "2023", listOf("PC"), 100u)
            val c = BacklogTitle(3, "Juego C", null, "2022", listOf("Xbox One"))

            store.save(BacklogEntry(a, "PlayStation"))
            store.save(BacklogEntry(b, "Steam"))
            store.save(BacklogEntry(c, "Xbox"))

            store.reorder(listOf(c.id, a.id, b.id))

            val reopened = BacklogStore(core.settings)
            assertEquals(listOf(c.id, a.id, b.id), reopened.load().map { it.game.id })

            reopened.save(BacklogEntry(a, "RetroAchievements"))
            val afterEdit = reopened.load()
            assertEquals(listOf(c.id, a.id, b.id), afterEdit.map { it.game.id })
            assertEquals("RetroAchievements", afterEdit[1].plannedPlatform)
        }
    }

    @Test fun moveAndMoveToTopUpdatePriorityOrder() = runBlocking {
        val store = BacklogStore(InMemorySettingsStore())
        val a = BacklogTitle(1, "A")
        val b = BacklogTitle(2, "B")
        val c = BacklogTitle(3, "C")
        store.save(BacklogEntry(a))
        store.save(BacklogEntry(b))
        store.save(BacklogEntry(c))

        store.move(c.id, -1)
        assertEquals(listOf(1L, 3L, 2L), store.load().map { it.game.id })

        store.moveToTop(b.id)
        assertEquals(listOf(2L, 1L, 3L), store.load().map { it.game.id })

        store.move(b.id, -1) // ya está arriba
        assertEquals(listOf(2L, 1L, 3L), store.load().map { it.game.id })
    }

    @Test fun legacyEntriesWithPlayNextStillDeserializeCleanly() = openTestCore().use { core ->
        runBlocking {
            core.settings.put(
                BacklogStore.SETTING_KEY,
                """[{"Game":{"Id":10,"Name":"Hell Is Us","CoverUrl":null,"Year":"2025","Platforms":["PlayStation 5"],"SteamAppId":null,"IgdbSlug":null},"PlannedPlatform":"PlayStation 5","PlayNext":true}]""",
            )

            val entries = BacklogStore(core.settings).load()
            assertEquals(1, entries.size)
            val entry = entries.single()
            assertEquals(10L, entry.game.id)
            assertEquals(Platform.PSN, entry.appPlatform)
            assertEquals("PlayStation", entry.planText)
        }
    }

    @Test fun backlogPlatformsResolvesOnlySupportedAppPlatforms() {
        val cases = listOf(
            "PlayStation" to Platform.PSN,
            "PlayStation 5" to Platform.PSN,
            "PS5" to Platform.PSN,
            "PS Vita" to Platform.PSN,
            "PSN" to Platform.PSN,
            "PSP" to Platform.PSN,
            "Steam" to Platform.STEAM,
            "RetroAchievements" to Platform.RETROACHIEVEMENTS,
            "RA" to Platform.RETROACHIEVEMENTS,
            "Xbox" to Platform.XBOX,
            "Xbox Series X|S" to Platform.XBOX,
            "Nintendo Switch" to null,
            null to null,
        )
        for ((saved, expected) in cases) {
            assertEquals(expected, BacklogPlatforms.resolve(saved), "falló para '$saved'")
        }
        assertEquals(
            listOf(Platform.PSN, Platform.STEAM, Platform.RETROACHIEVEMENTS, Platform.XBOX),
            BacklogPlatforms.all,
        )
    }

    @Test fun addFromDetailUsesIgdbIdOrDeterministicManualId() = runBlocking {
        val store = BacklogStore(InMemorySettingsStore())

        val withIgdb = store.addFromDetail(
            title = "Portal 2",
            platform = Platform.STEAM,
            igdbId = 25L,
            key = GameKey(Platform.STEAM, "620"),
            coverUrl = "https://img.example/portal.jpg",
        )
        assertEquals(25L, withIgdb.game.id)
        assertEquals(620u, withIgdb.game.steamAppId)
        assertEquals(Platform.STEAM, withIgdb.appPlatform)
        assertEquals(GameKey(Platform.STEAM, "620"), withIgdb.trackedKey)

        val manual1 = store.addFromDetail(title = "Hades", platform = Platform.PSN, igdbId = null)
        val manual2 = store.addFromDetail(title = "Hades", platform = Platform.PSN, igdbId = null)
        assertTrue(manual1.game.id < 0L)
        assertFalse(manual1.game.hasIgdbId)
        assertEquals(manual1.game.id, manual2.game.id)
        assertEquals(2, store.load().size)
        assertTrue(store.observeContainsDetail("Hades", Platform.PSN, null).first())

        // Vincular IGDB después reemplaza la entrada manual en su misma posición sin duplicarla.
        val upgraded = store.addFromDetail(title = "Hades", platform = Platform.PSN, igdbId = 113112L)
        assertEquals(113112L, upgraded.game.id)
        assertEquals(listOf(25L, 113112L), store.load().map { it.game.id })
    }

    @Test fun nextToPlayExposesCuratedTopAndRemainingCount() = runBlocking {
        val store = BacklogStore(InMemorySettingsStore())
        for (i in 1..7) {
            store.save(BacklogEntry(BacklogTitle(i.toLong(), "Juego $i"), "Steam"))
        }

        val topSix = store.observeNextToPlay(limit = 6).first()
        assertEquals(6, topSix.rows.size)
        assertEquals(7, topSix.totalCount)
        assertEquals(1, topSix.remainingCount)
        assertEquals("+1 juego más en Backlog", topSix.moreText)
        assertEquals(1, topSix.rows.first().rank)
        assertEquals("Juego 1", topSix.rows.first().name)
        assertEquals(Platform.STEAM, topSix.rows.first().platform)

        store.save(BacklogEntry(BacklogTitle(8, "Juego 8"), "Xbox"))
        val topSixAgain = store.nextToPlay(limit = 6)
        assertEquals(2, topSixAgain.remainingCount)
        assertEquals("+2 juegos más en Backlog", topSixAgain.moreText)
    }

    @Test fun addingFromDetailPreservesTheExistingPlanAndCatalogMetadata() = runBlocking {
        val store = BacklogStore(InMemorySettingsStore())
        val title = BacklogTitle(25, "Portal 2", year = "2011", platforms = listOf("PlayStation 3", "PC"), steamAppId = 620u)
        store.save(BacklogEntry(title, "PlayStation"))

        val key = GameKey(Platform.STEAM, "620")
        val saved = store.addFromDetail("Portal 2", Platform.STEAM, 25, key)

        assertEquals(BacklogEntry(title, "PlayStation", key), saved)
        assertEquals(listOf(saved), store.load())
    }

    @Test fun libraryConfirmationRequiresTheSteamIdOrTheSavedIgdbMatch() = openTestCore().use { core ->
        runBlocking {
            val sameName = Game(GameKey(Platform.PSN, "other"), "Portal 2", null, null, null, null, null)
            val steamGame = Game(GameKey(Platform.STEAM, "620"), "Portal 2", null, null, null, null, null)
            val xboxGame = Game(GameKey(Platform.XBOX, "title"), "Portal 2", null, null, "Xbox 360", null, null)

            core.achievements.saveGameSummary(sameName, null, null, Progress(0, 10))
            core.achievements.saveGameSummary(steamGame, null, null, Progress(0, 51))
            core.achievements.saveGameSummary(xboxGame, null, null, Progress(0, 50))

            val games = core.achievements.observeGameList().first()
            val title = BacklogTitle(25, "Portal 2", null, null, listOf("Steam", "Xbox 360"), 620u, null)
            val evidence = BacklogStore(core.settings).findLibraryAchievements(
                title = title,
                games = games,
                igdbIdOf = { key -> if (key == xboxGame.key) 25L else null },
            )
            assertEquals(
                listOf("Steam · 51 logros en tu biblioteca", "Xbox 360 · 50 logros en tu biblioteca"),
                evidence.sorted(),
            )
        }
    }

    @Test fun steamOnlyConfirmsExplicitAchievementEvidence() = runBlocking {
        val cases = listOf(
            Triple("""{"620":{"success":true,"data":{"achievements":{"total":51}}}}""", true, 51),
            Triple("""{"620":{"success":true,"data":{"categories":[{"id":22}]}}}""", true, null),
            Triple("""{"620":{"success":true,"data":{"categories":[{"id":29}]}}}""", false, null),
            Triple("""{"620":{"success":false}}""", false, null),
        )
        for ((body, confirmed, total) in cases) {
            val client = HttpClient(MockEngine { request ->
                assertEquals(HttpMethod.Get, request.method)
                assertEquals("store.steampowered.com", request.url.host)
                assertEquals("620", request.url.parameters["appids"])
                respond(
                    content = body,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            })
            val evidence = SteamAchievementCatalog(client).find(620u)
            assertEquals(confirmed, evidence != null, "cuerpo: $body")
            assertEquals(total, evidence?.total, "cuerpo: $body")
            client.close()
        }

        val failedClient = HttpClient(MockEngine {
            respond("error", status = HttpStatusCode.ServiceUnavailable)
        })
        assertNull(SteamAchievementCatalog(failedClient).find(620u))
        failedClient.close()
    }

    @Test fun titleLinksValidateSlugAndBuildSteamUrl() {
        val valid = BacklogTitle(1, "Portal 2", steamAppId = 620u, igdbSlug = "portal-2_goty")
        assertEquals("https://www.igdb.com/games/portal-2_goty", valid.igdbPage)
        assertEquals("https://store.steampowered.com/app/620/", valid.steamPage)

        val invalidSlug = BacklogTitle(2, "Bad", igdbSlug = "../evil?x=1")
        assertNull(invalidSlug.igdbPage)
        assertNull(invalidSlug.steamPage)
        assertEquals("Plataformas por confirmar", invalidSlug.platformsText)
    }

    @Test fun corruptedJsonInSettingsEmitsEmptyListSafely() {
        runBlocking {
            val settings = InMemorySettingsStore()
            settings.put(BacklogStore.SETTING_KEY, "{not valid json")
            val store = BacklogStore(settings)
            assertEquals(emptyList(), store.entries.first())
            assertNotNull(runCatching { store.load() }.exceptionOrNull())
        }
    }
}
