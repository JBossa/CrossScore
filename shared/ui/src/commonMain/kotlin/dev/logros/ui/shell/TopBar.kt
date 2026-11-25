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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.logros.ui.design.glass
import dev.logros.ui.home.syncAgo
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

const val SHELL_TITLE_TAG = "shell-title"

/** Estado de la barra superior: el mensaje pasajero (sincronizando, error…) o, si no hay, hace cuánto se sincronizó. */
fun shellStatus(transient: String?, lastSync: Instant?, now: Instant): String? =
    transient ?: lastSync?.let { "Sincronizado hace ${syncAgo(it, now)}" }

/** Barra superior de 56 dp: título a la izquierda (se corta con «…»), estado · hora y avatar a la derecha. */
@Composable
internal fun TopBar(title: String, status: String?, avatarUrl: String?) {
    val p = Logros.palette
    val now by rememberNow()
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
            Modifier.glass(PillShape).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (status != null) {
                Text(status, style = Logros.type.label, color = p.text, maxLines = 1, softWrap = false)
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
    Box(Modifier.size(36.dp).clip(CircleShape).background(accent, CircleShape)) {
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
