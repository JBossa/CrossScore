package dev.logros.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.delay
import kotlin.time.Clock
import kotlin.time.Instant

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
