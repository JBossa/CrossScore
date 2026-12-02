package dev.logros.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.logros.ui.home.syncAgo
import dev.logros.ui.sync.SyncNotice
import kotlinx.coroutines.delay
import kotlin.time.Instant

/** Lo que dura en la barra lateral un aviso de sincronización que no es un error, tras su último cambio. */
const val NOTICE_LINGER_MS = 10_000L

/** Estado de la barra lateral antes de la primera sincronización. */
const val NEVER_SYNCED_TEXT = "Sin sincronizar"

/**
 * El aviso de sincronización que se muestra: mientras se sincroniza ([syncing]) y hasta [NOTICE_LINGER_MS] después de
 * su último cambio; luego null (la barra vuelve a «Sincronizado hace …»). Un error se queda hasta el siguiente aviso.
 */
@Composable
fun rememberShownNotice(notice: SyncNotice?, syncing: Boolean): String? {
    // Por identidad: dos sincronizaciones que acaban con el mismo texto son avisos distintos.
    var expired by remember { mutableStateOf<SyncNotice?>(null) }
    LaunchedEffect(notice, syncing) {
        if (notice == null || notice.isError || syncing) return@LaunchedEffect
        delay(NOTICE_LINGER_MS)
        expired = notice
    }
    return notice?.takeIf { it !== expired }?.text
}

/** Estado de la sincronización: el mensaje pasajero (sincronizando, error…) o, si no hay, hace cuánto se sincronizó. */
fun shellStatus(transient: String?, lastSync: Instant?, now: Instant): String? =
    transient ?: lastSync?.let { "Sincronizado hace ${syncAgo(it, now)}" }

/** Punto de la fila de sincronización: sincronizando, con errores de alguna plataforma, al día o sin sincronizar nunca. */
fun syncDotOf(syncing: Boolean, hasErrors: Boolean, lastSync: Instant?): SyncDot = when {
    syncing -> SyncDot.SYNCING
    hasErrors -> SyncDot.ERROR
    lastSync != null -> SyncDot.OK
    else -> SyncDot.NEVER
}
