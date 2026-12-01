package dev.logros.ui.link

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.core.connector.GameDetail
import dev.logros.core.connector.GameSummary
import dev.logros.core.connector.PlatformConnector
import dev.logros.core.model.Account
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.SqlAchievementRepository
import dev.logros.data.repo.SyncError
import dev.logros.data.repo.SyncErrorKind
import dev.logros.data.secrets.InMemorySecretStore
import dev.logros.data.secrets.SecretKeys
import dev.logros.data.secrets.SecretStore
import dev.logros.data.settings.InMemorySettingsStore
import dev.logros.data.settings.UserPreferencesRepository
import dev.logros.data.sync.PlatformSyncResult
import dev.logros.data.sync.SyncEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/** Conector de la cuenta [accountId] que se queda dentro del detalle del primer juego hasta abrir [gate]. */
private class GatedConnector(private val accountId: String, private val n: Int) : PlatformConnector {
    override val platform = Platform.RETROACHIEVEMENTS
    val gate = CompletableDeferred<Unit>()
    val enteredDetail = CompletableDeferred<Unit>()
    val detailCalls = mutableListOf<String>()
    private fun game(id: String) = Game(GameKey(platform, id), "$accountId-$id", null, null, null, null, null)

    override suspend fun fetchProfile() = Account(platform, accountId, "user$accountId", null, emptyMap())
    override suspend fun fetchGames() =
        (1..n).map { GameSummary(game(it.toString()), 0, 0, Instant.fromEpochMilliseconds(5_000), null) }

    override suspend fun fetchGameDetail(game: GameKey): GameDetail {
        detailCalls += game.externalId
        enteredDetail.complete(Unit)
        gate.await()
        return GameDetail(game(game.externalId), emptyList(), emptyList(), emptyList())
    }
}

class AccountLinkerTest {
    private val ra = Platform.RETROACHIEVEMENTS
    private val direct: suspend (suspend () -> LinkResult) -> LinkResult = { it() }
    private fun newRepo(): AchievementRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        LogrosDatabase.Schema.create(driver)
        return SqlAchievementRepository(LogrosDatabase(driver))
    }

    private fun acc(id: String) = Account(ra, id, "user$id", null, emptyMap())
    private val secretsMap = mapOf(SecretKeys.RA_USERNAME to "u", SecretKeys.RA_API_KEY to "k")

    private suspend fun AchievementRepository.seed(a: Account) {
        upsertAccount(a)
        saveGameSummary(Game(GameKey(ra, "1"), "G", null, null, null, null, null), null, Instant.fromEpochMilliseconds(1000))
    }

    @Test
    fun relinkingDifferentAccountWipesPlatformData() = runTest {
        val repo = newRepo(); val secrets = InMemorySecretStore()
        repo.seed(acc("A"))
        var gamesAtLinked = -1
        var accountAtLinked: Account? = acc("x")
        val linker = AccountLinker(secrets, repo, direct) {
            gamesAtLinked = repo.observeGames(ra).first().size
            accountAtLinked = repo.accountOf(ra)
        }
        assertEquals(LinkResult.Ok, linker.complete(acc("B"), secretsMap))
        assertEquals(0, gamesAtLinked)
        assertNull(accountAtLinked)
        assertEquals("u", secrets.get(SecretKeys.RA_USERNAME))
    }

    @Test
    fun relinkingSameAccountKeepsData() = runTest {
        val repo = newRepo(); val secrets = InMemorySecretStore()
        repo.seed(acc("A"))
        var linked = false
        val linker = AccountLinker(secrets, repo, direct) { linked = true }
        assertEquals(LinkResult.Ok, linker.complete(acc("A"), secretsMap))
        assertEquals(1, repo.observeGames(ra).first().size)
        assertEquals("A", repo.accountOf(ra)?.externalId)
        assertTrue(linked)
    }

    @Test
    fun failedSecretSaveRollsBackAll() = runTest {
        val repo = newRepo(); val backing = InMemorySecretStore()
        repo.seed(acc("A"))
        val failing = object : SecretStore by backing {
            override suspend fun put(key: String, value: String) {
                if (key == SecretKeys.RA_API_KEY) throw IllegalStateException("Keystore roto")
                backing.put(key, value)
            }
        }
        var linked = false
        val result = AccountLinker(failing, repo, direct) { linked = true }.complete(acc("B"), secretsMap)
        assertEquals(LinkResult.Error(SAVE_ERROR_MESSAGE), result)
        assertEquals(false, linked)
        assertNull(backing.get(SecretKeys.RA_USERNAME))
        assertNull(backing.get(SecretKeys.RA_API_KEY))
        assertEquals(1, repo.observeGames(ra).first().size) // no se borra si falla el guardado
    }

    @Test
    fun unlinkRemovesSecretsAndData() = runTest {
        val repo = newRepo(); val secrets = InMemorySecretStore()
        repo.seed(acc("A"))
        secretsMap.forEach { (k, v) -> secrets.put(k, v) }
        assertEquals(LinkResult.Ok, AccountLinker(secrets, repo, direct) {}.unlink(ra, secretsMap.keys.toList()))
        assertNull(secrets.get(SecretKeys.RA_USERNAME))
        assertNull(secrets.get(SecretKeys.RA_API_KEY))
        assertEquals(0, repo.observeGames(ra).first().size)
        assertNull(repo.accountOf(ra))
    }

    @Test
    fun clearPlatformFailureRollsBackSecretsAndSkipsOnLinked() = runTest {
        val real = newRepo(); val secrets = InMemorySecretStore()
        real.seed(acc("A"))
        val failing = object : AchievementRepository by real {
            override suspend fun clearPlatform(p: Platform) = throw IllegalStateException("db rota")
        }
        var linked = false
        val result = AccountLinker(secrets, failing, direct) { linked = true }.complete(acc("B"), secretsMap)
        assertEquals(LinkResult.Error(SAVE_ERROR_MESSAGE), result)
        assertEquals(false, linked)
        assertNull(secrets.get(SecretKeys.RA_USERNAME))
        assertNull(secrets.get(SecretKeys.RA_API_KEY))
    }

    @Test
    fun unlinkRemoveFailureStillClearsDataAndReturnsError() = runTest {
        val repo = newRepo(); val backing = InMemorySecretStore()
        repo.seed(acc("A"))
        secretsMap.forEach { (k, v) -> backing.put(k, v) }
        val failing = object : SecretStore by backing {
            override suspend fun remove(key: String) {
                if (key == SecretKeys.RA_USERNAME) throw IllegalStateException("Keystore roto")
                backing.remove(key)
            }
        }
        val result = AccountLinker(failing, repo, direct) {}.unlink(ra, secretsMap.keys.toList())
        assertEquals(LinkResult.Error(UNLINK_ERROR_MESSAGE), result)
        assertEquals(0, repo.observeGames(ra).first().size)
        assertNull(backing.get(SecretKeys.RA_API_KEY))
    }

    @Test
    fun unlinkDuringSyncStopsItAndLeavesNoData() = runTest {
        val repo = newRepo(); val secrets = InMemorySecretStore()
        secretsMap.forEach { (k, v) -> secrets.put(k, v) }
        val connector = GatedConnector("A", 3)
        val engine = SyncEngine({ listOf(connector) }, repo)
        val linker = AccountLinker(secrets, repo, { engine.runExclusive(it) }) {}

        val sync = async { engine.syncAll() }
        connector.enteredDetail.await() // sincronizando: cuenta y resúmenes ya guardados
        val unlink = async { linker.unlink(ra, secretsMap.keys.toList()) }
        repeat(10) { yield() }
        connector.gate.complete(Unit)

        assertEquals(LinkResult.Ok, unlink.await())
        assertEquals(PlatformSyncResult.Stopped, sync.await()[ra])
        assertEquals(listOf("1"), connector.detailCalls)
        assertEquals(0, repo.observeGames(ra).first().size)
        assertNull(repo.accountOf(ra))
        assertNull(repo.syncState(ra))
        assertNull(secrets.get(SecretKeys.RA_USERNAME))
    }

    @Test
    fun relinkDuringSyncOfOldAccountKeepsNoOldRows() = runTest {
        val repo = newRepo(); val secrets = InMemorySecretStore()
        val old = GatedConnector("A", 3)
        val engine = SyncEngine({ listOf(old) }, repo)
        val events = mutableListOf<String>()
        var gamesAtLinked = -1
        val linker = AccountLinker(
            secrets, repo,
            { block -> engine.runExclusive(block).also { events += "fin exclusivo" } },
        ) {
            events += "onLinked"
            gamesAtLinked = repo.observeGames(ra).first().size
        }

        val sync = async { engine.syncAll() }
        old.enteredDetail.await()
        val relink = async { linker.complete(acc("B"), secretsMap) }
        repeat(10) { yield() }
        old.gate.complete(Unit)

        assertEquals(LinkResult.Ok, relink.await())
        assertEquals(PlatformSyncResult.Stopped, sync.await()[ra])
        assertEquals(listOf("fin exclusivo", "onLinked"), events) // onLinked va después del bloque exclusivo
        assertEquals(0, gamesAtLinked)
        assertEquals(0, repo.observeGames(ra).first().size) // ninguna fila de la cuenta A
        assertNull(repo.accountOf(ra))
        assertEquals(listOf("1"), old.detailCalls)
    }

    @Test
    fun relinkingClearsStaleSyncError() = runTest {
        val repo = newRepo(); val secrets = InMemorySecretStore()
        repo.seed(acc("A"))
        repo.setSyncError(ra, SyncError(SyncErrorKind.UNAUTHORIZED, "Vuelve a vincular", Instant.fromEpochMilliseconds(1)))
        assertEquals(LinkResult.Ok, AccountLinker(secrets, repo, direct) {}.complete(acc("A"), secretsMap))
        assertEquals(emptyMap(), repo.observeSyncErrors().first())
        assertEquals(1, repo.observeGames(ra).first().size)
    }

    @Test
    fun unlinkClearsPrimaryPlatformAndSteamShowcaseWhenMatching() = runTest {
        val repo = newRepo()
        val secrets = InMemorySecretStore()
        val prefs = UserPreferencesRepository(InMemorySettingsStore())
        prefs.setPrimaryPlatform(Platform.STEAM)
        prefs.setSteamShowcase(listOf("620", "400"))

        val linker = AccountLinker(secrets, repo, direct, prefs = prefs) {}

        // Desvincular RA no toca ni el expositor de Steam ni la plataforma principal (que es Steam).
        assertEquals(LinkResult.Ok, linker.unlink(Platform.RETROACHIEVEMENTS, listOf(SecretKeys.RA_USERNAME)))
        assertEquals(Platform.STEAM, prefs.primaryPlatform.first())
        assertEquals(listOf("620", "400"), prefs.steamShowcaseGameIds.first())

        // Desvincular Steam limpia ambos.
        assertEquals(LinkResult.Ok, linker.unlink(Platform.STEAM, listOf(SecretKeys.STEAM_ID, SecretKeys.STEAM_API_KEY)))
        assertNull(prefs.primaryPlatform.first())
        assertEquals(emptyList(), prefs.steamShowcaseGameIds.first())
    }

    @Test
    fun relinkingDifferentSteamAccountClearsSteamShowcase() = runTest {
        val repo = newRepo()
        val secrets = InMemorySecretStore()
        val prefs = UserPreferencesRepository(InMemorySettingsStore())
        val steamA = Account(Platform.STEAM, "steamA", "userA", null, emptyMap())
        val steamB = Account(Platform.STEAM, "steamB", "userB", null, emptyMap())
        repo.upsertAccount(steamA)
        prefs.setSteamShowcase(listOf("620"))

        val linker = AccountLinker(secrets, repo, direct, prefs = prefs) {}
        assertEquals(LinkResult.Ok, linker.complete(steamB, mapOf(SecretKeys.STEAM_ID to "steamB", SecretKeys.STEAM_API_KEY to "k")))
        assertEquals(emptyList(), prefs.steamShowcaseGameIds.first())
    }
}
