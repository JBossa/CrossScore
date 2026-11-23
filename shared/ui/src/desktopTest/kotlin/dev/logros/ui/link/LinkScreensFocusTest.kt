package dev.logros.ui.link

import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.connectors.psn.PsnAuth
import dev.logros.connectors.xbox.XboxAuth
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.repo.SqlAchievementRepository
import dev.logros.data.secrets.InMemorySecretStore
import dev.logros.ui.theme.LogrosTheme
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals

/** Las pantallas de vincular ponen su foco inicial y no lo pierden mientras validan (con mando, sin foco no hay teclas). */
@OptIn(ExperimentalTestApi::class)
class LinkScreensFocusTest {
    private fun linker() = AccountLinker(
        InMemorySecretStore(),
        SqlAchievementRepository(LogrosDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { LogrosDatabase.Schema.create(it) })),
        { it() },
        {},
    )

    /** Sin red: cualquier petición falla. */
    private fun noNetwork() = HttpClient(MockEngine { error("sin red en pruebas") })

    private fun ComposeUiTest.focusedTexts(): List<String>? =
        onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()?.config?.getOrNull(SemanticsProperties.Text)?.map { it.text }

    private fun ComposeUiTest.show(content: @Composable () -> Unit) = setContent { LogrosTheme { content() } }

    @Test fun steamStartsOnProfileFieldAndKeepsFocusWhileValidating() = runComposeUiTest {
        val gate = CompletableDeferred<String>()
        val vm = SteamLinkViewModel(
            resolve = { _, _ -> gate.await() },
            connectorFactory = { _, _ -> error("no usado") },
            linker = linker(),
        )
        show { SteamLinkScreen(vm, onBack = {}) }
        waitUntil(timeoutMillis = 1_000) { onAllNodes(isFocused() and hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        onNode(isFocused()).performTextInput("perfil")
        onNodeWithText("Clave de Steam Web API").performTextInput("clave")
        onNodeWithText("Vincular").requestFocus()
        waitUntil(timeoutMillis = 10_000) { focusedTexts() == listOf("Vincular") }
        onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        // Validando (resolve espera): el botón queda atenuado pero enfocado.
        assertEquals(listOf("Vincular"), focusedTexts())
        gate.complete("765")
    }

    @Test fun psnStartsFocusedOnFirstButton() = runComposeUiTest {
        val vm = PsnLinkViewModel(PsnAuth(noNetwork()), { error("no usado") }, linker())
        show { PsnLinkScreen(vm, onBack = {}) }
        // En escritorio no hay inicio de sesión web: el primero es "Abrir playstation.com".
        waitUntil(timeoutMillis = 1_000) { focusedTexts() == listOf("Abrir playstation.com") }
    }

    @Test fun xboxStartsFocusedOnSignIn() = runComposeUiTest {
        val vm = XboxLinkViewModel(XboxAuth(noNetwork()), { error("no usado") }, linker())
        show { XboxLinkScreen(vm, onBack = {}) }
        waitUntil(timeoutMillis = 1_000) { focusedTexts() == listOf("Iniciar sesión con Microsoft") }
    }
}
