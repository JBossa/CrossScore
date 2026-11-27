package dev.logros.android.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.logros.data.sync.SyncEngine
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

/**
 * Usa el mismo [SyncEngine] singleton que la UI (vía Koin). `syncAll()` no lanza y recorre los conectores
 * vinculados: RetroAchievements, Steam, PSN y Xbox.
 *
 * WorkManager corta un worker a los ~10 minutos: una primera sincronización grande (Steam con cientos de
 * juegos) puede quedar a medias. No se pierde nada: cada detalle se guarda al bajarlo y la siguiente
 * ejecución sigue con los juegos que faltan. Lo mismo vale para PSN: la primera sincronización tarda
 * ~3 s por juego (puede pasar de 20 minutos), el worker se corta a los ~10 y retoma en la siguiente
 * ejecución con el progreso guardado. Xbox igual: la primera sincronización pide ~70–80 detalles con
 * 1,5 s entre cada uno y puede repartirse entre varias ejecuciones del worker.
 *
 * El arte de SteamGridDB se busca después de todas las plataformas: si el worker corta una primera sincronización
 * larga, el arte queda para una ejecución posterior (la primera que termine las plataformas a tiempo).
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val engine: SyncEngine by inject()

    override suspend fun doWork(): Result {
        engine.syncAll()
        return Result.success()
    }

    companion object {
        private const val UNIQUE_NAME = "logros-periodic-sync"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(2, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
