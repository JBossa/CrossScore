package dev.logros.ui.link

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.viewinterop.AndroidView
import dev.logros.connectors.psn.PSN_REDIRECT_URI
import dev.logros.connectors.psn.psnAuthorizeUrl
import dev.logros.connectors.psn.psnCodeFromRedirect
import dev.logros.ui.components.InitialFocus
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle

actual val psnWebLoginAvailable: Boolean = true

/** Borra cookies y almacenamiento web; [then] corre cuando las cookies ya se borraron (y se persistió el cambio). */
private fun clearWebData(then: () -> Unit = {}) {
    CookieManager.getInstance().removeAllCookies {
        CookieManager.getInstance().flush()
        then()
    }
    WebStorage.getInstance().deleteAllData()
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
actual fun PsnWebLogin(onCode: (String) -> Unit, onCancel: () -> Unit, onError: (String) -> Unit) {
    val currentOnCode by rememberUpdatedState(onCode)
    val currentOnCancel by rememberUpdatedState(onCancel)
    val currentOnError by rememberUpdatedState(onError)
    val state = remember { object { var delivered = false } }
    // Al salir se limpia la sesión; al entrar se limpia antes de cargar la URL (ver factory).
    DisposableEffect(Unit) {
        onDispose { clearWebData() }
    }
    // Foco inicial en Cancelar (con mando, Abajo entra al WebView); el botón del formulario que abrió esto ya no existe.
    val cancel = remember { FocusRequester() }
    InitialFocus(cancel)
    Column(Modifier.fillMaxSize()) {
        PadButton("Cancelar", { currentOnCancel() }, style = PadButtonStyle.TEXT, modifier = Modifier.focusRequester(cancel))
        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f),
            onRelease = { it.destroy() },
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = object : WebViewClient() {
                        private fun handle(url: String?): Boolean {
                            if (url == null || !url.startsWith(PSN_REDIRECT_URI)) return false
                            if (!state.delivered) {
                                state.delivered = true
                                val code = psnCodeFromRedirect(url)
                                if (code != null) currentOnCode(code) else currentOnError(PSN_WEB_LOGIN_INCOMPLETE_MESSAGE)
                            }
                            return true // el esquema propio nunca se carga
                        }

                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                            handle(request.url.toString())

                        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                            if (handle(url)) view.stopLoading()
                        }

                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                            // Error de carga del esquema de redirección: ya se atendió en shouldOverrideUrlLoading.
                            if (request.url.toString().startsWith(PSN_REDIRECT_URI)) handle(request.url.toString())
                        }
                    }
                    // Sin cookies viejas de Sony: si no, podría saltarse el login.
                    clearWebData { loadUrl(psnAuthorizeUrl()) }
                }
            },
        )
    }
}
