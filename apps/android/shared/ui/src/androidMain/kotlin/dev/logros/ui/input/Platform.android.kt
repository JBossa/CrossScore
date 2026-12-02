package dev.logros.ui.input

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.KeyEvent

actual val isGamepadPlatform: Boolean = true

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
}

internal actual fun KeyEvent.isRepeatedKeyDown(): Boolean? = nativeKeyEvent.repeatCount > 0
