package dev.logros.ui.input

import androidx.compose.runtime.Composable

actual val isGamepadPlatform: Boolean = false

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    // Sin gesto atrás en escritorio: Esc se atiende con onPadAction.
}
