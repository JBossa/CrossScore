package dev.logros.ui.link

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.connectors.steam.STEAM_NOT_FOUND_MESSAGE
import dev.logros.connectors.steam.STEAM_PRIVATE_MESSAGE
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
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private class FakeSteamConnector(
    private val games: () -> List<GameSummary> = { emptyList() },
) : PlatformConnector {
    override val platform = Platform.STEAM
    override suspend fun fetchProfile() = Account(Platform.STEAM, "765", "persona", null, emptyMap())
    override suspend fun fetchGames(): List<GameSummary> = games()
    override suspend fun fetchGameDetail(game: GameKey): GameDetail = error("no usado")
}

class SteamLinkViewModelTest {
    private fun vm(
        secrets: InMemorySecretStore,
        resolveCalls: MutableList<Pair<String, String>> = mutableListOf(),
        onLinked: suspend () -> Unit = {},
        resolve: suspend () -> String = { "765" },
        games: () -> List<GameSummary> = { emptyList() },
    ): SteamLinkViewModel {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        LogrosDatabase.Schema.create(driver)
        return SteamLinkViewModel(
            resolve = { key, input -> resolveCalls += key to input; resolve() },
            connectorFactory = { _, _ -> FakeSteamConnector(games) },
            linker = AccountLinker(secrets, SqlAchievementRepository(LogrosDatabase(driver)), { it() }, onLinked),
        )
    }

    @Test
    fun emptyFieldsAreRejected() = runTest {
        val secrets = InMemorySecretStore()
        val calls = mutableListOf<Pair<String, String>>()
        val v = vm(secrets, calls)
        val r1 = v.link("  ", "key")
        val r2 = v.link("perfil", "")
        assertEquals(true, r1 is LinkResult.Error)
        assertEquals(true, r2 is LinkResult.Error)
        assertEquals(emptyList(), calls)
        assertNull(secrets.get(SecretKeys.STEAM_ID))
    }

    @Test
    fun privateGameDetailsBlocksLinkAndSavesNothing() = runTest {
        val secrets = InMemorySecretStore()
        var linked = false
        val r = vm(secrets, onLinked = { linked = true }, games = {
            throw ConnectorError.Unauthorized(STEAM_PRIVATE_MESSAGE)
        }).link("perfil", "key")
        assertEquals(LinkResult.Error(STEAM_PRIVATE_MESSAGE), r)
        assertNull(secrets.get(SecretKeys.STEAM_ID))
        assertNull(secrets.get(SecretKeys.STEAM_API_KEY))
        assertEquals(false, linked)
    }

    @Test
    fun notFoundProfileShowsMessage() = runTest {
        val secrets = InMemorySecretStore()
        val r = vm(secrets, resolve = { throw ConnectorError.Unauthorized(STEAM_NOT_FOUND_MESSAGE) })
            .link("nadie", "key")
        assertEquals(LinkResult.Error(STEAM_NOT_FOUND_MESSAGE), r)
        assertNull(secrets.get(SecretKeys.STEAM_ID))
    }

    @Test
    fun successSavesSteamIdAndKeyAndTriggersSync() = runTest {
        val secrets = InMemorySecretStore()
        val calls = mutableListOf<Pair<String, String>>()
        var linked = false
        val r = vm(secrets, calls, onLinked = { linked = true }).link(" perfil ", " key\n")
        assertEquals(LinkResult.Ok, r)
        assertEquals("765", secrets.get(SecretKeys.STEAM_ID))
        assertEquals("key", secrets.get(SecretKeys.STEAM_API_KEY))
        assertEquals(listOf("key" to "perfil"), calls)
        assertEquals(true, linked)
    }

    @Test
    fun networkAndUnexpectedErrorsAreGenericAndNeverLeakTheKey() = runTest {
        val secrets = InMemorySecretStore()
        val net = vm(secrets, resolve = { throw ConnectorError.Network(RuntimeException("x")) }).link("p", "SECRETO")
        assertEquals(LinkResult.Error(NETWORK_ERROR_MESSAGE), net)
        val other = vm(secrets, games = { throw IllegalStateException("key=SECRETO") }).link("p", "SECRETO")
        assertEquals(LinkResult.Error("No se pudo validar la cuenta. Inténtalo de nuevo."), other)
        assertNull(secrets.get(SecretKeys.STEAM_API_KEY))
    }
}
