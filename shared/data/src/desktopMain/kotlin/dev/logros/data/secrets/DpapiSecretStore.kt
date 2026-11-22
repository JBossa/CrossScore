package dev.logros.data.secrets

import com.sun.jna.platform.win32.Crypt32Util
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.Paths

/**
 * Guarda todos los secretos como un único mapa JSON cifrado con DPAPI (ligado al usuario de Windows).
 */
class DpapiSecretStore(
    private val file: Path = defaultFile(),
) : SecretStore {
    private val mutex = Mutex()
    private val serializer = MapSerializer(String.serializer(), String.serializer())

    override suspend fun get(key: String): String? = mutex.withLock { read()[key] }

    override suspend fun put(key: String, value: String) = mutex.withLock {
        write(read() + (key to value))
    }

    override suspend fun remove(key: String) = mutex.withLock {
        val current = read()
        if (key in current) write(current - key)
    }

    private suspend fun read(): Map<String, String> = withContext(Dispatchers.IO) {
        if (!Files.exists(file)) return@withContext emptyMap()
        val bytes = Files.readAllBytes(file)
        if (bytes.isEmpty()) return@withContext emptyMap()
        try {
            val plain = Crypt32Util.cryptUnprotectData(bytes)
            Json.decodeFromString(serializer, plain.decodeToString())
        } catch (e: Exception) {
            // Archivo corrupto o de otro usuario/equipo: se aparta y el almacén queda vacío.
            val aside = file.resolveSibling(file.fileName.toString() + ".corrupt-" + System.currentTimeMillis())
            runCatching { Files.move(file, aside, StandardCopyOption.REPLACE_EXISTING) }
            System.err.println("DpapiSecretStore: archivo ilegible movido a ${aside.fileName}")
            emptyMap()
        }
    }

    private suspend fun write(map: Map<String, String>) = withContext(Dispatchers.IO) {
        val cipher = Crypt32Util.cryptProtectData(Json.encodeToString(serializer, map).encodeToByteArray())
        file.parent?.let { Files.createDirectories(it) }
        val tmp = file.resolveSibling(file.fileName.toString() + ".tmp")
        Files.write(tmp, cipher)
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        Unit
    }

    companion object {
        fun defaultFile(): Path {
            val base = System.getenv("APPDATA") ?: (System.getProperty("user.home") + "/AppData/Roaming")
            return Paths.get(base, "logros", "secrets.bin")
        }
    }
}
