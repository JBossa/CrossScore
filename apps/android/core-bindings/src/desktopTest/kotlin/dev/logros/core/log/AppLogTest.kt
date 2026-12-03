package dev.logros.core.log

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppLogTest {
    @Test
    fun init_then_info_writes_line_and_mirror_receives_it() {
        val (dir, initialized) = sharedLogDir
        assertTrue(initialized, "AppLog.init debería devolver true")
        assertEquals(dir.absolutePath, AppLog.dir)

        val mirrored = mutableListOf<Triple<String, String, String>>()
        AppLog.mirror = { level, origin, message ->
            mirrored += Triple(level, origin, message)
        }
        try {
            AppLog.info("test-origin", "hola desde AppLogTest")
            AppLog.flush()
        } finally {
            AppLog.mirror = null
        }

        assertTrue(
            mirrored.any { it == Triple("INFO", "test-origin", "hola desde AppLogTest") },
            "mirror no recibió la línea esperada: $mirrored",
        )
        val content = readLogs(dir)
        assertTrue(
            content.lines().any { "INFO" in it && "[test-origin]" in it && "hola desde AppLogTest" in it },
            "el archivo de registro no contiene la línea INFO esperada:\n$content",
        )
    }

    @Test
    fun error_with_throwable_includes_type() {
        val (dir, initialized) = sharedLogDir
        assertTrue(initialized, "AppLog.init debería devolver true")

        val mirrored = mutableListOf<Triple<String, String, String>>()
        AppLog.mirror = { level, origin, message ->
            mirrored += Triple(level, origin, message)
        }
        val failure = runCatching { throw IllegalStateException("fallo de prueba") }.exceptionOrNull()!!
        try {
            AppLog.error("test-err", "fallo controlado", failure)
            AppLog.flush()
        } finally {
            AppLog.mirror = null
        }

        assertTrue(
            mirrored.any { (level, origin, message) ->
                level == "ERROR" &&
                    origin == "test-err" &&
                    "IllegalStateException: fallo de prueba" in message
            },
            "mirror no recibió el error esperado: $mirrored",
        )
        val content = readLogs(dir)
        assertTrue(
            content.lines().any { line ->
                "ERROR" in line &&
                    "[test-err]" in line &&
                    "fallo controlado" in line &&
                    "IllegalStateException: fallo de prueba" in line &&
                    "error_with_throwable_includes_type" in line
            },
            "el archivo de registro no contiene tipo y traza del error:\n$content",
        )
    }

    @Test
    fun mirror_receives_redacted_text() {
        val (_, initialized) = sharedLogDir
        assertTrue(initialized, "AppLog.init debería devolver true")

        val mirrored = mutableListOf<Triple<String, String, String>>()
        AppLog.mirror = { level, origin, message ->
            mirrored += Triple(level, origin, message)
        }
        try {
            AppLog.info("test-redact", "peticion token=abc123def456 ok")
        } finally {
            AppLog.mirror = null
        }

        val entry = mirrored.firstOrNull { it.second == "test-redact" }
        assertTrue(entry != null, "mirror debería haber recibido el evento redactado: $mirrored")
        assertTrue(
            "token=***" in entry.third,
            "mirror debe recibir token=***; recibió: ${entry.third}",
        )
        assertTrue(
            "abc123def456" !in entry.third,
            "mirror nunca debe recibir el secreto en claro; recibió: ${entry.third}",
        )
    }

    private fun readLogs(dir: File): String =
        dir.listFiles { file -> file.isFile && file.name.startsWith("logros.") && file.name.endsWith(".log") }
            .orEmpty()
            .sortedBy { it.name }
            .joinToString("\n") { it.readText() }

    private companion object {
        val sharedLogDir: Pair<File, Boolean> by lazy {
            val dir = Files.createTempDirectory("logros-applog-test-").toFile()
            dir.deleteOnExit()
            val ok = AppLog.init(dir.absolutePath, "test-jvm")
            dir to ok
        }
    }
}
