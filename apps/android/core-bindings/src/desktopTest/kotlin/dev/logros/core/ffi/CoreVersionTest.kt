package dev.logros.core.ffi

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** Corre en la JVM del PC contra la biblioteca nativa empaquetada en los recursos de escritorio. */
class CoreVersionTest {
    @Test
    fun coreVersionComesFromRust() {
        assertEquals(workspaceVersionFromCargoToml(), coreVersion())
    }

    private fun workspaceVersionFromCargoToml(): String {
        var dir: File? = File(".").canonicalFile
        while (dir != null) {
            val cargoToml = File(dir, "core/Cargo.toml")
            if (cargoToml.isFile) {
                var inWorkspacePackage = false
                for (raw in cargoToml.readLines()) {
                    val line = raw.trim()
                    if (line.startsWith("[")) {
                        inWorkspacePackage = line == "[workspace.package]"
                    } else if (inWorkspacePackage && line.startsWith("version")) {
                        val match = Regex("""^version\s*=\s*"([^"]+)"""").find(line)
                        if (match != null) return match.groupValues[1]
                    }
                }
                error("No se encontró version en [workspace.package] dentro de ${cargoToml.absolutePath}")
            }
            dir = dir.parentFile
        }
        error("No se encontró core/Cargo.toml subiendo desde ${File(".").canonicalPath}")
    }
}
