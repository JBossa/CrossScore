package dev.logros.ui.link

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.connectors.psn.MemoryPsnTokenStore
import dev.logros.connectors.psn.PSN_INVALID_NPSSO_MESSAGE
import dev.logros.connectors.psn.PsnAuth
import dev.logros.connectors.psn.PsnTokenStore
import dev.logros.connectors.psn.PsnTokens
import dev.logros.core.connector.ConnectorError
import dev.logros.core.connector.GameDetail
import dev.logros.core.connector.GameSummary
import dev.logros.core.connector.PlatformConnector
import dev.logros.core.model.Account
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.repo.SqlAchievementRepository
import dev.logros.data.secrets.InMemorySecretStore
import dev.logros.data.secrets.SecretKeys
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

private const val TOKENS_BODY =
    """{"access_token":"ACCESS-1","expires_in":3599,"refresh_token":"REFRESH-1","refresh_token_expires_in":5183999}"""

private class FakePsnConnector(
    private val store: PsnTokenStore,
    private val onProfile: suspend (PsnTokenStore) -> Unit = {},
) : PlatformConnector {
    override val platform = Platform.PSN
    override suspend fun fetchProfile(): Account {
        onProfile(store)
        return Account(Platform.PSN, "acc-1", "jugador", null, emptyMap())
    }
    override suspend fun fetchGames(): List<GameSummary> = emptyList()
    override suspend fun fetchGameDetail(game: GameKey): GameDetail = error("no usado")
}

class PsnLinkViewModelTest {
    private val seenCookies = mutableListOf<String?>()

    private fun vm(
        secrets: InMemorySecretStore,
        authorizeLocation: String = "com.scee.psxandroid.scecompcall://redirect/?code=CODE-1",
        onProfile: suspend (PsnTokenStore) -> Unit = {},
        onLinked: suspend () -> Unit = {},
    ): PsnLinkViewModel {
        val engine = MockEngine { req ->
            if (req.url.encodedPath.endsWith("/authorize")) {
                seenCookies += req.headers[HttpHeaders.Cookie]
                respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, authorizeLocation))
            } else {
                respond(TOKENS_BODY, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        LogrosDatabase.Schema.create(driver)
        return PsnLinkViewModel(
            auth = PsnAuth(HttpClient(engine)),
            connectorFactory = { store -> FakePsnConnector(store, onProfile) },
            linker = AccountLinker(secrets, SqlAchievementRepository(LogrosDatabase(driver)), { it() }, onLinked),
        )
    }

    @Test
    fun emptyNpssoIsRejected() = runTest {
        val secrets = InMemorySecretStore()
        val r = vm(secrets).linkWithNpsso("  \"\" ")
        assertEquals(LinkResult.Error("Pega tu código NPSSO"), r)
        assertEquals(emptyList(), seenCookies)
        assertNull(secrets.get(SecretKeys.PSN_TOKENS))
    }

    @Test
    fun invalidNpssoSavesNothing() = runTest {
        val secrets = InMemorySecretStore()
        var linked = false
        val r = vm(secrets, authorizeLocation = "https://my.account.sony.com/error", onLinked = { linked = true })
            .linkWithNpsso("MALO")
        assertEquals(LinkResult.Error(PSN_INVALID_NPSSO_MESSAGE), r)
        assertNull(secrets.get(SecretKeys.PSN_TOKENS))
        assertFalse(linked)
    }

    @Test
    fun npssoLinkSavesOnlyTokensJson() = runTest {
        val secrets = InMemorySecretStore()
        var linked = false
        val r = vm(secrets, onLinked = { linked = true }).linkWithNpsso("{\"npsso\":\"MI-NPSSO\"}")
        assertEquals(LinkResult.Ok, r)
        assertEquals(listOf<String?>("npsso=MI-NPSSO"), seenCookies)
        val saved = secrets.get(SecretKeys.PSN_TOKENS)!!
        assertEquals("ACCESS-1", PsnTokens.fromJson(saved)!!.accessToken)
        assertFalse(saved.contains("MI-NPSSO"))
        assertNull(secrets.get("psn.npsso"))
        assertEquals(true, linked)
    }

    @Test
    fun codeLinkWorksWithoutNpsso() = runTest {
        val secrets = InMemorySecretStore()
        val r = vm(secrets).linkWithCode("CODE-WEB")
        assertEquals(LinkResult.Ok, r)
        assertEquals(emptyList(), seenCookies)
        assertEquals("REFRESH-1", PsnTokens.fromJson(secrets.get(SecretKeys.PSN_TOKENS)!!)!!.refreshToken)
    }

    @Test
    fun tokensRefreshedDuringValidationAreTheOnesSaved() = runTest {
        val secrets = InMemorySecretStore()
        val renewed = PsnTokens("ACCESS-2", 5L, "REFRESH-2", 6L)
        val r = vm(secrets, onProfile = { it.save(renewed) }).linkWithCode("CODE-WEB")
        assertEquals(LinkResult.Ok, r)
        assertEquals(renewed, PsnTokens.fromJson(secrets.get(SecretKeys.PSN_TOKENS)!!))
    }

    @Test
    fun networkAndUnexpectedErrorsAreGenericAndSaveNothing() = runTest {
        val secrets = InMemorySecretStore()
        val net = vm(secrets, onProfile = { throw ConnectorError.Network(RuntimeException("x")) }).linkWithCode("c")
        assertEquals(LinkResult.Error(NETWORK_ERROR_MESSAGE), net)
        val other = vm(secrets, onProfile = { throw IllegalStateException("token=SECRETO") }).linkWithCode("c")
        assertEquals(LinkResult.Error("No se pudo validar la cuenta. Inténtalo de nuevo."), other)
        assertNull(secrets.get(SecretKeys.PSN_TOKENS))
    }

    @Test
    fun memoryStoreStartsWithGivenTokens() = runTest {
        val t = PsnTokens("a", 1, "r", 2)
        assertEquals(t, MemoryPsnTokenStore(t).load())
    }
}
