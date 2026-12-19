package dev.logros.ui.settings

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import dev.logros.core.rust.testing.openTestCore
import dev.logros.data.secrets.InMemorySecretStore
import dev.logros.data.settings.InMemorySettingsStore
import dev.logros.ui.AppContent
import dev.logros.ui.nav.Dest
import dev.logros.ui.nav.Navigator
import dev.logros.ui.nav.Section
import dev.logros.ui.shell.AppShell
import dev.logros.ui.shell.CRASH_NOTICE_TAG
import dev.logros.ui.shell.CRASH_NOTICE_TEXT
import dev.logros.ui.shell.SidebarSync
import dev.logros.ui.shell.SyncDot
import dev.logros.ui.testing.FakeAccountService
import dev.logros.ui.testing.FakeSyncEngine
import dev.logros.ui.theme.LogrosTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class LogSettingsTest {
    private class FakeLogSharing : LogSharing {
        var calls = 0
        override fun shareLatest() {
            calls++
        }
    }

    @Test
    fun verbose_toggle_persists_log_level() = openTestCore().use { core ->
        val settings = InMemorySettingsStore()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            runComposeUiTest {
                val navigator = Navigator(Dest.Settings)
                setContent {
                    AppContent(
                        repo = core.achievements,
                        engine = FakeSyncEngine(),
                        accountService = FakeAccountService(),
                        secrets = InMemorySecretStore(),
                        settings = settings,
                        appScope = scope,
                        cache = null,
                        navigator = navigator,
                        prefs = core.preferences,
                        tierLists = core.tierLists,
                        logSharing = FakeLogSharing(),
                    )
                }
                onNodeWithText("Registros").performScrollTo().assertExists()
                onNodeWithText("Registro detallado").performScrollTo().assertExists()
                onNodeWithText("Guarda más detalles para diagnosticar problemas. Ocupa más espacio.")
                    .performScrollTo()
                    .assertExists()

                onNodeWithTag(SETTINGS_LOG_VERBOSE_TAG).performScrollTo().performClick()
                waitUntil(timeoutMillis = 2_000) {
                    runBlocking { settings.observe("log.level").first() } == "debug"
                }
                assertEquals("debug", runBlocking { settings.observe("log.level").first() })

                onNodeWithTag(SETTINGS_LOG_VERBOSE_TAG).performScrollTo().performClick()
                waitUntil(timeoutMillis = 2_000) {
                    runBlocking { settings.observe("log.level").first() } == "info"
                }
                assertEquals("info", runBlocking { settings.observe("log.level").first() })
            }
        } finally {
            runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        }
    }

    @Test
    fun share_logs_calls_port() = openTestCore().use { core ->
        val sharing = FakeLogSharing()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            runComposeUiTest {
                val navigator = Navigator(Dest.Settings)
                setContent {
                    AppContent(
                        repo = core.achievements,
                        engine = FakeSyncEngine(),
                        accountService = FakeAccountService(),
                        secrets = InMemorySecretStore(),
                        settings = InMemorySettingsStore(),
                        appScope = scope,
                        cache = null,
                        navigator = navigator,
                        prefs = core.preferences,
                        tierLists = core.tierLists,
                        logSharing = sharing,
                    )
                }
                onNodeWithText("Compartir registros").performScrollTo().performClick()
                assertEquals(1, sharing.calls)
            }
        } finally {
            runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        }
    }

    @Test
    fun crash_notice_shown_once() = runComposeUiTest {
        var dismissed = 0
        var crashNotice by mutableStateOf(true)
        var recompositionTick by mutableStateOf(0)
        setContent {
            LogrosTheme {
                // Fuerza una recomposición posterior tras descartar para verificar que el aviso no reaparece.
                @Suppress("UNUSED_VARIABLE")
                val tick = recompositionTick
                AppShell(
                    section = Section.HOME,
                    enabled = Section.entries.toSet(),
                    onSection = {},
                    profiles = emptyList(),
                    currentProfile = null,
                    onProfile = {},
                    onAddProfile = {},
                    sync = SidebarSync("Nunca", SyncDot.NEVER),
                    onSync = {},
                    hints = emptyList(),
                    crashNotice = crashNotice,
                    onDismissCrashNotice = {
                        dismissed++
                        crashNotice = false
                    },
                ) {
                    Text("contenido")
                }
            }
        }
        val expectedText =
            "La app se cerró inesperadamente la última vez. Los registros están en Ajustes → Registros."
        assertEquals(expectedText, CRASH_NOTICE_TEXT)
        onNodeWithText(expectedText).assertIsDisplayed()
        onNodeWithTag(CRASH_NOTICE_TAG).performClick()
        waitForIdle()
        assertEquals(1, dismissed)
        onNodeWithText(expectedText).assertDoesNotExist()

        recompositionTick++
        waitForIdle()
        onNodeWithText(expectedText).assertDoesNotExist()
    }
}
