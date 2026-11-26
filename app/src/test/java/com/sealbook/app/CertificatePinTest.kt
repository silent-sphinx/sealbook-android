package com.sealbook.app

import com.sealbook.app.data.api.AuthClient
import com.sealbook.app.data.api.CertificateChange
import com.sealbook.app.data.api.SealbookApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uniffi.sealbook_android.HttpClient
import uniffi.sealbook_android.NoHandle
import uniffi.sealbook_android.ServerCertificate

/**
 * Which certificates the app pins, and which changes it puts to the user.
 *
 * A publicly trusted certificate is renewed every few weeks with a new leaf, so
 * pinning it would refuse the server at each renewal. A certificate the user
 * vouched for is still not silently swapped for a public one.
 */
class CertificatePinTest {

    private val server = "https://vault.example.com"
    private val public = ServerCertificate("AA:01", publiclyTrusted = true)
    private val renewed = ServerCertificate("AA:02", publiclyTrusted = true)
    private val selfHosted = ServerCertificate("BB:01", publiclyTrusted = false)
    private val selfHostedReplaced = ServerCertificate("BB:02", publiclyTrusted = false)

    private class Transport(var seen: ServerCertificate?) : HttpClient(NoHandle) {
        override fun serverCertificate(): ServerCertificate? = seen
    }

    private val transport = Transport(null)
    private val pins = mutableMapOf<String, String>()
    private var chosenCa = false

    private val auth = AuthClient(
        api = SealbookApi(transport),
        loadCert = { pins[it] },
        saveCert = { server, fingerprint -> pins[server] = fingerprint },
        forgetCert = { pins.remove(it) },
        hasChosenCa = { chosenCa },
    )

    @Test
    fun aPubliclyTrustedCertificateIsNotPinned() {
        transport.seen = public
        auth.pinAfterSignIn(server)
        assertNull(pins[server])
    }

    @Test
    fun aRenewedPublicCertificateNeedsNoConfirmation() {
        transport.seen = public
        auth.pinAfterSignIn(server)
        assertNull(auth.certificateChange(server, renewed))
    }

    @Test
    fun aCertificateOnlyANonPublicRootVouchesForIsPinned() {
        transport.seen = selfHosted
        auth.pinAfterSignIn(server)
        assertEquals("BB:01", pins[server])
        assertNull(auth.certificateChange(server, selfHosted))
    }

    @Test
    fun aPinLeftOnAPublicCertificateIsDroppedOnceItStillMatches() {
        pins[server] = "AA:01"
        transport.seen = public
        assertNull(auth.certificateChange(server, public))
        auth.pinAfterSignIn(server)
        assertNull(pins[server])
    }

    @Test
    fun aPinnedServerNowOnAPublicCertificateIsAskedAbout() {
        pins[server] = "BB:01"
        assertEquals(
            CertificateChange(server, "AA:02", CertificateChange.Kind.PINNED_NOW_PUBLIC),
            auth.certificateChange(server, renewed),
        )
    }

    @Test
    fun aChangedNonPublicCertificateIsAskedAbout() {
        pins[server] = "BB:01"
        assertEquals(
            CertificateChange(server, "BB:02", CertificateChange.Kind.PINNED_CHANGED),
            auth.certificateChange(server, selfHostedReplaced),
        )
    }

    /** The move behind a reverse proxy: the chosen certificate gives way to a public one. */
    @Test
    fun aServerWithAChosenCertificateNowOnAPublicOneIsAskedAbout() {
        chosenCa = true
        assertEquals(
            CertificateChange(server, "AA:01", CertificateChange.Kind.CHOSEN_NOW_PUBLIC),
            auth.certificateChange(server, public),
        )
    }

    @Test
    fun aServerStillOnItsChosenCertificateIsNotAskedAbout() {
        chosenCa = true
        assertNull(auth.certificateChange(server, selfHosted))
    }
}
