package dev.logros.ui.link

import dev.logros.core.model.Account
import dev.logros.core.model.Platform
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.secrets.SecretStore
import dev.logros.data.settings.UserPreferencesRepository
import kotlinx.coroutines.flow.first
import kotlin.coroutines.cancellation.CancellationException

/**
 * Pasos comunes de vinculación de cualquier plataforma, tras validar la cuenta con su conector.
 *
 * [runExclusive] es `SyncEngine.runExclusive` en la app: guardar secretos y borrar datos ocurre sin ninguna
 * sincronización en curso (la detiene entre juegos), para que una sincronización con la cuenta anterior no
 * vuelva a escribir sus datos después del borrado.
 */
class AccountLinker(
    private val secrets: SecretStore,
    private val repo: AchievementRepository,
    private val runExclusive: suspend (suspend () -> LinkResult) -> LinkResult,
    private val prefs: UserPreferencesRepository? = null,
    private val onLinked: suspend () -> Unit,
) {
    constructor(
        secrets: SecretStore,
        repo: AchievementRepository,
        runExclusive: suspend (suspend () -> LinkResult) -> LinkResult,
        onLinked: suspend () -> Unit,
    ) : this(secrets, repo, runExclusive, prefs = null, onLinked = onLinked)
    /**
     * Se llama con un perfil ya validado. Guarda los secretos (si algo falla, los quita todos y devuelve
     * [SAVE_ERROR_MESSAGE] sin borrar datos ni llamar a `onLinked`). Si la cuenta guardada de esa plataforma
     * tiene otro externalId, borra sus datos. Quita el error de sincronización guardado. `onLinked` (que lanza
     * la primera sincronización) se llama al terminar el bloque exclusivo.
     */
    suspend fun complete(account: Account, newSecrets: Map<String, String>): LinkResult {
        val result = runExclusive { saveAndWipe(account, newSecrets) }
        if (result == LinkResult.Ok) onLinked()
        return result
    }

    private suspend fun saveAndWipe(account: Account, newSecrets: Map<String, String>): LinkResult {
        try {
            newSecrets.forEach { (key, value) -> secrets.put(key, value) }
            // Si el borrado falla, no dejar secretos nuevos sobre los datos de la cuenta anterior.
            val stored = repo.accountOf(account.platform)
            if (stored != null && stored.externalId != account.externalId) {
                repo.clearPlatform(account.platform)
                if (account.platform == Platform.STEAM) clearSteamShowcaseSafely()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // No dejar una cuenta a medio guardar; el error original no se muestra (podría traer datos).
            for (key in newSecrets.keys) {
                try {
                    secrets.remove(key)
                } catch (cleanup: CancellationException) {
                    throw cleanup
                } catch (cleanup: Exception) {
                    // Si tampoco se puede limpiar, la cuenta sigue sin vincular: onLinked no se llama.
                }
            }
            return LinkResult.Error(SAVE_ERROR_MESSAGE)
        }
        try {
            // Al volver a vincular la misma cuenta no debe quedar el error viejo (p. ej. "Vuelve a vincular").
            repo.clearSyncError(account.platform)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // No impide vincular: la próxima sincronización correcta también lo borra.
        }
        return LinkResult.Ok
    }

    /** Quita los secretos de la plataforma y borra sus datos; siempre intenta ambos pasos. */
    suspend fun unlink(platform: Platform, secretKeys: List<String>): LinkResult = runExclusive {
        var failed = false
        for (key in secretKeys) {
            try {
                secrets.remove(key)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
            }
        }
        try {
            repo.clearPlatform(platform)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
        }
        clearPreferencesOnUnlink(platform)
        if (failed) LinkResult.Error(UNLINK_ERROR_MESSAGE) else LinkResult.Ok
    }

    private suspend fun clearSteamShowcaseSafely() {
        val repository = prefs ?: return
        try {
            repository.clearSteamShowcase()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // La preferencia queda invalidada automáticamente si los juegos ya no existen.
        }
    }

    private suspend fun clearPreferencesOnUnlink(platform: Platform) {
        val repository = prefs ?: return
        try {
            if (platform == Platform.STEAM) {
                repository.clearSteamShowcase()
            }
            if (repository.primaryPlatform.first() == platform) {
                repository.setPrimaryPlatform(null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Limpieza auxiliar: mainIdentity y el expositor ya hacen fallback si la plataforma no existe.
        }
    }
}

const val UNLINK_ERROR_MESSAGE = "No se pudo desvincular la cuenta. Inténtalo de nuevo."
