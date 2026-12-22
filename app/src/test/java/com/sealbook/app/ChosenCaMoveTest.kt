package com.sealbook.app

import com.sealbook.app.data.api.ApiError
import com.sealbook.app.data.api.AuthClient
import com.sealbook.app.data.api.CertificateChange
import com.sealbook.app.data.api.CertificateChangedException
import com.sealbook.app.data.api.SealbookApi
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_android.HttpClient
import uniffi.sealbook_android.HttpException
import uniffi.sealbook_android.HttpResponse
import uniffi.sealbook_android.NoHandle
import uniffi.sealbook_android.ServerCertificate

/**
 * A server the chosen CA no longer vouches for. The refusal comes from the
 * native client; what is decided here is whether it is a move to a public
 * certificate, which the user is asked about, or anything else.
 */
class ChosenCaMoveTest {

    private val server = "https://vault.example.com"

    private class Transport(
        private val seen: ServerCertificate? = null,
        private val answer: () -> HttpResponse,
    ) : HttpClient(NoHandle) {
        val asked = mutableListOf<String>()

        override fun serverCertificate() = seen

        override fun request(method: String, url: String, body: String?, bearer: String?): HttpResponse {
            asked += "$method $url $body $bearer"
            return answer()
        }
    }

    private fun failing(message: String) = Transport { throw HttpException.Transport(message) }

    private val refusing = failing("invalid peer certificate: UnknownIssuer")

    private fun pair(transport: HttpClient, public: Transport, chosenCa: Boolean = true) = runBlocking {
        AuthClient(api = SealbookApi(transport) { public }, hasChosenCa = { chosenCa }).startPairing(server, "alice")
    }

    @Test
    fun aMoveToAPublicCertificateIsAskedAboutWithNothingPrivateSent() {
        val public = Transport(ServerCertificate("AA:01", publiclyTrusted = true)) { HttpResponse(200u, "{}") }

        val asked = assertThrows(CertificateChangedException::class.java) { pair(refusing, public) }

        assertEquals(CertificateChange(server, "AA:01", CertificateChange.Kind.CHOSEN_NOW_PUBLIC), asked.change)
        val check = listOf("GET $server/health/crypto null null")
        assertEquals(check, refusing.asked)
        assertEquals(check, public.asked)
    }

    @Test
    fun aCertificateNobodyVouchesForStaysRefused() {
        val public = failing("invalid peer certificate: UnknownIssuer")

        val refused = assertThrows(ApiError::class.java) { pair(refusing, public) }

        assertTrue(refused.isCertificateProblem)
    }

    @Test
    fun onlyARefusedCertificateOfAChosenCaIsLookedInto() {
        val public = Transport(ServerCertificate("AA:01", publiclyTrusted = true)) { HttpResponse(200u, "{}") }

        assertThrows(ApiError::class.java) { pair(refusing, public, chosenCa = false) }
        assertThrows(ApiError::class.java) { pair(failing("connection refused"), public) }

        assertTrue(public.asked.isEmpty())
    }

    @Test
    fun aRedirectSaysToEnterTheOtherAddress() {
        val redirecting = Transport { HttpResponse(301u, "<html>Moved Permanently</html>") }

        val refused = assertThrows(ApiError::class.java) { runBlocking { SealbookApi(redirecting).checkHealth(server) } }

        assertEquals(301, refused.status)
        assertTrue(refused.message!!.contains("redirects to another address"))
    }
}
