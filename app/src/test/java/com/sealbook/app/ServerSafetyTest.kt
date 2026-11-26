package com.sealbook.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_android.HttpClient
import uniffi.sealbook_android.SafetySeverity
import uniffi.sealbook_android.serverSafetyCheck

/**
 * The posture preflight through the shared evaluator, including the cross-visit
 * pin only the native clients hold. Held to the same decision as
 * `sealbook-protocol/src/profile.rs` and `sealbook-web/src/lib/profile.test.ts`.
 *
 * The profile is deliberately minimal: a known field left out is only a warning,
 * so the device-proof finding below is the single thing that decides whether the
 * verdict blocks, which keeps the test off the exact algorithm identifiers.
 */
class ServerSafetyTest {

    private fun profile(deviceProof: Boolean, pqRequired: Boolean = true): String =
        JSONObject().apply {
            put("protocol", "sealbook-v2")
            put("tls_kx_pq_required", pqRequired)
            put("opaque_requires_device_proof", deviceProof)
        }.toString()

    @Test
    fun aLooserDeviceProofOnlyWarnsOnAFirstVisit() {
        val verdict = serverSafetyCheck(profile(deviceProof = false), null, null)
        assertFalse("no pin, so a looser policy is a warning not a block", verdict.fatal)
        assertTrue(verdict.findings.any { it.field == "device_proof" && it.severity == SafetySeverity.WARN })
    }

    @Test
    fun droppingAPinnedDeviceProofBlocks() {
        val verdict = serverSafetyCheck(profile(deviceProof = false), true, true)
        assertTrue("a flag required before and now cleared is a downgrade", verdict.fatal)
        assertEquals(
            SafetySeverity.FATAL,
            verdict.findings.first { it.field == "device_proof" }.severity,
        )
    }

    @Test
    fun aProfileThatStillMatchesThePinIsReAccepted() {
        val verdict = serverSafetyCheck(profile(deviceProof = true), true, true)
        assertFalse("equal to the pin re-accepts", verdict.fatal)
    }

    @Test
    fun aFreshTransportHasNoCertificateToPinYet() {
        // The fingerprint the preflight pins is filled by the TLS handshake, so a
        // client that has made no request yet has nothing to offer.
        val client = HttpClient(null, emptyList(), emptyList(), 5u)
        assertNull(client.serverCertificate())
    }
}
