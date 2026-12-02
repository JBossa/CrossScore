package dev.logros.ui.link

import androidx.compose.runtime.Composable

/** true solo donde hay un WebView para iniciar sesión en Sony (Android). */
expect val psnWebLoginAvailable: Boolean

const val PSN_WEB_LOGIN_INCOMPLETE_MESSAGE =
    "PlayStation no completó el inicio de sesión. Inténtalo de nuevo o usa el código NPSSO."

/**
 * Inicio de sesión de PlayStation en un WebView; llama a [onCode] una vez con el código de autorización,
 * o a [onError] si Sony redirige sin código.
 */
@Composable
expect fun PsnWebLogin(onCode: (String) -> Unit, onCancel: () -> Unit, onError: (String) -> Unit)
