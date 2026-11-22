package dev.logros.ui.link

import androidx.compose.runtime.Composable

actual val psnWebLoginAvailable: Boolean = false

@Composable
actual fun PsnWebLogin(onCode: (String) -> Unit, onCancel: () -> Unit, onError: (String) -> Unit) {
}
