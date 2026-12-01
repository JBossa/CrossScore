package dev.logros.ui.di

import dev.logros.connectors.psn.PsnConnector
import dev.logros.connectors.psn.PsnTokenStore
import dev.logros.connectors.psn.PsnTokens
import dev.logros.connectors.ra.RetroAchievementsConnector
import dev.logros.connectors.steam.SteamConnector
import dev.logros.connectors.steamgriddb.SteamGridDbApi
import dev.logros.connectors.steamgriddb.SteamGridDbArtSource
import dev.logros.connectors.xbox.XboxConnector
import dev.logros.connectors.xbox.XboxTokenStore
import dev.logros.connectors.xbox.XboxTokens
import dev.logros.core.art.ArtSource
import dev.logros.core.connector.PlatformConnector
import dev.logros.data.art.GameArtRepository
import dev.logros.data.art.SqlGameArtRepository
import dev.logros.data.db.DriverFactory
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.SqlAchievementRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import dev.logros.data.secrets.SecretKeys
import dev.logros.data.secrets.SecretStore
import dev.logros.data.settings.SettingsStore
import dev.logros.data.settings.SqlSettingsStore
import dev.logros.data.settings.UserPreferencesRepository
import dev.logros.data.sync.SyncEngine
import io.ktor.client.HttpClient
import org.koin.dsl.module

fun raConnectorFactory(http: HttpClient): (String, String) -> PlatformConnector =
    { user, key -> RetroAchievementsConnector(http, user, key) }

fun steamConnectorFactory(http: HttpClient): (String, String) -> PlatformConnector =
    { steamId, key -> SteamConnector(http, steamId, key) }

/** Guarda los tokens de PSN como un único secreto JSON; load devuelve null si no existe o no se puede leer. */
class SecretStorePsnTokens(private val secrets: SecretStore) : PsnTokenStore {
    override suspend fun load(): PsnTokens? = secrets.get(SecretKeys.PSN_TOKENS)?.let(PsnTokens::fromJson)
    override suspend fun save(tokens: PsnTokens) = secrets.put(SecretKeys.PSN_TOKENS, tokens.toJson())
}

/** Guarda los tokens de Xbox como un único secreto JSON; load devuelve null si no existe o no se puede leer. */
class SecretStoreXboxTokens(private val secrets: SecretStore) : XboxTokenStore {
    override suspend fun load(): XboxTokens? = secrets.get(SecretKeys.XBOX_TOKENS)?.let(XboxTokens::fromJson)
    override suspend fun save(tokens: XboxTokens) = secrets.put(SecretKeys.XBOX_TOKENS, tokens.toJson())
}

/** Conectores configurados según los secretos guardados; vacío si ninguna plataforma está vinculada. */
suspend fun connectorsFromSecrets(secrets: SecretStore, http: HttpClient): List<PlatformConnector> {
    suspend fun secret(key: String) = secrets.get(key)?.takeIf { it.isNotBlank() }
    val result = mutableListOf<PlatformConnector>()
    val raUser = secret(SecretKeys.RA_USERNAME)
    val raKey = secret(SecretKeys.RA_API_KEY)
    if (raUser != null && raKey != null) result += RetroAchievementsConnector(http, raUser, raKey)
    val steamId = secret(SecretKeys.STEAM_ID)
    val steamKey = secret(SecretKeys.STEAM_API_KEY)
    if (steamId != null && steamKey != null) result += SteamConnector(http, steamId, steamKey)
    // PSN siempre que haya un secreto de tokens no vacío, aunque sea ilegible: PsnApi lanza
    // Unauthorized(sesión vencida) y la interfaz pide volver a vincular.
    if (secret(SecretKeys.PSN_TOKENS) != null) result += PsnConnector(http, SecretStorePsnTokens(secrets))
    // Xbox, igual que PSN: siempre que haya un secreto de tokens no vacío, aunque sea ilegible.
    if (secret(SecretKeys.XBOX_TOKENS) != null) result += XboxConnector(http, SecretStoreXboxTokens(secrets))
    return result
}

/** Fuente de arte según la clave guardada de SteamGridDB; `null` sin clave (la fase de arte se omite). */
suspend fun artSourceFromSecrets(secrets: SecretStore, http: HttpClient): ArtSource? {
    val key = secrets.get(SecretKeys.SGDB_API_KEY)?.takeIf { it.isNotBlank() } ?: return null
    return SteamGridDbArtSource(SteamGridDbApi(http, key))
}

/**
 * Enlaces compartidos. Cada plataforma aporta [DriverFactory], [SecretStore] y [HttpClient]
 * (sin plugin de logging: la clave de RA viaja en la query string).
 */
val sharedModule = module {
    single { AppScope() }
    // Una sola base compartida por el repositorio de logros y los ajustes.
    single { LogrosDatabase(get<DriverFactory>().createDriver()) }
    single<AchievementRepository> { SqlAchievementRepository(get<LogrosDatabase>(), Dispatchers.IO) }
    single<SettingsStore> { SqlSettingsStore(get<LogrosDatabase>(), Dispatchers.IO) }
    single { UserPreferencesRepository(get<SettingsStore>()) }
    single<GameArtRepository> { SqlGameArtRepository(get<LogrosDatabase>(), Dispatchers.IO) }
    single {
        val secrets = get<SecretStore>()
        val http = get<HttpClient>()
        SyncEngine(
            connectors = { connectorsFromSecrets(secrets, http) },
            repo = get<AchievementRepository>(),
            artSource = { artSourceFromSecrets(secrets, http) },
            artRepo = get<GameArtRepository>(),
            settings = get<SettingsStore>(),
        )
    }
}
