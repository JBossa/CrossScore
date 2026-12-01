package dev.logros.data.repo

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOne
import app.cash.sqldelight.coroutines.mapToOneOrNull
import dev.logros.core.metrics.Progress
import dev.logros.core.model.Account
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.Tier
import dev.logros.core.model.Unlock
import dev.logros.data.db.LogrosDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.time.Instant

class SqlAchievementRepository(
    private val db: LogrosDatabase,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : AchievementRepository {
    private val q = db.logrosQueries
    private val statsSerializer = MapSerializer(String.serializer(), String.serializer())

    private fun Instant.ms() = toEpochMilliseconds()
    private fun Long.instant() = Instant.fromEpochMilliseconds(this)

    override suspend fun upsertAccount(a: Account): Unit = withContext(dispatcher) {
        db.transaction {
            q.deleteOtherAccounts(a.platform.name, a.externalId)
            q.upsertAccount(
                a.platform.name, a.externalId, a.username, a.avatarUrl,
                Json.encodeToString(statsSerializer, a.nativeStats),
            )
        }
    }

    override suspend fun saveGameSummary(game: Game, raAward: RaGameAward?, lastActivityAt: Instant?, counts: Progress?) =
        withContext(dispatcher) {
            db.transaction { writeSummary(game, raAward, lastActivityAt, counts) }
        }

    override suspend fun saveGameSummaries(items: List<GameSummaryRow>) = withContext(dispatcher) {
        db.transaction { items.forEach { writeSummary(it.game, it.raAward, it.lastActivityAt, it.counts) } }
    }

    /** Se llama dentro de una transaccion. */
    private fun writeSummary(game: Game, raAward: RaGameAward?, lastActivityAt: Instant?, counts: Progress?) {
        val p = game.key.platform.name
        val id = game.key.externalId
        upsertGameMetadata(game)
        q.updateGameSummary(lastActivityAt?.ms(), counts?.earned?.toLong(), counts?.total?.toLong(), p, id)
        if (raAward != null) {
            q.upsertRaAward(p, id, raAward.kind.name, raAward.at.ms())
        } else {
            q.deleteRaAward(p, id)
        }
    }

    override suspend fun detailStates(p: Platform): Map<GameKey, DetailState> = withContext(dispatcher) {
        q.selectDetailStates(p.name).executeAsList().associate { r ->
            val earned = r.detail_earned
            val total = r.detail_total
            GameKey(p, r.external_id) to DetailState(
                syncedAt = r.detail_synced_at?.instant(),
                activityAt = r.detail_activity_at?.instant(),
                counts = if (earned != null && total != null) Progress(earned.toInt(), total.toInt()) else null,
                earned = earned?.toInt(),
            )
        }
    }

    override suspend fun setSyncError(p: Platform, error: SyncError): Unit = withContext(dispatcher) {
        q.upsertSyncError(p.name, error.kind.name, error.message, error.at.ms())
        Unit
    }

    override suspend fun clearSyncError(p: Platform): Unit = withContext(dispatcher) {
        q.deleteSyncError(p.name)
        Unit
    }

    override fun observeRecentUnlocks(limit: Int): Flow<List<RecentUnlock>> =
        q.selectRecentUnlocks(limit.toLong()).asFlow().mapToList(dispatcher).map { rows ->
            rows.map {
                RecentUnlock(
                    GameKey(Platform.valueOf(it.platform), it.game_id), it.game_title, it.name, it.icon_url,
                    it.tier?.let(Tier::valueOf), it.points?.toInt(), it.unlocked_at.instant(),
                )
            }
        }

    override fun observeUnlockTimes(since: Instant): Flow<List<Instant>> =
        q.selectUnlockTimesSince(since.toEpochMilliseconds()).asFlow().mapToList(dispatcher).map { rows ->
            rows.map { it.instant() }
        }

    override fun observeSyncStates(): Flow<Map<Platform, Instant>> =
        q.selectSyncStates().asFlow().mapToList(dispatcher).map { rows ->
            rows.associate { Platform.valueOf(it.platform) to it.last_success_at.instant() }
        }

    override fun observeSyncErrors(): Flow<Map<Platform, SyncError>> =
        q.selectSyncErrors().asFlow().mapToList(dispatcher).map { rows ->
            rows.associate {
                Platform.valueOf(it.platform) to SyncError(SyncErrorKind.valueOf(it.kind), it.message, it.at.instant())
            }
        }

    override suspend fun accountOf(p: Platform): Account? = withContext(dispatcher) {
        q.selectAccountOf(p.name).executeAsOneOrNull()?.let {
            Account(
                p, it.external_id, it.username, it.avatar_url,
                Json.decodeFromString(statsSerializer, it.native_stats),
            )
        }
    }

    override suspend fun clearPlatform(p: Platform): Unit = withContext(dispatcher) {
        val n = p.name
        db.transaction {
            q.deleteUnlocksOf(n)
            q.deleteAchievementsOf(n)
            q.deleteGroupsOf(n)
            q.deleteRaAwardsOf(n)
            q.deleteGameArtOf(n)
            q.deleteGamesOf(n)
            q.deleteAccountsOf(n)
            q.deleteSyncState(n)
            q.deleteSyncError(n)
            q.deleteProfileSnapshotsOf(n)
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
    ) = withContext(dispatcher) {
        val p = game.key.platform.name
        val id = game.key.externalId
        db.transaction {
            upsertGameMetadata(game)
            q.deleteUnlocks(p, id)
            q.deleteAchievements(p, id)
            q.deleteGroups(p, id)
            groups.forEach { q.insertGroup(p, id, it.groupId, it.name, if (it.isBase) 1L else 0L) }
            achievements.forEach {
                q.insertAchievement(
                    p, id, it.key.externalId, it.groupId, it.name, it.description, it.iconUrl,
                    it.tier?.name, it.points?.toLong(), it.globalRarityPercent,
                    if (it.hidden) 1L else 0L, it.displayOrder.toLong(),
                )
            }
            unlocks.forEach {
                q.insertUnlock(p, id, it.achievement.externalId, it.unlockedAt.ms(), it.hardcoreAt?.ms())
            }
            q.markDetailSynced(
                syncedAt.ms(), activityAt?.ms(), (summaryCounts?.earned ?: summaryEarned)?.toLong(),
                summaryCounts?.total?.toLong(), p, id,
            )
        }
    }

    override suspend fun detailSyncedAt(game: GameKey): Instant? = withContext(dispatcher) {
        q.selectDetailSyncedAt(game.platform.name, game.externalId).executeAsOneOrNull()?.detail_synced_at?.instant()
    }

    override suspend fun storedLastActivity(game: GameKey): Instant? = withContext(dispatcher) {
        q.selectDetailActivityAt(game.platform.name, game.externalId).executeAsOneOrNull()?.detail_activity_at?.instant()
    }

    override suspend fun storedDetailCounts(game: GameKey): Progress? = withContext(dispatcher) {
        val row = q.selectDetailCounts(game.platform.name, game.externalId).executeAsOneOrNull()
        val earned = row?.detail_earned
        val total = row?.detail_total
        if (earned != null && total != null) Progress(earned.toInt(), total.toInt()) else null
    }

    /** Crea la fila si no existe y actualiza los metadatos; se llama dentro de una transaccion. */
    private fun upsertGameMetadata(game: Game) {
        val p = game.key.platform.name
        val id = game.key.externalId
        // Algunas plataformas mandan saltos de línea o espacios de más en el nombre (p. ej. PSN).
        val title = game.title.trim().replace(WHITESPACE_RUN, " ")
        q.insertGameIfAbsent(p, id, title)
        q.updateGameMetadata(
            title = title,
            cover_url = game.coverUrl,
            icon_url = game.iconUrl,
            sub_platform = game.subPlatform,
            last_played_at = game.lastPlayedAt?.ms(),
            playtime_minutes = game.playtimeMinutes?.toLong(),
            platform = p,
            external_id = id,
        )
    }

    override fun observeAccounts(): Flow<List<Account>> =
        q.selectAccounts().asFlow().mapToList(dispatcher).map { rows ->
            rows.map {
                Account(
                    Platform.valueOf(it.platform), it.external_id, it.username, it.avatar_url,
                    Json.decodeFromString(statsSerializer, it.native_stats),
                )
            }
        }

    override fun observeGames(platform: Platform?, limit: Int?): Flow<List<GameWithProgress>> =
        q.selectGamesWithProgress(platform?.name, (limit ?: -1).toLong()).asFlow().mapToList(dispatcher).map { rows ->
            rows.map { r ->
                val key = GameKey(Platform.valueOf(r.platform), r.external_id)
                GameWithProgress(
                    game = Game(
                        key, r.title, r.cover_url, r.icon_url, r.sub_platform,
                        r.last_played_at?.instant(), r.playtime_minutes?.toInt(),
                    ),
                    // Sin detalle todavia se muestran los contadores del resumen.
                    base = if (r.detail_synced_at == null) {
                        Progress((r.summary_earned ?: 0L).toInt(), (r.summary_total ?: 0L).toInt())
                    } else {
                        Progress(r.base_earned.toInt(), r.base_total.toInt())
                    },
                    platinumEarned = r.platinum_earned > 0,
                    raAward = if (r.award_kind != null && r.award_at != null) {
                        RaGameAward(RaAwardKind.valueOf(r.award_kind), r.award_at.instant())
                    } else null,
                    lastActivityAt = r.last_activity_at?.instant(),
                )
            }
        }

    override fun observeGameList(): Flow<List<GameListEntry>> =
        q.selectGameList().asFlow().mapToList(dispatcher).map { rows ->
            rows.map { r ->
                val hasDetail = r.detail_synced_at != null
                val tiers = buildMap {
                    if (r.base_platinum > 0) put(Tier.PLATINUM, r.base_platinum.toInt())
                    if (r.base_gold > 0) put(Tier.GOLD, r.base_gold.toInt())
                    if (r.base_silver > 0) put(Tier.SILVER, r.base_silver.toInt())
                    if (r.base_bronze > 0) put(Tier.BRONZE, r.base_bronze.toInt())
                }
                GameListEntry(
                    game = Game(
                        GameKey(Platform.valueOf(r.platform), r.external_id), r.title, r.cover_url, r.icon_url,
                        r.sub_platform, r.last_played_at?.instant(), r.playtime_minutes?.toInt(),
                    ),
                    hasDetail = hasDetail,
                    base = if (hasDetail) {
                        Progress(r.base_earned.toInt(), r.base_total.toInt())
                    } else {
                        Progress((r.summary_earned ?: 0L).toInt(), (r.summary_total ?: 0L).toInt())
                    },
                    dlc = Progress(r.dlc_earned.toInt(), r.dlc_total.toInt()),
                    dlcGroups = r.dlc_groups.toInt(),
                    earnedByTier = tiers,
                    points = if (r.base_points_known > 0) {
                        Progress(r.base_points_earned.toInt(), r.base_points_total.toInt())
                    } else null,
                    platinumAt = r.platinum_at?.instant(),
                    firstUnlockAt = r.first_unlock_at?.instant(),
                    lastBaseUnlockAt = r.last_base_unlock_at?.instant(),
                    raAward = if (r.award_kind != null && r.award_at != null) {
                        RaGameAward(RaAwardKind.valueOf(r.award_kind), r.award_at.instant())
                    } else null,
                    lastActivityAt = r.last_activity_at?.instant(),
                    rareEarned = r.rare_earned.toInt(),
                    meanRarity = r.mean_rarity,
                )
            }
        }

    // saveGameDetail siempre actualiza la fila del juego, asi que el header notifica tambien tras guardar detalle.
    override fun observeGameDetail(key: GameKey): Flow<GameDetailData?> =
        q.selectGameDetailHeader(key.platform.name, key.externalId).asFlow().mapToOneOrNull(dispatcher)
            .map<_, GameDetailData?> { h ->
                if (h == null) return@map null
                val p = key.platform.name
                val id = key.externalId
                // Una sola transaccion: grupos, logros y desbloqueos de la misma version.
                db.transactionWithResult {
                    GameDetailData(
                        game = Game(
                            key, h.title, h.cover_url, h.icon_url, h.sub_platform,
                            h.last_played_at?.instant(), h.playtime_minutes?.toInt(),
                        ),
                        accountName = h.account_name,
                        raAward = if (h.award_kind != null && h.award_at != null) {
                            RaGameAward(RaAwardKind.valueOf(h.award_kind), h.award_at.instant())
                        } else null,
                        hasDetail = h.detail_synced_at != null,
                        groups = q.selectGroupsOf(p, id).executeAsList()
                            .map { AchievementGroup(key, it.group_id, it.name, it.is_base != 0L) },
                        achievements = q.selectAchievementsOf(p, id).executeAsList().map {
                            Achievement(
                                AchievementKey(key, it.external_id), it.group_id, it.name, it.description,
                                it.icon_url, it.tier?.let(Tier::valueOf), it.points?.toInt(),
                                it.global_rarity_percent, it.hidden != 0L, it.display_order.toInt(),
                            )
                        },
                        unlocks = q.selectUnlocksOf(p, id).executeAsList().associate {
                            val ak = AchievementKey(key, it.achievement_id)
                            ak to Unlock(ak, it.unlocked_at.instant(), it.hardcore_at?.instant())
                        },
                        summary = if (h.summary_earned == null && h.summary_total == null) null else {
                            Progress((h.summary_earned ?: 0L).toInt(), (h.summary_total ?: 0L).toInt())
                        },
                    )
                }
            }
            .flowOn(dispatcher)

    override suspend fun syncState(p: Platform): Instant? = withContext(dispatcher) {
        q.selectSyncState(p.name).executeAsOneOrNull()?.instant()
    }

    override suspend fun setSyncState(p: Platform, lastSuccessAt: Instant): Unit = withContext(dispatcher) {
        q.upsertSyncState(p.name, lastSuccessAt.ms())
        Unit
    }

    override fun observeDatabaseStats(): Flow<DatabaseStats> =
        q.selectDatabaseStats().asFlow().mapToOne(dispatcher).map { r ->
            DatabaseStats(
                accounts = r.accounts.toInt(),
                gamesTotal = r.games_total.toInt(),
                gamesWithDetail = r.games_with_detail.toInt(),
                gamesWithArt = r.games_with_art.toInt(),
                achievementsTotal = r.achievements_total.toInt(),
                unlocksTotal = r.unlocks_total.toInt(),
                unlocksUndated = r.unlocks_undated.toInt(),
            )
        }

    override fun observeUnlockStats(platform: Platform?): Flow<List<UnlockStatRow>> =
        q.selectUnlockStats(platform?.name).asFlow().mapToList(dispatcher).map { rows ->
            rows.map { r ->
                val gameKey = GameKey(Platform.valueOf(r.platform), r.game_id)
                UnlockStatRow(
                    key = AchievementKey(gameKey, r.achievement_id),
                    gameTitle = r.game_title,
                    achievementName = r.achievement_name,
                    tier = r.tier?.let(Tier::valueOf),
                    points = r.points?.toInt(),
                    globalRarityPercent = r.global_rarity_percent,
                    unlockedAt = r.unlocked_at.instant(),
                    hardcoreAt = r.hardcore_at?.instant(),
                    iconUrl = r.icon_url,
                )
            }
        }

    override suspend fun saveProfileSnapshotIfChanged(snapshot: ProfileSnapshot): Unit = withContext(dispatcher) {
        db.transaction {
            val latest = q.selectLatestProfileSnapshot(snapshot.platform.name).executeAsOneOrNull()
            val changed = latest == null ||
                latest.games_count.toInt() != snapshot.gamesCount ||
                latest.completed_count.toInt() != snapshot.completedCount ||
                latest.unlocks_count.toInt() != snapshot.unlocksCount ||
                latest.native_level?.toInt() != snapshot.nativeLevel ||
                latest.native_points?.toInt() != snapshot.nativePoints ||
                meanCompletionChanged(latest.mean_completion, snapshot.meanCompletion)
            if (changed) {
                q.insertProfileSnapshot(
                    platform = snapshot.platform.name,
                    at = snapshot.at.ms(),
                    games_count = snapshot.gamesCount.toLong(),
                    completed_count = snapshot.completedCount.toLong(),
                    unlocks_count = snapshot.unlocksCount.toLong(),
                    mean_completion = snapshot.meanCompletion,
                    native_level = snapshot.nativeLevel?.toLong(),
                    native_points = snapshot.nativePoints?.toLong(),
                )
            }
        }
    }

    override fun observeProfileSnapshots(platform: Platform?): Flow<List<ProfileSnapshot>> =
        q.selectProfileSnapshots(platform?.name).asFlow().mapToList(dispatcher).map { rows ->
            rows.map { r ->
                ProfileSnapshot(
                    platform = Platform.valueOf(r.platform),
                    at = r.at.instant(),
                    gamesCount = r.games_count.toInt(),
                    completedCount = r.completed_count.toInt(),
                    unlocksCount = r.unlocks_count.toInt(),
                    meanCompletion = r.mean_completion,
                    nativeLevel = r.native_level?.toInt(),
                    nativePoints = r.native_points?.toInt(),
                )
            }
        }

    private fun meanCompletionChanged(previous: Double?, current: Double?): Boolean = when {
        previous == null && current == null -> false
        previous == null || current == null -> true
        else -> abs(previous - current) >= 0.05 - 1e-9
    }
}

private val WHITESPACE_RUN = Regex("\\s+")
