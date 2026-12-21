package dev.logros.data.repo

import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import kotlinx.coroutines.flow.Flow

/** Mensaje de validación del core que se puede presentar al usuario. */
class CoreInputException(message: String) : IllegalArgumentException(message)

enum class TierListSourceKind { PLAYED, COMPLETED, PLATINUM, MANUAL }

data class TierListSource(val kind: TierListSourceKind, val platform: Platform? = null)

data class TierListSummary(
    val id: Long,
    val name: String,
    val source: TierListSource,
    val ranked: Int,
    val total: Int,
    val preview: List<TierListGame>,
)

data class TierListView(
    val id: Long,
    val name: String,
    val source: TierListSource,
    val tiers: List<TierListTier>,
    val unranked: List<TierListGame>,
)

data class TierListTier(val id: Long, val name: String, val color: String, val games: List<TierListGame>)
data class TierListGame(val game: Game, val completed: Boolean)
data class TierDraft(val id: Long?, val name: String, val color: String)
data class TierListImport(val listId: Long, val skipped: Int)

interface TierListRepository {
    fun observeLists(): Flow<Result<List<TierListSummary>>>
    fun observeList(id: Long): Flow<Result<TierListView?>>
    suspend fun create(name: String, source: TierListSource): Long
    suspend fun update(id: Long, name: String, source: TierListSource)
    suspend fun delete(id: Long)
    suspend fun setTiers(id: Long, tiers: List<TierDraft>)
    suspend fun place(id: Long, key: GameKey, tierId: Long?, index: Int)
    suspend fun add(id: Long, key: GameKey)
    suspend fun remove(id: Long, key: GameKey)
    suspend fun export(id: Long): String
    suspend fun import(json: String): TierListImport
}
