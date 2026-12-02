package dev.logros.ui.link

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Crea el `onLinked` de [RaLinkViewModel]: lanza la primera sincronización en [appScope]
 * (sobrevive a la pantalla de vincular, que sale de composición) y luego marca la cuenta como vinculada.
 */
fun onLinkedHandler(
    appScope: CoroutineScope,
    sync: suspend () -> Unit,
    markLinked: () -> Unit,
): suspend () -> Unit = {
    appScope.launch { sync() }
    markLinked()
}
