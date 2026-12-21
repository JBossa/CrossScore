package dev.logros.ui.di

import dev.logros.core.rust.RustCore
import dev.logros.data.art.GameArtRepository
import dev.logros.data.link.AccountService
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.TierListRepository
import dev.logros.data.settings.SettingsStore
import dev.logros.data.settings.UserPreferencesRepository
import dev.logros.data.sync.SyncEngine
import dev.logros.ui.backlog.BacklogStore
import dev.logros.ui.backlog.BacklogSteamCatalog
import dev.logros.ui.backlog.SteamAchievementCatalog
import dev.logros.ui.games.catalog.GameCatalogLoader
import dev.logros.ui.games.catalog.GameDescriptionTranslator
import dev.logros.ui.games.catalog.GameGuidesCatalog
import dev.logros.ui.games.catalog.IgdbCatalog
import org.koin.dsl.module

/**
 * Enlaces compartidos sobre [RustCore]. Cada plataforma aporta [RustCore],
 * `SecretStore` y `HttpClient` (para carátulas y caché de vídeo).
 */
val sharedModule = module {
    single { AppScope() }
    single<AchievementRepository> { get<RustCore>().achievements }
    single<TierListRepository> { get<RustCore>().tierLists }
    single<GameArtRepository> { get<RustCore>().art }
    single<SettingsStore> { get<RustCore>().settings }
    single<UserPreferencesRepository> { get<RustCore>().preferences }
    single<SyncEngine> { get<RustCore>().sync }
    single<AccountService> { get<RustCore>().accounts }
    single { IgdbCatalog(get(), get()) }
    single { GameDescriptionTranslator(get(), get()) }
    single { GameCatalogLoader(get(), get(), get(), get()) }
    single { GameGuidesCatalog(get(), get(), get()) }
    single { BacklogStore(get()) }
    single<BacklogSteamCatalog> { SteamAchievementCatalog(get()) }
}
