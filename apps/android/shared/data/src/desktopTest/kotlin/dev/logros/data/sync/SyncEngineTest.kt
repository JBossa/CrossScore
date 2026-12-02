package dev.logros.data.sync

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.core.connector.ConnectorError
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class SyncEngineTest {
    private fun newRepo(): SqlAchievementRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        LogrosDatabase.Schema.create(driver)
        return SqlAchievementRepository(LogrosDatabase(driver))
    }

    private object FixedClock : Clock {
        var current: Instant = Instant.fromEpochMilliseconds(10_000_000)
        override fun now(): Instant = current
    }

    private fun game(p: Platform, id: String) = Game(GameKey(p, id), "Game $id", null, null, null, null, null)

    private class FakeConnector(
        override val platform: Platform,
        var games: List<GameSummary> = emptyList(),
        var profileError: Throwable? = null,
        var detailFailure: ((String) -> Throwable?)? = null,
        var gamesFailures: MutableList<Throwable> = mutableListOf(),
        override val detailPacing: Duration = Duration.ZERO,
    ) : PlatformConnector {
        val detailCalls = mutableListOf<String>()
        var gate: CompletableDeferred<Unit>? = null
        /** Se completa al entrar en el primer detalle (el repositorio usa otro hilo: no basta con yield). */
        val enteredDetail = CompletableDeferred<Unit>()
        var inFlight = 0
        var maxInFlight = 0

        override suspend fun fetchProfile(): Account {
            profileError?.let { throw it }
            return Account(platform, "u", "user", null, emptyMap())
        }

        override suspend fun fetchGames(): List<GameSummary> {
            if (gamesFailures.isNotEmpty()) throw gamesFailures.removeAt(0)
            return games
        }

        override suspend fun fetchGameDetail(game: GameKey): GameDetail {
            detailCalls += game.externalId
            inFlight++
            maxInFlight = maxOf(maxInFlight, inFlight)
            enteredDetail.complete(Unit)
            try { gate?.await() } finally { inFlight-- }
            detailFailure?.invoke(game.externalId)?.let { throw it }
            val g = games.first { it.game.key == game }.game
            // El detalle trae la caratula (box art) que el resumen no tiene.
            return GameDetail(g.copy(coverUrl = "box/${game.externalId}"), emptyList(), emptyList(), emptyList())
        }
    }

    private fun summaries(p: Platform, n: Int, activity: Instant? = Instant.fromEpochMilliseconds(5_000_000)) =
        (1..n).map { GameSummary(game(p, it.toString()), 0, 0, activity, null) }

    private fun engine(
        repo: SqlAchievementRepository,
        vararg c: PlatformConnector,
        sleeps: MutableList<Duration> = mutableListOf(),
    ) = SyncEngine({ c.toList() }, repo, FixedClock) { sleeps += it }

    @Test
    fun oneFailingConnectorDoesNotStopOthers() = runTest {
        val repo = newRepo()
        val bad = FakeConnector(Platform.PSN, profileError = ConnectorError.Network(RuntimeException("x")))
        val good = FakeConnector(Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 2))
        val result = engine(repo, bad, good).syncAll()
        assertIs<PlatformSyncResult.Failed>(result[Platform.PSN])
        assertIs<ConnectorError.Network>((result[Platform.PSN] as PlatformSyncResult.Failed).error)
        assertEquals(PlatformSyncResult.Ok(2), result[Platform.RETROACHIEVEMENTS])
        assertEquals(2, repo.observeGames(Platform.RETROACHIEVEMENTS).first().size)
        assertEquals(null, repo.syncState(Platform.PSN))
        assertNotNull(repo.syncState(Platform.RETROACHIEVEMENTS))
    }

    @Test
    fun resumesAfterInterruption() = runTest {
        val repo = newRepo()
        val c = FakeConnector(Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 5))
        // Un error de red a mitad de la descarga corta la plataforma (como cerrar la app).
        c.detailFailure = { if (it == "3") ConnectorError.Network(RuntimeException("boom")) else null }
        val first = engine(repo, c).syncAll()
        assertIs<ConnectorError.Network>((first[Platform.RETROACHIEVEMENTS] as PlatformSyncResult.Failed).error)
        c.detailCalls.clear()
        c.detailFailure = null
        val second = engine(repo, c).syncAll()
        assertEquals(PlatformSyncResult.Ok(3), second[Platform.RETROACHIEVEMENTS])
        assertEquals(listOf("3", "4", "5"), c.detailCalls)
        assertEquals(5, repo.observeGames(null).first().size)
    }

    @Test
    fun poisonGameIsSkippedCountedAndRetriedNextRun() = runTest {
        val repo = newRepo()
        val c = FakeConnector(Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 5))
        c.detailFailure = { if (it == "3") ConnectorError.Unexpected("Respuesta inesperada") else null }
        val first = engine(repo, c).syncAll()
        assertEquals(PlatformSyncResult.Ok(4, skipped = 1), first[Platform.RETROACHIEVEMENTS])
        assertEquals(listOf("1", "2", "3", "4", "5"), c.detailCalls)
        for (id in listOf("1", "2", "4", "5")) {
            assertNotNull(repo.detailSyncedAt(GameKey(Platform.RETROACHIEVEMENTS, id)), id)
        }
        assertNull(repo.detailSyncedAt(GameKey(Platform.RETROACHIEVEMENTS, "3")))
        assertNotNull(repo.syncState(Platform.RETROACHIEVEMENTS))

        c.detailCalls.clear()
        c.detailFailure = null
        val second = engine(repo, c).syncAll()
        assertEquals(listOf("3"), c.detailCalls)
        assertEquals(PlatformSyncResult.Ok(1), second[Platform.RETROACHIEVEMENTS])
    }

    @Test
    fun nonConnectorExceptionInOneGameIsSkipped() = runTest {
        val repo = newRepo()
        val c = FakeConnector(Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 1))
        c.detailFailure = { IllegalStateException("key=SECRET") }
        val result = engine(repo, c).syncAll()
        assertEquals(PlatformSyncResult.Ok(0, skipped = 1), result[Platform.RETROACHIEVEMENTS])
        // Aunque solo haya omitidos, la sincronizacion de la plataforma termino.
        assertNotNull(repo.syncState(Platform.RETROACHIEVEMENTS))
    }

    @Test
    fun unauthorizedOrExhaustedRateLimitDuringDetailStillAbortsPlatform() = runTest {
        val repo = newRepo()
        val c = FakeConnector(Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 3))
        c.detailFailure = { if (it == "2") ConnectorError.Unauthorized("bad") else null }
        val unauthorized = engine(repo, c).syncAll()[Platform.RETROACHIEVEMENTS]
        assertIs<ConnectorError.Unauthorized>((unauthorized as PlatformSyncResult.Failed).error)
        assertEquals(listOf("1", "2"), c.detailCalls)
        assertNull(repo.syncState(Platform.RETROACHIEVEMENTS))

        c.detailCalls.clear()
        c.detailFailure = { if (it == "2") ConnectorError.RateLimited(1) else null }
        val limited = engine(repo, c).syncAll()[Platform.RETROACHIEVEMENTS]
        assertIs<ConnectorError.RateLimited>((limited as PlatformSyncResult.Failed).error)
        assertEquals(listOf("2", "2", "2", "2"), c.detailCalls)
        assertNull(repo.syncState(Platform.RETROACHIEVEMENTS))
    }

    @Test
    fun skipsUnchangedGames() = runTest {
        val repo = newRepo()
        val c = FakeConnector(Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 3))
        engine(repo, c).syncAll()
        c.detailCalls.clear()
        val second = engine(repo, c).syncAll()
        assertEquals(emptyList(), c.detailCalls)
        assertEquals(PlatformSyncResult.Ok(0), second[Platform.RETROACHIEVEMENTS])
    }

    @Test
    fun refetchesWhenActivityAdvances() = runTest {
        val repo = newRepo()
        val c = FakeConnector(Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 2))
        engine(repo, c).syncAll()
        c.detailCalls.clear()
        c.games = c.games.map { if (it.game.key.externalId == "2") it.copy(lastActivityAt = Instant.fromEpochMilliseconds(6_000_000)) else it }
        engine(repo, c).syncAll()
        assertEquals(listOf("2"), c.detailCalls)
    }

    @Test
    fun refetchesWhenSummaryCountsChangeWithoutNewActivity() = runTest {
        val repo = newRepo()
        val c = FakeConnector(Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 3))
        engine(repo, c).syncAll()
        c.detailCalls.clear()
        // El set del juego 2 gana logros nuevos (total) y el 3 recupera uno (earned) sin cambiar la fecha.
        c.games = c.games.map {
            when (it.game.key.externalId) {
                "2" -> it.copy(total = 12)
                "3" -> it.copy(earned = 1)
                else -> it
            }
        }
        val second = engine(repo, c).syncAll()
        assertEquals(listOf("2", "3"), c.detailCalls)
        assertEquals(PlatformSyncResult.Ok(2), second[Platform.RETROACHIEVEMENTS])
        c.detailCalls.clear()
        engine(repo, c).syncAll()
        assertEquals(emptyList(), c.detailCalls)
    }

    @Test
    fun detailCoverIsPersistedAndSurvivesNextSummary() = runTest {
        val repo = newRepo()
        val c = FakeConnector(Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 1))
        engine(repo, c).syncAll()
        engine(repo, c).syncAll()
        assertEquals("box/1", repo.observeGames(null).first().single().game.coverUrl)
    }

    @Test
    fun retriesOnRateLimit() = runTest {
        val repo = newRepo()
        val c = FakeConnector(
            Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 1),
            gamesFailures = mutableListOf(ConnectorError.RateLimited(1), ConnectorError.RateLimited(1)),
        )
        val sleeps = mutableListOf<Duration>()
        val result = engine(repo, c, sleeps = sleeps).syncAll()
        assertEquals(PlatformSyncResult.Ok(1), result[Platform.RETROACHIEVEMENTS])
        assertEquals(listOf(1.seconds, 1.seconds), sleeps)
    }

    @Test
    fun rateLimitWithoutHeaderBacksOffExponentiallyThenFails() = runTest {
        val repo = newRepo()
        val c = FakeConnector(
            Platform.RETROACHIEVEMENTS,
            gamesFailures = MutableList(4) { ConnectorError.RateLimited(null) },
        )
        val sleeps = mutableListOf<Duration>()
        val result = engine(repo, c, sleeps = sleeps).syncAll()
        assertIs<ConnectorError.RateLimited>((result[Platform.RETROACHIEVEMENTS] as PlatformSyncResult.Failed).error)
        assertEquals(listOf(2.seconds, 4.seconds, 8.seconds), sleeps)
    }

    @Test
    fun unauthorizedIsReportedNotThrown() = runTest {
        val repo = newRepo()
        val c = FakeConnector(Platform.RETROACHIEVEMENTS, profileError = ConnectorError.Unauthorized("bad"))
        val result = engine(repo, c).syncAll()
        assertIs<ConnectorError.Unauthorized>((result[Platform.RETROACHIEVEMENTS] as PlatformSyncResult.Failed).error)
    }

    @Test
    fun unexpectedExceptionMessageIsNotLeaked() = runTest {
        val repo = newRepo()
        val c = FakeConnector(Platform.RETROACHIEVEMENTS, profileError = IllegalStateException("key=SECRET"))
        val err = (engine(repo, c).syncAll()[Platform.RETROACHIEVEMENTS] as PlatformSyncResult.Failed).error
        assertIs<ConnectorError.Unexpected>(err)
        assertEquals("IllegalStateException", err.message)
    }

    @Test
    fun concurrentSyncAllCallsDoNotOverlap() = runTest {
        val repo = newRepo()
        val c = FakeConnector(Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 2))
        val gate = CompletableDeferred<Unit>()
        c.gate = gate
        val e = engine(repo, c)
        val calls = listOf(async { e.syncAll() }, async { e.syncAll() })
        repeat(10) { yield() }
        gate.complete(Unit)
        val results = calls.awaitAll()
        assertEquals(1, c.maxInFlight)
        assertEquals(PlatformSyncResult.Ok(2), results[0][Platform.RETROACHIEVEMENTS])
        assertEquals(PlatformSyncResult.Ok(0), results[1][Platform.RETROACHIEVEMENTS])
        assertEquals(listOf("1", "2"), c.detailCalls)
    }

    @Test
    fun nullCountsUseActivityOnly() = runTest {
        val repo = newRepo()
        val c = FakeConnector(
            Platform.RETROACHIEVEMENTS,
            summaries(Platform.RETROACHIEVEMENTS, 1).map { it.copy(earned = null, total = null) },
        )
        engine(repo, c).syncAll()
        c.detailCalls.clear()
        engine(repo, c).syncAll()
        assertEquals(emptyList(), c.detailCalls)
        c.games = c.games.map { it.copy(lastActivityAt = Instant.fromEpochMilliseconds(6_000_000)) }
        engine(repo, c).syncAll()
        assertEquals(listOf("1"), c.detailCalls)
    }

    @Test
    fun earnedChangeWithUnknownTotalRefetchesDetail() = runTest {
        // Xbox (R7): earned conocido y total desconocido; un logro nuevo sin cambiar la actividad pide detalle.
        val repo = newRepo()
        val c = FakeConnector(Platform.XBOX, summaries(Platform.XBOX, 2).map { it.copy(earned = 4, total = null) })
        engine(repo, c).syncAll()
        assertEquals(listOf("1", "2"), c.detailCalls)
        c.detailCalls.clear()
        engine(repo, c).syncAll()
        assertEquals(emptyList(), c.detailCalls)
        c.games = c.games.map { if (it.game.key.externalId == "2") it.copy(earned = 5) else it }
        val third = engine(repo, c).syncAll()
        assertEquals(listOf("2"), c.detailCalls)
        assertEquals(PlatformSyncResult.Ok(1), third[Platform.XBOX])
        c.detailCalls.clear()
        engine(repo, c).syncAll()
        assertEquals(emptyList(), c.detailCalls)
    }

    @Test
    fun pacesBetweenDetailsOnly() = runTest {
        val repo = newRepo()
        val c = FakeConnector(
            Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 3), detailPacing = 200.milliseconds,
        )
        val sleeps = mutableListOf<Duration>()
        engine(repo, c, sleeps = sleeps).syncAll()
        assertEquals(listOf(200.milliseconds, 200.milliseconds), sleeps)
    }

    @Test
    fun retryAfterIsCappedAt60s() = runTest {
        val repo = newRepo()
        val c = FakeConnector(
            Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 1),
            gamesFailures = mutableListOf(ConnectorError.RateLimited(3600)),
        )
        val sleeps = mutableListOf<Duration>()
        engine(repo, c, sleeps = sleeps).syncAll()
        assertEquals(listOf(60.seconds), sleeps)
    }

    @Test
    fun failurePersistsSyncErrorAndSuccessClearsIt() = runTest {
        val repo = newRepo()
        val c = FakeConnector(Platform.RETROACHIEVEMENTS, profileError = ConnectorError.Unauthorized("Perfil privado"))
        engine(repo, c).syncAll()
        val err = repo.observeSyncErrors().first()[Platform.RETROACHIEVEMENTS]
        assertNotNull(err)
        assertEquals(SyncErrorKind.UNAUTHORIZED, err.kind)
        assertEquals("Perfil privado", err.message)
        c.profileError = null
        engine(repo, c).syncAll()
        assertEquals(emptyMap(), repo.observeSyncErrors().first())
    }

    @Test
    fun isSyncingTrueOnlyDuringSync() = runTest {
        val repo = newRepo()
        val c = FakeConnector(Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 1))
        val gate = CompletableDeferred<Unit>()
        c.gate = gate
        val e = engine(repo, c)
        assertEquals(false, e.isSyncing.value)
        val call = async { e.syncAll() }
        repeat(10) { yield() }
        assertEquals(true, e.isSyncing.value)
        gate.complete(Unit)
        call.await()
        assertEquals(false, e.isSyncing.value)
    }

    @Test
    fun isSyncingResetsAfterConnectorThrowsAndAfterCancellation() = runTest {
        val repo = newRepo()
        val bad = FakeConnector(Platform.RETROACHIEVEMENTS, profileError = IllegalStateException("x"))
        val e1 = engine(repo, bad)
        e1.syncAll()
        assertEquals(false, e1.isSyncing.value)

        val c = FakeConnector(Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 1))
        c.gate = CompletableDeferred()
        val e2 = engine(repo, c)
        val job = launch { e2.syncAll() }
        repeat(10) { yield() }
        assertEquals(true, e2.isSyncing.value)
        job.cancelAndJoin()
        assertEquals(false, e2.isSyncing.value)
    }

    @Test
    fun runExclusiveStopsSyncBetweenGamesAndNothingIsWrittenAfterwards() = runTest {
        val repo = newRepo()
        val ra = FakeConnector(Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 3))
        val psn = FakeConnector(Platform.PSN, summaries(Platform.PSN, 1))
        val gate = CompletableDeferred<Unit>()
        ra.gate = gate
        val e = engine(repo, ra, psn)
        val sync = async { e.syncAll() }
        ra.enteredDetail.await()
        assertEquals(listOf("1"), ra.detailCalls) // detenido dentro del detalle del juego 1

        var ranWhileSyncing: Boolean? = null
        val exclusive = async {
            e.runExclusive {
                ranWhileSyncing = e.isSyncing.value
                repo.clearPlatform(Platform.RETROACHIEVEMENTS)
                "hecho"
            }
        }
        repeat(10) { yield() }
        assertNull(ranWhileSyncing) // espera a que termine el detalle en curso
        gate.complete(Unit)

        val results = sync.await()
        assertEquals("hecho", exclusive.await())
        assertEquals(false, ranWhileSyncing)
        assertEquals(listOf("1"), ra.detailCalls) // no pide más detalles
        assertEquals(PlatformSyncResult.Stopped, results[Platform.RETROACHIEVEMENTS])
        assertEquals(PlatformSyncResult.Stopped, results[Platform.PSN]) // no empieza la siguiente plataforma
        assertEquals(emptyList(), psn.detailCalls)
        assertEquals(0, repo.observeGames(null).first().size)
        assertNull(repo.accountOf(Platform.RETROACHIEVEMENTS))
        assertNull(repo.accountOf(Platform.PSN))
        assertNull(repo.syncState(Platform.RETROACHIEVEMENTS))
        assertEquals(emptyMap(), repo.observeSyncErrors().first())
    }

    @Test
    fun runExclusiveWhenIdleRunsAndLaterSyncsAreNotStopped() = runTest {
        val repo = newRepo()
        val c = FakeConnector(Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 2))
        val e = engine(repo, c)
        assertEquals(7, e.runExclusive { 7 })
        assertEquals(PlatformSyncResult.Ok(2), e.syncAll()[Platform.RETROACHIEVEMENTS])
        // También se limpia la petición si el bloque falla.
        assertFailsWith<IllegalStateException> { e.runExclusive { throw IllegalStateException("x") } }
        c.games = c.games.map { it.copy(lastActivityAt = Instant.fromEpochMilliseconds(6_000_000)) }
        assertEquals(PlatformSyncResult.Ok(2), e.syncAll()[Platform.RETROACHIEVEMENTS])
    }

    @Test
    fun runExclusiveStopsDuringRetryBackoff() = runTest {
        val repo = newRepo()
        val e: SyncEngine
        var exclusiveRan = false
        val c = FakeConnector(
            Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 1),
            gamesFailures = MutableList(3) { ConnectorError.RateLimited(60) },
        )
        val sleeps = mutableListOf<Duration>()
        val gate = CompletableDeferred<Unit>()
        val sleeping = CompletableDeferred<Unit>()
        e = SyncEngine({ listOf(c) }, repo, FixedClock) { sleeps += it; sleeping.complete(Unit); gate.await() }
        val sync = async { e.syncAll() }
        sleeping.await()
        val exclusive = async { e.runExclusive { exclusiveRan = true } }
        repeat(10) { yield() }
        gate.complete(Unit)
        assertEquals(PlatformSyncResult.Stopped, sync.await()[Platform.RETROACHIEVEMENTS])
        exclusive.await()
        assertEquals(true, exclusiveRan)
        assertEquals(listOf(60.seconds), sleeps) // no sigue esperando reintentos
        assertNull(repo.syncState(Platform.RETROACHIEVEMENTS))
        assertEquals(emptyMap(), repo.observeSyncErrors().first()) // detenida no es fallida
    }

    @Test
    fun failureWhileStopIsRequestedIsReportedAsStoppedWithoutSavingError() = runTest {
        val repo = newRepo()
        val c = FakeConnector(Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 2))
        c.detailFailure = { ConnectorError.Unauthorized("clave vieja revocada") }
        val gate = CompletableDeferred<Unit>()
        c.gate = gate
        val e = engine(repo, c)
        val sync = async { e.syncAll() }
        c.enteredDetail.await()
        val exclusive = async { e.runExclusive { } }
        repeat(10) { yield() }
        gate.complete(Unit)
        assertEquals(PlatformSyncResult.Stopped, sync.await()[Platform.RETROACHIEVEMENTS])
        exclusive.await()
        assertEquals(emptyMap(), repo.observeSyncErrors().first())
    }

    @Test
    fun networkErrorIsRetriedTwiceWithBackoff() = runTest {
        val repo = newRepo()
        val c = FakeConnector(
            Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 1),
            gamesFailures = MutableList(2) { ConnectorError.Network(RuntimeException("timeout")) },
        )
        val sleeps = mutableListOf<Duration>()
        val result = engine(repo, c, sleeps = sleeps).syncAll()
        assertEquals(PlatformSyncResult.Ok(1), result[Platform.RETROACHIEVEMENTS])
        assertEquals(listOf(2.seconds, 4.seconds), sleeps)
    }

    @Test
    fun networkErrorThreeTimesFails() = runTest {
        val repo = newRepo()
        val c = FakeConnector(
            Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 1),
            gamesFailures = MutableList(3) { ConnectorError.Network(RuntimeException("timeout")) },
        )
        val sleeps = mutableListOf<Duration>()
        val result = engine(repo, c, sleeps = sleeps).syncAll()
        assertIs<ConnectorError.Network>((result[Platform.RETROACHIEVEMENTS] as PlatformSyncResult.Failed).error)
        assertEquals(listOf(2.seconds, 4.seconds), sleeps)
    }

    @Test
    fun syncErrorPersistenceFailureDoesNotStopOtherPlatforms() = runTest {
        val real = newRepo()
        val repo = object : AchievementRepository by real {
            override suspend fun setSyncError(p: Platform, error: SyncError) = throw IllegalStateException("db")
        }
        val bad = FakeConnector(Platform.PSN, profileError = ConnectorError.Network(RuntimeException("x")))
        val good = FakeConnector(Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 2))
        val result = SyncEngine({ listOf(bad, good) }, repo, FixedClock) { }.syncAll()
        assertIs<PlatformSyncResult.Failed>(result[Platform.PSN])
        assertEquals(PlatformSyncResult.Ok(2), result[Platform.RETROACHIEVEMENTS])
    }

    @Test
    fun runSnapshotTracksPhasesAcrossTwoPlatforms() = runTest {
        val repo = newRepo()
        lateinit var e: SyncEngine
        val observed = mutableListOf<Pair<Platform, PlatformRunProgress>>()
        val psnInitialPhases = mutableListOf<SyncPhase?>()

        class ObservingConnector(
            override val platform: Platform,
            private val gameSummaries: List<GameSummary>,
        ) : PlatformConnector {
            override suspend fun fetchProfile(): Account {
                observed += platform to e.runSnapshot.value.platforms.getValue(platform)
                if (platform == Platform.RETROACHIEVEMENTS) {
                    psnInitialPhases += e.runSnapshot.value.platforms[Platform.PSN]?.phase
                }
                assertEquals(platform, e.runSnapshot.value.activePlatform)
                assertEquals(true, e.runSnapshot.value.running)
                return Account(platform, "u", "user", null, emptyMap())
            }

            override suspend fun fetchGames(): List<GameSummary> {
                observed += platform to e.runSnapshot.value.platforms.getValue(platform)
                return gameSummaries
            }

            override suspend fun fetchGameDetail(game: GameKey): GameDetail {
                observed += platform to e.runSnapshot.value.platforms.getValue(platform)
                val g = gameSummaries.first { it.game.key == game }.game
                return GameDetail(g, emptyList(), emptyList(), emptyList())
            }
        }

        val ra = ObservingConnector(Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 2))
        val psn = ObservingConnector(Platform.PSN, summaries(Platform.PSN, 1))
        e = SyncEngine({ listOf(ra, psn) }, repo, FixedClock) { }

        e.syncAll()

        // Mientras RA está en PROFILE, PSN ya existe en el snapshot en PENDING.
        assertEquals(listOf<SyncPhase?>(SyncPhase.PENDING), psnInitialPhases)
        val raPhases = observed.filter { it.first == Platform.RETROACHIEVEMENTS }.map { it.second }
        assertEquals(
            listOf(SyncPhase.PROFILE, SyncPhase.GAMES, SyncPhase.DETAILS, SyncPhase.DETAILS),
            raPhases.map { it.phase },
        )
        assertEquals(0, raPhases[2].done)
        assertEquals(2, raPhases[2].total)
        assertEquals(1, raPhases[3].done)
        assertEquals(1, raPhases[3].gamesUpdated)

        val psnPhases = observed.filter { it.first == Platform.PSN }.map { it.second }
        assertEquals(listOf(SyncPhase.PROFILE, SyncPhase.GAMES, SyncPhase.DETAILS), psnPhases.map { it.phase })
        assertEquals(0, psnPhases[2].done)
        assertEquals(1, psnPhases[2].total)

        val finalSnap = e.runSnapshot.value
        assertEquals(false, finalSnap.running)
        assertNull(finalSnap.activePlatform)
        assertEquals(listOf(Platform.RETROACHIEVEMENTS, Platform.PSN), finalSnap.platforms.keys.toList())
        assertEquals(
            PlatformRunProgress(Platform.RETROACHIEVEMENTS, SyncPhase.DONE, done = 2, total = 2, gamesUpdated = 2),
            finalSnap.platforms[Platform.RETROACHIEVEMENTS],
        )
        assertEquals(
            PlatformRunProgress(Platform.PSN, SyncPhase.DONE, done = 1, total = 1, gamesUpdated = 1),
            finalSnap.platforms[Platform.PSN],
        )
    }

    @Test
    fun runSnapshotMarksFailedPlatformWhileSecondCompletes() = runTest {
        val repo = newRepo()
        val authError = ConnectorError.Unauthorized("Token vencido")
        val bad = FakeConnector(Platform.PSN, profileError = authError)
        val good = FakeConnector(Platform.STEAM, summaries(Platform.STEAM, 2))
        val e = engine(repo, bad, good)

        e.syncAll()

        val snap = e.runSnapshot.value
        assertEquals(false, snap.running)
        assertNull(snap.activePlatform)
        val psnSnap = assertNotNull(snap.platforms[Platform.PSN])
        assertEquals(SyncPhase.FAILED, psnSnap.phase)
        assertEquals(authError, psnSnap.error)
        val steamSnap = assertNotNull(snap.platforms[Platform.STEAM])
        assertEquals(SyncPhase.DONE, steamSnap.phase)
        assertEquals(2, steamSnap.gamesUpdated)
        assertNull(steamSnap.error)
    }

    @Test
    fun runSnapshotMarksActiveAndPendingPlatformsStoppedOnRunExclusive() = runTest {
        val repo = newRepo()
        val ra = FakeConnector(Platform.RETROACHIEVEMENTS, summaries(Platform.RETROACHIEVEMENTS, 3))
        val psn = FakeConnector(Platform.PSN, summaries(Platform.PSN, 1))
        val gate = CompletableDeferred<Unit>()
        ra.gate = gate
        val e = engine(repo, ra, psn)

        val sync = async { e.syncAll() }
        ra.enteredDetail.await()
        val exclusive = async { e.runExclusive { } }
        repeat(10) { yield() }
        gate.complete(Unit)

        sync.await()
        exclusive.await()

        val snap = e.runSnapshot.value
        assertEquals(false, snap.running)
        assertNull(snap.activePlatform)
        assertEquals(SyncPhase.STOPPED, snap.platforms[Platform.RETROACHIEVEMENTS]?.phase)
        assertEquals(SyncPhase.STOPPED, snap.platforms[Platform.PSN]?.phase)
        assertNull(snap.platforms[Platform.RETROACHIEVEMENTS]?.error)
        assertNull(snap.platforms[Platform.PSN]?.error)
    }
}
