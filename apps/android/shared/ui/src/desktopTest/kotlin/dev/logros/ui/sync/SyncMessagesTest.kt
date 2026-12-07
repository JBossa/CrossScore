package dev.logros.ui.sync

import dev.logros.core.connector.ConnectorError
import dev.logros.core.model.Platform
import dev.logros.data.sync.ArtRunProgress
import dev.logros.data.sync.PlatformRunProgress
import dev.logros.data.sync.PlatformSyncResult
import dev.logros.data.sync.SyncPhase
import dev.logros.data.sync.SyncProgress
import kotlin.test.Test
import kotlin.test.assertEquals

class SyncMessagesTest {
    @Test
    fun percentLabelReservesOneHundredForCompletedProgress() {
        assertEquals("99%", percentLabel(99.9))
        assertEquals("100%", percentLabel(100.0))
        assertEquals("51%", percentLabel(50.5))
        assertEquals("—", percentLabel(null))
    }

    @Test
    fun reportsErrorsAndSkippedGames() {
        val results = linkedMapOf(
            Platform.PSN to PlatformSyncResult.Failed(ConnectorError.Unauthorized("Clave inválida")),
            Platform.RETROACHIEVEMENTS to PlatformSyncResult.Ok(4, skipped = 3),
        )
        assertEquals(listOf("Clave inválida", "3 juegos omitidos"), syncMessages(results))
    }

    @Test
    fun singularAndNothingToReport() {
        assertEquals(listOf("1 juego omitido"), syncMessages(mapOf(Platform.RETROACHIEVEMENTS to PlatformSyncResult.Ok(0, 1))))
        assertEquals(emptyList(), syncMessages(mapOf(Platform.RETROACHIEVEMENTS to PlatformSyncResult.Ok(2))))
    }

    @Test
    fun statusAfterSuccessfulSync() {
        val ok = mapOf(Platform.RETROACHIEVEMENTS to PlatformSyncResult.Ok(0))
        assertEquals("Sincronizado. Aún no hay juegos en tu cuenta.", syncStatus(ok, gameCount = 0))
        assertEquals("Sincronizado: 2 juegos", syncStatus(ok, gameCount = 2))
        assertEquals("Sincronizado: 1 juego", syncStatus(ok, gameCount = 1))
    }

    @Test
    fun statusWhenNothingSyncedOrFailed() {
        assertEquals("No hay cuentas vinculadas para sincronizar.", syncStatus(emptyMap(), gameCount = 0))
        val failed = mapOf(Platform.RETROACHIEVEMENTS to PlatformSyncResult.Failed(ConnectorError.Unauthorized("x")))
        assertEquals(null, syncStatus(failed, gameCount = 0))
    }

    @Test
    fun stoppedSyncIsNotAnErrorAndHasItsOwnStatus() {
        val stopped = linkedMapOf(
            Platform.RETROACHIEVEMENTS to PlatformSyncResult.Ok(1),
            Platform.STEAM to PlatformSyncResult.Stopped,
        )
        assertEquals(emptyList(), syncMessages(stopped))
        assertEquals(SYNC_STOPPED_MESSAGE, syncStatus(stopped, gameCount = 3))
    }

    @Test
    fun progressTextShowsCountWhenKnown() {
        assertEquals("Sincronizando…", syncProgressText(SyncProgress(null, 0, 0)))
        assertEquals("Sincronizando 3/10", syncProgressText(SyncProgress(Platform.STEAM, 3, 10)))
    }

    @Test
    fun platformAndArtRunProgressTexts() {
        assertEquals("En espera", platformRunProgressText(PlatformRunProgress(Platform.PSN, SyncPhase.PENDING)))
        assertEquals("Perfil…", platformRunProgressText(PlatformRunProgress(Platform.PSN, SyncPhase.PROFILE)))
        assertEquals("Lista de juegos…", platformRunProgressText(PlatformRunProgress(Platform.PSN, SyncPhase.GAMES)))
        assertEquals("Detalles 2/5", platformRunProgressText(PlatformRunProgress(Platform.PSN, SyncPhase.DETAILS, done = 2, total = 5)))
        assertEquals("Al día", platformRunProgressText(PlatformRunProgress(Platform.PSN, SyncPhase.DONE)))
        assertEquals("1 juego actualizado", platformRunProgressText(PlatformRunProgress(Platform.PSN, SyncPhase.DONE, gamesUpdated = 1)))
        assertEquals("3 juegos actualizados", platformRunProgressText(PlatformRunProgress(Platform.PSN, SyncPhase.DONE, gamesUpdated = 3)))
        assertEquals("Completado (2 omitidos)", platformRunProgressText(PlatformRunProgress(Platform.PSN, SyncPhase.DONE, skipped = 2)))
        assertEquals(
            "Clave inválida",
            platformRunProgressText(PlatformRunProgress(Platform.PSN, SyncPhase.FAILED, error = ConnectorError.Unauthorized("Clave inválida"))),
        )
        assertEquals("Detenida", platformRunProgressText(PlatformRunProgress(Platform.PSN, SyncPhase.STOPPED)))

        assertEquals(null, artRunProgressText(ArtRunProgress(active = false, done = 2, total = 2)))
        assertEquals("Buscando arte…", artRunProgressText(ArtRunProgress(active = true, done = 0, total = 0)))
        assertEquals("Arte 3/10", artRunProgressText(ArtRunProgress(active = true, done = 3, total = 10)))
    }
}
