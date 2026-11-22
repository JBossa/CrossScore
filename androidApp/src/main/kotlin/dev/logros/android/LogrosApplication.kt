package dev.logros.android

import android.app.Application
import dev.logros.android.sync.SyncWorker
import dev.logros.ui.di.androidModule
import dev.logros.ui.di.sharedModule
import org.koin.core.context.startKoin

class LogrosApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin { modules(sharedModule, androidModule(this@LogrosApplication)) }
        SyncWorker.schedule(this)
    }
}
