package dev.logros.ui.input

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable

actual val isGamepadPlatform: Boolean = true

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
}
