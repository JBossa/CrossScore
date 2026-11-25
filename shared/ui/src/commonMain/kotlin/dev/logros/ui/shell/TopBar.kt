package dev.logros.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.logros.ui.design.glass
import dev.logros.ui.home.syncAgo
import dev.logros.ui.sync.SyncNotice
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape
import kotlinx.coroutines.delay
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

const val SHELL_TITLE_TAG = "shell-title"
const val SHELL_STATUS_TAG = "shell-status"
const val SHELL_AVATAR_TAG = "shell-avatar"

/** Lo que dura en la barra superior un aviso de sincronización que no es un error, tras su último cambio. */
const val NOTICE_LINGER_MS = 10_000L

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

/** Estado de la barra superior: el mensaje pasajero (sincronizando, error…) o, si no hay, hace cuánto se sincronizó. */
fun shellStatus(transient: String?, lastSync: Instant?, now: Instant): String? =
    transient ?: lastSync?.let { "Sincronizado hace ${syncAgo(it, now)}" }

/**
 * Barra superior de 56 dp: título a la izquierda, estado · hora y avatar a la derecha. El estado ocupa como mucho la
 * mitad de la barra y se corta con «…»; el título (también con «…») se queda el resto y el avatar siempre mide 36 dp.
 */
@Composable
internal fun TopBar(title: String, status: String?, avatarUrl: String?, now: Instant) {
    val p = Logros.palette
    val zone = remember { TimeZone.currentSystemDefault() }
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Ocupa lo que dejen el estado y el avatar (que se miden antes): un título largo nunca los empuja fuera.
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (title.isNotBlank()) {
                Text(
                    title,
                    style = Logros.type.title,
                    color = p.text,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.glass(PillShape).padding(horizontal = 16.dp, vertical = 6.dp).testTag(SHELL_TITLE_TAG),
                )
            }
        }
        Row(
            Modifier
                // Es lo primero que mide la fila (el título va con peso): su ancho máximo es el de toda la barra.
                .layout { measurable, constraints ->
                    val half = if (constraints.hasBoundedWidth) constraints.maxWidth / 2 else constraints.maxWidth
                    val placeable = measurable.measure(constraints.copy(maxWidth = half))
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }
                .glass(PillShape)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (status != null) {
                // Con peso: la hora se mide antes y nunca se corta; el estado se queda el resto.
                Text(
                    status,
                    style = Logros.type.label,
                    color = p.text,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).testTag(SHELL_STATUS_TAG),
                )
                Text("·", style = Logros.type.label, color = p.textMuted)
            }
            Text(formatClock(now, zone), style = Logros.type.label, color = p.textMuted, maxLines = 1, softWrap = false)
        }
        Avatar(avatarUrl)
    }
}

/** Avatar circular de 36 dp; sin imagen, un círculo con el degradado de acento. */
@Composable
private fun Avatar(url: String?) {
    val p = Logros.palette
    val accent = Brush.linearGradient(listOf(p.accentStart, p.accentEnd))
    Box(Modifier.testTag(SHELL_AVATAR_TAG).size(36.dp).clip(CircleShape).background(accent, CircleShape)) {
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}
