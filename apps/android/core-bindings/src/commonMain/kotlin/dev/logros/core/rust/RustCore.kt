package dev.logros.core.rust

import dev.logros.core.art.GameArt
import dev.logros.core.connector.ConnectorError
import dev.logros.core.ffi.CoreConfig
import dev.logros.core.ffi.CoreListener
import dev.logros.core.ffi.DataTopic
import dev.logros.core.ffi.GameDetailInput as FfiGameDetailInput
import dev.logros.core.ffi.LogrosCore
import dev.logros.core.ffi.SyncState as FfiSyncState
import dev.logros.core.metrics.Progress
import dev.logros.core.model.Account
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.GameMetadata
import dev.logros.core.model.Platform
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.Unlock
import dev.logros.data.art.GameArtRepository
import dev.logros.data.link.AccountService
import dev.logros.data.link.LinkResult
import dev.logros.data.link.XboxLinkStep
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.DatabaseStats
import dev.logros.data.repo.GameDetailData
import dev.logros.data.repo.GameListEntry
import dev.logros.data.repo.GameWithProgress
import dev.logros.data.repo.ProfileSnapshot
import dev.logros.data.repo.RecentUnlock
import dev.logros.data.repo.SyncError
import dev.logros.data.repo.TierDraft
import dev.logros.data.repo.TierListRepository
import dev.logros.data.repo.TierListSource
import dev.logros.data.repo.UnlockStatRow
import dev.logros.data.secrets.SecretStore
import dev.logros.data.settings.SettingsStore
import dev.logros.data.settings.SyncInterval
import dev.logros.data.settings.UserPreferences
import dev.logros.data.settings.UserPreferencesRepository
import dev.logros.data.sync.PlatformSyncResult
import dev.logros.data.sync.SyncEngine
import dev.logros.data.sync.SyncProgress
import dev.logros.data.sync.SyncRunSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Instant

/**
 * Fachada Kotlin del core en Rust sobre los bindings de UniFFI.
 *
 * Expone los repositorios, ajustes, motor de sincronización y servicio de cuentas con las
 * interfaces de dominio de Kotlin. Debe cerrarse con [close] al finalizar su ciclo de vida.
 */
class RustCore private constructor(
    internal val ffiCore: LogrosCore,
    live: LiveQueries,
    isSyncingFlow: MutableStateFlow<Boolean>,
    progressFlow: MutableStateFlow<SyncProgress>,
    runSnapshotFlow: MutableStateFlow<SyncRunSnapshot>,
    private val onClose: () -> Unit,
) : AutoCloseable {
    private val closed = AtomicBoolean(false)

    val achievements: AchievementRepository = RustAchievementRepository(ffiCore, live)
    val tierLists: TierListRepository = RustTierListRepository(ffiCore, live)
    val art: GameArtRepository = RustGameArtRepository(ffiCore, live)
    val settings: SettingsStore = RustSettingsStore(ffiCore, live)
    val preferences: UserPreferencesRepository = RustUserPreferencesRepository(ffiCore, live)
    val sync: SyncEngine = RustSyncEngine(ffiCore, isSyncingFlow, progressFlow, runSnapshotFlow)
    val accounts: AccountService = RustAccountService(ffiCore)

    /**
     * Apaga ordenadamente el runtime y los hilos de Rust (`shutdown`) y libera después el handle
     * nativo de UniFFI (`close`). Es idempotente.
     */
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            ffiCore.shutdown()
        } finally {
            try {
                ffiCore.close()
            } finally {
                onClose()
            }
        }
    }

    companion object {
        fun open(databasePath: String, secrets: SecretStore): RustCore =
            open(databasePath = databasePath, secrets = secrets, onClose = {})

        internal fun open(
            databasePath: String,
            secrets: SecretStore,
            onClose: () -> Unit,
        ): RustCore {
            val live = LiveQueries()
            val isSyncingFlow = MutableStateFlow(false)
            val progressFlow = MutableStateFlow(SyncProgress(null, 0, 0))
            val runSnapshotFlow = MutableStateFlow(SyncRunSnapshot())

            // Los callbacks llegan desde el hilo dedicado de Rust (`logros-core-events`).
            // Deben ser rápidos y nunca esperar de forma síncrona a otro hilo que pueda estar
            // cerrando el core: aquí solo se incrementan contadores y se actualizan StateFlows.
            val listener = object : CoreListener {
                override fun onDataChanged(topics: List<DataTopic>) {
                    live.notifyChanged(topics)
                }

                override fun onSyncState(state: FfiSyncState) {
                    isSyncingFlow.value = state.isSyncing
                    progressFlow.value = state.progress.toDomain()
                    runSnapshotFlow.value = state.snapshot.toDomain()
                }
            }

            val ffiCore = runCoreBlocking {
                LogrosCore(
                    config = CoreConfig(databasePath = databasePath),
                    secrets = SecretStoreBridge(secrets),
                    listener = listener,
                )
            }
            try {
                val initialSync = runCoreBlocking { ffiCore.syncState() }
                isSyncingFlow.value = initialSync.isSyncing
                progressFlow.value = initialSync.progress.toDomain()
                runSnapshotFlow.value = initialSync.snapshot.toDomain()
            } catch (e: Throwable) {
                runCatching { ffiCore.shutdown() }
                runCatching { ffiCore.close() }
                throw e
            }

            return RustCore(
                ffiCore = ffiCore,
                live = live,
                isSyncingFlow = isSyncingFlow,
                progressFlow = progressFlow,
                runSnapshotFlow = runSnapshotFlow,
                onClose = onClose,
            )
        }
    }
}

private class RustTierListRepository(
    private val core: LogrosCore,
    private val live: LiveQueries,
) : TierListRepository {
    override fun observeLists() =
        live.observeResults(DataTopic.TIER_LISTS, DataTopic.GAMES, DataTopic.ACHIEVEMENTS) {
            core.tierLists().map { it.toDomain() }
        }

    override fun observeList(id: Long) =
        live.observeResults(DataTopic.TIER_LISTS, DataTopic.GAMES, DataTopic.ACHIEVEMENTS) {
            core.tierList(id)?.toDomain()
        }

    override suspend fun create(name: String, source: TierListSource) =
        coreCall { core.createTierList(name, source.toFfi()) }

    override suspend fun update(id: Long, name: String, source: TierListSource) =
        coreCall { core.updateTierList(id, name, source.toFfi()) }

    override suspend fun delete(id: Long) = coreCall { core.deleteTierList(id) }

    override suspend fun setTiers(id: Long, tiers: List<TierDraft>) =
        coreCall { core.setTierListTiers(id, tiers.map { it.toFfi() }) }

    override suspend fun place(id: Long, key: GameKey, tierId: Long?, index: Int) =
        coreCall { core.placeTierListGame(id, key.toFfi(), tierId, index.coerceAtLeast(0).toUInt()) }

    override suspend fun add(id: Long, key: GameKey) = coreCall { core.addTierListGame(id, key.toFfi()) }

    override suspend fun remove(id: Long, key: GameKey) = coreCall { core.removeTierListGame(id, key.toFfi()) }

    override suspend fun export(id: Long) = coreCall { core.exportTierList(id) }

    override suspend fun import(json: String) = coreCall { core.importTierList(json).toDomain() }
}

private class RustAchievementRepository(
    private val core: LogrosCore,
    private val live: LiveQueries,
) : AchievementRepository {
    override suspend fun upsertAccount(a: Account) {
        coreCall { core.upsertAccount(a.toFfi()) }
    }

    override suspend fun saveGameSummary(
        game: Game,
        raAward: RaGameAward?,
        lastActivityAt: Instant?,
        counts: Progress?,
    ) {
        coreCall {
            core.saveGameSummary(
                game = game.toFfi(),
                raAward = raAward?.toFfi(),
                lastActivityAtMs = lastActivityAt?.toFfiMs(),
                counts = counts?.toFfi(),
            )
        }
    }

    override suspend fun saveGameDetail(
        game: Game,
        groups: List<AchievementGroup>,
        achievements: List<Achievement>,
        unlocks: List<Unlock>,
        syncedAt: Instant,
        activityAt: Instant?,
        summaryCounts: Progress?,
        summaryEarned: Int?,
        groupAwards: Map<String, RaGameAward>,
    ) {
        coreCall {
            core.saveGameDetail(
                FfiGameDetailInput(
                    game = game.toFfi(),
                    groups = groups.map { it.toFfi() },
                    achievements = achievements.map { it.toFfi() },
                    unlocks = unlocks.map { it.toFfi() },
                    syncedAtMs = syncedAt.toFfiMs(),
                    activityAtMs = activityAt?.toFfiMs(),
                    summaryCounts = summaryCounts?.toFfi(),
                    summaryEarned = summaryEarned,
                    groupAwards = groupAwards.toFfiGroupAwards(),
                ),
            )
        }
    }

    override fun observeAccounts(): Flow<List<Account>> =
        live.observe(DataTopic.ACCOUNTS) {
            core.accounts().map { it.toDomain() }
        }

    override fun observeGames(platform: Platform?, limit: Int?): Flow<List<GameWithProgress>> =
        live.observe(DataTopic.GAMES, DataTopic.ACHIEVEMENTS) {
            core.games(platform?.toFfi(), limit?.coerceAtLeast(0)?.toUInt())
                .map { it.toDomain() }
        }

    override fun observeGameList(includeGroupProgress: Boolean): Flow<List<GameListEntry>> =
        live.observe(DataTopic.GAMES, DataTopic.ACHIEVEMENTS) {
            val entries = core.gameList()
            val groups = if (includeGroupProgress && entries.any { it.dlcGroups > 0 }) {
                core.gameGroupProgress().groupBy { it.game }
            } else emptyMap()
            entries.map { entry ->
                val row = entry.toDomain()
                val groupProgress = groups[entry.game.key]
                if (row.dlcGroups == 0 || groupProgress == null) row
                else row.copy(groupProgress = groupProgress.map { it.toDomain() })
            }
        }

    override fun observeGameDetail(key: GameKey): Flow<GameDetailData?> =
        live.observe(DataTopic.GAMES, DataTopic.ACHIEVEMENTS, DataTopic.ACCOUNTS, DataTopic.GAME_ART) {
            val ffiKey = key.toFfi()
            core.gameDetail(ffiKey)?.toDomain()?.copy(
                nativeMetadata = core.gameCatalogMetadata(ffiKey, igdb = false)?.toDomain(),
                igdbMetadata = core.gameCatalogMetadata(ffiKey, igdb = true)?.toDomain(),
            )
        }

    override suspend fun findIgdbMetadata(key: GameKey): GameMetadata? =
        coreCall { core.gameCatalogMetadata(key.toFfi(), igdb = true)?.toDomain() }

    override suspend fun saveIgdbMetadata(key: GameKey, metadata: GameMetadata) {
        coreCall { core.saveIgdbMetadata(key.toFfi(), metadata.toFfi()) }
    }

    override fun observeRecentUnlocks(limit: Int): Flow<List<RecentUnlock>> =
        live.observe(DataTopic.GAMES, DataTopic.ACHIEVEMENTS) {
            core.recentUnlocks(limit.coerceAtLeast(0).toUInt()).map { it.toDomain() }
        }

    override fun observeUnlockTimes(since: Instant): Flow<List<Instant>> =
        live.observe(DataTopic.ACHIEVEMENTS) {
            core.unlockTimesSince(since.toFfiMs()).map { it.toInstant() }
        }

    override suspend fun setSyncState(p: Platform, lastSuccessAt: Instant) {
        coreCall { core.setSyncState(p.toFfi(), lastSuccessAt.toFfiMs()) }
    }

    override fun observeSyncStates(): Flow<Map<Platform, Instant>> =
        live.observe(DataTopic.SYNC_STATE) {
            core.syncStates().associate { it.platform.toDomain() to it.atMs.toInstant() }
        }

    override suspend fun setSyncError(p: Platform, error: SyncError) {
        coreCall { core.setSyncError(p.toFfi(), error.toFfi()) }
    }

    override suspend fun clearSyncError(p: Platform) {
        coreCall { core.clearSyncError(p.toFfi()) }
    }

    override fun observeSyncErrors(): Flow<Map<Platform, SyncError>> =
        live.observe(DataTopic.SYNC_ERRORS) {
            core.syncErrors().associate { it.platform.toDomain() to it.error.toDomain() }
        }

    override suspend fun accountOf(p: Platform): Account? =
        coreCall { core.accountOf(p.toFfi())?.toDomain() }

    override suspend fun clearPlatform(p: Platform) {
        coreCall { core.clearPlatform(p.toFfi()) }
    }

    override fun observeDatabaseStats(): Flow<DatabaseStats> =
        live.observe(DataTopic.ACCOUNTS, DataTopic.GAMES, DataTopic.ACHIEVEMENTS, DataTopic.GAME_ART) {
            core.databaseStats().toDomain()
        }

    override fun observeUnlockStats(platform: Platform?): Flow<List<UnlockStatRow>> =
        live.observe(DataTopic.GAMES, DataTopic.ACHIEVEMENTS) {
            core.unlockStats(platform?.toFfi()).map { it.toDomain() }
        }

    override suspend fun saveProfileSnapshotIfChanged(snapshot: ProfileSnapshot) {
        coreCall {
            core.saveProfileSnapshotIfChanged(snapshot.toFfi())
            Unit
        }
    }

    override fun observeProfileSnapshots(platform: Platform?): Flow<List<ProfileSnapshot>> =
        live.observe(DataTopic.PROFILE_SNAPSHOTS) {
            core.profileSnapshots(platform?.toFfi()).map { it.toDomain() }
        }
}

private class RustGameArtRepository(
    private val core: LogrosCore,
    private val live: LiveQueries,
) : GameArtRepository {
    override fun observeArt(): Flow<Map<GameKey, GameArt>> =
        live.observe(DataTopic.GAME_ART, DataTopic.GAMES) {
            core.foundArt().associate { it.key.toDomain() to it.art.toDomain() }
        }

    override suspend fun saveFound(key: GameKey, art: GameArt, at: Instant) {
        coreCall { core.saveArtFound(key.toFfi(), art.toFfi(), at.toFfiMs()) }
    }

    override suspend fun saveNotFound(key: GameKey, at: Instant) {
        coreCall { core.saveArtNotFound(key.toFfi(), at.toFfiMs()) }
    }
}

private class RustSettingsStore(
    private val core: LogrosCore,
    private val live: LiveQueries,
) : SettingsStore {
    override fun observe(key: String): Flow<String?> =
        live.observe(DataTopic.SETTINGS) { core.setting(key) }

    override suspend fun put(key: String, value: String?) {
        coreCall { core.putSetting(key, value) }
    }
}

private class RustUserPreferencesRepository(
    private val core: LogrosCore,
    private val live: LiveQueries,
) : UserPreferencesRepository {
    override val preferences: Flow<UserPreferences> =
        live.observe(DataTopic.SETTINGS) { core.userPreferences().toDomain() }

    override val syncInterval: Flow<SyncInterval> =
        preferences.map { it.syncInterval }.distinctUntilChanged()

    override val primaryPlatform: Flow<Platform?> =
        preferences.map { it.primaryPlatform }.distinctUntilChanged()

    override val steamShowcaseGameIds: Flow<List<String>> =
        preferences.map { it.steamShowcaseGameIds }.distinctUntilChanged()

    override suspend fun setSyncInterval(interval: SyncInterval) {
        coreCall { core.setSyncInterval(interval.toFfi()) }
    }

    override suspend fun setPrimaryPlatform(platform: Platform?) {
        coreCall { core.setPrimaryPlatform(platform?.toFfi()) }
    }

    override suspend fun setSteamShowcase(gameIds: List<String>) {
        coreCall { core.setSteamShowcase(gameIds) }
    }

    override suspend fun clearSteamShowcase() {
        coreCall { core.clearSteamShowcase() }
    }
}

internal class RustSyncEngine(
    private val core: LogrosCore,
    isSyncingFlow: MutableStateFlow<Boolean>,
    progressFlow: MutableStateFlow<SyncProgress>,
    runSnapshotFlow: MutableStateFlow<SyncRunSnapshot>,
    private val runSyncAll: suspend () -> Map<Platform, PlatformSyncResult> = {
        cancellableCall { token ->
            core.syncAll(token).associate { it.platform.toDomain() to it.result.toDomain() }
        }
    },
    private val runSyncArtOnly: suspend (Int) -> Unit = { limit ->
        val bounded = limit.toLong().coerceIn(0L, UInt.MAX_VALUE.toLong()).toUInt()
        cancellableCall { token ->
            core.syncArtOnly(bounded, token)
        }
    },
) : SyncEngine {
    override val isSyncing: StateFlow<Boolean> = isSyncingFlow.asStateFlow()
    override val progress: StateFlow<SyncProgress> = progressFlow.asStateFlow()
    override val runSnapshot: StateFlow<SyncRunSnapshot> = runSnapshotFlow.asStateFlow()

    override suspend fun syncAll(): Map<Platform, PlatformSyncResult> = try {
        runSyncAll()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        val platforms = try {
            coreCall { core.accounts().map { it.platform.toDomain() } }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        platforms.associateWith {
            PlatformSyncResult.Failed(ConnectorError.Unexpected(UNEXPECTED_SYNC_ERROR))
        }
    }

    override suspend fun syncArtOnly(limit: Int) {
        try {
            runSyncArtOnly(limit)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // La fase de arte nunca propaga fallos fuera de la cancelación.
        }
    }

    private companion object {
        const val UNEXPECTED_SYNC_ERROR = "Error inesperado"
    }
}

private class RustAccountService(
    private val core: LogrosCore,
) : AccountService {
    override suspend fun linkRetroAchievements(username: String, apiKey: String): LinkResult =
        runLink {
            cancellableCall { token ->
                core.linkRetroachievements(username, apiKey, token).toDomain()
            }
        }

    override suspend fun linkSteam(profileInput: String, apiKey: String): LinkResult =
        runLink {
            cancellableCall { token ->
                core.linkSteam(profileInput, apiKey, token).toDomain()
            }
        }

    override suspend fun linkPsnWithNpsso(input: String): LinkResult =
        runLink {
            cancellableCall { token ->
                core.linkPsnWithNpsso(input, token).toDomain()
            }
        }

    override suspend fun linkPsnWithCode(code: String): LinkResult =
        runLink {
            cancellableCall { token ->
                core.linkPsnWithCode(code, token).toDomain()
            }
        }

    override suspend fun startXboxLink(): XboxLinkStep = try {
        cancellableCall { token ->
            core.startXboxLink(token).toDomain()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        XboxLinkStep.Error(GENERIC_LINK_ERROR_MESSAGE)
    }

    override suspend fun finishXboxLink(): LinkResult =
        runLink {
            cancellableCall { token ->
                core.finishXboxLink(token).toDomain()
            }
        }

    override suspend fun unlink(platform: Platform): LinkResult = try {
        coreCall {
            core.unlink(platform.toFfi()).toDomain()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        LinkResult.Error(UNLINK_ERROR_MESSAGE)
    }

    private inline fun runLink(block: () -> LinkResult): LinkResult = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        LinkResult.Error(GENERIC_LINK_ERROR_MESSAGE)
    }

    private companion object {
        const val GENERIC_LINK_ERROR_MESSAGE = "No se pudo validar la cuenta. Inténtalo de nuevo."
        const val UNLINK_ERROR_MESSAGE = "No se pudo desvincular la cuenta. Inténtalo de nuevo."
    }
}
