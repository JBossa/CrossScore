// Solo para las pruebas JVM; no hay app de escritorio desde la fase 7.
package dev.logros.ui.input

import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.KeyEvent

actual val isGamepadPlatform: Boolean = false

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
}

/** AWT no distingue la repetición automática: se decide por las teclas que siguen pulsadas. */
internal actual fun KeyEvent.isRepeatedKeyDown(): Boolean? = null
