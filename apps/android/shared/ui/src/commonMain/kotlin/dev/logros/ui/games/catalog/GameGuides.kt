package dev.logros.ui.games.catalog

import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.settings.SettingsStore
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.encodeURLPathPart
import io.ktor.http.encodeURLQueryComponent
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

data class SteamGuideLink(
    val appId: UInt,
    val url: String,
) {
    val subtitle: String get() = "Guías de la comunidad"
}

data class PsnProfilesGuideLink(
    val url: String,
    val isCustomDirectUrl: Boolean,
) {
    val subtitle: String
        get() = if (isCustomDirectUrl) "Enlace directo guardado" else "Buscar guías por nombre"
}

data class PowerPyxGuideLink(
    val url: String,
) {
    val subtitle: String get() = "Buscar guías y coleccionables"
}

data class GameGuides(
    val steam: SteamGuideLink? = null,
    val psnProfiles: PsnProfilesGuideLink? = null,
    val powerPyx: PowerPyxGuideLink? = null,
) {
    val hasAny: Boolean get() = steam != null || psnProfiles != null || powerPyx != null

    companion object {
        val Empty = GameGuides()
    }
}

object GameGuideRules {
    private val NON_COMMERCIAL_RETRO_TAG = Regex(
        "~(?:Hack|Homebrew|Prototype|Unlicensed|Demo|Test\\s*Kit)~",
        RegexOption.IGNORE_CASE,
    )
    private val INLINE_TRADEMARK = Regex("(?<=[\\p{L}\\p{N}])[™®©](?=[\\p{L}\\p{N}])")
    private val TILDE_TAG = Regex("~[^~]*~")
    private val BRACKET_TAG = Regex("\\[[^\\]]*]")
    private val TRAILING_PAREN_PLATFORM = Regex(
        "\\s*\\((?:PS[1-5]|PS\\s*Vita|Vita|PSP|PS4\\s*(?:&|\\+|/|and)\\s*PS5|PS5\\s*(?:&|\\+|/|and)\\s*PS4|PC|Windows|Steam|Xbox(?:\\s+(?:One|360|Series\\s*X\\|?S))?|Switch|USA|Europe|Japan|World|En|Es|Multi\\d*)\\)\\s*$",
        RegexOption.IGNORE_CASE,
    )
    private val TRAILING_PLATFORM_SUFFIX = Regex(
        "(?:\\s*[-–—:]\\s*|\\s+)(?:PS4\\s*(?:&|\\+|/|and)\\s*PS5|PS5\\s*(?:&|\\+|/|and)\\s*PS4|PS[3-5]|PS\\s*Vita|Trophies)\\s*$",
        RegexOption.IGNORE_CASE,
    )
    private val TRAILING_EDITION_SUFFIX = Regex(
        "(?:\\s*[-–—:]\\s*|\\s+)\\(?(?:(?:the\\s+)?definitive(?:\\s+edition)?|game\\s+of\\s+the\\s+year(?:\\s+edition)?|edici[oó]n\\s+(?:del\\s+)?juego\\s+del\\s+a[ñn]o|goty(?:\\s+edition)?|complete(?:\\s+edition)?|ultimate(?:\\s+edition)?|deluxe(?:\\s+edition)?|premium(?:\\s+edition)?|collector'?s(?:\\s+edition)?|gold(?:\\s+edition)?|standard(?:\\s+edition)?|special(?:\\s+edition)?|anniversary(?:\\s+edition)?|enhanced(?:\\s+edition)?|extended(?:\\s+edition)?|voidheart(?:\\s+edition)?|royal\\s+edition|director'?s\\s+cut|hd\\s+remaster(?:ed)?|remastered|bundle)\\)?\\s*$",
        RegexOption.IGNORE_CASE,
    )
    private val MULTI_SPACE = Regex("\\s+")
    private val PATH_UNSAFE_PUNCTUATION = Regex("[^\\p{L}\\p{N}\\s]+")

    private val NON_GAME_KEYWORDS = listOf(
        "soundtrack", "ost", "artbook", "art book", "season pass", "expansion pass", "dlc", "costume", "skin",
        "avatar", "theme", "demo", "trial", "beta", "dedicated server", "sdk", "digital guide", "upgrade pack",
        "starter pack", "currency", "add on", "addon",
    )

    private val EXCLUDED_PLAYSTATION_CONTENT_TYPES = setOf(
        "add-on", "avatar", "application", "character", "costume", "demo", "dynamic theme", "episode", "item",
        "level", "map", "soundtrack", "static theme", "theme", "vehicle", "video", "weapon",
    )

    private val ROMAN_NUMERALS = mapOf(
        "ii" to "2", "iii" to "3", "iv" to "4", "v" to "5", "vi" to "6",
        "vii" to "7", "viii" to "8", "ix" to "9", "x" to "10",
    )

    private val ORDINAL_PREFIXES = setOf("part", "episode", "chapter", "act", "vol", "volume")

    fun steamGuidesUrl(appId: UInt): String =
        "https://steamcommunity.com/app/$appId/guides/?searchText=&browsefilter=toprated&browsesort=creationorder&requiredtags%5B%5D=-1"

    fun psnProfilesSearchUrl(title: String): String {
        val clean = cleanTitleForSearch(title).ifEmpty { title.trim() }
        return "https://psnprofiles.com/search/guides?q=${clean.encodeURLQueryComponent(encodeFull = true, spaceToPlus = false)}"
    }

    fun powerPyxSearchUrl(title: String): String {
        val clean = cleanTitleForSearch(title)
        val query = MULTI_SPACE.replace(clean.replace(':', ' '), " ").trim()
            .ifEmpty { clean.ifEmpty { title.trim() } }
        val encoded = query.split(' ')
            .filter(String::isNotEmpty)
            .joinToString("+") { it.encodeURLQueryComponent(encodeFull = true, spaceToPlus = false) }
        return "https://www.powerpyx.com/?s=$encoded"
    }

    fun tryNormalizePsnProfilesUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        var candidate = raw.trim()
        if (candidate.any(Char::isWhitespace)) return null
        if (candidate.startsWith("psnprofiles.com/", ignoreCase = true) ||
            candidate.startsWith("www.psnprofiles.com/", ignoreCase = true)
        ) {
            candidate = "https://$candidate"
        }
        if (!candidate.startsWith("https://", ignoreCase = true)) return null
        return runCatching {
            val parsed = Url(candidate)
            if (parsed.protocol != URLProtocol.HTTPS || parsed.user != null || parsed.password != null) return null
            val host = parsed.host.lowercase()
            if (host != "psnprofiles.com" && host != "www.psnprofiles.com") return null
            val path = parsed.encodedPath.trimEnd('/')
            if (path.isEmpty()) return null
            URLBuilder(parsed).apply {
                protocol = URLProtocol.HTTPS
                this.host = "psnprofiles.com"
                port = URLProtocol.HTTPS.defaultPort
            }.buildString()
        }.getOrNull()
    }

    fun isNonCommercialRetroTitle(platform: Platform, title: String): Boolean =
        platform == Platform.RETROACHIEVEMENTS && NON_COMMERCIAL_RETRO_TAG.containsMatchIn(title)

    fun cleanTitleForSearch(title: String): String {
        var value = INLINE_TRADEMARK.replace(title, " ")
            .replace("™", "")
            .replace("®", "")
            .replace("©", "")
        value = TILDE_TAG.replace(value, " ")
        value = BRACKET_TAG.replace(value, " ")
        value = MULTI_SPACE.replace(value, " ").trim()
        while (true) {
            var next = TRAILING_PAREN_PLATFORM.replace(value, "")
            next = TRAILING_PLATFORM_SUFFIX.replace(next, "")
            next = MULTI_SPACE.replace(next, " ").trim()
            if (next.isEmpty() || next == value) break
            value = next
        }
        return value
    }

    fun stripEditionSuffix(title: String): String {
        var value = cleanTitleForSearch(title)
        while (true) {
            val next = TRAILING_EDITION_SUFFIX.replace(value, "").trim()
            if (next.isEmpty() || next == value) break
            value = next
        }
        return value
    }

    fun cleanForPathSearch(title: String): String =
        MULTI_SPACE.replace(PATH_UNSAFE_PUNCTUATION.replace(cleanTitleForSearch(title), " "), " ").trim()

    fun normalizeForMatch(value: String): String {
        val spaced = INLINE_TRADEMARK.replace(value, " ")
            .replace("™", "")
            .replace("®", "")
            .replace("©", "")
            .replace("&", " and ")
        val tokens = foldGameTitle(spaced)
            .map { if (it.isLetterOrDigit()) it else ' ' }
            .joinToString("")
            .split(' ')
            .filter(String::isNotEmpty)
            .toMutableList()
        for (i in tokens.indices) {
            val token = tokens[i]
            val arabic = ROMAN_NUMERALS[token]
            if (arabic != null) {
                tokens[i] = arabic
            } else if (token == "i" && i > 0 && tokens[i - 1] in ORDINAL_PREFIXES) {
                tokens[i] = "1"
            }
        }
        return tokens.joinToString(" ")
    }

    fun titleMatchScore(queryTitle: String, candidateTitle: String): Int {
        val queryClean = cleanTitleForSearch(queryTitle)
        val candidateClean = cleanTitleForSearch(candidateTitle)
        val queryNormalized = normalizeForMatch(queryClean)
        val candidateNormalized = normalizeForMatch(candidateClean)
        if (queryNormalized.isEmpty() || candidateNormalized.isEmpty()) return 0
        if (containsExcludedKeyword(queryNormalized, candidateNormalized)) return 0
        if (candidateNormalized == queryNormalized) return 100
        val candidateBase = normalizeForMatch(stripEditionSuffix(candidateClean))
        if (candidateBase == queryNormalized) return 90
        val queryBase = normalizeForMatch(stripEditionSuffix(queryClean))
        if (queryBase.isNotEmpty() && (candidateNormalized == queryBase || candidateBase == queryBase)) return 85
        return 0
    }

    fun isPlayStationTrophyPlatform(platform: String?): Boolean {
        if (platform.isNullOrBlank()) return false
        val normalized = normalizeForMatch(platform).replace("playstation ", "ps")
        return normalized == "ps3" || normalized == "ps4" || normalized == "ps5" ||
            normalized == "psvita" || normalized == "ps vita" || normalized == "vita"
    }

    fun isXboxAchievementPlatform(platform: String?): Boolean {
        if (platform.isNullOrBlank()) return false
        return when (normalizeCatalogName(platform)) {
            "xbox 360", "xbox360", "x360",
            "xbox one", "xboxone", "xone",
            "xbox series x s", "xbox series x", "xbox series s", "series x s", "xbsx",
            -> true
            else -> false
        }
    }

    fun isExcludedPlayStationContentType(contentType: String?): Boolean =
        !contentType.isNullOrBlank() && contentType.trim().lowercase() in EXCLUDED_PLAYSTATION_CONTENT_TYPES

    private fun containsExcludedKeyword(queryNormalized: String, candidateNormalized: String): Boolean =
        NON_GAME_KEYWORDS.any { keyword ->
            containsWholePhrase(candidateNormalized, keyword) && !containsWholePhrase(queryNormalized, keyword)
        }

    private fun containsWholePhrase(haystack: String, phrase: String): Boolean {
        var index = haystack.indexOf(phrase)
        while (index >= 0) {
            val startOk = index == 0 || haystack[index - 1] == ' '
            val end = index + phrase.length
            val endOk = end == haystack.length || haystack[end] == ' '
            if (startOk && endOk) return true
            index = haystack.indexOf(phrase, index + 1)
        }
        return false
    }
}

class GameGuidesCatalog(
    private val client: HttpClient,
    private val settings: SettingsStore,
    private val igdb: IgdbCatalog? = null,
    private val clock: Clock = Clock.System,
) {
    private val lookups = List(32) { Mutex() }

    fun observeCustomPsnProfilesUrl(key: GameKey): Flow<String?> =
        settings.observe(customPsnProfilesSettingKey(key))

    fun observeCustomPsnProfilesUrlForBacklog(backlogId: Long): Flow<String?> =
        settings.observe(backlogCustomPsnProfilesSettingKey(backlogId))

    suspend fun saveCustomPsnProfilesUrl(key: GameKey, url: String?) =
        saveCustomPsnProfilesUrlBySettingKey(customPsnProfilesSettingKey(key), url)

    suspend fun saveCustomPsnProfilesUrlForBacklog(backlogId: Long, url: String?) =
        saveCustomPsnProfilesUrlBySettingKey(backlogCustomPsnProfilesSettingKey(backlogId), url)

    suspend fun getGuides(key: GameKey, title: String, igdbId: Long?, customPsnProfilesUrl: String?): GameGuides {
        val cacheKey = cacheSettingKey(key)
        val resolved = lookups[cacheKey.hashCode().mod(lookups.size)].withLock {
            resolveCachedOrRemote(
                cacheKey = cacheKey,
                title = title,
                igdbId = igdbId,
                initialSteamAppId = key.externalId.toUIntOrNull()?.takeIf { it > 0u && key.platform == Platform.STEAM },
                initialPsnExists = key.platform == Platform.PSN,
                initialXboxExists = key.platform == Platform.XBOX,
                nonCommercial = GameGuideRules.isNonCommercialRetroTitle(key.platform, title),
            )
        }
        return buildGuides(title, resolved.steamAppId, resolved.psnExists, resolved.xboxExists, customPsnProfilesUrl)
    }

    suspend fun getBacklogGuides(
        backlogId: Long,
        title: String,
        igdbId: Long? = backlogId.takeIf { it > 0L },
        platforms: List<String> = emptyList(),
        steamAppId: UInt? = null,
        trackedKey: GameKey? = null,
        customPsnProfilesUrl: String? = null,
    ): GameGuides {
        val cacheKey = backlogCacheSettingKey(backlogId)
        val initialSteamAppId = resolveBacklogSteamAppId(steamAppId, trackedKey)
        val initialPsnExists = hasBacklogPlayStationTrophyPlatform(platforms, trackedKey)
        val initialXboxExists = hasBacklogXboxAchievementPlatform(platforms, trackedKey)
        val nonCommercial = trackedKey?.let { GameGuideRules.isNonCommercialRetroTitle(it.platform, title) } ?: false
        val resolved = lookups[cacheKey.hashCode().mod(lookups.size)].withLock {
            resolveCachedOrRemote(
                cacheKey = cacheKey,
                title = title,
                igdbId = igdbId,
                initialSteamAppId = initialSteamAppId,
                initialPsnExists = initialPsnExists,
                initialXboxExists = initialXboxExists,
                nonCommercial = nonCommercial,
            )
        }
        return buildGuides(title, resolved.steamAppId, resolved.psnExists, resolved.xboxExists, customPsnProfilesUrl)
    }

    private suspend fun saveCustomPsnProfilesUrlBySettingKey(settingKey: String, url: String?) {
        val normalized = if (url.isNullOrBlank()) {
            null
        } else {
            GameGuideRules.tryNormalizePsnProfilesUrl(url)
                ?: throw IllegalArgumentException("Ingresa una URL válida de psnprofiles.com.")
        }
        settings.put(settingKey, normalized)
    }

    private suspend fun resolveCachedOrRemote(
        cacheKey: String,
        title: String,
        igdbId: Long?,
        initialSteamAppId: UInt?,
        initialPsnExists: Boolean,
        initialXboxExists: Boolean,
        nonCommercial: Boolean,
    ): CachedGuides {
        val now = clock.now().epochSeconds
        val cached = parseCache(settings.observe(cacheKey).first())
        if (cached != null && cached.title == title && cached.igdbId == igdbId && cached.expiresAt > now) {
            val mergedSteam = initialSteamAppId ?: cached.steamAppId
            val mergedPsn = initialPsnExists || cached.psnExists
            val mergedXbox = initialXboxExists || cached.xboxExists
            if (mergedSteam == cached.steamAppId && mergedPsn == cached.psnExists && mergedXbox == cached.xboxExists) {
                return cached
            }
            val ttlSeconds = if (mergedSteam != null || mergedPsn || mergedXbox) FOUND_CACHE_SECONDS else MISSING_CACHE_SECONDS
            val enriched = cached.copy(
                steamAppId = mergedSteam,
                psnExists = mergedPsn,
                xboxExists = mergedXbox,
                expiresAt = now + ttlSeconds,
            )
            settings.put(cacheKey, encodeCache(enriched))
            return enriched
        }

        var steamAppId = initialSteamAppId
        var psnExists = initialPsnExists
        var xboxExists = initialXboxExists

        if (!nonCommercial && igdbId != null && igdbId > 0 && igdb != null && (steamAppId == null || !psnExists)) {
            val hints = guideAttempt {
                if (igdb.isConfigured()) igdb.getGuideHints(igdbId) else null
            }.getOrNull()
            if (hints != null) {
                if (steamAppId == null) steamAppId = hints.steamAppId
                if (hints.hasPlayStationTrophyPlatform) psnExists = true
                if (hints.hasXboxAchievementPlatform) xboxExists = true
            }
        }

        val (steamResult, psnResult) = coroutineScope {
            val steamDeferred = async {
                if (steamAppId != null || nonCommercial) SteamStoreResult(steamAppId, transientError = false)
                else searchSteamStore(title)
            }
            val psnDeferred = async {
                if (psnExists || nonCommercial) PsnLookupResult(psnExists, transientError = false)
                else searchPlayStationStore(title)
            }
            steamDeferred.await() to psnDeferred.await()
        }

        val hadTransientError = steamResult.transientError || psnResult.transientError
        val ttlSeconds = if (steamResult.appId != null || psnResult.exists || xboxExists) FOUND_CACHE_SECONDS else MISSING_CACHE_SECONDS
        val resolved = CachedGuides(
            title = title,
            igdbId = igdbId,
            steamAppId = steamResult.appId,
            psnExists = psnResult.exists,
            xboxExists = xboxExists,
            expiresAt = now + ttlSeconds,
        )
        if (!hadTransientError) {
            settings.put(cacheKey, encodeCache(resolved))
        }
        return resolved
    }

    private suspend fun searchSteamStore(title: String): SteamStoreResult {
        val clean = GameGuideRules.cleanTitleForSearch(title)
        if (clean.isEmpty()) return SteamStoreResult(null, false)
        val first = querySteamStore(title, clean)
        if (first.appId != null || first.transientError) return first
        val stripped = GameGuideRules.stripEditionSuffix(clean)
        if (stripped.isNotEmpty() && !stripped.equals(clean, ignoreCase = true)) {
            return querySteamStore(title, stripped)
        }
        return SteamStoreResult(null, false)
    }

    private suspend fun querySteamStore(originalTitle: String, query: String): SteamStoreResult = guideAttempt {
        withTimeoutOrNull(12.seconds) {
            val response = client.get("https://store.steampowered.com/api/storesearch/") {
                parameter("term", query)
                parameter("l", "english")
                parameter("cc", "US")
            }
            if (!response.status.isSuccess()) return@withTimeoutOrNull SteamStoreResult(null, transientError = true)
            val root = Json.parseToJsonElement(response.bodyAsText()) as? JsonObject
                ?: return@withTimeoutOrNull SteamStoreResult(null, transientError = true)
            val items = (root["items"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            val best = items.mapIndexedNotNull { index, item ->
                val type = item["type"].string()
                val id = item["id"].integer()?.takeIf { it > 0 && it <= UInt.MAX_VALUE.toLong() }?.toUInt()
                val name = item["name"].string()
                if (!type.equals("app", ignoreCase = true) || id == null || name == null) return@mapIndexedNotNull null
                val score = GameGuideRules.titleMatchScore(originalTitle, name)
                if (score <= 0) null else Triple(id, name, score to index)
            }.sortedWith(
                compareByDescending<Triple<UInt, String, Pair<Int, Int>>> { it.third.first }
                    .thenBy { it.second.length }
                    .thenBy { it.third.second },
            ).firstOrNull()
            SteamStoreResult(best?.first, transientError = false)
        } ?: SteamStoreResult(null, transientError = true)
    }.getOrElse { SteamStoreResult(null, transientError = true) }

    private suspend fun searchPlayStationStore(title: String): PsnLookupResult {
        val query = GameGuideRules.cleanForPathSearch(title)
        if (query.isEmpty()) return PsnLookupResult(false, false)
        val first = queryPlayStationStore(title, query)
        if (first.exists || first.transientError) return first
        val stripped = GameGuideRules.cleanForPathSearch(GameGuideRules.stripEditionSuffix(title))
        if (stripped.isNotEmpty() && !stripped.equals(query, ignoreCase = true)) {
            return queryPlayStationStore(title, stripped)
        }
        return PsnLookupResult(false, false)
    }

    private suspend fun queryPlayStationStore(originalTitle: String, query: String): PsnLookupResult = guideAttempt {
        withTimeoutOrNull(12.seconds) {
            val pathSegment = query.encodeURLPathPart()
            val response = client.get("https://store.playstation.com/store/api/chihiro/00_09_000/tumbler/US/en/999/$pathSegment") {
                parameter("suggested_size", "15")
                parameter("mode", "game")
            }
            if (!response.status.isSuccess()) return@withTimeoutOrNull PsnLookupResult(false, transientError = true)
            val root = Json.parseToJsonElement(response.bodyAsText()) as? JsonObject
                ?: return@withTimeoutOrNull PsnLookupResult(false, transientError = true)
            val links = (root["links"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            val matched = links.any { link ->
                val name = link["name"].string() ?: return@any false
                val contentType = link["game_contentType"].string()
                if (GameGuideRules.isExcludedPlayStationContentType(contentType)) return@any false
                val platforms = (link["playable_platform"] as? JsonArray).orEmpty().mapNotNull { it.string() }
                platforms.any(GameGuideRules::isPlayStationTrophyPlatform) &&
                    GameGuideRules.titleMatchScore(originalTitle, name) > 0
            }
            PsnLookupResult(matched, transientError = false)
        } ?: PsnLookupResult(false, transientError = true)
    }.getOrElse { PsnLookupResult(false, transientError = true) }

    private data class CachedGuides(
        val title: String,
        val igdbId: Long?,
        val steamAppId: UInt?,
        val psnExists: Boolean,
        val xboxExists: Boolean = false,
        val expiresAt: Long,
    )

    private data class SteamStoreResult(val appId: UInt?, val transientError: Boolean)
    private data class PsnLookupResult(val exists: Boolean, val transientError: Boolean)

    companion object {
        private const val FOUND_CACHE_SECONDS = 7 * 24 * 60 * 60L
        private const val MISSING_CACHE_SECONDS = 3 * 24 * 60 * 60L

        fun buildImmediate(key: GameKey, title: String, customPsnProfilesUrl: String?): GameGuides {
            val steamId = key.externalId.toUIntOrNull()?.takeIf { it > 0u && key.platform == Platform.STEAM }
            val psnExists = key.platform == Platform.PSN
            val xboxExists = key.platform == Platform.XBOX
            return buildGuides(title, steamId, psnExists, xboxExists, customPsnProfilesUrl)
        }

        fun buildImmediateForBacklog(
            title: String,
            platforms: List<String> = emptyList(),
            steamAppId: UInt? = null,
            trackedKey: GameKey? = null,
            customPsnProfilesUrl: String? = null,
        ): GameGuides {
            val steamId = resolveBacklogSteamAppId(steamAppId, trackedKey)
            val psnExists = hasBacklogPlayStationTrophyPlatform(platforms, trackedKey)
            val xboxExists = hasBacklogXboxAchievementPlatform(platforms, trackedKey)
            return buildGuides(title, steamId, psnExists, xboxExists, customPsnProfilesUrl)
        }

        private fun resolveBacklogSteamAppId(steamAppId: UInt?, trackedKey: GameKey?): UInt? =
            steamAppId?.takeIf { it > 0u }
                ?: trackedKey?.externalId?.toUIntOrNull()?.takeIf { it > 0u && trackedKey.platform == Platform.STEAM }

        private fun hasBacklogPlayStationTrophyPlatform(platforms: List<String>, trackedKey: GameKey?): Boolean =
            trackedKey?.platform == Platform.PSN || platforms.any(GameGuideRules::isPlayStationTrophyPlatform)

        private fun hasBacklogXboxAchievementPlatform(platforms: List<String>, trackedKey: GameKey?): Boolean =
            trackedKey?.platform == Platform.XBOX || platforms.any(GameGuideRules::isXboxAchievementPlatform)

        internal fun buildGuides(
            title: String,
            steamAppId: UInt?,
            psnExists: Boolean,
            xboxExists: Boolean = false,
            customPsnProfilesUrl: String? = null,
        ): GameGuides {
            val steam = steamAppId?.let { id -> SteamGuideLink(id, GameGuideRules.steamGuidesUrl(id)) }
            val custom = GameGuideRules.tryNormalizePsnProfilesUrl(customPsnProfilesUrl)
            val psn = when {
                custom != null -> PsnProfilesGuideLink(custom, isCustomDirectUrl = true)
                psnExists && title.isNotBlank() ->
                    PsnProfilesGuideLink(GameGuideRules.psnProfilesSearchUrl(title), isCustomDirectUrl = false)
                else -> null
            }
            val powerPyx = if ((steamAppId != null || psnExists || xboxExists) && title.isNotBlank()) {
                PowerPyxGuideLink(GameGuideRules.powerPyxSearchUrl(title))
            } else {
                null
            }
            return GameGuides(steam, psn, powerPyx)
        }

        private fun encodeCache(value: CachedGuides): String = buildJsonObject {
            put("title", value.title)
            value.igdbId?.let { put("igdbId", it) }
            value.steamAppId?.let { put("steamAppId", it.toLong()) }
            put("psnExists", value.psnExists)
            put("xboxExists", value.xboxExists)
            put("expiresAt", value.expiresAt)
        }.toString()

        private fun parseCache(raw: String?): CachedGuides? {
            if (raw.isNullOrBlank()) return null
            val obj = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
            val title = obj["title"].string() ?: return null
            val expiresAt = (obj["expiresAt"] as? JsonPrimitive)?.longOrNull ?: return null
            val psnExists = (obj["psnExists"] as? JsonPrimitive)?.booleanOrNull ?: return null
            val xboxExists = (obj["xboxExists"] as? JsonPrimitive)?.booleanOrNull ?: false
            val igdbId = (obj["igdbId"] as? JsonPrimitive)?.longOrNull
            val steamAppId = (obj["steamAppId"] as? JsonPrimitive)?.longOrNull
                ?.takeIf { it > 0 && it <= UInt.MAX_VALUE.toLong() }?.toUInt()
            return CachedGuides(title, igdbId, steamAppId, psnExists, xboxExists, expiresAt)
        }
    }
}

private suspend fun <T> guideAttempt(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    Result.failure(error)
}

private fun cacheSettingKey(key: GameKey) = "android.guides-cache.v3.${key.guideSettingId()}"
private fun customPsnProfilesSettingKey(key: GameKey) = "android.guides-psnp.v1.${key.guideSettingId()}"
private fun backlogCacheSettingKey(backlogId: Long) = "android.guides-cache.v3.backlog:$backlogId"
private fun backlogCustomPsnProfilesSettingKey(backlogId: Long) = "android.guides-psnp.v1.backlog:$backlogId"

private fun GameKey.guideSettingId(): String {
    val name = when (platform) {
        Platform.PSN -> "psn"
        Platform.STEAM -> "steam"
        Platform.RETROACHIEVEMENTS -> "retroachievements"
        Platform.XBOX -> "xbox"
    }
    return "$name:$externalId"
}
