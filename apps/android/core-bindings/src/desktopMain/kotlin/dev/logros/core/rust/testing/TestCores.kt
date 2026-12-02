package dev.logros.core.rust.testing

import dev.logros.core.rust.RustCore
import dev.logros.data.secrets.InMemorySecretStore
import dev.logros.data.secrets.SecretStore
import java.nio.file.Files

/**
 * Abre un [RustCore] sobre una carpeta temporal que se borra al cerrar el core.
 * Se usa desde las pruebas de escritorio de `:core-bindings` y `:shared:ui`.
 */
fun openTestCore(secrets: SecretStore = InMemorySecretStore()): RustCore {
    val tempDir = Files.createTempDirectory("logros-test-core-")
    val dbPath = tempDir.resolve("logros.db").toAbsolutePath().toString()
    return try {
        RustCore.open(
            databasePath = dbPath,
            secrets = secrets,
            onClose = {
                runCatching { tempDir.toFile().deleteRecursively() }
            },
        )
    } catch (e: Throwable) {
        runCatching { tempDir.toFile().deleteRecursively() }
        throw e
    }
}
