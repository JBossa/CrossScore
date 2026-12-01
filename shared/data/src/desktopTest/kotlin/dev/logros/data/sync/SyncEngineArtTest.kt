package dev.logros.data.sync

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.core.art.ArtSource
import dev.logros.core.art.GameArt
import dev.logros.core.connector.ConnectorError
import dev.logros.core.connector.GameDetail
import dev.logros.core.connector.GameSummary
import dev.logros.core.connector.PlatformConnector
import dev.logros.core.model.Account
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.art.ArtStatus
import dev.logros.data.art.GameArtRepository
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.SqlAchievementRepository
import dev.logros.data.settings.InMemorySettingsStore
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

class SyncEngineArtTest {
    private object FixedClock : Clock {
        override fun now(): Instant = Instant.fromEpochMilliseconds(10_000_000)
    }

    private fun newRepo(): AchievementRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        LogrosDatabase.Schema.create(driver)
        return SqlAchievementRepository(LogrosDatabase(driver))
    }

    private fun game(id: String) = Game(GameKey(Platform.STEAM, id), "Game $id", null, null, null, null, null)

    private class FakeArtRepo(var pending: List<Game>) : GameArtRepository {
        var asked: Triple<Instant, Duration, Int>? = null
        val found = mutableMapOf<GameKey, GameArt>()
        val notFound = mutableListOf<GameKey>()
        val failed = mutableListOf<GameKey>()
        override fun observeArt(): Flow<Map<GameKey, GameArt>> = flowOf(found)
        override suspend fun gamesNeedingArt(now: Instant, retryNotFoundAfter: Duration, limit: Int): List<Game> {
            asked = Triple(now, retryNotFoundAfter, limit)
            return pending.take(limit)
        }
        override suspend fun saveFound(key: GameKey, art: GameArt, at: Instant) { found[key] = art }
        override suspend fun saveNotFound(key: GameKey, at: Instant) { notFound += key }
        override suspend fun saveFailed(key: GameKey, at: Instant) { failed += key }
    }

    private class OkConnector : PlatformConnector {
        override val platform = Platform.STEAM
        override suspend fun fetchProfile() = Account(platform, "u", "user", null, emptyMap())
        override suspend fun fetchGames(): List<GameSummary> = emptyList()
        override suspend fun fetchGameDetail(game: GameKey): GameDetail = error("sin detalle")
    }

    private val art = GameArt(1, "h", "l", "p")

    private fun engine(
        source: ArtSource?,
        artRepo: GameArtRepository?,
        settings: InMemorySettingsStore?,
        sleeps: MutableList<Duration> = mutableListOf(),
    ) = SyncEngine(
        { listOf(OkConnector()) }, newRepo(), FixedClock,
        artSource = { source }, artRepo = artRepo, settings = settings, sleep = { sleeps += it },
    )

    private val okPlatforms = mapOf<Platform, PlatformSyncResult>(Platform.STEAM to PlatformSyncResult.Ok(0))

    @Test
    fun artPhaseSavesFoundAndNotFound() = runTest {
        val repo = FakeArtRepo(listOf(game("1"), game("2")))
        val settings = InMemorySettingsStore()
        val source = object : ArtSource {
            override suspend fun find(game: Game) = if (game.key.externalId == "1") art else null
        }
        val result = engine(source, repo, settings).syncAll()
        assertEquals(okPlatforms, result)
        assertEquals(mapOf(GameKey(Platform.STEAM, "1") to art), repo.found)
        assertEquals(listOf(GameKey(Platform.STEAM, "2")), repo.notFound)
        assertEquals(emptyList(), repo.failed)
        assertEquals(Triple(FixedClock.now(), 30.days, 40), repo.asked)
        assertEquals("OK", settings.observe(ArtStatus.SETTING_KEY).first())
    }

    @Test
    fun noArtSourceDoesNothing() = runTest {
        val repo = FakeArtRepo(listOf(game("1")))
        val settings = InMemorySettingsStore()
        assertEquals(okPlatforms, engine(null, repo, settings).syncAll())
        assertNull(repo.asked)
        assertNull(settings.observe(ArtStatus.SETTING_KEY).first())
    }

    @Test
    fun invalidKeyStopsArtPhaseAndRecordsStatus() = runTest {
        val repo = FakeArtRepo(listOf(game("1"), game("2")))
        val settings = InMemorySettingsStore()
        var calls = 0
        val source = object : ArtSource {
            override suspend fun find(game: Game): GameArt? {
                calls++
                throw ConnectorError.Unauthorized("clave")
            }
        }
        engine(source, repo, settings).syncAll()
        assertEquals(1, calls)
        assertEquals("INVALID_KEY", settings.observe(ArtStatus.SETTING_KEY).first())
        assertEquals(0, repo.found.size + repo.notFound.size + repo.failed.size)
    }

    @Test
    fun invalidKeyAfterSomeSuccessesRecordsInvalidKey() = runTest {
        val repo = FakeArtRepo(listOf(game("1"), game("2"), game("3")))
        val settings = InMemorySettingsStore()
        val source = object : ArtSource {
            override suspend fun find(game: Game): GameArt? {
                if (game.key.externalId == "3") throw ConnectorError.Unauthorized("clave")
                return art
            }
        }
        engine(source, repo, settings).syncAll()
        assertEquals(2, repo.found.size)
        assertEquals("INVALID_KEY", settings.observe(ArtStatus.SETTING_KEY).first())
    }

    private suspend fun failureLeavesPlatformsAndMarksNothing(error: Exception) {
        val repo = FakeArtRepo(listOf(game("1"), game("2")))
        val settings = InMemorySettingsStore()
        var calls = 0
        val source = object : ArtSource {
            override suspend fun find(game: Game): GameArt? {
                calls++
                throw error
            }
        }
        assertEquals(okPlatforms, engine(source, repo, settings).syncAll())
        assertEquals(1, calls)
        assertEquals(0, repo.found.size + repo.notFound.size + repo.failed.size)
        assertNull(settings.observe(ArtStatus.SETTING_KEY).first())
    }

    @Test
    fun artFailureDoesNotChangePlatformResults() = runTest {
        failureLeavesPlatformsAndMarksNothing(ConnectorError.Network(RuntimeException("x")))
    }

    @Test
    fun rateLimitedEndsPhaseWithoutMarking() = runTest {
        failureLeavesPlatformsAndMarksNothing(ConnectorError.RateLimited(null))
    }

    private fun key(id: String) = GameKey(Platform.STEAM, id)

    /** Fuente que lanza [error] para los juegos de [failing] y encuentra arte para los demás. */
    private fun failingFor(failing: Set<String>, error: Exception, calls: MutableList<String>) = object : ArtSource {
        override suspend fun find(game: Game): GameArt? {
            calls += game.key.externalId
            if (game.key.externalId in failing) throw error
            return art
        }
    }

    private suspend fun poisonedGameIsMarkedAndTheRestContinue(error: Exception) {
        val repo = FakeArtRepo(listOf(game("1"), game("2"), game("3")))
        val settings = InMemorySettingsStore()
        val calls = mutableListOf<String>()
        val sleeps = mutableListOf<Duration>()
        val result = engine(failingFor(setOf("1"), error, calls), repo, settings, sleeps).syncAll()
        assertEquals(okPlatforms, result)
        assertEquals(listOf("1", "2", "3"), calls)
        assertEquals(listOf(key("1")), repo.failed)
        assertEquals(emptyList(), repo.notFound)
        assertEquals(setOf(key("2"), key("3")), repo.found.keys)
        assertEquals(3, sleeps.size)
        assertEquals("OK", settings.observe(ArtStatus.SETTING_KEY).first())
    }

    /** Un juego «envenenado» (respuesta rara solo para él) se marca como fallido y los demás siguen. */
    @Test
    fun onePoisonedGameIsMarkedAndTheRestContinue() = runTest {
        poisonedGameIsMarkedAndTheRestContinue(ConnectorError.Unexpected("formato"))
    }

    @Test
    fun anyOtherExceptionIsAPoisonedGame() = runTest {
        poisonedGameIsMarkedAndTheRestContinue(IllegalStateException("boom"))
    }

    /** Tres fallos seguidos: el que falla es SteamGridDB; se corta la fase sin marcar el tercero ni los siguientes. */
    @Test
    fun threeUnexpectedInARowEndPhase() = runTest {
        val repo = FakeArtRepo((1..5).map { game(it.toString()) })
        val settings = InMemorySettingsStore()
        val calls = mutableListOf<String>()
        val source = failingFor((1..5).map { it.toString() }.toSet(), ConnectorError.Unexpected("5xx"), calls)
        assertEquals(okPlatforms, engine(source, repo, settings).syncAll())
        assertEquals(listOf("1", "2", "3"), calls)
        assertEquals(listOf(key("1"), key("2")), repo.failed)
        assertEquals(emptyList(), repo.notFound)
        assertEquals(0, repo.found.size)
        assertNull(settings.observe(ArtStatus.SETTING_KEY).first())
    }

    /** La cuenta de fallos seguidos vuelve a cero con cada juego que responde bien. */
    @Test
    fun failuresInARowResetAfterASuccess() = runTest {
        val repo = FakeArtRepo((1..6).map { game(it.toString()) })
        val calls = mutableListOf<String>()
        val source = failingFor(setOf("1", "2", "4", "5"), ConnectorError.Unexpected("formato"), calls)
        engine(source, repo, InMemorySettingsStore()).syncAll()
        assertEquals((1..6).map { it.toString() }, calls)
        assertEquals(listOf("1", "2", "4", "5").map(::key), repo.failed)
        assertEquals(setOf(key("3"), key("6")), repo.found.keys)
    }

    @Test
    fun stopRequestHaltsArtPhase() = runTest {
        val repo = FakeArtRepo(listOf(game("1"), game("2"), game("3")))
        val settings = InMemorySettingsStore()
        val calls = mutableListOf<String>()
        lateinit var engine: SyncEngine
        val source = object : ArtSource {
            override suspend fun find(game: Game): GameArt? {
                calls += game.key.externalId
                // Registra la peticion (incrementa el contador) y queda esperando el mutex.
                launch(start = CoroutineStart.UNDISPATCHED) { engine.runExclusive { } }
                return art
            }
        }
        engine = engine(source, repo, settings)
        assertEquals(okPlatforms, engine.syncAll())
        assertEquals(listOf("1"), calls)
        assertEquals(1, repo.found.size)
    }

    @Test
    fun respectsLimitAndPacing() = runTest {
        val repo = FakeArtRepo((1..50).map { game(it.toString()) })
        var calls = 0
        val source = object : ArtSource {
            override suspend fun find(game: Game): GameArt? { calls++; return art }
        }
        val sleeps = mutableListOf<Duration>()
        engine(source, repo, InMemorySettingsStore(), sleeps).syncAll()
        assertEquals(40, calls)
        assertEquals(40, sleeps.size)
        assertEquals(List(40) { 250.milliseconds }, sleeps)
    }

    @Test
    fun runSnapshotTracksArtProgress() = runTest {
        val repo = FakeArtRepo(listOf(game("1"), game("2")))
        val observedArt = mutableListOf<ArtRunProgress>()
        lateinit var e: SyncEngine
        val source = object : ArtSource {
            override suspend fun find(game: Game): GameArt {
                observedArt += e.runSnapshot.value.art
                return art
            }
        }
        e = engine(source, repo, InMemorySettingsStore())
        e.syncAll()

        assertEquals(
            listOf(
                ArtRunProgress(active = true, done = 0, total = 2),
                ArtRunProgress(active = true, done = 1, total = 2),
            ),
            observedArt,
        )
        assertEquals(ArtRunProgress(active = false, done = 2, total = 2), e.runSnapshot.value.art)
        assertEquals(false, e.runSnapshot.value.running)
    }

    @Test
    fun syncArtOnlyDownloadsAllPendingWithoutRunningConnectors() = runTest {
        val repo = FakeArtRepo((1..55).map { game(it.toString()) })
        var connectorCalls = 0
        val source = object : ArtSource {
            override suspend fun find(game: Game): GameArt = art
        }
        val settings = InMemorySettingsStore()
        val e = SyncEngine(
            connectors = { connectorCalls++; listOf(OkConnector()) },
            repo = newRepo(),
            clock = FixedClock,
            artSource = { source },
            artRepo = repo,
            settings = settings,
            sleep = { },
        )

        e.syncArtOnly()

        assertEquals(0, connectorCalls)
        assertEquals(55, repo.found.size)
        assertEquals(ArtRunProgress(active = false, done = 55, total = 55), e.runSnapshot.value.art)
        assertEquals(false, e.runSnapshot.value.running)
        assertEquals("OK", settings.observe(ArtStatus.SETTING_KEY).first())
    }
}
