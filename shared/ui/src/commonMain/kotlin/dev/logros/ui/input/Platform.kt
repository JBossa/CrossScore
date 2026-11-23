package dev.logros.ui.input

import androidx.compose.runtime.Composable

/** true en el dispositivo con mando (Android); false en escritorio. */
expect val isGamepadPlatform: Boolean

/** Gesto/botón atrás del sistema (Android); en escritorio no hace nada (Esc va por onPadAction). */
@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)
