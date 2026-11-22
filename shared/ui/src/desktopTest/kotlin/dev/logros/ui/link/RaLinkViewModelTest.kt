package dev.logros.ui.link

import dev.logros.core.connector.ConnectorError
import dev.logros.core.connector.GameDetail
import dev.logros.core.connector.GameSummary
import dev.logros.core.connector.PlatformConnector
import dev.logros.core.model.Account
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.secrets.InMemorySecretStore
import dev.logros.data.secrets.SecretKeys
import dev.logros.data.secrets.SecretStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private class FakeConnector(private val profile: () -> Account) : PlatformConnector {
    override val platform = Platform.RETROACHIEVEMENTS
    override suspend fun fetchProfile(): Account = profile()
    override suspend fun fetchGames(): List<GameSummary> = error("no usado")
    override suspend fun fetchGameDetail(game: GameKey): GameDetail = error("no usado")
}

private fun account() = Account(Platform.RETROACHIEVEMENTS, "1", "user", null, emptyMap())

class RaLinkViewModelTest {
    private fun vm(
        secrets: InMemorySecretStore,
        calls: MutableList<Pair<String, String>> = mutableListOf(),
        onLinked: suspend () -> Unit = {},
        profile: () -> Account = { account() },
    ) = RaLinkViewModel(secrets, { u, k -> calls += u to k; FakeConnector(profile) }, onLinked)

    @Test
    fun linkSavesSecretsOnlyWhenProfileFetchSucceeds() = runTest {
        val secrets = InMemorySecretStore()
        var linked = false
        val result = vm(secrets, onLinked = { linked = true }) {
            throw ConnectorError.Unauthorized("Usuario o clave de RetroAchievements inválidos")
        }.link("user", "key")
        assertEquals(LinkResult.Error("Usuario o clave de RetroAchievements inválidos"), result)
        assertNull(secrets.get(SecretKeys.RA_USERNAME))
        assertNull(secrets.get(SecretKeys.RA_API_KEY))
        assertEquals(false, linked)
    }

    @Test
    fun linkSuccessSavesAndTriggersSync() = runTest {
        val secrets = InMemorySecretStore()
        val calls = mutableListOf<Pair<String, String>>()
        var linked = false
        val result = vm(secrets, calls, onLinked = { linked = true }).link("  user ", " key\n")
        assertEquals(LinkResult.Ok, result)
        assertEquals("user", secrets.get(SecretKeys.RA_USERNAME))
        assertEquals("key", secrets.get(SecretKeys.RA_API_KEY))
        assertEquals(listOf("user" to "key"), calls)
        assertEquals(true, linked)
    }

    @Test
    fun emptyInputFailsWithoutNetwork() = runTest {
        val secrets = InMemorySecretStore()
        val calls = mutableListOf<Pair<String, String>>()
        val msg = LinkResult.Error("Escribe tu usuario y tu clave web de RetroAchievements")
        val v = vm(secrets, calls)
        assertEquals(msg, v.link("  ", "key"))
        assertEquals(msg, v.link("user", ""))
        assertEquals(emptyList(), calls)
        assertNull(secrets.get(SecretKeys.RA_USERNAME))
    }

    @Test
    fun networkErrorHasSpanishMessage() = runTest {
        val secrets = InMemorySecretStore()
        val result = vm(secrets) { throw ConnectorError.Network(RuntimeException("boom")) }.link("u", "k")
        assertEquals(LinkResult.Error("Sin conexión. Revisa tu internet e inténtalo de nuevo."), result)
        assertNull(secrets.get(SecretKeys.RA_API_KEY))
    }

    @Test
    fun otherErrorsAreGenericAndNeverLeakTheKey() = runTest {
        val secrets = InMemorySecretStore()
        val result = vm(secrets) { throw IllegalStateException("url con key=SECRETO") }.link("u", "SECRETO")
        assertEquals(LinkResult.Error("No se pudo validar la cuenta. Inténtalo de nuevo."), result)
        assertNull(secrets.get(SecretKeys.RA_API_KEY))
    }

    @Test
    fun secretStoreFailureAfterValidationReturnsErrorInsteadOfCrashing() = runTest {
        val backing = InMemorySecretStore()
        val failing = object : SecretStore by backing {
            override suspend fun put(key: String, value: String) {
                if (key == SecretKeys.RA_API_KEY) throw IllegalStateException("Keystore roto")
                backing.put(key, value)
            }
        }
        var linked = false
        val result = RaLinkViewModel(failing, { _, _ -> FakeConnector { account() } }) { linked = true }
            .link("user", "SECRETO")
        assertEquals(LinkResult.Error("No se pudo guardar la cuenta. Inténtalo de nuevo."), result)
        assertEquals(false, linked)
        // No queda una cuenta a medio guardar.
        assertNull(backing.get(SecretKeys.RA_USERNAME))
        assertNull(backing.get(SecretKeys.RA_API_KEY))
    }

    @Test
    fun onLinkedSyncSurvivesCallerCancellation() = runTest {
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val gate = CompletableDeferred<Unit>()
        val done = CompletableDeferred<Unit>()
        var marked = false
        val handler = onLinkedHandler(appScope, { gate.await(); done.complete(Unit) }) { marked = true }
        val callerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        callerScope.launch { handler() }.join()
        callerScope.cancel() // la pantalla de vincular sale de composición
        gate.complete(Unit)
        withTimeout(5000) { done.await() }
        assertEquals(true, marked)
        appScope.cancel()
    }
}
