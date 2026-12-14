package dev.logros.ui.games.catalog

import dev.logros.core.model.GameKey
import dev.logros.core.model.GameMetadata
import dev.logros.core.model.Platform
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.settings.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

class GameCatalogLoader(
    private val repo: AchievementRepository,
    private val settings: SettingsStore,
    private val catalog: IgdbCatalog,
    val descriptions: GameDescriptionTranslator,
) {
    private val lookups = List(32) { Mutex() }
    private val writes = Mutex()
    private val covers = MutableStateFlow<Map<GameKey, String>>(emptyMap())
    internal val coverUrls = covers.asStateFlow()
    internal val configurationChanges = catalog.configurationChanges

    suspend fun isConfigured() = catalog.isConfigured()
    suspend fun search(title: String) = catalog.search(title)

    internal fun preference(key: GameKey) = settings.observe(preferenceKey(key))

    internal fun banner(key: GameKey) = settings.observe(bannerKey(key))

    internal suspend fun setBanner(key: GameKey, url: String?) = settings.put(bannerKey(key), url)

    internal suspend fun companionCatalog(
        key: GameKey, title: String, subPlatform: String?, needsNativeBanner: Boolean,
    ): CompanionGameCatalog {
        val chosenBanner = banner(key).first()
        val metadata = catalogAttempt { load(key, title, subPlatform) }.getOrNull()
        val platforms = metadata?.igdbId?.let { id ->
            catalogAttempt { if (catalog.isConfigured()) catalog.getBacklogDetails(id)?.platforms else null }.getOrNull()
        }.orEmpty()
        val fallbackBanner = metadata?.heroUrl ?: if (chosenBanner == null && needsNativeBanner) {
            catalogAttempt { repo.observeGameDetail(key).first()?.nativeMetadata?.heroUrl }.getOrNull()
        } else null
        return CompanionGameCatalog(chosenBanner, fallbackBanner, platforms)
    }

    internal suspend fun load(key: GameKey, title: String, subPlatform: String?): GameMetadata? =
        lookups[key.hashCode().mod(lookups.size)].withLock {
            val cached = repo.findIgdbMetadata(key)
            if (cached != null) return@withLock cached.also { rememberCover(key, it.coverUrl) }
            val retryKey = "android.igdb-retry.v2.${key.settingId()}"
            val retryAt = settings.observe(retryKey).first()?.toLongOrNull()
            if (!catalog.isConfigured() || (retryAt != null && Clock.System.now().epochSeconds < retryAt)) {
                return@withLock null
            }
            val matched = catalog.findBestMatch(key, title, subPlatform)?.metadata
            writes.withLock {
                val chosen = repo.findIgdbMetadata(key) ?: if (matched != null && catalog.isConfigured()) {
                    repo.saveIgdbMetadata(key, matched)
                    settings.put(preferenceKey(key), null)
                    matched
                } else {
                    if (catalog.isConfigured()) {
                        settings.put(retryKey, (Clock.System.now().epochSeconds + RETRY_SECONDS).toString())
                    }
                    null
                }
                rememberCover(key, chosen?.coverUrl)
                chosen
            }
        }

    internal suspend fun saveManualMatch(key: GameKey, match: CatalogGame) = writes.withLock {
        repo.saveIgdbMetadata(key, match.metadata)
        settings.put(preferenceKey(key), "manual")
        rememberCover(key, match.metadata.coverUrl)
    }

    internal fun removeUnownedCovers(keys: Set<GameKey>) {
        covers.update { old -> if (old.keys.all { it in keys }) old else old.filterKeys { it in keys } }
    }

    private fun rememberCover(key: GameKey, url: String?) {
        covers.update { old -> if (url == old[key]) old else if (url == null) old - key else old + (key to url) }
    }
}

internal data class CompanionGameCatalog(
    val chosenBanner: String?,
    val fallbackBanner: String?,
    val platforms: List<String>,
)

internal suspend fun <T> catalogAttempt(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    Result.failure(error)
}

private const val RETRY_SECONDS = 7 * 24 * 60 * 60L

private fun preferenceKey(key: GameKey) = "android.igdb-prefer.${key.settingId()}"
private fun bannerKey(key: GameKey) = "android.banner.${key.settingId()}"

private fun GameKey.settingId(): String {
    val name = when (platform) {
        Platform.PSN -> "psn"
        Platform.STEAM -> "steam"
        Platform.RETROACHIEVEMENTS -> "retroachievements"
        Platform.XBOX -> "xbox"
    }
    return "$name:$externalId"
}
