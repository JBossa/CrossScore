package dev.logros.ui.di

import dev.logros.connectors.psn.PsnConnector
import dev.logros.connectors.psn.PsnTokenStore
import dev.logros.connectors.psn.PsnTokens
import dev.logros.connectors.ra.RetroAchievementsConnector
import dev.logros.connectors.steam.SteamConnector
import dev.logros.core.connector.PlatformConnector
import dev.logros.data.db.DriverFactory
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.SqlAchievementRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlin.coroutines.cancellation.CancellationException
import dev.logros.data.secrets.SecretKeys
import dev.logros.data.secrets.SecretStore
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
    // PSN solo si los tokens guardados se pueden leer (un JSON ilegible equivale a no vinculada).
    val psnStore = SecretStorePsnTokens(secrets)
    val psnTokens = try {
        psnStore.load()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
    if (psnTokens != null) result += PsnConnector(http, psnStore)
    return result
}

/**
 * Enlaces compartidos. Cada plataforma aporta [DriverFactory], [SecretStore] y [HttpClient]
 * (sin plugin de logging: la clave de RA viaja en la query string).
 */
val sharedModule = module {
    single { AppScope() }
    single<AchievementRepository> { SqlAchievementRepository(LogrosDatabase(get<DriverFactory>().createDriver()), Dispatchers.IO) }
    single {
        val secrets = get<SecretStore>()
        val http = get<HttpClient>()
        SyncEngine({ connectorsFromSecrets(secrets, http) }, get<AchievementRepository>())
    }
}
