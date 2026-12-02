package dev.logros.ui.link

import dev.logros.data.link.AccountService
import dev.logros.data.link.LinkResult

const val NETWORK_ERROR_MESSAGE = "Sin conexión. Revisa tu internet e inténtalo de nuevo."

/** Delega la vinculación de RetroAchievements en [AccountService] y dispara [onLinked] solo si tiene éxito. */
class RaLinkViewModel(
    private val accounts: AccountService,
    private val onLinked: suspend () -> Unit,
) {
    suspend fun link(username: String, apiKey: String): LinkResult {
        val result = accounts.linkRetroAchievements(username, apiKey)
        if (result == LinkResult.Ok) onLinked()
        return result
    }
}
