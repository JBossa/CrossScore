package dev.logros.ui.di

import dev.logros.core.rust.RustCore
import dev.logros.data.secrets.DpapiSecretStore
import dev.logros.data.secrets.SecretStore
import dev.logros.ui.media.VideoCache
import io.ktor.client.HttpClient
import io.ktor.client.engine.java.Java
import io.ktor.client.plugins.HttpTimeout
import org.koin.dsl.module
import java.io.File

private fun desktopConfigDir(): File {
    val base = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
        ?: (System.getProperty("user.home") + File.separator + ".config")
    return File(base, "logros")
}

fun desktopModule() = module {
    single<SecretStore> { DpapiSecretStore() }
    single {
        val dir = desktopConfigDir().apply { mkdirs() }
        RustCore.open(File(dir, "logros.db").absolutePath, get())
    }
    single {
        HttpClient(Java) {
            install(HttpTimeout) {
                requestTimeoutMillis = 30_000
                connectTimeoutMillis = 15_000
            }
        }
    }
    single {
        VideoCache(get(), File(desktopConfigDir(), "cache").absolutePath, get<AppScope>())
    }
}
