package dev.logros.ui.di

import dev.logros.data.db.DriverFactory
import dev.logros.data.secrets.DpapiSecretStore
import dev.logros.data.secrets.SecretStore
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.engine.java.Java
import org.koin.dsl.module

fun desktopModule() = module {
    single { DriverFactory() }
    single<SecretStore> { DpapiSecretStore() }
    single {
        HttpClient(Java) {
            install(HttpTimeout) {
                requestTimeoutMillis = 30_000
                connectTimeoutMillis = 15_000
            }
        }
    }
}
