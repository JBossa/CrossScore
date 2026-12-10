package dev.logros.ui.backlog

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import dev.logros.core.metrics.Progress
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.rust.testing.openTestCore
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.settings.InMemorySettingsStore
import dev.logros.ui.games.catalog.GameGuidesCatalog
import dev.logros.ui.games.parts.PSNP_LINK_SHEET_TAG
import dev.logros.ui.theme.LogrosTheme
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration

@OptIn(ExperimentalTestApi::class)
class BacklogScreenTest {
    private fun withScreen(
        store: BacklogStore = BacklogStore(InMemorySettingsStore()),
        catalog: BacklogCatalog = BacklogCatalog.Unconfigured,
        steamCatalog: BacklogSteamCatalog? = null,
        translator: BacklogDescriptionTranslator? = null,
        gamesRepo: AchievementRepository? = null,
        guidesCatalog: GameGuidesCatalog? = null,
        uriHandler: UriHandler? = null,
        initialQuery: String? = null,
        onOpenGame: (GameKey) -> Unit = {},
        onOpenSettings: () -> Unit = {},
        block: ComposeUiTest.(BacklogViewModel) -> Unit,
    ) = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val vm = BacklogViewModel(
                store = store,
                scope = scope,
                catalog = catalog,
                steamCatalog = steamCatalog,
                translator = translator,
                gamesRepo = gamesRepo,
                guidesCatalog = guidesCatalog,
                searchDebounce = Duration.ZERO,
            )
            setContent {
                val content = @Composable {
                    LogrosTheme {
                        BacklogScreen(
                            vm = vm,
                            onOpenGame = onOpenGame,
                            onOpenSettings = onOpenSettings,
                            initialQuery = initialQuery,
                        )
                    }
                }
                if (uriHandler != null) {
                    CompositionLocalProvider(LocalUriHandler provides uriHandler) { content() }
                } else {
                    content()
                }
            }
            block(vm)
        } finally {
            runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        }
    }

    private fun ComposeUiTest.waitForText(text: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.waitForTag(tag: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.waitForNoTag(tag: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty() }

    @Test fun emptyListShowsEmptyStateAndOpensSearchTab() {
        withScreen {
            waitForText(BACKLOG_EMPTY_TEXT)
            onNodeWithText(BACKLOG_TITLE).assertIsDisplayed()
            onNodeWithTag(BACKLOG_COUNT_TAG).assertTextEquals("0 juegos")
            onNodeWithTag(BACKLOG_EMPTY_SEARCH_CTA_TAG).performClick()
            waitForTag(BACKLOG_SEARCH_FIELD_TAG)
        }
    }

    @Test fun showsSavedListAndReordersPriority() {
        val store = BacklogStore(InMemorySettingsStore())
        runBlocking {
            store.save(BacklogEntry(BacklogTitle(1, "Juego Uno"), "PlayStation"))
            store.save(BacklogEntry(BacklogTitle(2, "Juego Dos"), "Steam"))
        }

        withScreen(store = store) {
            waitForText("Juego Uno")
            waitForText("Juego Dos")
            onNodeWithTag(BACKLOG_COUNT_TAG).assertTextEquals("2 juegos")
            onNodeWithText("Siguiente").assertIsDisplayed()

            val firstBefore = onNodeWithTag(backlogRowTag(1)).getUnclippedBoundsInRoot()
            val secondBefore = onNodeWithTag(backlogRowTag(2)).getUnclippedBoundsInRoot()
            assertTrue(firstBefore.top < secondBefore.top)

            onNodeWithTag(backlogMoveUpTag(2)).performClick()
            waitUntil(timeoutMillis = 10_000) {
                val r1 = onNodeWithTag(backlogRowTag(1)).getUnclippedBoundsInRoot()
                val r2 = onNodeWithTag(backlogRowTag(2)).getUnclippedBoundsInRoot()
                r2.top < r1.top
            }
            assertEquals(listOf(2L, 1L), runBlocking { store.load().map { it.game.id } })
        }
    }

    @Test fun dragsHandleToReorderPriorityAndUsesCornerSearchButton() {
        val store = BacklogStore(InMemorySettingsStore())
        runBlocking {
            store.save(BacklogEntry(BacklogTitle(1, "Juego Uno"), "PlayStation"))
            store.save(BacklogEntry(BacklogTitle(2, "Juego Dos"), "Steam"))
            store.save(BacklogEntry(BacklogTitle(3, "Juego Tres"), "Xbox"))
        }

        withScreen(store = store) {
            waitForTag(backlogDragHandleTag(1))
            onNodeWithText("Mi lista").assertDoesNotExist()
            val titleBounds = onNodeWithText(BACKLOG_TITLE).assertIsDisplayed().getUnclippedBoundsInRoot()
            val searchBtn = onNodeWithTag(backlogTabTag(BacklogTab.SEARCH)).assertIsDisplayed()
            val searchBounds = searchBtn.getUnclippedBoundsInRoot()
            assertTrue(searchBounds.left > titleBounds.right)

            val r1Before = onNodeWithTag(backlogRowTag(1)).getUnclippedBoundsInRoot()
            val r2Before = onNodeWithTag(backlogRowTag(2)).getUnclippedBoundsInRoot()
            assertTrue(r1Before.top < r2Before.top)

            onNodeWithTag(backlogDragHandleTag(1)).performTouchInput {
                down(center)
                repeat(8) { moveBy(Offset(0f, 35f), delayMillis = 16L) }
                up()
            }

            waitUntil(timeoutMillis = 10_000) {
                runBlocking { store.load().map { it.game.id } }.first() == 2L
            }
            val r1After = onNodeWithTag(backlogRowTag(1)).getUnclippedBoundsInRoot()
            val r2After = onNodeWithTag(backlogRowTag(2)).getUnclippedBoundsInRoot()
            assertTrue(r2After.top < r1After.top)

            searchBtn.performClick()
            waitForTag(BACKLOG_SEARCH_FIELD_TAG)
            onNodeWithTag(backlogTabTag(BacklogTab.LIST)).performClick()
            waitForTag(backlogRowTag(1))
        }
    }

    @Test fun filtersByPlatformCyclesSortAndRemovesEntry() {
        val store = BacklogStore(InMemorySettingsStore())
        runBlocking {
            store.save(BacklogEntry(BacklogTitle(1, "Zelda"), "PlayStation"))
            store.save(BacklogEntry(BacklogTitle(2, "Alan Wake"), "Steam"))
        }

        withScreen(store = store) {
            waitForText("Zelda")
            onNodeWithTag(backlogFilterTag(BacklogFilter.OnPlatform(Platform.STEAM))).performClick()
            waitForNoTag(backlogRowTag(1))
            onNodeWithTag(backlogRowTag(2)).assertIsDisplayed()

            onNodeWithTag(backlogFilterTag(BacklogFilter.All)).performClick()
            waitForTag(backlogRowTag(1))

            onNodeWithTag(BACKLOG_SORT_TAG).performClick()
            waitForText("Orden: Alfabético")

            onNodeWithTag(backlogRowRemoveTag(1)).performClick()
            waitForNoTag(backlogRowTag(1))
            waitUntil(timeoutMillis = 10_000) {
                runCatching { onNodeWithTag(BACKLOG_COUNT_TAG).assertTextEquals("1 juego") }.isSuccess
            }
        }
    }

    @Test fun opensTrackedGameFromList() = openTestCore().use { core ->
        val steamKey = GameKey(Platform.STEAM, "620")
        val store = BacklogStore(core.settings)
        runBlocking {
            core.achievements.saveGameSummary(
                Game(steamKey, "Portal 2", null, null, null, null, null),
                null,
                null,
                Progress(10, 51),
            )
            store.addFromDetail("Portal 2", Platform.STEAM, 25L, key = steamKey)
        }

        var opened: GameKey? = null
        withScreen(store = store, gamesRepo = core.achievements, onOpenGame = { opened = it }) {
            waitForTag(backlogOpenTrackedTag(25))
            onNodeWithText("En biblioteca · 10/51").assertIsDisplayed()
            onNodeWithTag(backlogOpenTrackedTag(25)).performClick()
            assertEquals(steamKey, opened)
        }
    }

    @Test fun unconfiguredSearchShowsConfigureIgdbAction() {
        var openedSettings = false
        withScreen(onOpenSettings = { openedSettings = true }) {
            onNodeWithTag(backlogTabTag(BacklogTab.SEARCH)).performClick()
            waitForTag(BACKLOG_CONFIGURE_IGDB_TAG)
            onNodeWithText(SEARCH_UNCONFIGURED_TEXT).assertIsDisplayed()
            onNodeWithTag(BACKLOG_CONFIGURE_IGDB_TAG).performClick()
            assertTrue(openedSettings)
        }
    }

    @Test fun searchAndPlanAddsGameAndSwitchesToList() {
        val store = BacklogStore(InMemorySettingsStore())
        val portal = BacklogTitle(25, "Portal 2", year = "2011", platforms = listOf("Steam"), steamAppId = 620u)
        val catalog = BacklogCatalog.from(
            isConfigured = { true },
            search = { listOf(portal) },
            details = { null },
        )

        withScreen(
            store = store,
            catalog = catalog,
            steamCatalog = BacklogSteamCatalog { SteamAchievementEvidence(51) },
        ) {
            onNodeWithTag(backlogTabTag(BacklogTab.SEARCH)).performClick()
            waitForTag(BACKLOG_SEARCH_FIELD_TAG)
            onNodeWithTag(BACKLOG_SEARCH_FIELD_TAG).performTextInput("Portal")
            onNodeWithTag(BACKLOG_SEARCH_BUTTON_TAG).performClick()

            waitForTag(backlogResultTag(25))
            onNodeWithTag(backlogResultTag(25)).performClick()

            waitForTag(BACKLOG_EDITOR_SHEET_TAG)
            waitForText("51 logros confirmados en la tienda")
            onNodeWithTag(backlogPlatformOptionTag(Platform.STEAM)).performClick()
            onNodeWithTag(BACKLOG_EDITOR_SAVE_TAG).performClick()

            waitForNoTag(BACKLOG_EDITOR_SHEET_TAG)
            waitForTag(backlogRowTag(25))
            onNodeWithTag(backlogFilterTag(BacklogFilter.OnPlatform(Platform.STEAM))).assertIsDisplayed()
            assertEquals("Steam", runBlocking { store.load().single().planText })
        }
    }

    @Test fun infoSheetDisplaysDetailsCyclesImagesAndSwitchesToEditor() {
        val store = BacklogStore(InMemorySettingsStore())
        val portal = BacklogTitle(25, "Portal 2", year = "2011", platforms = listOf("Steam"))
        val details = BacklogGameDetails(
            id = 25,
            name = "Portal 2",
            year = "2011",
            releaseDate = "2011-04-18",
            platforms = listOf("Steam", "PlayStation 3"),
            summary = "Puzzle game",
            genres = listOf("Puzzle"),
            developers = listOf("Valve"),
            publishers = listOf("Valve"),
            images = listOf("https://img.example/a.jpg", "https://img.example/b.jpg"),
            steamAppId = 620u,
            igdbSlug = "portal-2",
        )
        val catalog = BacklogCatalog.from(
            isConfigured = { true },
            search = { listOf(portal) },
            details = { details },
        )

        withScreen(
            store = store,
            catalog = catalog,
            translator = BacklogDescriptionTranslator { "Aventura de puzles" },
            initialQuery = "Portal 2",
        ) {
            waitForTag(backlogResultInfoTag(25))
            onNodeWithTag(backlogResultInfoTag(25)).performClick()

            waitForTag(BACKLOG_INFO_SHEET_TAG)
            waitForText("Aventura de puzles")
            onNodeWithText("Lanzamiento · 18/4/2011").assertIsDisplayed()
            onNodeWithTag(BACKLOG_INFO_IMAGE_COUNTER_TAG).assertTextEquals("1 de 2")

            onNodeWithTag(BACKLOG_INFO_NEXT_IMAGE_TAG).performClick()
            waitUntil(timeoutMillis = 10_000) {
                runCatching { onNodeWithTag(BACKLOG_INFO_IMAGE_COUNTER_TAG).assertTextEquals("2 de 2") }.isSuccess
            }

            onNodeWithTag(BACKLOG_INFO_PRIMARY_TAG).performClick()
            waitForTag(BACKLOG_EDITOR_SHEET_TAG)
        }
    }

    @Test fun backlogSheetsShowGuidesOpenUrlsAndSaveCustomPsnProfilesLink() {
        val settings = InMemorySettingsStore()
        val store = BacklogStore(settings)
        val mafia = BacklogTitle(
            id = 9001L,
            name = "Mafia: The Old Country",
            year = "2025",
            platforms = listOf("PlayStation 5", "Xbox Series X|S"),
        )
        runBlocking { store.save(BacklogEntry(mafia, "PlayStation")) }

        HttpClient(MockEngine { request ->
            when (request.url.host) {
                "store.steampowered.com" -> respond("""{"total":1,"items":[{"type":"app","id":1941540,"name":"Mafia: The Old Country"}]}""")
                "store.playstation.com" -> respond("""{"links":[{"name":"Mafia: The Old Country","game_contentType":"Full Game","playable_platform":["PS5"]}]}""")
                else -> error("Unexpected host: ${request.url}")
            }
        }).use { http ->
            val guidesCatalog = GameGuidesCatalog(http, settings)
            val openedUris = mutableListOf<String>()
            val uriHandler = object : UriHandler {
                override fun openUri(uri: String) {
                    openedUris += uri
                }
            }

            withScreen(store = store, guidesCatalog = guidesCatalog, uriHandler = uriHandler) {
                waitForTag(backlogRowTag(9001L))
                onNodeWithTag(backlogRowTag(9001L)).performClick()

                waitForTag(BACKLOG_EDITOR_SHEET_TAG)
                waitForText("Guías de la comunidad")
                onNodeWithTag(BACKLOG_GUIDES_SECTION_TAG).performScrollTo().assertIsDisplayed()
                onNodeWithText("PSNProfiles").performScrollTo().assertIsDisplayed()
                onNodeWithText("Buscar guías por nombre").assertIsDisplayed()
                onNodeWithText("PowerPyx").performScrollTo().assertIsDisplayed()
                onNodeWithText("Buscar guías y coleccionables").assertIsDisplayed()
                onNodeWithText("Guías de Steam").performScrollTo().assertIsDisplayed().performClick()
                assertEquals(
                    listOf("https://steamcommunity.com/app/1941540/guides/?searchText=&browsefilter=toprated&browsesort=creationorder&requiredtags%5B%5D=-1"),
                    openedUris,
                )
                onNodeWithText("PowerPyx").performScrollTo().performClick()
                assertEquals("https://www.powerpyx.com/?s=Mafia+The+Old+Country", openedUris.last())

                onNodeWithTag(BACKLOG_GUIDES_EDIT_PSNP_TAG).performScrollTo().performClick()
                waitForTag(PSNP_LINK_SHEET_TAG)
                onNodeWithText("Enlace directo de PSNProfiles").performTextInput("https://psnprofiles.com/guides/35693-mafia-the-old-country")
                onNodeWithText("Guardar enlace").performClick()

                waitForTag(BACKLOG_EDITOR_SHEET_TAG)
                waitForText("Enlace directo guardado")
                onNodeWithText("PSNProfiles").performScrollTo().performClick()
                assertEquals("https://psnprofiles.com/guides/35693-mafia-the-old-country", openedUris.last())

                // Switch to Info sheet and verify guides and custom link are displayed there too.
                onNodeWithTag(BACKLOG_EDITOR_INFO_TAG).performScrollTo().performClick()
                waitForTag(BACKLOG_INFO_SHEET_TAG)
                waitForText("Enlace directo guardado")
                onNodeWithTag(BACKLOG_GUIDES_SECTION_TAG).performScrollTo().assertIsDisplayed()
                onNodeWithText("Guías de Steam").performScrollTo().assertIsDisplayed()
                onNodeWithText("PowerPyx").performScrollTo().assertIsDisplayed()
            }
        }
    }
}
