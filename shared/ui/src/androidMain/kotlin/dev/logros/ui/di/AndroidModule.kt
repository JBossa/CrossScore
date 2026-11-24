package dev.logros.ui.di

import android.content.Context
import dev.logros.data.db.DriverFactory
import dev.logros.data.secrets.AndroidSecretStore
import dev.logros.data.secrets.SecretStore
import dev.logros.ui.media.VideoCache
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.engine.android.Android
import org.koin.dsl.module

fun androidModule(context: Context) = module {
    single { DriverFactory(context.applicationContext) }
    single<SecretStore> { AndroidSecretStore(context.applicationContext) }
    single {
        HttpClient(Android) {
            install(HttpTimeout) {
                requestTimeoutMillis = 30_000
                connectTimeoutMillis = 15_000
            }
        }
    }
    // Las descargas viven en el ámbito de la app: salir de la pantalla no las cancela.
    single { VideoCache(get(), context.cacheDir.absolutePath, get<AppScope>()) }
}
