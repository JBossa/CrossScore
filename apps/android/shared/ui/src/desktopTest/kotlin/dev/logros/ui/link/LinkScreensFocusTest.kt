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
import dev.logros.data.link.LinkResult
import dev.logros.ui.testing.FakeAccountService
import dev.logros.ui.theme.LogrosTheme
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals

/** Las pantallas de vincular ponen su foco inicial y no lo pierden mientras validan (con mando, sin foco no hay teclas). */
@OptIn(ExperimentalTestApi::class)
class LinkScreensFocusTest {
    private fun ComposeUiTest.focusedTexts(): List<String>? =
        onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()?.config?.getOrNull(SemanticsProperties.Text)?.map { it.text }

    private fun ComposeUiTest.show(content: @Composable () -> Unit) = setContent { LogrosTheme { content() } }

    @Test fun steamStartsOnProfileFieldAndKeepsFocusWhileValidating() = runComposeUiTest {
        val gate = CompletableDeferred<LinkResult>()
        val vm = SteamLinkViewModel(FakeAccountService(onLinkSteam = { _, _ -> gate.await() })) {}
        show { SteamLinkScreen(vm, onBack = {}) }
        waitUntil(timeoutMillis = 1_000) { onAllNodes(isFocused() and hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        onNode(isFocused()).performTextInput("perfil")
        onNodeWithText("Clave de Steam Web API").performTextInput("clave")
        onNodeWithText("Vincular").requestFocus()
        waitUntil(timeoutMillis = 10_000) { focusedTexts() == listOf("Vincular") }
        onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        // Validando (linkSteam espera): el botón queda atenuado pero enfocado.
        assertEquals(listOf("Vincular"), focusedTexts())
        gate.complete(LinkResult.Ok)
    }

    @Test fun psnStartsFocusedOnFirstButton() = runComposeUiTest {
        val vm = PsnLinkViewModel(FakeAccountService()) {}
        show { PsnLinkScreen(vm, onBack = {}) }
        // En escritorio no hay inicio de sesión web: el primero es "Abrir playstation.com".
        waitUntil(timeoutMillis = 1_000) { focusedTexts() == listOf("Abrir playstation.com") }
    }

    @Test fun xboxStartsFocusedOnSignIn() = runComposeUiTest {
        val vm = XboxLinkViewModel(FakeAccountService()) {}
        show { XboxLinkScreen(vm, onBack = {}) }
        waitUntil(timeoutMillis = 1_000) { focusedTexts() == listOf("Iniciar sesión con Microsoft") }
    }
}
