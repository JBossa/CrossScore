package dev.logros.android

import android.app.Application
import android.content.res.Configuration
import android.util.Log
import dev.logros.android.sync.SyncWorker
import dev.logros.android.widget.invalidateWidgetPreviews
import dev.logros.android.widget.scheduleWidgetRefresh
import dev.logros.core.ffi.coreVersion
import dev.logros.core.log.AppLog
import dev.logros.core.model.Platform
import dev.logros.core.rust.RustCore
import dev.logros.data.settings.UserPreferencesRepository
import dev.logros.ui.backlog.BacklogStore
import dev.logros.ui.di.AppScope
import dev.logros.ui.di.androidModule
import dev.logros.ui.di.sharedModule
import dev.logros.ui.settings.AppearanceRepository
import dev.logros.ui.settings.HomeWidget
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.core.context.startKoin
import kotlin.concurrent.thread

class LogrosApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        AppLog.init(filesDir.resolve("logs").path, "android")
        val logTag = getString(R.string.app_name)
        AppLog.mirror = { level, origin, message ->
            val line = "[$origin] $message"
            when (level) {
                "ERROR" -> Log.e(logTag, line)
                "WARN" -> Log.w(logTag, line)
                "DEBUG" -> Log.d(logTag, line)
                else -> Log.i(logTag, line)
            }
        }
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            AppLog.error("crash", "Excepción no controlada en hilo ${thread.name}", throwable)
            AppLog.flush()
            previousHandler?.uncaughtException(thread, throwable)
        }
        // Comprueba al arrancar que el core en Rust carga.
        AppLog.info("app", "core ${coreVersion()}")
        val koin = startKoin { modules(sharedModule, androidModule(this@LogrosApplication)) }.koin
        val appScope = koin.get<AppScope>()
        // Precarga el core (y abre/migra la BD) fuera del hilo principal; Koin sincroniza los single,
        // así que cualquier acceso posterior espera la misma instancia sin abrirla dos veces.
        thread(name = "logros-core-open") {
            val core: RustCore
            val prefs: UserPreferencesRepository
            try {
                core = koin.get<RustCore>()
                prefs = koin.get<UserPreferencesRepository>()
            } catch (e: Throwable) {
                AppLog.error("app", "No se pudo abrir el core", e)
                return@thread
            }
            appScope.launch {
                val level = runCatching { core.settings.observe(AppLog.LEVEL_SETTING_KEY).first() }.getOrNull()
                AppLog.setVerbose(AppLog.isVerboseLevel(level))
            }
            appScope.launch {
                prefs.syncInterval.distinctUntilChanged().collect { interval ->
                    SyncWorker.applySchedule(this@LogrosApplication, interval)
                }
            }
            appScope.launch {
                var previous: Set<Pair<Platform, String>>? = null
                core.achievements.observeAccounts().distinctUntilChanged().collect { accounts ->
                    val keys = accounts.map { it.platform to it.externalId }.toSet()
                    if (previous != null && previous != keys) {
                        invalidateWidgetPreviews(
                            this@LogrosApplication,
                            HomeWidget.ACTIVITY, HomeWidget.STATS, HomeWidget.SHOWCASE,
                        )
                    }
                    if (previous != null) scheduleWidgetRefresh(this@LogrosApplication)
                    previous = keys
                }
            }
            appScope.launch {
                core.achievements.observeSyncStates().distinctUntilChanged().drop(1).collect {
                    scheduleWidgetRefresh(this@LogrosApplication)
                }
            }
            appScope.launch {
                AppearanceRepository(core.settings).appearance.drop(1).collect {
                    scheduleWidgetRefresh(this@LogrosApplication)
                }
            }
            appScope.launch {
                koin.get<BacklogStore>().observeNextToPlay().drop(1).collect {
                    invalidateWidgetPreviews(this@LogrosApplication, HomeWidget.BACKLOG)
                    scheduleWidgetRefresh(this@LogrosApplication)
                }
            }
        }
    }

    private var nightMode = 0

    /** Con el tema del sistema, los widgets cambian a la vez que él. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val night = newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK
        if (night != nightMode) scheduleWidgetRefresh(this)
        nightMode = night
    }
}
