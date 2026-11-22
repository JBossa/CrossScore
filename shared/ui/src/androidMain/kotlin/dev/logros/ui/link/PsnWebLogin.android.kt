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
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import dev.logros.connectors.psn.PSN_REDIRECT_URI
import dev.logros.connectors.psn.psnAuthorizeUrl
import dev.logros.connectors.psn.psnCodeFromRedirect

actual val psnWebLoginAvailable: Boolean = true

private fun clearWebData() {
    CookieManager.getInstance().removeAllCookies(null)
    CookieManager.getInstance().flush()
    WebStorage.getInstance().deleteAllData()
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
actual fun PsnWebLogin(onCode: (String) -> Unit, onCancel: () -> Unit) {
    val state = remember { object { var delivered = false; var webView: WebView? = null } }
    // Sesión limpia al entrar (para que Sony muestre su login) y al salir.
    DisposableEffect(Unit) {
        clearWebData()
        onDispose {
            clearWebData()
            state.webView?.destroy()
            state.webView = null
        }
    }
    Column(Modifier.fillMaxSize()) {
        TextButton(onClick = onCancel) { Text("Cancelar") }
        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f),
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
                                if (code != null) onCode(code) else onCancel()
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
                    state.webView = this
                    loadUrl(psnAuthorizeUrl())
                }
            },
        )
    }
}
