package dev.logros.ui.di

import dev.logros.connectors.ra.RetroAchievementsConnector
import dev.logros.core.connector.PlatformConnector
import dev.logros.data.db.DriverFactory
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.SqlAchievementRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import dev.logros.data.secrets.SecretKeys
import dev.logros.data.secrets.SecretStore
import dev.logros.data.sync.SyncEngine
import io.ktor.client.HttpClient
import org.koin.dsl.module

fun raConnectorFactory(http: HttpClient): (String, String) -> PlatformConnector =
    { user, key -> RetroAchievementsConnector(http, user, key) }

/** Conectores configurados según los secretos guardados; vacío si RA no está vinculada. */
suspend fun connectorsFromSecrets(secrets: SecretStore, http: HttpClient): List<PlatformConnector> {
    val user = secrets.get(SecretKeys.RA_USERNAME)?.takeIf { it.isNotBlank() }
    val key = secrets.get(SecretKeys.RA_API_KEY)?.takeIf { it.isNotBlank() }
    return if (user != null && key != null) listOf(RetroAchievementsConnector(http, user, key)) else emptyList()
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
