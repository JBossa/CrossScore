package dev.logros.ui.debug

import dev.logros.core.connector.ConnectorError
import dev.logros.core.model.Platform
import dev.logros.data.sync.PlatformSyncResult
import kotlin.test.Test
import kotlin.test.assertEquals

class SyncMessagesTest {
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
}
