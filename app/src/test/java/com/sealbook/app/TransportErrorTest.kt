package com.sealbook.app

import com.sealbook.app.data.api.transportError
import java.io.IOException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransportErrorTest {
    @Test
    fun a_rejected_certificate_deep_in_the_cause_chain_is_named() {
        val cause = IOException("invalid peer certificate: UnknownIssuer")
        val error = transportError(IOException("error sending request", cause))
        assertTrue(error.isCertificateProblem)
        assertTrue(error.message!!.contains("UnknownIssuer"))
    }

    @Test
    fun an_unreachable_server_is_not_a_certificate_problem() {
        assertFalse(transportError(IOException("connection refused")).isCertificateProblem)
    }
}
