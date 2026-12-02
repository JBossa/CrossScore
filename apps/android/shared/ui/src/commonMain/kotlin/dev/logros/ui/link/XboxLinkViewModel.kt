package dev.logros.ui.link

import dev.logros.data.link.AccountService
import dev.logros.data.link.LinkResult
import dev.logros.data.link.XboxLinkStep

/**
 * Delega el flujo de código de dispositivo de Xbox en [AccountService]: [start] pide el código y
 * [finish] espera la confirmación; [onLinked] se llama solo si [finish] devuelve [LinkResult.Ok].
 */
class XboxLinkViewModel(
    private val accounts: AccountService,
    private val onLinked: suspend () -> Unit,
) {
    suspend fun start(): XboxLinkStep = accounts.startXboxLink()

    suspend fun finish(): LinkResult {
        val result = accounts.finishXboxLink()
        if (result == LinkResult.Ok) onLinked()
        return result
    }
}
