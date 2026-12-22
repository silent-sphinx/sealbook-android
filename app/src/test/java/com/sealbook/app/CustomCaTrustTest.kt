package com.sealbook.app

import com.sealbook.app.data.api.ApiError
import com.sealbook.app.data.api.AuthClient
import com.sealbook.app.data.api.CertificateChange
import com.sealbook.app.data.api.CertificateChangedException
import com.sealbook.app.data.api.CustomCa
import com.sealbook.app.data.api.SealbookApi
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import uniffi.sealbook_android.HttpClient

/**
 * A server on a self-signed certificate, reached the way the app reaches one
 * after the user adds its certificate: passed with the trust roots, not in the
 * debug build's development slot. Skipped unless a live server is set, as for
 * [LiveServerTest].
 */
class CustomCaTrustTest {

    private val server: String? = System.getenv("SEALBOOK_E2E_SERVER")
    private val certPath: String? = System.getenv("SEALBOOK_E2E_CERT")

    @Test
    fun `a self-signed server is reachable only once its certificate is trusted`(): Unit = runBlocking {
        assumeTrue(server != null && certPath != null)
        val ca = CustomCa.read(File(certPath!!).inputStream())

        val untrusted = SealbookApi(HttpClient(null, emptyList(), emptyList(), 5u))
        assertThrows(Exception::class.java) { runBlocking { untrusted.checkHealth(server!!) } }

        SealbookApi(HttpClient(null, emptyList(), ca.der, 5u)).checkHealth(server!!)
    }

    /** The server's certificate stands in for a public authority's by being in the device's store. */
    @Test
    fun `a chosen certificate is trusted in place of the device's own`(): Unit = runBlocking {
        assumeTrue(server != null && certPath != null)
        val public = CustomCa.read(File(certPath!!).inputStream()).der
        val another = CustomCa.parse(TEST_CA_PEM.toByteArray()).der

        SealbookApi(HttpClient(null, public, emptyList(), 5u)).checkHealth(server!!)
        val api = SealbookApi(HttpClient(null, public, another, 5u)) { HttpClient(null, public, emptyList(), 5u) }

        val refused = assertThrows(ApiError::class.java) { runBlocking { api.checkHealth(server) } }
        assertTrue(refused.isCertificateProblem)
        val asked = assertThrows(CertificateChangedException::class.java) {
            runBlocking { AuthClient(api, hasChosenCa = { true }).startPairing(server, "alice") }
        }
        assertEquals(CertificateChange.Kind.CHOSEN_NOW_PUBLIC, asked.change.kind)
    }
}
