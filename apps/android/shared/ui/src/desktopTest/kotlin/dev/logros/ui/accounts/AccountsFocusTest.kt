package dev.logros.ui.accounts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.input.key.Key
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.core.connector.GameDetail
import dev.logros.core.connector.GameSummary
import dev.logros.core.connector.PlatformConnector
import dev.logros.core.model.Account
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.repo.SqlAchievementRepository
import dev.logros.data.secrets.InMemorySecretStore
import dev.logros.data.sync.SyncEngine
import dev.logros.ui.link.AccountLinker
import dev.logros.ui.link.RaLinkScreen
import dev.logros.ui.link.RaLinkViewModel
import dev.logros.ui.settings.Appearance
import dev.logros.ui.settings.SettingsPart
import dev.logros.ui.settings.SettingsScreen
import dev.logros.ui.nav.Section
import dev.logros.ui.shell.AppShell
import dev.logros.ui.shell.NEVER_SYNCED_TEXT
import dev.logros.ui.shell.SidebarSync
import dev.logros.ui.shell.SyncDot
import dev.logros.ui.theme.LogrosTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class AccountsFocusTest {
    /** Conector que se queda en fetchGames hasta abrir [gate]: la sincronización queda en curso. */
    private class GatedConnector : PlatformConnector {
        override val platform = Platform.PSN
        val gate = CompletableDeferred<Unit>()
        override suspend fun fetchProfile() = Account(platform, "u", "user", null, emptyMap())
        override suspend fun fetchGames(): List<GameSummary> {
            gate.await()
            return emptyList()
        }
        override suspend fun fetchGameDetail(game: GameKey): GameDetail = error("no usado")
    }

    private class Env(val scope: CoroutineScope) {
        val connector = GatedConnector()
        val repo = SqlAchievementRepository(
            LogrosDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { LogrosDatabase.Schema.create(it) }),
        )
        val secrets = InMemorySecretStore()
        val engine = SyncEngine({ listOf(connector) }, repo)
        val linker = AccountLinker(secrets, repo, runExclusive = { it() }, onLinked = {})
    }

    private fun withEnv(block: ComposeUiTest.(Env) -> Unit) = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val env = Env(scope)
        try {
            block(env)
        } finally {
            env.connector.gate.complete(Unit)
            scope.cancel()
        }
    }

    /** Cuentas y la pantalla de vincular RA dentro del armazón, con la navegación mínima entre ambas. */
    private fun ComposeUiTest.accountsAndLink(env: Env) = setContent {
        LogrosTheme {
            var linking by remember { mutableStateOf(false) }
            AppShell(
                section = Section.SETTINGS, enabled = Section.entries.toSet(), onSection = {},
                profiles = emptyList(), currentProfile = null, onProfile = {}, onAddProfile = {},
                sync = SidebarSync(NEVER_SYNCED_TEXT, SyncDot.NEVER), onSync = {}, hints = emptyList(),
            ) {
                if (linking) {
                    RaLinkScreen(RaLinkViewModel({ _, _ -> error("sin red en pruebas") }, env.linker), onBack = { linking = false })
                } else {
                    SettingsOver(env) { linking = true }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun SettingsOver(env: Env, onLinkRa: () -> Unit) = SettingsScreen(
        appearance = Appearance(), onMode = {}, onAccent = {}, secrets = env.secrets, appScope = env.scope,
        lastSyncText = "Nunca", onSyncNow = { env.scope.launch { env.engine.syncAll() } }, focusPart = SettingsPart.ACCOUNTS,
        accounts = {
            AccountsCard(
                repo = env.repo, engine = env.engine, secrets = env.secrets, linker = env.linker,
                appScope = env.scope,
                onLinkRa = onLinkRa, onLinkSteam = {}, onLinkPsn = {}, onLinkXbox = {},
            )
        },
    )

    private fun ComposeUiTest.focusedTexts(): List<String>? =
        onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()
            ?.config?.getOrNull(SemanticsProperties.Text)?.map { it.text }

    /** Antes de que el respaldo de foco del armazón pueda actuar. */
    private fun ComposeUiTest.waitFocusedText(text: String) =
        waitUntil(timeoutMillis = 1_000) { focusedTexts() == listOf(text) }

    @Test fun accountsStartsFocusedOnFirstLinkButton() = withEnv { env ->
        accountsAndLink(env)
        waitFocusedText("Vincular")
        // El primero es el de RetroAchievements: al pulsarlo se abre su pantalla.
        onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Vincular RetroAchievements").fetchSemanticsNodes().isNotEmpty() }
    }

    /** Y (o Sincronizar ahora) desactiva las acciones de Cuentas: el botón enfocado sigue enfocado y no hace nada. */
    @Test fun syncStartedKeepsFocusOnTheFocusedButton() = withEnv { env ->
        var opened = 0
        setContent {
            LogrosTheme {
                AppShell(
                    section = Section.SETTINGS, enabled = Section.entries.toSet(), onSection = {},
                    profiles = emptyList(), currentProfile = null, onProfile = {}, onAddProfile = {},
                    sync = SidebarSync(NEVER_SYNCED_TEXT, SyncDot.NEVER), onSync = {}, hints = emptyList(),
                ) {
                    SettingsOver(env) { opened++ }
                }
            }
        }
        waitFocusedText("Vincular")
        env.scope.launch { env.engine.syncAll() }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(WAITING_FOR_SYNC_MESSAGE).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertEquals(listOf("Vincular"), focusedTexts())
        onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(0, opened)
        assertEquals(listOf("Vincular"), focusedTexts())
    }

    /** Pulsar Sincronizar ahora: el botón sigue enfocado mientras sincroniza. */
    @Test fun syncButtonKeepsFocusWhileSyncing() = withEnv { env ->
        accountsAndLink(env)
        waitFocusedText("Vincular")
        onNodeWithText("Sincronizar ahora").requestFocus()
        waitUntil(timeoutMillis = 10_000) { focusedTexts() == listOf("Sincronizar ahora") }
        onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(WAITING_FOR_SYNC_MESSAGE).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertEquals(listOf("Sincronizar ahora"), focusedTexts())
    }

    /** Abrir una pantalla de vincular deja el foco en su primer campo; volver lo deja en el botón de esa plataforma. */
    @Test fun linkScreenGetsFocusAndBackReturnsToItsButton() = withEnv { env ->
        accountsAndLink(env)
        waitFocusedText("Vincular")
        onNode(isFocused()).performClick()
        waitUntil(timeoutMillis = 1_000) { onAllNodes(isFocused() and hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithText("Volver")[0].performClick()
        waitFocusedText("Vincular")
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Vincular RetroAchievements").fetchSemanticsNodes().isEmpty() }
    }
}
