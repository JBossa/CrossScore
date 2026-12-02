package dev.logros.android

import android.app.Application
import android.util.Log
import dev.logros.core.ffi.coreVersion
import dev.logros.android.sync.SyncWorker
import dev.logros.data.settings.UserPreferencesRepository
import dev.logros.ui.di.AppScope
import dev.logros.ui.di.androidModule
import dev.logros.ui.di.sharedModule
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.koin.core.context.startKoin

class LogrosApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Comprueba al arrancar que el core en Rust carga (fase 1 de la migración).
        Log.i("Logros", "core ${coreVersion()}")
        val koin = startKoin { modules(sharedModule, androidModule(this@LogrosApplication)) }.koin
        val appScope = koin.get<AppScope>()
        val prefs = koin.get<UserPreferencesRepository>()
        appScope.launch {
            prefs.syncInterval.distinctUntilChanged().collect { interval ->
                SyncWorker.applySchedule(this@LogrosApplication, interval)
            }
        }
    }
}
