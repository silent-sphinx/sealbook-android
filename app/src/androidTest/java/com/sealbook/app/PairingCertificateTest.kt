package com.sealbook.app

import android.app.Application
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sealbook.app.data.api.CertificateChange
import com.sealbook.app.data.api.CustomCa
import com.sealbook.app.data.api.SealbookHttp
import com.sealbook.app.data.storage.DeviceStorage
import com.sealbook.app.viewmodel.AuthUiState
import com.sealbook.app.viewmodel.AuthViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Asks to join an account on a server that no longer presents the certificate
 * this device pinned for it.
 *
 * Takes the runner arguments [SignOutDuringSignInTest] does, and is skipped
 * without them.
 */
@RunWith(AndroidJUnit4::class)
class PairingCertificateTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val arguments = InstrumentationRegistry.getArguments()
    private val server = arguments.getString("sealbookServer")
    private lateinit var auth: AuthViewModel

    @Before
    fun pinAnotherCertificate() {
        assumeTrue("no sealbookServer", server != null)
        arguments.getString("sealbookCa")?.let {
            SealbookHttp.trust(CustomCa.parse(Base64.decode(it, Base64.DEFAULT)))
        }
        DeviceStorage(app).saveCert(server!!, "AA:01")
        onMain { auth = AuthViewModel(app) }
        onMain { auth.updateServerUrl(server) }
    }

    @After
    fun clean() {
        if (!::auth.isInitialized) return
        DeviceStorage(app).forgetCert(server!!)
        onMain { auth.signOut() }
        SealbookHttp.trust(null)
    }

    private fun onMain(action: () -> Unit) = instrumentation.runOnMainSync(action)

    private fun pair(): AuthUiState {
        onMain { auth.startPairJoin("pairing") }
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (true) {
            val state = auth.uiState.value
            if (!state.isLoading && (state.pairState != null || state.errorMessage != null)) return state
            assertTrue("timed out waiting for the server", System.currentTimeMillis() < deadline)
            Thread.sleep(5)
        }
    }

    @Test
    fun aChangedCertificateIsAskedAboutBeforePairing() {
        val asked = pair()

        // Not assertNull, which would print the device's keys.
        assertTrue("a pairing was started", asked.pairState == null)
        assertEquals(CertificateChange.Kind.PINNED_CHANGED, asked.certificateChange?.kind)

        onMain { auth.acceptCertificateChange() }
        val accepted = pair()

        assertNull(accepted.errorMessage)
        assertNull(accepted.certificateChange)
        assertEquals("pairing", accepted.pairState?.username)
    }

    private companion object {
        const val WAIT_MS = 15_000L
    }
}
