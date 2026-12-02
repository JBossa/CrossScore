package dev.logros.data.link

import dev.logros.core.model.Platform

sealed interface LinkResult {
    data object Ok : LinkResult
    data class Error(val message: String) : LinkResult
}

sealed interface XboxLinkStep {
    /**
     * El código que el usuario escribe en [uri] (es lo único que se muestra). [prefilledUri] abre la misma
     * página con el código ya escrito, para no tener que teclearlo.
     */
    data class ShowCode(val userCode: String, val uri: String, val prefilledUri: String) : XboxLinkStep
    data class Error(val message: String) : XboxLinkStep
}

/**
 * Servicio de vinculación y desvinculación de cuentas de plataforma.
 *
 * Contrato de errores: ningún método lanza excepciones salvo
 * [kotlinx.coroutines.CancellationException]; cualquier otro fallo se devuelve como
 * [LinkResult.Error] o [XboxLinkStep.Error] con un mensaje seguro para mostrar al usuario.
 */
interface AccountService {
    suspend fun linkRetroAchievements(username: String, apiKey: String): LinkResult
    suspend fun linkSteam(profileInput: String, apiKey: String): LinkResult
    suspend fun linkPsnWithNpsso(input: String): LinkResult
    suspend fun linkPsnWithCode(code: String): LinkResult
    suspend fun startXboxLink(): XboxLinkStep
    suspend fun finishXboxLink(): LinkResult
    suspend fun unlink(platform: Platform): LinkResult
}
