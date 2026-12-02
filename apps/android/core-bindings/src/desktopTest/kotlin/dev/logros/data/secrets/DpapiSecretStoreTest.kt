package dev.logros.data.secrets

import kotlinx.coroutines.test.runTest
import kotlin.io.path.createTempDirectory
import kotlin.io.path.div
import kotlin.io.path.readBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DpapiSecretStoreTest {
    private val dir = createTempDirectory("logros-secrets")
    private val file = dir / "sub" / "secrets.bin"

    @Test
    fun roundTrip() = runTest {
        val store = DpapiSecretStore(file)
        store.put(SecretKeys.RA_API_KEY, "abc123-secret")
        assertEquals("abc123-secret", store.get(SecretKeys.RA_API_KEY))
        // persiste entre instancias
        assertEquals("abc123-secret", DpapiSecretStore(file).get(SecretKeys.RA_API_KEY))
    }

    @Test
    fun missingKeyAndFileReturnNull() = runTest {
        assertNull(DpapiSecretStore(file).get(SecretKeys.RA_USERNAME))
    }

    @Test
    fun remove() = runTest {
        val store = DpapiSecretStore(file)
        store.put(SecretKeys.RA_USERNAME, "juan")
        store.remove(SecretKeys.RA_USERNAME)
        assertNull(store.get(SecretKeys.RA_USERNAME))
    }

    @Test
    fun fileDoesNotContainPlaintext() = runTest {
        val value = "super-secret-api-key-XYZ"
        DpapiSecretStore(file).put(SecretKeys.RA_API_KEY, value)
        val bytes = file.readBytes()
        assertFalse(indexOf(bytes, value.encodeToByteArray()) >= 0, "el archivo contiene el secreto en texto plano")
    }

    @Test
    fun corruptFileIsMovedAsideAndStoreIsUsable() = runTest {
        java.nio.file.Files.createDirectories(file.parent)
        java.nio.file.Files.write(file, byteArrayOf(1, 2, 3, 4, 5))
        val store = DpapiSecretStore(file)
        assertNull(store.get(SecretKeys.RA_API_KEY))
        store.put(SecretKeys.RA_API_KEY, "nueva")
        assertEquals("nueva", store.get(SecretKeys.RA_API_KEY))
        assertTrue(file.parent.toFile().list()!!.any { it.startsWith("secrets.bin.corrupt-") })
    }

    @Test
    fun zeroByteFileIsTreatedAsEmpty() = runTest {
        java.nio.file.Files.createDirectories(file.parent)
        java.nio.file.Files.write(file, ByteArray(0))
        val store = DpapiSecretStore(file)
        assertNull(store.get(SecretKeys.RA_API_KEY))
        store.put(SecretKeys.RA_API_KEY, "x")
        assertEquals("x", store.get(SecretKeys.RA_API_KEY))
    }

    private fun indexOf(h: ByteArray, n: ByteArray): Int {
        outer@ for (i in 0..h.size - n.size) {
            for (j in n.indices) if (h[i + j] != n[j]) continue@outer
            return i
        }
        return -1
    }
}
