package dev.logros.core.rust

import dev.logros.connectors.psn.PSN_NPSSO_PAGE
import dev.logros.connectors.psn.PSN_REDIRECT_URI
import dev.logros.connectors.psn.PSN_WEB_LOGIN
import dev.logros.connectors.psn.cleanNpsso
import dev.logros.connectors.psn.psnAuthorizeUrl
import dev.logros.connectors.psn.psnCodeFromRedirect
import dev.logros.core.art.GameArt
import dev.logros.core.connector.ConnectorError
import dev.logros.core.ffi.CoreException
import dev.logros.core.ffi.DataTopic
import dev.logros.core.metrics.Progress
import dev.logros.core.metrics.Rank
import dev.logros.core.metrics.Rarity
import dev.logros.core.metrics.StatGameInput
import dev.logros.core.metrics.StatUnlockInput
import dev.logros.core.metrics.YearMonth
import dev.logros.core.metrics.buildStatsReport
import dev.logros.core.metrics.formatDurationEs
import dev.logros.core.metrics.isCompleted
import dev.logros.core.metrics.meanCompletion
import dev.logros.core.metrics.rank
import dev.logros.core.metrics.rarity
import dev.logros.core.model.Account
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.BASE_GROUP_ID
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.Tier
import dev.logros.core.model.UNKNOWN_UNLOCK_TIME
import dev.logros.core.model.Unlock
import dev.logros.core.rust.testing.openTestCore
import dev.logros.data.link.LinkResult
import dev.logros.data.link.XboxLinkStep
import dev.logros.data.repo.CoreInputException
import dev.logros.data.repo.ProfileSnapshot
import dev.logros.data.repo.SyncError
import dev.logros.data.repo.SyncErrorKind
import dev.logros.data.repo.TierDraft
import dev.logros.data.repo.TierListSource
import dev.logros.data.repo.TierListSourceKind
import dev.logros.data.secrets.SecretStore
import dev.logros.data.settings.SyncInterval
import dev.logros.data.sync.PlatformSyncResult
import dev.logros.data.sync.SyncProgress
import dev.logros.data.sync.SyncRunSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.TimeZone
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class RustCoreTest {
    @Test
    fun tierListsRetryFailedReadOnNextNotification() = runBlocking {
        withTimeout(10.seconds) {
            val live = LiveQueries()
            var reads = 0
            val results = live.observeResults(DataTopic.TIER_LISTS, DataTopic.GAMES) {
                if (++reads == 1) error("fallo de lectura")
                "Favoritos"
            }
            val recovered = results.first { result ->
                if (result.isFailure) {
                    assertEquals("fallo de lectura", result.exceptionOrNull()?.message)
                    live.notifyChanged(listOf(DataTopic.GAMES))
                }
                result.isSuccess
            }
            assertEquals("Favoritos", recovered.getOrThrow())
            assertEquals(2, reads)
        }
    }

    @Test
    fun tierListsRoundTripThroughRepository() = runBlocking {
        withTimeout(10.seconds) {
            openTestCore().use { core ->
                val repo = core.tierLists
                val source = TierListSource(TierListSourceKind.MANUAL)
                val id = repo.create("  Favoritos  ", source)
                assertEquals("Favoritos", repo.observeLists().first().getOrThrow().single().name)
                val key = GameKey(Platform.STEAM, "620")
                val game = Game(key, "Portal 2", null, null, null, null, 30)
                core.achievements.saveGameSummary(game, null, null)
                repo.add(id, key)
                val view = assertNotNull(repo.observeList(id).first().getOrThrow())
                assertEquals(key, view.unranked.single().game.key)
                val tier = view.tiers.first()
                repo.setTiers(id, listOf(TierDraft(tier.id, "Genial", "#abcdef")))
                repo.place(id, key, tier.id, 0)
                repo.update(id, "Mis juegos", source.copy(platform = Platform.STEAM))
                val summary = repo.observeLists().first().getOrThrow().single()
                assertEquals(1, summary.ranked)
                assertEquals(Platform.STEAM, summary.source.platform)
                assertEquals(view.unranked.single(), summary.preview.single())
                val copy = repo.import(repo.export(id))
                assertTrue(copy.listId != id)
                assertEquals(0, copy.skipped)
                val imported = assertNotNull(repo.observeList(copy.listId).first().getOrThrow()).tiers.single()
                assertEquals("#ABCDEF", imported.color)
                assertEquals(key, imported.games.single().game.key)
                repo.remove(id, key)
                assertEquals(0, repo.observeLists().first().getOrThrow().single { it.id == id }.total)
                repo.delete(id)
                assertEquals(null, repo.observeList(id).first().getOrThrow())
            }
        }
    }

    @Test
    fun observeAccounts_reemits_after_upsert() = runBlocking {
        withTimeout(10.seconds) {
            openTestCore().use { core ->
                val emissions = Channel<List<Account>>(Channel.UNLIMITED)
                val collector = launch {
                    core.achievements.observeAccounts().collect { emissions.send(it) }
                }
                try {
                    assertEquals(emptyList(), emissions.receive())

                    val account = Account(
                        platform = Platform.STEAM,
                        externalId = "76561198000000001",
                        username = "gordon",
                        avatarUrl = "https://cdn.example/avatar.png",
                        nativeStats = mapOf("level" to "42"),
                    )
                    core.achievements.upsertAccount(account)

                    assertEquals(listOf(account), emissions.receive())
                } finally {
                    collector.cancelAndJoin()
                }
            }
        }
    }

    @Test
    fun observesSavedPlayStationAvatarOverHttps() = runBlocking {
        openTestCore().use { core ->
            val saved = Account(
                platform = Platform.PSN,
                externalId = "existing-psn-account",
                username = "Jugador",
                avatarUrl = "http://psn-rsc.prod.dl.playstation.net/avatar.png",
                nativeStats = emptyMap(),
            )
            core.achievements.upsertAccount(saved)

            val account = core.achievements.observeAccounts().first().single()
            assertEquals(saved.copy(avatarUrl = "https://psn-rsc.prod.dl.playstation.net/avatar.png"), account)
        }
    }

    @Test
    fun preferences_round_trip_through_core() = runBlocking {
        withTimeout(10.seconds) {
            openTestCore().use { core ->
                core.preferences.setSyncInterval(SyncInterval.HOURS_6)
                assertEquals(SyncInterval.HOURS_6, core.preferences.syncInterval.first())

                // Un valor corrupto en la tabla de ajustes debe volver al valor por defecto.
                core.settings.put("sync.interval", "NO_ES_UN_INTERVALO")
                assertEquals(SyncInterval.HOURS_2, core.preferences.syncInterval.first())

                core.preferences.setPrimaryPlatform(Platform.PSN)
                core.preferences.setSteamShowcase(listOf("620", "400"))
                val prefs = core.preferences.preferences.first()
                assertEquals(Platform.PSN, prefs.primaryPlatform)
                assertEquals(listOf("620", "400"), prefs.steamShowcaseGameIds)

                core.preferences.clearSteamShowcase()
                assertEquals(emptyList(), core.preferences.steamShowcaseGameIds.first())
            }
        }
    }

    @Test
    fun cancelling_the_coroutine_cancels_the_token() = runBlocking {
        withTimeout(10.seconds) {
            val entered = CompletableDeferred<Unit>()
            val sawCancelled = AtomicBoolean(false)
            val blockReturned = AtomicBoolean(false)

            val job = launch {
                cancellableCall { token ->
                    entered.complete(Unit)
                    while (!token.isCancelled()) {
                        Thread.sleep(5)
                    }
                    sawCancelled.set(token.isCancelled())
                    blockReturned.set(true)
                }
            }

            entered.await()
            job.cancelAndJoin()

            assertTrue(sawCancelled.get(), "el bloque debió ver token.isCancelled() == true")
            assertTrue(blockReturned.get(), "cancellableCall debió esperar a que el bloque volviera")
            assertTrue(job.isCancelled, "el Job debió terminar cancelado")
        }
    }

    @Test
    fun secret_store_exception_text_is_not_leaked() = runBlocking {
        withTimeout(10.seconds) {
            val getCalls = AtomicInteger(0)
            val removeCalls = AtomicInteger(0)
            val failingSecrets = object : SecretStore {
                override suspend fun get(key: String): String? {
                    getCalls.incrementAndGet()
                    throw IllegalStateException("key=SECRET")
                }

                override suspend fun put(key: String, value: String) {
                    throw IllegalStateException("key=SECRET")
                }

                override suspend fun remove(key: String) {
                    removeCalls.incrementAndGet()
                    throw IllegalStateException("key=SECRET")
                }
            }

            openTestCore(secrets = failingSecrets).use { core ->
                val results = core.sync.syncAll()
                val syncErrors = core.achievements.observeSyncErrors().first()
                val unlinkResult = core.accounts.unlink(Platform.STEAM)

                assertTrue(getCalls.get() > 0, "syncAll debió consultar el SecretStore")
                assertTrue(removeCalls.get() > 0, "unlink debió intentar borrar secretos")
                results.values.forEach { result ->
                    assertFalse(
                        result.toString().contains("SECRET"),
                        "el resultado de syncAll no debe contener secretos: $result",
                    )
                }
                syncErrors.values.forEach { err ->
                    assertFalse(
                        (err.message ?: "").contains("SECRET"),
                        "ningún error guardado debe contener secretos: $err",
                    )
                    assertFalse(
                        err.toString().contains("SECRET"),
                        "ningún SyncError debe contener secretos: $err",
                    )
                }
                assertFalse(
                    core.sync.runSnapshot.value.toString().contains("SECRET"),
                    "runSnapshot no debe contener secretos",
                )
                assertFalse(
                    unlinkResult.toString().contains("SECRET"),
                    "unlink no debe filtrar secretos: $unlinkResult",
                )
            }
        }
    }

    @Test
    fun metrics_functions_delegate_to_core() {
        assertEquals(Rank.S, rank(100.0))
        assertEquals(Rarity.ULTRA_RARE, rarity(2.5))
        assertTrue(isCompleted(Progress(10, 10), platinumEarned = false, raAward = null))
        assertFalse(isCompleted(Progress(8, 10), platinumEarned = false, raAward = RaAwardKind.BEATEN_HARDCORE))
        assertEquals(75.0, meanCompletion(listOf(Progress(1, 2), Progress(5, 5), Progress(0, 10))))
        assertEquals("menos de 1 hora", formatDurationEs(30.minutes))

        // 2024-03-01T02:00:00Z -> marzo en UTC, febrero en America/Bogota (UTC-5).
        val ts = Instant.fromEpochMilliseconds(1_709_258_400_000L)
        val key = GameKey(Platform.STEAM, "620")
        val games = listOf(
            StatGameInput(
                key = key,
                title = "Portal 2",
                subPlatform = null,
                base = Progress(1, 10),
                dlc = Progress(0, 0),
                platinumAt = null,
                firstUnlockAt = ts,
                lastBaseUnlockAt = ts,
                raAward = null,
            ),
        )
        val unlocks = listOf(
            StatUnlockInput(
                key = AchievementKey(key, "a1"),
                gameTitle = "Portal 2",
                achievementName = "Despertar",
                tier = null,
                points = null,
                globalRarityPercent = 40.0,
                unlockedAt = ts,
                hardcoreAt = null,
            ),
        )
        val utcReport = buildStatsReport(null, games, unlocks, ts, TimeZone.UTC)
        val bogotaReport = buildStatsReport(null, games, unlocks, ts, TimeZone.of("America/Bogota"))
        assertEquals(YearMonth(2024, 3), utcReport.highlights.bestMonth?.month)
        assertEquals(YearMonth(2024, 2), bogotaReport.highlights.bestMonth?.month)
    }

    @Test
    fun psn_web_helpers_delegate_to_core() {
        assertEquals("https://www.playstation.com", PSN_WEB_LOGIN)
        assertEquals("com.scee.psxandroid.scecompcall://redirect", PSN_REDIRECT_URI)
        assertEquals("https://ca.account.sony.com/api/v1/ssocookie", PSN_NPSSO_PAGE)
        assertTrue(psnAuthorizeUrl().startsWith("https://ca.account.sony.com/api/authz/v3/oauth/authorize?"))
        assertEquals(
            "v3.abc",
            psnCodeFromRedirect("com.scee.psxandroid.scecompcall://redirect?code=v3.abc&cid=1"),
        )
        assertEquals("abc123", cleanNpsso("""  {"npsso":"abc123"}  """))
    }

    @Test
    fun cancellableCall_translates_core_exceptions() = runBlocking {
        assertFailsWith<CancellationException> {
            cancellableCall { throw CoreException.Cancelled() }
        }
        val unauth = assertFailsWith<ConnectorError.Unauthorized> {
            cancellableCall { throw CoreException.Unauthorized("Sesión vencida") }
        }
        assertEquals("Sesión vencida", unauth.message)

        assertFailsWith<ConnectorError.Network> {
            cancellableCall { throw CoreException.Network() }
        }
        val limited = assertFailsWith<ConnectorError.RateLimited> {
            cancellableCall { throw CoreException.RateLimited(42uL) }
        }
        assertEquals(42L, limited.retryAfterSeconds)

        val storage = assertFailsWith<IllegalStateException> {
            cancellableCall { throw CoreException.Storage() }
        }
        assertTrue(!storage.message.isNullOrBlank())
        val missing = assertFailsWith<IllegalStateException> {
            cancellableCall { throw CoreException.NotFound() }
        }
        assertEquals(storage.message, missing.message)
        val invalid = assertFailsWith<CoreInputException> {
            cancellableCall { throw CoreException.InvalidInput("Detalle") }
        }
        assertEquals("Detalle", invalid.message)

        val unsupported = assertFailsWith<IllegalStateException> {
            cancellableCall { throw CoreException.UnsupportedDatabaseVersion(99u) }
        }
        assertFalse(unsupported.message.orEmpty().contains("99"))
    }

    @Test
    fun repositories_round_trip_and_close_is_idempotent(): Unit = runBlocking {
        withTimeout(10.seconds) {
            val core = openTestCore()
            try {
                val t0 = Instant.fromEpochMilliseconds(1_700_000_000_000L)
                val gameKey = GameKey(Platform.PSN, "NPWR100")
                val game = Game(
                    key = gameKey,
                    title = "Astro Bot",
                    coverUrl = "https://cdn.example/cover.png",
                    iconUrl = null,
                    subPlatform = "PS5",
                    lastPlayedAt = t0,
                    playtimeMinutes = 90,
                )
                val group = AchievementGroup(gameKey, BASE_GROUP_ID, "Base", isBase = true)
                val achKey = AchievementKey(gameKey, "0")
                val ach = Achievement(
                    key = achKey,
                    groupId = BASE_GROUP_ID,
                    name = "Platino",
                    description = "Todos los trofeos",
                    iconUrl = null,
                    tier = Tier.PLATINUM,
                    points = 300,
                    globalRarityPercent = 4.5,
                    hidden = false,
                    displayOrder = 0,
                )
                val unlock = Unlock(achKey, unlockedAt = t0, hardcoreAt = null)

                core.achievements.saveGameDetail(
                    game = game,
                    groups = listOf(group),
                    achievements = listOf(ach),
                    unlocks = listOf(unlock),
                    syncedAt = t0,
                    activityAt = t0,
                    summaryCounts = Progress(1, 1),
                )

                val detail = assertNotNull(core.achievements.observeGameDetail(gameKey).first())
                assertEquals(game, detail.game)
                assertEquals(mapOf(achKey to unlock), detail.unlocks)

                val art = GameArt(
                    sgdbId = 42L,
                    heroUrl = "https://cdn.sgdb/hero.png",
                    logoUrl = null,
                    portraitUrl = null,
                    portraitThumbUrl = null,
                )
                core.art.saveFound(gameKey, art, t0)
                assertEquals(mapOf(gameKey to art), core.art.observeArt().first())
                core.art.saveNotFound(gameKey, t0)
                assertEquals(emptyMap(), core.art.observeArt().first())

                val snapshot = ProfileSnapshot(
                    platform = Platform.PSN,
                    at = t0,
                    gamesCount = 1,
                    completedCount = 1,
                    unlocksCount = 1,
                    meanCompletion = 100.0,
                    nativeLevel = 10,
                    nativePoints = 300,
                )
                core.achievements.saveProfileSnapshotIfChanged(snapshot)
                assertEquals(listOf(snapshot), core.achievements.observeProfileSnapshots(Platform.PSN).first())

                val syncErr = SyncError(SyncErrorKind.UNAUTHORIZED, "Sesión caducada", t0)
                core.achievements.setSyncError(Platform.PSN, syncErr)
                assertEquals(mapOf(Platform.PSN to syncErr), core.achievements.observeSyncErrors().first())
                core.achievements.clearSyncError(Platform.PSN)
                assertEquals(emptyMap(), core.achievements.observeSyncErrors().first())

                assertEquals(1, core.achievements.observeDatabaseStats().first().gamesTotal)
                assertFalse(core.sync.isSyncing.value)
            } finally {
                core.close()
                // `close()` debe ser idempotente.
                core.close()
            }

            assertFailsWith<IllegalStateException> {
                core.achievements.accountOf(Platform.PSN)
            }
        }
    }

    @Test
    fun listadoMapeaElÚltimoDesbloqueoConFechaDeCualquierGrupo(): Unit = runBlocking {
        withTimeout(10.seconds) {
            openTestCore().use { core ->
                val clave = GameKey(Platform.PSN, "NPWR100")
                val juego = Game(clave, "Astro Bot", null, null, null, null, null)
                val grupos = listOf(
                    AchievementGroup(clave, BASE_GROUP_ID, "Base", isBase = true),
                    AchievementGroup(clave, "001", "DLC", isBase = false),
                )
                val base = Achievement(AchievementKey(clave, "0"), BASE_GROUP_ID, "Base", "", null, null, null, null, false, 0)
                val dlc = base.copy(key = AchievementKey(clave, "1"), groupId = "001", name = "DLC", displayOrder = 1)
                val dlcSinFecha = dlc.copy(key = AchievementKey(clave, "2"), displayOrder = 2)
                val fechaBase = Instant.parse("2026-08-11T10:00:00Z")
                val fechaDlc = Instant.parse("2026-08-21T10:00:00Z")
                val sinFecha = GameKey(Platform.PSN, "NPWR101")

                core.achievements.saveGameSummary(juego.copy(key = sinFecha), null, fechaDlc, Progress(1, 1))
                core.achievements.saveGameDetail(
                    game = juego,
                    groups = grupos,
                    achievements = listOf(base, dlc, dlcSinFecha),
                    unlocks = listOf(
                        Unlock(base.key, fechaBase, null), Unlock(dlc.key, fechaDlc, null),
                        Unlock(dlcSinFecha.key, UNKNOWN_UNLOCK_TIME, null),
                    ),
                    syncedAt = fechaDlc,
                    activityAt = fechaDlc,
                    summaryCounts = Progress(1, 1),
                )

                val filas = core.achievements.observeGameList().first().associateBy { it.game.key }
                val fila = filas.getValue(clave)
                assertEquals(fechaBase, fila.lastBaseUnlockAt)
                assertEquals(fechaDlc, fila.lastUnlockAt)
                assertEquals(null, filas.getValue(sinFecha).lastUnlockAt)
            }
        }
    }

    @Test
    fun premiosDeSubsetsDeRaHacenIdaYVuelta(): Unit = runBlocking {
        withTimeout(10.seconds) {
            openTestCore().use { core ->
                val clave = GameKey(Platform.RETROACHIEVEMENTS, "515")
                val juego = Game(clave, "Pokémon Emerald", null, null, null, null, null)
                val grupos = listOf(
                    AchievementGroup(clave, BASE_GROUP_ID, "Logros", isBase = true),
                    AchievementGroup(clave, "set:21", "Specialty", isBase = false),
                    AchievementGroup(clave, "set:22", "Exclusive", isBase = false),
                    AchievementGroup(clave, "set:23", "Bonus", isBase = false),
                )
                fun logro(id: String, grupo: String, orden: Int) =
                    Achievement(AchievementKey(clave, id), grupo, "Logro $id", "", null, null, 5, null, false, orden)
                val logros = listOf(
                    logro("1", BASE_GROUP_ID, 0),
                    logro("2101", "set:21", 1),
                    logro("2201", "set:22", 2),
                    logro("2301", "set:23", 3),
                )
                val t = Instant.parse("2026-08-11T10:00:00Z")
                val premioBase = RaGameAward(RaAwardKind.BEATEN_HARDCORE, t)
                val masterizado = RaGameAward(RaAwardKind.MASTERED, t + 1.minutes)
                val completado = RaGameAward(RaAwardKind.COMPLETED, t + 2.minutes)

                core.achievements.saveGameSummary(juego, premioBase, t, Progress(1, 1))
                core.achievements.saveGameDetail(
                    game = juego,
                    groups = grupos,
                    achievements = logros,
                    unlocks = listOf("1", "2101", "2301").map { Unlock(AchievementKey(clave, it), t, t) },
                    syncedAt = t,
                    activityAt = t,
                    groupAwards = mapOf("set:23" to completado, "set:21" to masterizado),
                )

                val detalle = assertNotNull(core.achievements.observeGameDetail(clave).first())
                assertEquals(premioBase, detalle.raAward)
                assertEquals(mapOf("set:21" to masterizado, "set:23" to completado), detalle.groupAwards)

                val fila = core.achievements.observeGameList(includeGroupProgress = true).first().single()
                assertEquals(premioBase, fila.raAward)
                // Ordenados por group_id.
                assertEquals(listOf(masterizado, completado), fila.subsetRaAwards)
                assertEquals(
                    listOf(
                        BASE_GROUP_ID to premioBase,
                        "set:21" to masterizado,
                        "set:22" to null,
                        "set:23" to completado,
                    ),
                    fila.groupProgress.map { it.groupId to it.raAward },
                )

                // Como en la web de RA: cada conjunto (base o subset) masterizado o completado suma uno.
                val entrada = StatGameInput(
                    key = clave,
                    title = fila.game.title,
                    subPlatform = null,
                    base = fila.base,
                    dlc = fila.dlc,
                    platinumAt = null,
                    firstUnlockAt = fila.firstUnlockAt,
                    lastBaseUnlockAt = fila.lastBaseUnlockAt,
                    raAward = RaGameAward(RaAwardKind.MASTERED, t),
                    subsetRaAwards = fila.subsetRaAwards,
                )
                val informe = buildStatsReport(Platform.RETROACHIEVEMENTS, listOf(entrada), emptyList(), t, TimeZone.UTC)
                assertEquals(
                    mapOf(RaAwardKind.MASTERED to 2, RaAwardKind.COMPLETED to 1),
                    informe.platformBreakdown.raAwards,
                )
            }
        }
    }

    @Test
    fun syncAll_never_throws_on_core_failure(): Unit = runBlocking {
        withTimeout(10.seconds) {
            openTestCore().use { core ->
                core.achievements.upsertAccount(
                    Account(
                        platform = Platform.STEAM,
                        externalId = "76561198000000001",
                        username = "gordon",
                        avatarUrl = null,
                        nativeStats = emptyMap(),
                    ),
                )

                val failingEngine = RustSyncEngine(
                    core = core.ffiCore,
                    isSyncingFlow = MutableStateFlow(false),
                    progressFlow = MutableStateFlow(SyncProgress(null, 0, 0)),
                    runSnapshotFlow = MutableStateFlow(SyncRunSnapshot()),
                    runSyncAll = { cancellableCall { throw CoreException.Unexpected() } },
                    runSyncArtOnly = { cancellableCall { throw CoreException.Storage() } },
                )

                val results = failingEngine.syncAll()
                assertEquals(setOf(Platform.STEAM), results.keys)
                val failed = assertIs<PlatformSyncResult.Failed>(results[Platform.STEAM])
                val error = assertIs<ConnectorError.Unexpected>(failed.error)
                assertEquals("Error inesperado", error.message)

                failingEngine.syncArtOnly()

                // Si el core ya está cerrado, syncAll y la lectura de cuentas fallan: no lanza y devuelve vacío.
                core.close()
                assertEquals(emptyMap(), core.sync.syncAll())
                core.sync.syncArtOnly()
            }
        }
    }

    @Test
    fun syncAll_and_syncArtOnly_rethrow_cancellation(): Unit = runBlocking {
        withTimeout(10.seconds) {
            openTestCore().use { core ->
                val cancelledEngine = RustSyncEngine(
                    core = core.ffiCore,
                    isSyncingFlow = MutableStateFlow(false),
                    progressFlow = MutableStateFlow(SyncProgress(null, 0, 0)),
                    runSnapshotFlow = MutableStateFlow(SyncRunSnapshot()),
                    runSyncAll = { cancellableCall { throw CoreException.Cancelled() } },
                    runSyncArtOnly = { cancellableCall { throw CoreException.Cancelled() } },
                )

                assertFailsWith<CancellationException> { cancelledEngine.syncAll() }
                assertFailsWith<CancellationException> { cancelledEngine.syncArtOnly() }
            }
        }
    }

    @Test
    fun accountService_never_throws_on_closed_core(): Unit = runBlocking {
        withTimeout(10.seconds) {
            openTestCore().use { core ->
                // Apaga el core en Rust para que toda operación devuelva CoreException.Closed.
                core.ffiCore.shutdown()

                val expectedLinkError = LinkResult.Error("No se pudo validar la cuenta. Inténtalo de nuevo.")
                val expectedXboxError = XboxLinkStep.Error("No se pudo validar la cuenta. Inténtalo de nuevo.")
                val expectedUnlinkError = LinkResult.Error("No se pudo desvincular la cuenta. Inténtalo de nuevo.")

                assertEquals(expectedLinkError, core.accounts.linkRetroAchievements("usuario", "clave"))
                assertEquals(expectedLinkError, core.accounts.linkSteam("perfil", "clave"))
                assertEquals(expectedLinkError, core.accounts.linkPsnWithNpsso("npsso"))
                assertEquals(expectedLinkError, core.accounts.linkPsnWithCode("codigo"))
                assertEquals(expectedXboxError, core.accounts.startXboxLink())
                assertEquals(expectedLinkError, core.accounts.finishXboxLink())
                assertEquals(expectedUnlinkError, core.accounts.unlink(Platform.STEAM))
            }
        }
    }

    @Test
    fun accountService_rethrows_cancellation(): Unit = runBlocking {
        withTimeout(10.seconds) {
            openTestCore().use { core ->
                val checked = AtomicInteger(0)
                val job = launch(start = CoroutineStart.UNDISPATCHED) {
                    coroutineContext.cancel()
                    assertFailsWith<CancellationException> {
                        core.accounts.linkRetroAchievements("usuario", "clave")
                    }
                    checked.incrementAndGet()
                    assertFailsWith<CancellationException> {
                        core.accounts.linkSteam("perfil", "clave")
                    }
                    checked.incrementAndGet()
                    assertFailsWith<CancellationException> {
                        core.accounts.linkPsnWithNpsso("npsso")
                    }
                    checked.incrementAndGet()
                    assertFailsWith<CancellationException> {
                        core.accounts.linkPsnWithCode("codigo")
                    }
                    checked.incrementAndGet()
                    assertFailsWith<CancellationException> {
                        core.accounts.startXboxLink()
                    }
                    checked.incrementAndGet()
                    assertFailsWith<CancellationException> {
                        core.accounts.finishXboxLink()
                    }
                    checked.incrementAndGet()
                    assertFailsWith<CancellationException> {
                        core.accounts.unlink(Platform.STEAM)
                    }
                    checked.incrementAndGet()
                }
                job.join()
                assertEquals(7, checked.get())
            }
        }
    }
}
