package com.sealbook.app

import com.sealbook.app.data.api.CustomCa
import com.sealbook.app.data.api.SealbookApi
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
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
}
