package dev.logros.android

import android.app.Application
import android.util.Log
import dev.logros.android.sync.SyncWorker
import dev.logros.core.ffi.coreVersion
import dev.logros.core.rust.RustCore
import dev.logros.data.settings.UserPreferencesRepository
import dev.logros.ui.di.AppScope
import dev.logros.ui.di.androidModule
import dev.logros.ui.di.sharedModule
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.koin.core.context.startKoin
import kotlin.concurrent.thread

class LogrosApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Comprueba al arrancar que el core en Rust carga.
        Log.i("Logros", "core ${coreVersion()}")
        val koin = startKoin { modules(sharedModule, androidModule(this@LogrosApplication)) }.koin
        val appScope = koin.get<AppScope>()
        // Precarga el core (y abre/migra la BD) fuera del hilo principal; Koin sincroniza los single,
        // así que cualquier acceso posterior espera la misma instancia sin abrirla dos veces.
        thread(name = "logros-core-open") {
            val prefs = try {
                koin.get<RustCore>()
                koin.get<UserPreferencesRepository>()
            } catch (e: Throwable) {
                Log.e("Logros", "No se pudo abrir el core (${e::class.simpleName})")
                return@thread
            }
            appScope.launch {
                prefs.syncInterval.distinctUntilChanged().collect { interval ->
                    SyncWorker.applySchedule(this@LogrosApplication, interval)
                }
            }
        }
    }
}
