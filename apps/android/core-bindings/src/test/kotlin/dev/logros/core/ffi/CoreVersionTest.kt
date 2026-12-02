package dev.logros.core.ffi

import kotlin.test.Test
import kotlin.test.assertEquals

/** Corre en la JVM del PC contra la biblioteca nativa compilada para el host (core/target/debug). */
class CoreVersionTest {
    @Test
    fun coreVersionComesFromRust() {
        assertEquals("0.1.0", coreVersion())
    }
}
