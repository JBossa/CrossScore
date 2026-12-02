package dev.logros.connectors.psn

import dev.logros.core.ffi.cleanNpsso as ffiCleanNpsso
import dev.logros.core.ffi.psnAuthorizeUrl as ffiPsnAuthorizeUrl
import dev.logros.core.ffi.psnCodeFromRedirect as ffiPsnCodeFromRedirect
import dev.logros.core.ffi.psnNpssoPageUrl
import dev.logros.core.ffi.psnRedirectUri
import dev.logros.core.ffi.psnWebLoginUrl

val PSN_WEB_LOGIN: String by lazy(::psnWebLoginUrl)
val PSN_REDIRECT_URI: String by lazy(::psnRedirectUri)
val PSN_NPSSO_PAGE: String by lazy(::psnNpssoPageUrl)

/** URL `authorize` de Sony; la usa el WebView de Android. */
fun psnAuthorizeUrl(): String = ffiPsnAuthorizeUrl()

/** Extrae el código de una URL de redirección `com.scee.psxandroid.scecompcall://redirect/?code=…`; null si no lo trae. */
fun psnCodeFromRedirect(url: String): String? = ffiPsnCodeFromRedirect(url)

/** Acepta el NPSSO tal cual, entre comillas o el JSON `{"npsso":"…"}` completo de la página ssocookie. */
fun cleanNpsso(input: String): String = ffiCleanNpsso(input)
