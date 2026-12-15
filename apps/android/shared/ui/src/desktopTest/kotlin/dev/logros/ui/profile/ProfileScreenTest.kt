package dev.logros.ui.profile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.logros.core.metrics.Progress
import dev.logros.core.model.Account
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.BASE_GROUP_ID
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.Unlock
import dev.logros.core.rust.testing.openTestCore
import dev.logros.data.repo.AchievementRepository
import dev.logros.ui.profile.parts.PROFILE_EMPTY_ACTIVITY_TEXT
import dev.logros.ui.profile.parts.PROFILE_HEADER_TAG
import dev.logros.ui.profile.parts.PROFILE_HERO_VIDEO_TAG
import dev.logros.ui.profile.parts.PROFILE_STATS_TAG
import dev.logros.ui.profile.parts.PROFILE_TROPHIES_TAG
import dev.logros.ui.profile.parts.profileGlobalRingTag
import dev.logros.ui.profile.parts.profileSubsetBreakdownTag
import dev.logros.ui.theme.AccentColor
import dev.logros.ui.theme.LogrosTheme
import dev.logros.ui.theme.lineOf
import dev.logros.ui.theme.paletteFor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class ProfileScreenTest {
    private val t0 = Instant.fromEpochMilliseconds(1_700_000_000_000)

    private val steamKey = GameKey(Platform.STEAM, "10")
    private val steamKey2 = GameKey(Platform.STEAM, "11")
    private val psnKey = GameKey(Platform.PSN, "1")
    private val raKey = GameKey(Platform.RETROACHIEVEMENTS, "7")

    private fun account(p: Platform, stats: Map<String, String> = emptyMap()) =
        Account(p, "id-${p.name}", "user-${p.name}", null, stats)

    private suspend fun AchievementRepository.game(key: GameKey, title: String, counts: Progress, at: Instant = t0) {
        saveGameSummary(Game(key, title, null, null, null, null, null), null, at, counts)
    }

    private fun withScreen(
        platform: Platform,
        prepare: suspend (AchievementRepository) -> Unit,
        dark: Boolean = true,
        onOpenGame: (GameKey) -> Unit = {},
        onPrev: () -> Unit = {},
        onNext: () -> Unit = {},
        onBack: () -> Unit = {},
        block: ComposeUiTest.() -> Unit,
    ) = openTestCore().use { core ->
        val repo = core.achievements
        runBlocking { prepare(repo) }
        runComposeUiTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val vm = ProfileViewModel(repo, platform, scope, TimeZone.UTC)
                setContent { LogrosTheme(dark = dark) { ProfileScreen(vm, null, onOpenGame, onPrev, onNext, onBack) } }
                block()
            } finally {
                runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            }
        }
    }

    private fun ComposeUiTest.waitForText(text: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.waitForTag(tag: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.waitFocused(tag: String) =
        waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithTag(tag).assertIsFocused() }.isSuccess }

    private suspend fun seedSteam(repo: AchievementRepository, withVideo: Boolean = false) {
        val stats = buildMap {
            put("level", "42")
            put("xpNeeded", "300")
            put("badgeCount", "17")
            if (withVideo) put("backgroundMp4", "https://example.test/bg.mp4")
        }
        repo.upsertAccount(account(Platform.STEAM, stats))
        repo.game(steamKey, "Alfa", Progress(10, 10))
        repo.game(steamKey2, "Beta", Progress(2, 10), t0 - 1.hours)
    }

    @Test fun steamProfileShowsLevelAndBadgesWithoutShowcaseOrNavTabs() {
        withScreen(Platform.STEAM, prepare = { seedSteam(it) }) {
            waitForText(ACTIVITY_TITLE)
            waitForTag(profileActivityTag(steamKey))
            onNodeWithText("42").assertExists()
            onNodeWithText("300 XP para el 43").assertExists()
            onNodeWithText("Insignias · 17").assertExists()
            onNodeWithTag(profileActivityTag(steamKey2)).assertExists()
            assertEquals(0, onAllNodesWithText("Expositor de completista").fetchSemanticsNodes().size)
            assertEquals(0, onAllNodesWithText("Métricas").fetchSemanticsNodes().size)
            assertEquals(0, onAllNodesWithText("Juegos (2)").fetchSemanticsNodes().size)
        }
    }

    @Test fun psnProfileShowsLevelAndTrophies() {
        withScreen(Platform.PSN, prepare = { repo ->
            repo.upsertAccount(
                account(
                    Platform.PSN,
                    mapOf("level" to "12", "levelProgress" to "40", "platinum" to "3", "gold" to "5", "silver" to "7", "bronze" to "9"),
                ),
            )
            repo.game(psnKey, "Gamma", Progress(1, 4))
        }) {
            waitForText(TROPHIES_TITLE)
            onNodeWithTag(PROFILE_TROPHIES_TAG).assertExists()
            onNodeWithText("12").assertExists()
            onNodeWithText("40% para el 13").assertExists()
            onNodeWithContentDescription("Platino: 3").assertExists()
            onNodeWithContentDescription("Bronce: 9").assertExists()
            waitForTag(profileActivityTag(psnKey))
        }
    }

    @Test fun raProfileShowsBeatenAndPrimaryPoints() {
        withScreen(Platform.RETROACHIEVEMENTS, prepare = { repo ->
            repo.upsertAccount(account(Platform.RETROACHIEVEMENTS, mapOf("TotalPoints" to "1500")))
            repo.game(raKey, "Delta", Progress(1, 4))
        }) {
            waitForText("Terminados (beaten): 0")
            assertTrue(onAllNodesWithText("1.500").fetchSemanticsNodes().isNotEmpty())
            assertTrue(onAllNodesWithText("Puntos (hardcore)").fetchSemanticsNodes().isNotEmpty())
        }
    }

    @Test fun pageDownCallsNextPlatform() {
        var next = 0
        var prev = 0
        var back = 0
        withScreen(Platform.STEAM, prepare = { seedSteam(it) }, onPrev = { prev++ }, onNext = { next++ }, onBack = { back++ }) {
            waitFocused(profileActivityTag(steamKey))
            onNodeWithTag(profileActivityTag(steamKey)).performKeyInput { pressKey(Key.PageDown) }
            assertEquals(1, next)
            onNodeWithTag(profileActivityTag(steamKey)).performKeyInput { pressKey(Key.PageUp) }
            assertEquals(1, prev)
            onNodeWithTag(profileActivityTag(steamKey)).performKeyInput { pressKey(Key.Escape) }
            assertEquals(1, back)
        }
    }

    @Test fun clickingActivityOpensGame() {
        val opened = mutableListOf<GameKey>()
        withScreen(Platform.STEAM, prepare = { seedSteam(it) }, onOpenGame = { opened += it }) {
            waitForTag(profileActivityTag(steamKey2))
            onNodeWithTag(profileActivityTag(steamKey2)).performScrollTo().performClick()
            assertEquals(listOf(steamKey2), opened)
        }
    }

    @Test fun initialFocusOnFirstActivity() {
        withScreen(Platform.STEAM, prepare = { seedSteam(it) }) {
            waitFocused(profileActivityTag(steamKey))
        }
    }

    @Test fun profileWithoutGamesKeepsFocusAndShowsEmptyActivity() {
        withScreen(Platform.XBOX, prepare = { repo ->
            repo.upsertAccount(account(Platform.XBOX, mapOf("gamerscore" to "100")))
        }) {
            waitFocused(PROFILE_HEADER_TAG)
            onNodeWithText(PROFILE_EMPTY_ACTIVITY_TEXT).assertExists()
            repeat(5) { mainClock.advanceTimeBy(100); waitForIdle() }
            onNodeWithTag(PROFILE_HEADER_TAG).assertIsFocused()
        }
    }

    @Test fun headerAndStatsAreReachableInShortWindow() = openTestCore().use { core ->
        runBlocking { seedSteam(core.achievements) }
        runComposeUiTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val vm = ProfileViewModel(core.achievements, Platform.STEAM, scope, TimeZone.UTC)
                lateinit var focus: androidx.compose.ui.focus.FocusManager
                setContent {
                    LogrosTheme {
                        focus = LocalFocusManager.current
                        Box(Modifier.size(960.dp, 360.dp)) { ProfileScreen(vm, null, {}, {}, {}, {}) }
                    }
                }
                waitFocused(profileActivityTag(steamKey))
                onNodeWithTag(PROFILE_HEADER_TAG).performScrollTo().requestFocus()
                waitFocused(PROFILE_HEADER_TAG)
                focus.moveFocus(FocusDirection.Down)
                waitForIdle()
                onNodeWithTag(PROFILE_STATS_TAG).assertIsFocused()
                onNodeWithTag(PROFILE_STATS_TAG).assertIsDisplayed()
            } finally {
                runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            }
        }
    }

    @Test fun noGamesFallbackIsASingleStopWithHalo() = openTestCore().use { core ->
        runBlocking { core.achievements.upsertAccount(account(Platform.XBOX, mapOf("gamerscore" to "100"))) }
        runComposeUiTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val vm = ProfileViewModel(core.achievements, Platform.XBOX, scope, TimeZone.UTC)
                lateinit var focus: androidx.compose.ui.focus.FocusManager
                setContent {
                    LogrosTheme(dark = true) {
                        focus = LocalFocusManager.current
                        ProfileScreen(vm, null, {}, {}, {}, {})
                    }
                }
                waitFocused(PROFILE_HEADER_TAG)
                // Sin una segunda parada oculta en el banner, el siguiente foco es la tarjeta de estadísticas.
                focus.moveFocus(FocusDirection.Down)
                waitForIdle()
                onNodeWithTag(PROFILE_STATS_TAG).assertIsFocused()
                // Y el foco dibuja un contorno sutil armonizado con el color de la plataforma (verde en Xbox, sin invadir con acento ajeno).
                focus.moveFocus(FocusDirection.Up)
                waitForIdle()
                onNodeWithTag(PROFILE_HEADER_TAG).assertIsFocused()
                val xboxLine = paletteFor(dark = true, accent = AccentColor.ROJO).lineOf(Platform.XBOX)
                val focusedImg = onNodeWithTag(PROFILE_HEADER_TAG).captureToImage().toPixelMap()
                runOnIdle { focus.clearFocus() }
                waitForIdle()
                val unfocusedImg = onNodeWithTag(PROFILE_HEADER_TAG).captureToImage().toPixelMap()
                var changedBorderPixels = 0
                var shiftedTowardXbox = 0
                for (x in 0 until focusedImg.width) for (y in 0 until focusedImg.height) {
                    val onBorder = x < 6 || y < 6 || x >= focusedImg.width - 6 || y >= focusedImg.height - 6
                    if (!onBorder) continue
                    val a = focusedImg[x, y]
                    val b = unfocusedImg[x, y]
                    if (abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue) > 0.04f) {
                        changedBorderPixels++
                        if (a.green > b.green && xboxLine.green > xboxLine.red) shiftedTowardXbox++
                    }
                }
                assertTrue(changedBorderPixels > 300, "sin halo de foco sutil en el borde: $changedBorderPixels píxeles")
                assertTrue(shiftedTowardXbox > 200, "el foco en Xbox debería armonizar con verde: $shiftedTowardXbox píxeles")
            } finally {
                runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            }
        }
    }

    /** En modo claro las métricas usan la paleta clara, mientras el banner permanece en escenario oscuro. */
    @Test fun lightModeKeepsStatsLightAndBannerDark() {
        withScreen(
            Platform.XBOX,
            prepare = { it.upsertAccount(account(Platform.XBOX, mapOf("gamerscore" to "12345"))) },
            dark = false,
        ) {
            waitFocused(PROFILE_HEADER_TAG)
            fun meanLum(tag: String): Float {
                val img = onNodeWithTag(tag).captureToImage().toPixelMap()
                var sum = 0f
                var n = 0
                for (x in 0 until img.width step 4) for (y in 0 until img.height step 4) {
                    sum += img[x, y].luminance()
                    n++
                }
                return sum / n
            }
            val headerLum = meanLum(PROFILE_HEADER_TAG)
            val statsLum = meanLum(PROFILE_STATS_TAG)
            assertTrue(headerLum < 0.25f, "el banner debería mantenerse oscuro en modo claro (lum=$headerLum)")
            assertTrue(statsLum > 0.6f, "las métricas deberían ser claras en modo claro (lum=$statsLum)")
        }
    }

    /** Al desplazar más allá del banner de Steam, la capa de video sale de composición para no decodificar fuera de vista. */
    @Test fun steamBannerVideoPausesWhenScrolledAway() = openTestCore().use { core ->
        runBlocking {
            seedSteam(core.achievements, withVideo = true)
            (1..8).forEach { i ->
                core.achievements.game(GameKey(Platform.STEAM, "${100 + i}"), "Juego $i", Progress(i, 10), t0 - (i + 2).hours)
            }
        }
        runComposeUiTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val vm = ProfileViewModel(core.achievements, Platform.STEAM, scope, TimeZone.UTC)
                setContent {
                    LogrosTheme {
                        Box(Modifier.size(960.dp, 360.dp)) { ProfileScreen(vm, null, {}, {}, {}, {}) }
                    }
                }
                waitForTag(PROFILE_HEADER_TAG)
                onNodeWithTag(PROFILE_HEADER_TAG).performScrollTo()
                waitUntil(timeoutMillis = 10_000) {
                    onAllNodesWithTag(PROFILE_HERO_VIDEO_TAG).fetchSemanticsNodes().isNotEmpty()
                }
                val lastKey = GameKey(Platform.STEAM, "106")
                onNodeWithTag(profileActivityTag(lastKey)).performScrollTo()
                waitUntil(timeoutMillis = 10_000) {
                    onAllNodesWithTag(PROFILE_HERO_VIDEO_TAG).fetchSemanticsNodes().isEmpty()
                }
            } finally {
                runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            }
        }
    }

    @Test fun profileHidesMetricsAndAllGamesNavigationTabs() {
        withScreen(
            Platform.PSN,
            prepare = { repo ->
                repo.upsertAccount(account(Platform.PSN, mapOf("level" to "50", "levelProgress" to "20")))
                repo.game(psnKey, "Juego 1", Progress(1, 10))
            },
        ) {
            waitForTag(profileActivityTag(psnKey))
            assertEquals(0, onAllNodesWithText("Resumen").fetchSemanticsNodes().size)
            assertEquals(0, onAllNodesWithText("Métricas").fetchSemanticsNodes().size)
            assertEquals(0, onAllNodesWithText("Juegos (1)").fetchSemanticsNodes().size)
        }
    }

    @Test fun recentActivityPageSizeSelectorExpandsVisibleRows() {
        val oldestKey = GameKey(Platform.PSN, "1")
        withScreen(
            Platform.PSN,
            prepare = { repo ->
                repo.upsertAccount(account(Platform.PSN, mapOf("level" to "50", "levelProgress" to "20")))
                (1..12).forEach { i ->
                    repo.game(GameKey(Platform.PSN, "$i"), "Juego $i", Progress(i, 12), t0 + i.hours)
                }
            },
        ) {
            waitForTag(PROFILE_RECENT_LIMIT_TAG)
            // Por defecto muestra 10: el 12..3 visibles y el 1 (más antiguo) fuera hasta cambiar a 20 o Todos.
            onAllNodesWithTag(profileActivityTag(oldestKey)).fetchSemanticsNodes().let {
                assertEquals(0, it.size, "con límite 10 el juego más antiguo no debería mostrarse")
            }
            onNodeWithTag(PROFILE_RECENT_LIMIT_TAG).performScrollTo().performClick()
            onNodeWithText("Todos").performClick()
            waitForTag(profileActivityTag(oldestKey))
        }
    }

    @Test fun raActivityShowsSubsetRingsAwardsAndOverflowBadge() = openTestCore().use { core ->
        val repo = core.achievements
        runBlocking {
            repo.upsertAccount(account(Platform.RETROACHIEVEMENTS, mapOf("TotalPoints" to "2000")))
            val game = Game(raKey, "Pokémon Emerald", null, null, "Game Boy Advance", null, null)
            val allGroups = listOf(
                AchievementGroup(raKey, BASE_GROUP_ID, "Juego base", isBase = true),
                AchievementGroup(raKey, "s1", "Bonus", isBase = false),
                AchievementGroup(raKey, "s2", "Mini", isBase = false),
                AchievementGroup(raKey, "s3", "Prof", isBase = false),
                AchievementGroup(raKey, "s4", "Extra", isBase = false),
                AchievementGroup(raKey, "s5", "Secreto", isBase = false),
            )
            val achievements = allGroups.mapIndexed { idx, group ->
                Achievement(
                    key = AchievementKey(raKey, "a$idx"),
                    groupId = group.groupId,
                    name = "Logro $idx",
                    description = "",
                    iconUrl = null,
                    tier = null,
                    points = 10,
                    globalRarityPercent = null,
                    hidden = false,
                    displayOrder = idx,
                )
            }
            val mastered = RaGameAward(RaAwardKind.MASTERED, t0)
            repo.saveGameSummary(game, mastered, t0, Progress(1, 1))
            repo.saveGameDetail(
                game = game,
                groups = allGroups,
                achievements = achievements,
                // base, s1 (con premio) y s2 (sin premio) al 100%; s3..s5 al 0%
                unlocks = (0..2).map { Unlock(AchievementKey(raKey, "a$it"), t0, t0) },
                syncedAt = t0,
                activityAt = t0,
                groupAwards = mapOf("s1" to mastered),
            )
        }
        runComposeUiTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val vm = ProfileViewModel(repo, Platform.RETROACHIEVEMENTS, scope, TimeZone.UTC)
                setContent {
                    LogrosTheme {
                        // Ancho útil de ProfileScreen en la Thor (960 dp menos el riel de 80 dp y márgenes del armazón).
                        Box(Modifier.size(856.dp, 540.dp)) { ProfileScreen(vm, null, {}, {}, {}, {}) }
                    }
                }
                waitForTag(profileActivityTag(raKey))
                onNodeWithTag(profileSubsetBreakdownTag(raKey), useUnmergedTree = true).assertExists()
                onNodeWithTag(profileGlobalRingTag(raKey), useUnmergedTree = true).assertExists()
                // El juego base masterizado y Bonus (con premio RA) muestran insignia de Masterizado.
                onNodeWithContentDescription("Juego base · 1/1 · 100% · Masterizado", useUnmergedTree = true).assertExists()
                onNodeWithContentDescription("Bonus · 1/1 · 100% · Masterizado", useUnmergedTree = true).assertExists()
                // Mini está 1/1 pero sin premio RA: muestra anillo normal sin «Masterizado» ni «Completado».
                onNodeWithContentDescription("Mini · 1/1 · 100%", useUnmergedTree = true).assertExists()
                // En 856 dp caben 4 subsets (3 + «+3»).
                onNodeWithContentDescription("3 subsets adicionales", useUnmergedTree = true).assertExists()
                // De derecha a izquierda: base junto al global, subsets y, al final, «+3».
                val positions = listOf(
                    "Juego base · 1/1 · 100% · Masterizado",
                    "Bonus · 1/1 · 100% · Masterizado",
                    "Mini · 1/1 · 100%",
                    "3 subsets adicionales",
                ).map { onNodeWithContentDescription(it, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.x }
                assertEquals(positions.sortedDescending(), positions)
            } finally {
                runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            }
        }
    }
}
