package dev.logros.ui.link

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.core.model.Account
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.SqlAchievementRepository
import dev.logros.data.secrets.InMemorySecretStore
import dev.logros.data.secrets.SecretKeys
import dev.logros.data.secrets.SecretStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class AccountLinkerTest {
    private val ra = Platform.RETROACHIEVEMENTS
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
        val linker = AccountLinker(secrets, repo) {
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
        val linker = AccountLinker(secrets, repo) { linked = true }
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
        val result = AccountLinker(failing, repo) { linked = true }.complete(acc("B"), secretsMap)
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
        assertEquals(LinkResult.Ok, AccountLinker(secrets, repo) {}.unlink(ra, secretsMap.keys.toList()))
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
        val result = AccountLinker(secrets, failing) { linked = true }.complete(acc("B"), secretsMap)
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
        val result = AccountLinker(failing, repo) {}.unlink(ra, secretsMap.keys.toList())
        assertEquals(LinkResult.Error(UNLINK_ERROR_MESSAGE), result)
        assertEquals(0, repo.observeGames(ra).first().size)
        assertNull(backing.get(SecretKeys.RA_API_KEY))
    }
}
