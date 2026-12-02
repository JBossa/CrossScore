package dev.logros.ui.link

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.connectors.xbox.XBOX_CODE_EXPIRED_MESSAGE
import dev.logros.connectors.xbox.XboxAuth
import dev.logros.connectors.xbox.XboxTokenStore
import dev.logros.connectors.xbox.XboxTokens
import dev.logros.connectors.xbox.xstsErrorMessage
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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val DEVICE_BODY =
    """{"user_code":"ABCD1234","device_code":"DEV-SECRET","verification_uri":"https://www.microsoft.com/link","expires_in":900,"interval":5}"""
private const val TOKEN_BODY = """{"access_token":"ACCESS-1","expires_in":3599,"refresh_token":"REFRESH-1"}"""
private const val USER_BODY = """{"Token":"USER-1","DisplayClaims":{"xui":[{"uhs":"HASH"}]}}"""
private const val XSTS_BODY =
    """{"Token":"XSTS-1","NotAfter":"2099-01-01T00:00:00Z","DisplayClaims":{"xui":[{"uhs":"HASH","xid":"2535"}]}}"""

private class FakeXboxConnector(private val store: XboxTokenStore) : PlatformConnector {
    override val platform = Platform.XBOX
    override suspend fun fetchProfile(): Account {
        assertTrue(store.load()!!.xsts == "XSTS-1")
        return Account(Platform.XBOX, "2535", "jugador", null, emptyMap())
    }
    override suspend fun fetchGames(): List<GameSummary> = emptyList()
    override suspend fun fetchGameDetail(game: GameKey): GameDetail = error("no usado")
}

class XboxLinkViewModelTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private fun vm(
        secrets: InMemorySecretStore,
        tokenResponse: () -> Pair<HttpStatusCode, String> = { HttpStatusCode.OK to TOKEN_BODY },
        xstsResponse: () -> Pair<HttpStatusCode, String> = { HttpStatusCode.OK to XSTS_BODY },
        sleep: suspend (kotlin.time.Duration) -> Unit = {},
        onLinked: suspend () -> Unit = {},
    ): XboxLinkViewModel {
        val engine = MockEngine { req ->
            val host = req.url.host
            when {
                req.url.encodedPath.endsWith("oauth20_connect.srf") -> respond(DEVICE_BODY, HttpStatusCode.OK, json)
                req.url.encodedPath.endsWith("oauth20_token.srf") -> tokenResponse().let { respond(it.second, it.first, json) }
                host.startsWith("user.auth") -> respond(USER_BODY, HttpStatusCode.OK, json)
                host.startsWith("xsts.auth") -> xstsResponse().let { respond(it.second, it.first, json) }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        LogrosDatabase.Schema.create(driver)
        return XboxLinkViewModel(
            auth = XboxAuth(HttpClient(engine), sleep = sleep),
            connectorFactory = { store -> FakeXboxConnector(store) },
            linker = AccountLinker(secrets, SqlAchievementRepository(LogrosDatabase(driver)), { it() }, onLinked),
        )
    }

    @Test
    fun startShowsCode() = runTest {
        val step = vm(InMemorySecretStore()).start()
        assertEquals(
            XboxLinkStep.ShowCode("ABCD1234", "https://www.microsoft.com/link", "https://www.microsoft.com/link?otc=ABCD1234"),
            step,
        )
    }

    @Test
    fun linkUrlPrefillsTheCode() {
        // microsoft.com/link?otc=CODIGO deja el código ya escrito (así lo hace prismarine-auth), para no tener que teclearlo.
        assertEquals("https://www.microsoft.com/link?otc=ABCD1234", xboxLinkUrl("https://www.microsoft.com/link", "ABCD1234"))
        assertEquals("https://www.microsoft.com/link?a=1&otc=AB%2FC", xboxLinkUrl("https://www.microsoft.com/link?a=1", "AB/C"))
        // Si Microsoft devuelve otra página, no se inventa el parámetro y se usa tal cual.
        assertEquals("https://login.live.com/oauth20_remoteconnect.srf", xboxLinkUrl("https://login.live.com/oauth20_remoteconnect.srf", "X"))
    }

    @Test
    fun finishSavesOnlyXboxTokens() = runTest {
        val secrets = InMemorySecretStore()
        var linked = false
        val v = vm(secrets, onLinked = { linked = true })
        v.start()
        assertEquals(LinkResult.Ok, v.finish())
        val saved = secrets.get(SecretKeys.XBOX_TOKENS)!!
        val t = XboxTokens.fromJson(saved)!!
        assertEquals("REFRESH-1", t.refreshToken)
        assertEquals("XSTS-1", t.xsts)
        assertFalse(saved.contains("DEV-SECRET"))
        assertNull(secrets.get(SecretKeys.PSN_TOKENS))
        assertTrue(linked)
    }

    @Test
    fun expiredCodeSavesNothing() = runTest {
        val secrets = InMemorySecretStore()
        var linked = false
        val v = vm(
            secrets,
            tokenResponse = { HttpStatusCode.BadRequest to """{"error":"expired_token"}""" },
            onLinked = { linked = true },
        )
        v.start()
        assertEquals(LinkResult.Error(XBOX_CODE_EXPIRED_MESSAGE), v.finish())
        assertNull(secrets.get(SecretKeys.XBOX_TOKENS))
        assertFalse(linked)
    }

    @Test
    fun xErrMessageIsShown() = runTest {
        val secrets = InMemorySecretStore()
        val v = vm(secrets, xstsResponse = { HttpStatusCode.Unauthorized to """{"XErr":2148916233}""" })
        v.start()
        assertEquals(LinkResult.Error(xstsErrorMessage(2148916233L)), v.finish())
        assertNull(secrets.get(SecretKeys.XBOX_TOKENS))
    }

    @Test
    fun cancelledFinishSavesNothing() = runTest {
        val secrets = InMemorySecretStore()
        val v = vm(
            secrets,
            tokenResponse = { HttpStatusCode.BadRequest to """{"error":"authorization_pending"}""" },
            sleep = { awaitCancellation() },
        )
        v.start()
        val job = launch(start = CoroutineStart.UNDISPATCHED) { v.finish() }
        runCurrent()
        assertTrue(job.isActive)
        job.cancel()
        job.join()
        assertTrue(job.isCancelled)
        assertNull(secrets.get(SecretKeys.XBOX_TOKENS))
    }

    @Test
    fun finishWithoutStartIsGenericError() = runTest {
        assertIs<LinkResult.Error>(vm(InMemorySecretStore()).finish())
    }
}
