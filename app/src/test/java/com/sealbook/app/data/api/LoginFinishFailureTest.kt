package com.sealbook.app.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import uniffi.sealbook_core.CoreException

class LoginFinishFailureTest {

    @Test
    fun `a credential response the password cannot open reads as a wrong password`() {
        val error = loginFinishFailure(CoreException.Crypto("opaque error: Error in validating credentials"))
        assertEquals(AccountException::class, error::class)
        assertEquals("Wrong password.", error.message)
    }

    @Test
    fun `any other crypto failure keeps its own wording`() {
        val error = loginFinishFailure(CoreException.Crypto("opaque error: Error with serializing / deserializing protocol messages"))
        assertFalse(error.message == "Wrong password.")
    }
}
