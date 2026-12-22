package com.sealbook.app

import com.sealbook.app.data.api.ApiError
import com.sealbook.app.data.api.AuthClient
import com.sealbook.app.data.api.CertificateChange
import com.sealbook.app.data.api.CertificateChangedException
import com.sealbook.app.data.api.SealbookApi
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import uniffi.sealbook_android.HttpClient
import uniffi.sealbook_android.HttpResponse
import uniffi.sealbook_android.NoHandle
import uniffi.sealbook_android.ServerCertificate

/** A join request names the account and the new device, so the server is checked before it is sent. */
class PairingPreflightTest {

    private val server = "https://vault.example.com"
    private val pairId = "44444444-4444-4444-8444-444444444444"
    private val check = "GET $server/health/crypto"
    private val join = "POST $server/v2/pair/join"

    private class Transport(private val pqRequired: Boolean, private val joined: String) : HttpClient(NoHandle) {
        val asked = mutableListOf<String>()

        override fun serverCertificate() = ServerCertificate("BB:02", publiclyTrusted = false)

        override fun request(method: String, url: String, body: String?, bearer: String?): HttpResponse {
            asked += "$method $url"
            return HttpResponse(200u, if (method == "GET") profile() else joined)
        }

        private fun profile() = JSONObject()
            .put("protocol", "sealbook-v2")
            .put("tls_kx_pq_required", pqRequired)
            .put("opaque_requires_device_proof", true)
            .toString()
    }

    private fun transport(pqRequired: Boolean = true) =
        Transport(pqRequired, JSONObject().put("pair_id", pairId).toString())

    private fun auth(transport: Transport, pinned: String?) =
        AuthClient(api = SealbookApi(transport), loadCert = { pinned })

    @Test
    fun theServerIsCheckedBeforeTheJoinRequest() {
        val transport = transport()

        val joined = runBlocking { auth(transport, pinned = "BB:02").startPairing(server, "alice") }

        assertEquals(pairId, joined.pairId)
        assertEquals(listOf(check, join), transport.asked)
    }

    @Test
    fun aChangedCertificateStopsTheJoinRequest() {
        val transport = transport()

        val refused = assertThrows(CertificateChangedException::class.java) {
            runBlocking { auth(transport, pinned = "BB:01").startPairing(server, "alice") }
        }

        assertEquals(CertificateChange(server, "BB:02", CertificateChange.Kind.PINNED_CHANGED), refused.change)
        assertEquals(listOf(check), transport.asked)
    }

    @Test
    fun aServerWithWeakerCryptographyStopsTheJoinRequest() {
        val transport = transport(pqRequired = false)

        assertThrows(ApiError::class.java) {
            runBlocking { auth(transport, pinned = null).startPairing(server, "alice") }
        }

        assertEquals(listOf(check), transport.asked)
    }
}
