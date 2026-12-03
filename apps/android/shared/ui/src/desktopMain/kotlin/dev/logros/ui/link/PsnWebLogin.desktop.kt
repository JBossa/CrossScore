// Solo para las pruebas JVM; no hay app de escritorio desde la fase 7.
package dev.logros.ui.link

import androidx.compose.runtime.Composable

actual val psnWebLoginAvailable: Boolean = false

@Composable
actual fun PsnWebLogin(onCode: (String) -> Unit, onCancel: () -> Unit, onError: (String) -> Unit) {
}
