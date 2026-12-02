package dev.logros.ui.link

import dev.logros.data.link.AccountService
import dev.logros.data.link.LinkResult

/** Delega la vinculación de PlayStation en [AccountService] y dispara [onLinked] solo si tiene éxito. */
class PsnLinkViewModel(
    private val accounts: AccountService,
    private val onLinked: suspend () -> Unit,
) {
    suspend fun linkWithNpsso(input: String): LinkResult {
        val result = accounts.linkPsnWithNpsso(input)
        if (result == LinkResult.Ok) onLinked()
        return result
    }

    suspend fun linkWithCode(code: String): LinkResult {
        val result = accounts.linkPsnWithCode(code)
        if (result == LinkResult.Ok) onLinked()
        return result
    }
}
