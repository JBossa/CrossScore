package dev.logros.core.connector

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ConnectorErrorTest {
    private class SecretBearingException(msg: String) : Exception(msg)

    @Test
    fun networkKeepsOnlyTheCauseClassName() {
        val e = ConnectorError.Network(SecretBearingException("url?u=user&y=SECRETO"))
        val cause = assertNotNull(e.cause)
        assertEquals("SecretBearingException", cause.message)
        assertNull(cause.cause)
        assertFalse("SECRETO" in e.toString() || "SECRETO" in cause.toString())
    }
}
