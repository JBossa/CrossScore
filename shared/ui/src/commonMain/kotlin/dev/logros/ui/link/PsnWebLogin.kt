package dev.logros.ui.link

import androidx.compose.runtime.Composable

/** true solo donde hay un WebView para iniciar sesión en Sony (Android). */
expect val psnWebLoginAvailable: Boolean

/** Inicio de sesión de PlayStation en un WebView; llama a [onCode] una vez con el código de autorización. */
@Composable
expect fun PsnWebLogin(onCode: (String) -> Unit, onCancel: () -> Unit)
