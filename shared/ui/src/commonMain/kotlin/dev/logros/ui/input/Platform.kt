package dev.logros.ui.input

import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.KeyEvent

/** true en el dispositivo con mando (Android); false en escritorio. */
expect val isGamepadPlatform: Boolean

/** Gesto/botón atrás del sistema (Android); en escritorio no hace nada (Esc va por onPadAction). */
@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)

/** Si este KeyDown es una repetición automática de una tecla mantenida; null si la plataforma no lo dice (escritorio). */
internal expect fun KeyEvent.isRepeatedKeyDown(): Boolean?
