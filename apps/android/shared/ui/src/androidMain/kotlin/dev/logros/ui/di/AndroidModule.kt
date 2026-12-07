package dev.logros.ui.di

import android.content.Context
import dev.logros.core.rust.RustCore
import dev.logros.data.secrets.AndroidSecretStore
import dev.logros.data.secrets.SecretStore
import dev.logros.ui.media.VideoCache
import dev.logros.ui.media.WidgetImages
import dev.logros.ui.settings.AndroidLogSharing
import dev.logros.ui.settings.LogSharing
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.plugins.HttpTimeout
import org.koin.dsl.module

fun androidModule(context: Context) = module {
    val ctx = context.applicationContext
    single<SecretStore> { AndroidSecretStore(ctx) }
    single { RustCore.open(ctx.getDatabasePath("logros.db").absolutePath, get()) }
    single {
        HttpClient(Android) {
            install(HttpTimeout) {
                requestTimeoutMillis = 30_000
                connectTimeoutMillis = 15_000
            }
        }
    }
    // Las descargas viven en el ámbito de la app: salir de la pantalla no las cancela.
    single { VideoCache(get(), ctx.cacheDir.absolutePath, get<AppScope>()) }
    single { WidgetImages(ctx, get()) }
    single<LogSharing> { AndroidLogSharing(ctx) }
}
