package dev.logros.ui.testing

import dev.logros.core.model.Platform
import dev.logros.data.sync.PlatformSyncResult
import dev.logros.data.sync.SyncEngine
import dev.logros.data.sync.SyncProgress
import dev.logros.data.sync.SyncRunSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Motor de sincronización falso para pruebas de interfaz; nunca depende de la red. */
class FakeSyncEngine(
    private val onSyncAll: suspend () -> Map<Platform, PlatformSyncResult> = { emptyMap() },
    private val onSyncArtOnly: suspend (Int) -> Unit = {},
) : SyncEngine {
    val mutableIsSyncing = MutableStateFlow(false)
    val mutableProgress = MutableStateFlow(SyncProgress(null, 0, 0))
    val mutableRunSnapshot = MutableStateFlow(SyncRunSnapshot())

    override val isSyncing: StateFlow<Boolean> = mutableIsSyncing.asStateFlow()
    override val progress: StateFlow<SyncProgress> = mutableProgress.asStateFlow()
    override val runSnapshot: StateFlow<SyncRunSnapshot> = mutableRunSnapshot.asStateFlow()

    override suspend fun syncAll(): Map<Platform, PlatformSyncResult> {
        mutableIsSyncing.value = true
        mutableRunSnapshot.value = mutableRunSnapshot.value.copy(running = true)
        return try {
            onSyncAll()
        } finally {
            mutableRunSnapshot.value = mutableRunSnapshot.value.copy(running = false)
            mutableIsSyncing.value = false
        }
    }

    override suspend fun syncArtOnly(limit: Int) {
        mutableIsSyncing.value = true
        mutableRunSnapshot.value = mutableRunSnapshot.value.copy(running = true)
        try {
            onSyncArtOnly(limit)
        } finally {
            mutableRunSnapshot.value = mutableRunSnapshot.value.copy(running = false)
            mutableIsSyncing.value = false
        }
    }
}
