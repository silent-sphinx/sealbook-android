package com.sealbook.app

import android.app.Application
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sealbook.app.data.api.CustomCa
import com.sealbook.app.data.api.SealbookHttp
import com.sealbook.app.data.offline.OfflineStore
import com.sealbook.app.data.offline.emptyVault
import com.sealbook.app.data.storage.DeviceStorage
import com.sealbook.app.viewmodel.AuthUiState
import com.sealbook.app.viewmodel.AuthViewModel
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * Signs out or locks while the server is still answering a sign-in.
 *
 * Skipped without a server to sign in to, given as runner arguments: its
 * address as `sealbookServer`, and its certificate's PEM in base64 as
 * `sealbookCa` when the debug build does not already trust it.
 */
@RunWith(AndroidJUnit4::class)
class SignOutDuringSignInTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val arguments = InstrumentationRegistry.getArguments()
    private val server = arguments.getString("sealbookServer")
    private val password = "correct horse battery staple"
    private lateinit var auth: AuthViewModel

    @Before
    fun registerThenLock() {
        assumeTrue("no sealbookServer", server != null)
        arguments.getString("sealbookCa")?.let {
            SealbookHttp.trust(CustomCa.parse(Base64.decode(it, Base64.DEFAULT)))
        }
        onMain { auth = AuthViewModel(app) }
        onMain {
            auth.updateServerUrl(server!!)
            auth.register("out" + UUID.randomUUID().toString().take(8), password)
        }
        await("registration") { it.currentSession != null }
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (DeviceStorage(app).loadPasswordCheck() == null) {
            assertTrue("the password check was not stored", System.currentTimeMillis() < deadline)
            Thread.sleep(20)
        }
        onMain { auth.lock() }
    }

    @After
    fun clean() {
        if (!::auth.isInitialized) return
        onMain { auth.signOut() }
        SealbookHttp.trust(null)
    }

    private fun onMain(action: () -> Unit) = instrumentation.runOnMainSync(action)

    private fun await(what: String, done: (AuthUiState) -> Boolean) {
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (!done(auth.uiState.value)) {
            val state = auth.uiState.value
            assertTrue("timed out waiting: $what, ${state.errorMessage}", System.currentTimeMillis() < deadline)
            Thread.sleep(5)
        }
    }

    /** Long enough for the sign-in left running, and the password check after it, to finish. */
    private fun assertStaysSignedOut() {
        val until = System.currentTimeMillis() + SETTLE_MS
        while (System.currentTimeMillis() < until) {
            assertTrue("the vault opened again", auth.uiState.value.currentSession == null)
            assertTrue("the device's keys were saved again", DeviceStorage(app).load() == null)
            assertNull("the password check was saved again", DeviceStorage(app).loadPasswordCheck())
            Thread.sleep(20)
        }
        assertFalse(OfflineStore(app).hasVault)
        assertFalse(auth.uiState.value.isLoading)
    }

    @Test
    fun signingOutWhileTheVaultCopySignsInBehindSavesNothing() {
        assertTrue(OfflineStore(app).saveVault(emptyVault()))
        onMain { auth.login(password) }
        await("the vault copy to open") { it.currentSession != null }
        assertTrue(auth.uiState.value.currentSession!!.offline)

        onMain { auth.signOut() }

        assertStaysSignedOut()
    }

    @Test
    fun signingOutWhileUnlockingOpensNothing() {
        onMain { auth.login(password) }
        await("the unlock to start") { it.isLoading }
        // Past the local password check, so that the server is what is being waited for.
        Thread.sleep(LOCAL_CHECK_MS)
        assertTrue("signed in too soon to test", auth.uiState.value.currentSession == null)

        onMain { auth.resetDevice() }

        assertStaysSignedOut()
    }

    @Test
    fun aLockStillLetsTheDeviceSignInAgain() {
        onMain { auth.login(password) }

        await("the sign-in") { it.currentSession != null }

        assertNotNull(DeviceStorage(app).load())
    }

    private fun unlockAndEnroll() {
        onMain { auth.login(password) }
        await("the sign-in") { it.currentSession?.offline == false }
        onMain { auth.enrollBiometricUnlock(password) }
    }

    /** The password waits in memory for the fingerprint, which a lock must not leave behind. */
    @Test
    fun aLockDropsThePasswordWaitingForAFingerprint() {
        unlockAndEnroll()
        await("the fingerprint prompt") { it.biometric.awaitingPrompt }

        onMain { auth.lock() }

        assertFalse(auth.uiState.value.biometric.awaitingPrompt)
    }

    @Test
    fun aLockWhileThePasswordIsCheckedKeepsNoneOfIt() {
        unlockAndEnroll()
        await("the check to start") { it.biometric.isBusy || it.biometric.awaitingPrompt }
        assertFalse("checked too soon to test", auth.uiState.value.biometric.awaitingPrompt)

        onMain { auth.lock() }

        await("the check to end") { !it.biometric.isBusy }
        assertFalse(auth.uiState.value.biometric.awaitingPrompt)
    }

    private companion object {
        const val WAIT_MS = 15_000L
        const val SETTLE_MS = 4_000L
        const val LOCAL_CHECK_MS = 150L
    }
}
