package dev.logros.ui.games.catalog

import dev.logros.core.model.GameKey
import dev.logros.core.model.GameMetadata
import dev.logros.core.model.Platform
import dev.logros.data.secrets.SecretStore
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TimeMark
import kotlin.time.TimeSource

data class CatalogGame(
    val id: Long,
    val title: String,
    val metadata: GameMetadata,
    val platforms: List<String>,
    val steamAppId: UInt? = null,
    val slug: String? = null,
    val alternativeNames: List<String> = emptyList(),
    internal val platformAbbreviations: List<String> = emptyList(),
)

data class IgdbGuideHints(
    val steamAppId: UInt?,
    val hasPlayStationTrophyPlatform: Boolean,
    val hasXboxAchievementPlatform: Boolean = false,
)

class IgdbCatalog(http: HttpClient, private val secrets: SecretStore) {
    private val client = http.config { followRedirects = false }
    private val requests = Mutex()
    private val detailsCache = mutableMapOf<Long, CatalogGame>()
    private val guideHintsCache = mutableMapOf<Long, IgdbGuideHints>()
    private val revision = MutableStateFlow(0)
    internal val configurationChanges = revision.asStateFlow()

    private var token: Token? = null
    private var nextRequestAt: TimeMark? = null

    suspend fun isConfigured(): Boolean = credentials() != null

    suspend fun connect(clientId: String, secret: String) = requests.withLock {
        val credentials = Credentials(clientId.trim(), secret.trim())
        require(credentials.clientId.isNotEmpty() && credentials.secret.isNotEmpty()) {
            "Ingresa el Client ID y el secreto de Twitch."
        }
        val authenticated = authenticate(credentials)
        secrets.put(CREDENTIAL_KEY, buildJsonObject {
            put("ClientId", credentials.clientId)
            put("Secret", credentials.secret)
        }.toString())
        token = authenticated
        detailsCache.clear()
        guideHintsCache.clear()
        revision.value++
    }

    suspend fun disconnect() = requests.withLock {
        secrets.remove(CREDENTIAL_KEY)
        token = null
        detailsCache.clear()
        guideHintsCache.clear()
        revision.value++
    }

    suspend fun searchBacklog(title: String): List<CatalogGame> {
        val fragmentos = title.split(ESPACIOS_BACKLOG).filter(String::isNotEmpty)
        if (fragmentos.isEmpty()) return emptyList()
        val texto = fragmentos.joinToString(" ")
        return requests.withLock {
            val originales = query("games", "search \"${escaparLiteral(texto)}\"; $BACKLOG_FIELDS limit 15;")
            val juegos = if (texto.none(Char::isLetterOrDigit)) {
                originales.mapNotNull { it.toGame() }
            } else {
                val filtro = fragmentos.joinToString(" & ") { "name ~ *\"${escaparPatron(it)}\"*" }
                // IGDB no ordena las coincidencias parciales por relevancia: pide de más y elige aquí las mejores.
                val parciales = query("games", "$BACKLOG_FIELDS where $filtro; limit 100;")
                (originales + parciales).mapNotNull { datos ->
                    datos.toGame()?.let { it to datos["total_rating_count"].integer() }
                }.distinctBy { (juego, _) -> juego.id }
                    .sortedWith(
                        compareByDescending<Pair<CatalogGame, Long?>> { (juego, _) ->
                            relevanciaBacklog(juego.title, texto, fragmentos)
                        }.thenByDescending { (_, votos) -> votos },
                    )
                    .take(MAX_BACKLOG_RESULTS)
                    .map { (juego, _) -> juego }
            }
            for (juego in juegos) guideHintsCache[juego.id] = juego.toGuideHints()
            juegos
        }
    }

    suspend fun getBacklogDetails(igdbId: Long): CatalogGame? = requests.withLock {
        if (igdbId <= 0) return null
        detailsCache[igdbId] ?: query("games", "$GAME_FIELDS where id = $igdbId; limit 1;")
            .firstNotNullOfOrNull { it.toGame(includeArtworks = true) }
            ?.also {
                detailsCache[igdbId] = it
                guideHintsCache[igdbId] = it.toGuideHints()
            }
    }

    suspend fun getGuideHints(igdbId: Long): IgdbGuideHints? = requests.withLock {
        if (igdbId <= 0 || credentials() == null) return null
        guideHintsCache[igdbId]?.let { return it }
        detailsCache[igdbId]?.let { details ->
            return details.toGuideHints().also { guideHintsCache[igdbId] = it }
        }
        val obj = query("games", "$GUIDE_HINTS_FIELDS where id = $igdbId; limit 1;").firstOrNull()
            ?: return null
        val linkedSteamIds = obj["external_games"].objects().filter { it["external_game_source"].integer() == 1L }
            .mapNotNull { it["uid"].string()?.toUIntOrNull()?.takeIf { id -> id > 0u } }.distinct()
        val platformObjects = obj["platforms"].objects()
        val platformNames = platformObjects.names() + platformObjects.names("abbreviation")
        IgdbGuideHints(
            steamAppId = linkedSteamIds.singleOrNull(),
            hasPlayStationTrophyPlatform = platformNames.any(::isPlayStationTrophyPlatform),
            hasXboxAchievementPlatform = platformNames.any(GameGuideRules::isXboxAchievementPlatform),
        ).also { guideHintsCache[igdbId] = it }
    }

    suspend fun findBestMatch(key: GameKey, title: String, subPlatform: String?): CatalogGame? {
        val steamId = key.externalId.toUIntOrNull()?.takeIf { it > 0u && key.platform == Platform.STEAM }
        if (steamId != null) {
            val matches = requests.withLock {
                query("external_games", "fields game; where external_game_source = 1 & uid = \"$steamId\"; limit 10;")
            }.mapNotNull { it["game"].integer()?.takeIf { id -> id > 0 } }.distinct()
            matches.singleOrNull()?.let { id ->
                requests.withLock { query("games", "$GAME_FIELDS where id = $id; limit 1;") }
                    .firstNotNullOfOrNull { it.toGame() }
                    ?.also { game -> requests.withLock { guideHintsCache[game.id] = game.toGuideHints() } }
                    ?.let { return it }
            }
        }

        val cleanTitle = title.filterNot { it in "™®©" }.trim()
        val normalized = normalizeCatalogName(cleanTitle)
        if (normalized.isEmpty()) return null
        val consoles = subPlatform.orEmpty().split(',').map(::normalizeConsole).filter(String::isNotEmpty)
        val words = normalized.split(' ')
        val best = search(cleanTitle).map { game ->
            val score = (listOf(game.title) + game.alternativeNames).maxOf { titleScore(normalized, words, it) }
            game to score
        }.filter { it.second > 0 }
            .maxByOrNull { (game, score) -> score + platformScore(key.platform, consoles, game) }
        if (best?.second == 100) return best.first

        val baseTitle = GAME_OF_THE_YEAR_SUFFIX.replace(cleanTitle, "")
        val baseName = normalizeCatalogName(baseTitle)
        if (baseTitle != cleanTitle && baseName.isNotEmpty()) {
            val match = search(baseTitle)
                .filter { game -> (listOf(game.title) + game.alternativeNames).any { normalizeCatalogName(it) == baseName } }
                .maxByOrNull { platformScore(key.platform, consoles, it) }
            if (match != null) return match
        }
        return best?.first
    }

    suspend fun search(title: String): List<CatalogGame> {
        val clean = title.trim().replace(WHITESPACE, " ")
        if (clean.isEmpty()) return emptyList()
        val escaped = escaparLiteral(clean)
        return requests.withLock {
            query("games", "search \"$escaped\"; $GAME_FIELDS limit 15;")
                .mapNotNull { it.toGame() }
                .also { games ->
                    for (game in games) guideHintsCache[game.id] = game.toGuideHints()
                }
        }
    }

    private suspend fun credentials(): Credentials? {
        val stored = secrets.get(CREDENTIAL_KEY) ?: return null
        val obj = runCatching { Json.parseToJsonElement(stored) as? JsonObject }.getOrNull() ?: return null
        val id = obj["ClientId"].string() ?: return null
        val secret = obj["Secret"].string() ?: return null
        return Credentials(id, secret)
    }

    // Serializa las consultas y deja un margen respecto al límite de solicitudes de IGDB.
    private suspend fun query(endpoint: String, body: String): List<JsonObject> {
        val credentials = credentials() ?: throw IllegalStateException("Conecta IGDB en Ajustes.")
        repeat(2) { attempt ->
            val current = token?.takeUnless { it.expiresAt.hasPassedNow() }
                ?: authenticate(credentials).also { token = it }
            val wait = nextRequestAt?.elapsedNow()?.unaryMinus()
            if (wait != null && wait.isPositive()) delay(wait)
            nextRequestAt = TimeSource.Monotonic.markNow() + 300.milliseconds
            val (status, payload) = withTimeoutOrNull(15.seconds) {
                val response = client.post("https://api.igdb.com/v4/$endpoint") {
                    header("Client-ID", credentials.clientId)
                    header("Authorization", "Bearer ${current.value}")
                    contentType(ContentType.Text.Plain)
                    setBody(body)
                }
                response.status to response.bodyAsText()
            } ?: error("Se agotó el tiempo de espera de IGDB.")
            if (status == HttpStatusCode.Unauthorized && attempt == 0) {
                token = null
            } else {
                check(status.isSuccess()) { "IGDB respondió con el código ${status.value}." }
                val results = Json.parseToJsonElement(payload) as? JsonArray ?: error("Respuesta de IGDB inválida.")
                return results.filterIsInstance<JsonObject>()
            }
        }
        error("No se pudo autenticar con IGDB.")
    }

    private suspend fun authenticate(credentials: Credentials): Token = withTimeoutOrNull(15.seconds) {
        val response = client.submitForm("https://id.twitch.tv/oauth2/token", Parameters.build {
            append("client_id", credentials.clientId)
            append("client_secret", credentials.secret)
            append("grant_type", "client_credentials")
        })
        check(response.status.isSuccess()) { "Twitch respondió con el código ${response.status.value}." }
        val body = Json.parseToJsonElement(response.bodyAsText()) as? JsonObject
        val value = body?.get("access_token").string() ?: error("Respuesta de Twitch inválida.")
        val expiresIn = body?.get("expires_in").integer()?.takeIf { it > 0 } ?: error("Respuesta de Twitch inválida.")
        Token(value, TimeSource.Monotonic.markNow() + (expiresIn - 60).coerceAtLeast(1).seconds)
    } ?: error("Se agotó el tiempo de espera de Twitch.")

    private data class Credentials(val clientId: String, val secret: String)
    private data class Token(val value: String, val expiresAt: TimeMark)

    private companion object {
        const val CREDENTIAL_KEY = "catalog/igdb"
        const val MAX_BACKLOG_RESULTS = 30
        const val BACKLOG_FIELDS = "fields name,slug,first_release_date,platforms.name,cover.image_id," +
            "external_games.external_game_source,external_games.uid,total_rating_count;"
        const val GAME_FIELDS = "fields name,slug,alternative_names.name,first_release_date,platforms.name," +
            "platforms.abbreviation,summary,genres.name,cover.image_id,artworks.image_id,screenshots.image_id," +
            "involved_companies.company.name,involved_companies.developer,involved_companies.publisher," +
            "external_games.external_game_source,external_games.uid;"
        const val GUIDE_HINTS_FIELDS = "fields platforms.name,platforms.abbreviation," +
            "external_games.external_game_source,external_games.uid;"
        val WHITESPACE = Regex("\\s+")
        val ESPACIOS_BACKLOG = Regex("[\\s\\p{Z}\\u0085]+")
        val GAME_OF_THE_YEAR_SUFFIX = Regex(
            "(?:\\s*[-–—:]\\s*|\\s+)\\(?(?:edici[oó]n (?:del )?juego del a[ñn]o|game of the year edition|goty(?: edition)?)\\)?\\s*$",
            RegexOption.IGNORE_CASE,
        )
    }
}

private fun escaparLiteral(texto: String): String = texto.replace("\\", "\\\\").replace("\"", "\\\"")

// Primero escapa el patrón y luego el literal de APICalypse.
private fun escaparPatron(texto: String): String =
    escaparLiteral(texto.replace("\\", "\\\\").replace("*", "\\*").replace("%", "\\%").replace("_", "\\_"))

private fun relevanciaBacklog(titulo: String, texto: String, fragmentos: List<String>): Int {
    if (titulo.startsWith(texto, ignoreCase = true)) return 3
    if (fragmentos.all { fragmento ->
        titulo.indices.any { indice ->
            (indice == 0 || !titulo[indice - 1].isLetterOrDigit()) &&
                titulo.startsWith(fragmento, indice, ignoreCase = true)
        }
    }) return 2
    return if (fragmentos.all { titulo.contains(it, ignoreCase = true) }) 1 else 0
}

internal fun JsonElement?.string(): String? = (this as? JsonPrimitive)
    ?.takeIf { it.isString }?.content?.trim()?.takeIf(String::isNotEmpty)

internal fun JsonElement?.integer(): Long? = (this as? JsonPrimitive)?.longOrNull

private fun JsonElement?.objects(): List<JsonObject> = (this as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

private fun JsonElement?.media(size: String): String? = (this as? JsonObject)?.get("image_id").string()
    ?.takeIf { id -> id.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' } }
    ?.let { "https://images.igdb.com/igdb/image/upload/t_$size/$it.jpg" }

private fun List<JsonObject>.names(field: String = "name") = mapNotNull { it[field].string() }.distinctBy { it.lowercase() }

private fun JsonObject.toGame(includeArtworks: Boolean = false): CatalogGame? {
    val id = this["id"].integer()?.takeIf { it > 0 } ?: return null
    val title = this["name"].string() ?: return null
    val linkedSteamIds = this["external_games"].objects().filter { it["external_game_source"].integer() == 1L }
        .mapNotNull { it["uid"].string()?.toUIntOrNull()?.takeIf { id -> id > 0u } }.distinct()
    val steamId = linkedSteamIds.singleOrNull()
    val platformObjects = this["platforms"].objects()
    val platformNames = platformObjects.names()
    val platforms = if (steamId != null && platformNames.none { it.equals("Steam", ignoreCase = true) }) {
        platformNames + "Steam"
    } else platformNames
    val artworks = this["artworks"].objects()
    val screenshotObjects = this["screenshots"].objects() + if (includeArtworks) artworks else emptyList()
    val companies = this["involved_companies"].objects()
    fun companyNames(role: String) = companies.filter { (it[role] as? JsonPrimitive)?.booleanOrNull == true }
        .mapNotNull { it["company"] as? JsonObject }.names()
    val released = this["first_release_date"].integer()?.takeIf { it in -62_135_596_800L..253_402_300_799L }
        ?.let { Instant.fromEpochSeconds(it).toLocalDateTime(TimeZone.UTC).date.toString() }
    return CatalogGame(
        id = id,
        title = title,
        metadata = GameMetadata(
            igdbId = id,
            summary = this["summary"].string(),
            releaseDate = released,
            developers = companyNames("developer"),
            publishers = companyNames("publisher"),
            genres = this["genres"].objects().names(),
            screenshots = screenshotObjects.mapNotNull { it.media("screenshot_big") }.distinct().take(24),
            coverUrl = this["cover"].media("cover_big"),
            heroUrl = artworks.firstNotNullOfOrNull { it.media("1080p") },
        ),
        platforms = platforms,
        steamAppId = steamId,
        slug = this["slug"].string(),
        alternativeNames = this["alternative_names"].objects().names(),
        platformAbbreviations = platformObjects.names("abbreviation"),
    )
}

private fun titleScore(title: String, words: List<String>, candidate: String): Int {
    val name = normalizeCatalogName(candidate)
    if (name == title) return 100
    if (name.isEmpty()) return 0
    val theirs = name.split(' ')
    val numbers = words.filter { word -> word.all { it in '0'..'9' } }
    val theirNumbers = theirs.filter { word -> word.all { it in '0'..'9' } }
    if (numbers.isNotEmpty() && theirNumbers.isNotEmpty() && numbers.intersect(theirNumbers.toSet()).isEmpty()) return 0
    val common = words.intersect(theirs.toSet()).size
    val length = maxOf(words.size, theirs.size)
    return if (common > 0 && 2 * common >= length) 60 * common / length else 0
}

private fun CatalogGame.toGuideHints(): IgdbGuideHints = IgdbGuideHints(
    steamAppId = steamAppId,
    hasPlayStationTrophyPlatform = (platforms + platformAbbreviations).any(::isPlayStationTrophyPlatform),
    hasXboxAchievementPlatform = (platforms + platformAbbreviations).any(GameGuideRules::isXboxAchievementPlatform),
)

internal fun isPlayStationTrophyPlatform(value: String): Boolean {
    val normalized = normalizeConsole(value)
    return normalized == "ps3" || normalized == "ps4" || normalized == "ps5" ||
        normalized == "psvita" || normalized == "ps vita" || normalized == "vita"
}

private fun normalizeConsole(value: String) = normalizeCatalogName(value).replace("playstation ", "ps")

private fun platformScore(family: Platform, consoles: List<String>, game: CatalogGame): Int {
    val candidates = (game.platforms + game.platformAbbreviations).map(::normalizeConsole)
    if (candidates.any { it in consoles }) return 12
    return if (candidates.any { name ->
        when (family) {
            Platform.PSN -> name.startsWith("ps")
            Platform.XBOX -> name.startsWith("xbox")
            Platform.STEAM -> name.startsWith("pc") || name in listOf("steam", "windows", "linux", "mac")
            Platform.RETROACHIEVEMENTS -> false
        }
    }) 5 else 0
}

internal fun normalizeCatalogName(value: String): String = foldGameTitle(value)
    .map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("")
    .split(' ').filter(String::isNotEmpty).joinToString(" ")

internal expect fun foldGameTitle(value: String): String
