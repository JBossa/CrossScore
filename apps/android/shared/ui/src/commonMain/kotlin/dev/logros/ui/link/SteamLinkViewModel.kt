package dev.logros.ui.link

import dev.logros.data.link.AccountService
import dev.logros.data.link.LinkResult

/** Delega la vinculación de Steam en [AccountService] y dispara [onLinked] solo si tiene éxito. */
class SteamLinkViewModel(
    private val accounts: AccountService,
    private val onLinked: suspend () -> Unit,
) {
    suspend fun link(profileInput: String, apiKey: String): LinkResult {
        val result = accounts.linkSteam(profileInput, apiKey)
        if (result == LinkResult.Ok) onLinked()
        return result
    }
}
