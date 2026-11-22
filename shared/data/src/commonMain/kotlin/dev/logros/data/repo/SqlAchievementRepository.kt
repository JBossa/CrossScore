package dev.logros.data.repo

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import dev.logros.core.metrics.Progress
import dev.logros.core.model.Account
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.Unlock
import dev.logros.data.db.LogrosDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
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
        q.upsertAccount(
            a.platform.name, a.externalId, a.username, a.avatarUrl,
            Json.encodeToString(statsSerializer, a.nativeStats),
        )
        Unit
    }

    override suspend fun saveGameSummary(game: Game, raAward: RaGameAward?, lastActivityAt: Instant?) =
        withContext(dispatcher) {
            db.transaction {
                val p = game.key.platform.name
                val id = game.key.externalId
                q.insertGameIfAbsent(p, id, game.title)
                q.updateGameSummary(
                    game.title, game.coverUrl, game.iconUrl, game.subPlatform,
                    game.lastPlayedAt?.ms(), game.playtimeMinutes?.toLong(), lastActivityAt?.ms(), p, id,
                )
                if (raAward != null) {
                    q.upsertRaAward(p, id, raAward.kind.name, raAward.at.ms())
                }
            }
        }

    override suspend fun saveGameDetail(
        game: GameKey,
        groups: List<AchievementGroup>,
        achievements: List<Achievement>,
        unlocks: List<Unlock>,
        syncedAt: Instant,
        activityAt: Instant?,
    ) = withContext(dispatcher) {
        val p = game.platform.name
        val id = game.externalId
        db.transaction {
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
            q.markDetailSynced(syncedAt.ms(), activityAt?.ms(), p, id)
        }
    }

    override suspend fun detailSyncedAt(game: GameKey): Instant? = withContext(dispatcher) {
        q.selectDetailSyncedAt(game.platform.name, game.externalId).executeAsOneOrNull()?.detail_synced_at?.instant()
    }

    override suspend fun storedLastActivity(game: GameKey): Instant? = withContext(dispatcher) {
        q.selectDetailActivityAt(game.platform.name, game.externalId).executeAsOneOrNull()?.detail_activity_at?.instant()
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
                    base = Progress(r.base_earned.toInt(), r.base_total.toInt()),
                    platinumEarned = r.platinum_earned > 0,
                    raAward = if (r.award_kind != null && r.award_at != null) {
                        RaGameAward(RaAwardKind.valueOf(r.award_kind), r.award_at.instant())
                    } else null,
                    lastActivityAt = r.last_activity_at?.instant(),
                )
            }
        }

    override suspend fun syncState(p: Platform): Instant? = withContext(dispatcher) {
        q.selectSyncState(p.name).executeAsOneOrNull()?.instant()
    }

    override suspend fun setSyncState(p: Platform, lastSuccessAt: Instant): Unit = withContext(dispatcher) {
        q.upsertSyncState(p.name, lastSuccessAt.ms())
        Unit
    }
}
