package dev.logros.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.logros.ui.theme.paletteFor
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.input.key.Key
import dev.logros.core.rust.testing.openTestCore
import dev.logros.data.art.ArtStatus
import dev.logros.data.secrets.SecretStore
import dev.logros.data.settings.SyncInterval
import dev.logros.data.settings.UserPreferences
import dev.logros.ui.accounts.AccountsCard
import dev.logros.ui.testing.FakeAccountService
import dev.logros.ui.testing.FakeSyncEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import dev.logros.data.secrets.InMemorySecretStore
import dev.logros.data.secrets.SecretKeys
import dev.logros.ui.components.PadButton
import dev.logros.ui.theme.AccentColor
import dev.logros.ui.theme.LogrosTheme
import dev.logros.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalTestApi::class)
class SettingsScreenTest {
    @Test fun modeAndAccentCallbacks() = runComposeUiTest {
        var mode: ThemeMode? = null
        var accent: AccentColor? = null
        setContent {
            LogrosTheme {
                SettingsScreen(
                    appearance = Appearance(ThemeMode.LIGHT, AccentColor.MORADO),
                    onMode = { mode = it }, onAccent = { accent = it },
                    secrets = InMemorySecretStore(),
                    appScope = rememberCoroutineScope(), lastSyncText = "Nunca", onSyncNow = {},
                    accounts = {},
                )
            }
        }
        onNodeWithTag(settingsModeTag(ThemeMode.LIGHT)).assertIsSelected()
        onNodeWithTag(settingsModeTag(ThemeMode.DARK)).performClick()
        onNodeWithTag(settingsAccentTag(AccentColor.ROSA)).performClick()
        assertEquals(ThemeMode.DARK, mode)
        assertEquals(AccentColor.ROSA, accent)
    }

    @Test fun sgdbKeySaveAndRemove() = runComposeUiTest {
        val secrets = InMemorySecretStore()
        setContent {
            LogrosTheme {
                SettingsScreen(
                    appearance = Appearance(), onMode = {}, onAccent = {}, secrets = secrets,
                    appScope = rememberCoroutineScope(),
                    lastSyncText = "Nunca", onSyncNow = {}, accounts = {},
                )
            }
        }
        onNodeWithTag(SETTINGS_SGDB_REMOVE_TAG).assertDoesNotExist()
        onNodeWithTag(SETTINGS_SGDB_EDIT_TAG).performScrollTo().performClick()
        onNodeWithTag(SETTINGS_SGDB_FIELD_TAG).performTextInput("abc123")
        onNodeWithTag(SETTINGS_SGDB_SAVE_TAG).performClick()
        waitUntil(timeoutMillis = 2_000) { runBlocking { secrets.get(SecretKeys.SGDB_API_KEY) } == "abc123" }
        waitUntil(timeoutMillis = 2_000) {
            runCatching { onNodeWithTag(SETTINGS_SGDB_REMOVE_TAG).assertIsEnabled() }.isSuccess
        }
        onNodeWithTag(SETTINGS_SGDB_REMOVE_TAG).performScrollTo().performClick()
        waitUntil(timeoutMillis = 2_000) { runBlocking { secrets.get(SecretKeys.SGDB_API_KEY) } == null }
        assertNull(runBlocking { secrets.get(SecretKeys.SGDB_API_KEY) })
    }

    @Test fun settingsShowsInvalidKeyStatus() = runComposeUiTest {
        setContent {
            LogrosTheme {
                SettingsScreen(
                    appearance = Appearance(), onMode = {}, onAccent = {}, secrets = InMemorySecretStore().also { runBlocking { it.put(SecretKeys.SGDB_API_KEY, "k") } },
                    appScope = rememberCoroutineScope(), lastSyncText = "Nunca", onSyncNow = {}, accounts = {},
                    sgdbStatus = ArtStatus.INVALID_KEY, onSgdbKeyChanged = {},
                )
            }
        }
        waitUntil(timeoutMillis = 2_000) { onAllNodesWithText("Clave no válida").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Clave no válida").assertExists()
    }

    @Test fun savingKeyCallsBack() = runComposeUiTest {
        var changed = 0
        setContent {
            LogrosTheme {
                SettingsScreen(
                    appearance = Appearance(), onMode = {}, onAccent = {}, secrets = InMemorySecretStore(),
                    appScope = rememberCoroutineScope(), lastSyncText = "Nunca", onSyncNow = {}, accounts = {},
                    sgdbStatus = null, onSgdbKeyChanged = { changed++ },
                )
            }
        }
        onNodeWithTag(SETTINGS_SGDB_EDIT_TAG).performScrollTo().performClick()
        onNodeWithTag(SETTINGS_SGDB_FIELD_TAG).performTextInput("abc123")
        onNodeWithTag(SETTINGS_SGDB_SAVE_TAG).performClick()
        waitUntil(timeoutMillis = 2_000) { changed >= 1 }
        waitForIdle()
        assertEquals(1, changed)
    }

    @Test fun focusPartAccountsFocusesAccounts() = runComposeUiTest {
        setContent {
            LogrosTheme {
                SettingsScreen(
                    appearance = Appearance(), onMode = {}, onAccent = {}, secrets = InMemorySecretStore(),
                    appScope = rememberCoroutineScope(),
                    lastSyncText = "Nunca", onSyncNow = {},
                    accounts = { Column { PadButton("Vincular", onClick = {}) } },
                    focusPart = SettingsPart.ACCOUNTS,
                )
            }
        }
        waitUntil(timeoutMillis = 2_000) {
            onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()
                ?.config?.getOrNull(SemanticsProperties.Text)?.map { it.text } == listOf("Vincular")
        }
    }

    @Test fun initialFocusIsSelectedMode() = runComposeUiTest {
        setContent {
            LogrosTheme {
                SettingsScreen(
                    appearance = Appearance(ThemeMode.DARK), onMode = {}, onAccent = {}, secrets = InMemorySecretStore(),
                    appScope = rememberCoroutineScope(),
                    lastSyncText = "Nunca", onSyncNow = {}, accounts = {},
                )
            }
        }
        waitUntil(timeoutMillis = 2_000) { onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(settingsModeTag(ThemeMode.DARK)).assertIsSelected()
        assertEquals(1, onAllNodes(isFocused()).fetchSemanticsNodes().size)
        onNodeWithTag(settingsModeTag(ThemeMode.DARK)).assertIsFocused()
    }

    @Test fun syncNowCallsBack() = runComposeUiTest {
        var synced = 0
        setContent {
            LogrosTheme {
                SettingsScreen(
                    appearance = Appearance(), onMode = {}, onAccent = {}, secrets = InMemorySecretStore(),
                    appScope = rememberCoroutineScope(),
                    lastSyncText = "Hace 5 min", onSyncNow = { synced++ }, accounts = {},
                )
            }
        }
        onNodeWithText("Hace 5 min").performScrollTo().assertExists()
        onNodeWithTag(SETTINGS_SYNC_NOW_TAG).performScrollTo().performClick()
        assertEquals(1, synced)
    }

    @Test fun blankSgdbKeyIsNotStoredAndSaveStaysFocusable() = runComposeUiTest {
        val secrets = InMemorySecretStore()
        setContent {
            LogrosTheme {
                SettingsScreen(
                    appearance = Appearance(), onMode = {}, onAccent = {}, secrets = secrets,
                    appScope = rememberCoroutineScope(),
                    lastSyncText = "Nunca", onSyncNow = {}, accounts = {},
                )
            }
        }
        onNodeWithTag(SETTINGS_SGDB_EDIT_TAG).performScrollTo().performClick()
        onNodeWithTag(SETTINGS_SGDB_FIELD_TAG).performTextInput("   ")
        onNodeWithTag(SETTINGS_SGDB_SAVE_TAG).performClick()
        waitForIdle()
        assertNull(runBlocking { secrets.get(SecretKeys.SGDB_API_KEY) })
        onNodeWithTag(SETTINGS_SGDB_SAVE_TAG).assertIsNotEnabled()
        onNodeWithTag(SETTINGS_SGDB_SAVE_TAG).requestFocus()
        onNodeWithTag(SETTINGS_SGDB_SAVE_TAG).assertIsFocused()
    }

    @Test fun storedKeyIsNeverShownInConnectionEditor() = runComposeUiTest {
        val secrets = object : SecretStore {
            private val inner = InMemorySecretStore()
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            override suspend fun get(key: String): String? { gate.await(); return inner.get(key) }
            override suspend fun put(key: String, value: String) = inner.put(key, value)
            override suspend fun remove(key: String) = inner.remove(key)
        }
        runBlocking { secrets.put(SecretKeys.SGDB_API_KEY, "guardada") }
        setContent {
            LogrosTheme {
                SettingsScreen(
                    appearance = Appearance(), onMode = {}, onAccent = {}, secrets = secrets,
                    appScope = rememberCoroutineScope(),
                    lastSyncText = "Nunca", onSyncNow = {}, accounts = {},
                )
            }
        }
        onNodeWithTag(SETTINGS_SGDB_FIELD_TAG).assertDoesNotExist()
        onNodeWithTag(SETTINGS_SGDB_EDIT_TAG).assertIsNotEnabled()
        secrets.gate.complete(Unit)
        waitUntil(timeoutMillis = 2_000) { onAllNodesWithText("Conectado").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(SETTINGS_SGDB_EDIT_TAG).performScrollTo().performClick()
        onNodeWithTag(SETTINGS_SGDB_FIELD_TAG)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
    }

    /** Un almacén que no termina de guardar ni de quitar hasta que se abre [gate]. */
    private class SlowSecrets : SecretStore {
        val inner = InMemorySecretStore()
        val gate = CompletableDeferred<Unit>()
        override suspend fun get(key: String): String? = inner.get(key)
        override suspend fun put(key: String, value: String) { gate.await(); inner.put(key, value) }
        override suspend fun remove(key: String) { gate.await(); inner.remove(key) }
    }

    /**
     * Pulsar Guardar (o Quitar) y salir de Ajustes enseguida: la clave se guarda (o se quita) igual, y el aviso de clave
     * cambiada (que borra el estado viejo y pide la sincronización) llega después, porque todo corre en el ámbito de la
     * app y no en el de la pantalla.
     */
    @Test fun sgdbSaveAndRemoveSurviveLeavingSettings() {
        for (save in listOf(true, false)) {
            val secrets = SlowSecrets()
            val changed = AtomicInteger()
            if (!save) runBlocking { secrets.inner.put(SecretKeys.SGDB_API_KEY, "guardada") }
            val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                runComposeUiTest {
                    var shown by mutableStateOf(true)
                    setContent {
                        LogrosTheme {
                            if (shown) {
                                SettingsScreen(
                                    appearance = Appearance(), onMode = {}, onAccent = {}, secrets = secrets,
                                    appScope = appScope, lastSyncText = "Nunca", onSyncNow = {}, accounts = {},
                                    onSgdbKeyChanged = { changed.incrementAndGet() },
                                )
                            }
                        }
                    }
                    if (save) {
                        onNodeWithTag(SETTINGS_SGDB_EDIT_TAG).performScrollTo().performClick()
                        onNodeWithTag(SETTINGS_SGDB_FIELD_TAG).performTextInput("abc123")
                        onNodeWithTag(SETTINGS_SGDB_SAVE_TAG).performClick()
                    } else {
                        waitUntil(timeoutMillis = 2_000) {
                            runCatching { onNodeWithTag(SETTINGS_SGDB_REMOVE_TAG).assertIsEnabled() }.isSuccess
                        }
                        onNodeWithTag(SETTINGS_SGDB_REMOVE_TAG).performScrollTo().performClick()
                    }
                    waitForIdle()
                    shown = false
                    waitForIdle()
                    assertEquals(0, changed.get(), "aviso antes de guardar (save=$save)")
                    secrets.gate.complete(Unit)
                    val expected = if (save) "abc123" else null
                    waitUntil(timeoutMillis = 2_000) { runBlocking { secrets.inner.get(SecretKeys.SGDB_API_KEY) } == expected }
                    waitUntil(timeoutMillis = 2_000) { changed.get() == 1 }
                }
            } finally {
                appScope.cancel()
            }
        }
    }

    /**
     * Elegir otro modo sin el mando (un toque en la pantalla, que no mueve el foco) no se lleva el foco del mando si
     * estaba en otro sitio: el foco inicial (el modo elegido al entrar) se pide una sola vez. En escritorio el clic del
     * ratón ya enfoca lo pulsado por sí mismo; aquí el modo cambia sin tocar el foco.
     */
    @Test fun choosingModeWithoutPadDoesNotPullFocus() = runComposeUiTest {
        var appearance by mutableStateOf(Appearance(ThemeMode.SYSTEM))
        setContent {
            LogrosTheme {
                SettingsScreen(
                    appearance = appearance, onMode = { appearance = appearance.copy(mode = it) }, onAccent = {},
                    secrets = InMemorySecretStore(), appScope = rememberCoroutineScope(), lastSyncText = "Nunca",
                    onSyncNow = {}, accounts = {},
                )
            }
        }
        waitUntil(timeoutMillis = 2_000) {
            runCatching { onNodeWithTag(settingsModeTag(ThemeMode.SYSTEM)).assertIsFocused() }.isSuccess
        }
        onNodeWithTag(SETTINGS_SYNC_NOW_TAG).requestFocus()
        onNodeWithTag(SETTINGS_SYNC_NOW_TAG).assertIsFocused()
        appearance = appearance.copy(mode = ThemeMode.DARK)
        waitForIdle()
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
        onNodeWithTag(settingsModeTag(ThemeMode.DARK)).assertIsSelected()
        onNodeWithTag(SETTINGS_SYNC_NOW_TAG).assertIsFocused()
    }

    /** Algún píxel junto a [tag], fuera de sus bordes (hasta [reach] dp), es [color]. */
    private fun ComposeUiTest.colorAround(tag: String, color: Color, reach: Dp = 8.dp): Boolean {
        val img = onRoot().captureToImage().toPixelMap()
        val b = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        val maxPx = with(density) { reach.toPx() }.toInt()
        val cx = b.center.x.toInt()
        val cy = b.center.y.toInt()
        fun near(x: Int, y: Int): Boolean {
            if (x !in 0 until img.width || y !in 0 until img.height) return false
            val c = img[x, y]
            return abs(c.red - color.red) < 0.06f && abs(c.green - color.green) < 0.06f && abs(c.blue - color.blue) < 0.06f
        }
        return (1..maxPx).any { d ->
            near(b.right.toInt() + d, cy) || near(b.left.toInt() - d, cy) ||
                near(cx, b.bottom.toInt() + d) || near(cx, b.top.toInt() - d)
        }
    }

    /**
     * El acento elegido lleva un anillo fuera de la muestra, separado de ella, en el color del texto: en claro el trazo
     * del acento es su mismo relleno y un borde encima no se vería.
     */
    @Test fun selectedAccentHasRingInBothModes() {
        for (dark in listOf(false, true)) {
            runComposeUiTest {
                setContent {
                    LogrosTheme(dark = dark) {
                        SettingsScreen(
                            appearance = Appearance(if (dark) ThemeMode.DARK else ThemeMode.LIGHT, AccentColor.MORADO),
                            onMode = {}, onAccent = {}, secrets = InMemorySecretStore(),
                            appScope = rememberCoroutineScope(), lastSyncText = "Nunca",
                            onSyncNow = {}, accounts = {},
                        )
                    }
                }
                waitForIdle()
                val ring = paletteFor(dark, AccentColor.MORADO).text
                assertTrue(colorAround(settingsAccentTag(AccentColor.MORADO), ring), "sin anillo dark=$dark")
                assertFalse(colorAround(settingsAccentTag(AccentColor.AZUL), ring), "anillo en uno no elegido dark=$dark")
            }
        }
    }

    /** Con el AccountsCard real y sin plataforma indicada, el foco va al botón de la primera fila (RetroAchievements). */
    @Test fun accountsFocusStartsOnFirstRowButton() = openTestCore().use { core ->
        runComposeUiTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val secrets = InMemorySecretStore()
            val engine = FakeSyncEngine()
            val accountService = FakeAccountService()
            var opened = ""
            try {
                setContent {
                    LogrosTheme {
                        SettingsScreen(
                            appearance = Appearance(), onMode = {}, onAccent = {}, secrets = secrets,
                            appScope = rememberCoroutineScope(),
                            lastSyncText = "Nunca", onSyncNow = {}, focusPart = SettingsPart.ACCOUNTS,
                            accounts = {
                                AccountsCard(
                                    repo = core.achievements, engine = engine, secrets = secrets,
                                    accountService = accountService, appScope = scope,
                                    onLinkRa = { opened = "ra" }, onLinkSteam = { opened = "steam" },
                                    onLinkPsn = { opened = "psn" }, onLinkXbox = { opened = "xbox" },
                                )
                            },
                        )
                    }
                }
                waitUntil(timeoutMillis = 2_000) { onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
                onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
                waitForIdle()
                assertEquals("ra", opened)
            } finally {
                runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            }
        }
    }

    @Test fun sgdbSavedCollapsesFieldShowsLinkAndDownloadButton() = runComposeUiTest {
        val secrets = InMemorySecretStore().also { runBlocking { it.put(SecretKeys.SGDB_API_KEY, "secreto") } }
        var downloadCalls = 0
        setContent {
            LogrosTheme {
                SettingsScreen(
                    appearance = Appearance(),
                    onMode = {},
                    onAccent = {},
                    secrets = secrets,
                    appScope = rememberCoroutineScope(),
                    lastSyncText = "Nunca",
                    onSyncNow = {},
                    onDownloadArt = { downloadCalls++ },
                    accounts = {},
                )
            }
        }
        waitUntil(timeoutMillis = 2_000) { onAllNodesWithText("Conectado").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(SETTINGS_SGDB_LINK_TAG).assertExists()
        onNodeWithTag(SETTINGS_SGDB_FIELD_TAG).assertDoesNotExist()
        onNodeWithTag(SETTINGS_SGDB_DOWNLOAD_TAG).performScrollTo().performClick()
        assertEquals(1, downloadCalls)
        onNodeWithTag(SETTINGS_SGDB_EDIT_TAG).performScrollTo().performClick()
        onNodeWithTag(SETTINGS_SGDB_FIELD_TAG).assertExists()
    }

    @Test fun settingsExposesIntervalWithoutLocalDiagnostics() = runComposeUiTest {
        var pickedInterval: SyncInterval? = null
        setContent {
            LogrosTheme {
                SettingsScreen(
                    appearance = Appearance(),
                    onMode = {},
                    onAccent = {},
                    secrets = InMemorySecretStore(),
                    appScope = rememberCoroutineScope(),
                    lastSyncText = "Hace 1 min",
                    onSyncNow = {},
                    accounts = {},
                    preferences = UserPreferences(syncInterval = SyncInterval.HOURS_2),
                    onSyncInterval = { pickedInterval = it },
                )
            }
        }
        onNodeWithText("Preferencias de perfil").assertDoesNotExist()
        onNodeWithTag(settingsSyncIntervalTag(SyncInterval.MANUAL)).performScrollTo().performClick()
        assertEquals(SyncInterval.MANUAL, pickedInterval)
        onNodeWithText("Base de datos local").assertDoesNotExist()
    }
}
