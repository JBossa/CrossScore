package dev.logros.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.delay
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

/** "12:38 p. m. · 25/11": hora de 12 h como en `formatUnlockTime`, y día/mes. */
fun formatClock(at: Instant, zone: TimeZone): String {
    val d = at.toLocalDateTime(zone)
    val hour12 = if (d.hour % 12 == 0) 12 else d.hour % 12
    val suffix = if (d.hour < 12) "a. m." else "p. m."
    val minute = d.minute.toString().padStart(2, '0')
    return "$hour12:$minute $suffix · ${d.day}/${d.month.number}"
}

private const val MINUTE_MS = 60_000L

/** La hora actual; se actualiza al empezar cada minuto. */
@Composable
fun rememberNow(): State<Instant> {
    val now = remember { mutableStateOf(Clock.System.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            val ms = Clock.System.now().toEpochMilliseconds()
            delay(MINUTE_MS - ms % MINUTE_MS)
            now.value = Clock.System.now()
        }
    }
    return now
}
