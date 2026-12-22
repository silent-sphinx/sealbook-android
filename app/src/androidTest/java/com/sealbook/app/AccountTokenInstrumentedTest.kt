package com.sealbook.app

import android.accounts.Account
import android.accounts.AccountManager
import android.accounts.AuthenticatorException
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.Session
import com.sealbook.app.sync.SealbookSyncConstants
import com.sealbook.app.sync.SyncSessionStorage
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Asks for the session token the way another app would, through the phone's AccountManager. */
@RunWith(AndroidJUnit4::class)
class AccountTokenInstrumentedTest {

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val accounts = AccountManager.get(app)
    private val sessions = SyncSessionStorage(app)
    private val account = Account("account-token-test", SealbookSyncConstants.ACCOUNT_TYPE)

    @Before
    fun signInForContactSync() {
        accounts.addAccountExplicitly(account, null, null)
        sessions.save(
            Session(
                DeviceState(
                    server = "https://127.0.0.1:1",
                    username = "account-token-test",
                    accountId = "account",
                    collectionId = "collection",
                    deviceId = UUID.randomUUID().toString(),
                    hpkeSk = "hpke",
                    mldsaSeed = "mldsa",
                    ed25519Sk = "ed25519",
                ),
                collectionKey = "collection-key",
                token = "token",
            ),
        )
        assertNotNull(sessions.load())
    }

    @After
    fun clean() {
        accounts.removeAccountExplicitly(account)
        sessions.clear()
    }

    @Test
    fun theSessionTokenIsNotHandedOut() {
        val refused = assertThrows(AuthenticatorException::class.java) {
            accounts.getAuthToken(account, "session", null, false, null, null).getResult(10, TimeUnit.SECONDS)
        }

        // Any other failure to reach the authenticator is wrapped the same way.
        assertTrue("$refused", refused.cause is UnsupportedOperationException)
    }
}
