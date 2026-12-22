package com.sealbook.app

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sealbook.app.data.calendar.ReminderEntry
import com.sealbook.app.data.drive.KeystoreSealing
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.offline.OfflineStore
import com.sealbook.app.data.offline.emptyOutbox
import com.sealbook.app.data.offline.emptyVault
import com.sealbook.app.data.storage.BiometricUnlockStore
import com.sealbook.app.data.storage.DeviceStorage
import com.sealbook.app.data.storage.ViewSelectionStore
import com.sealbook.app.reminders.ReminderStore
import com.sealbook.app.sync.SyncSessionStorage
import com.sealbook.app.viewmodel.AuthViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/** Files put back by a backup arrive without the Keystore key that sealed them, which deleting the key reproduces. */
@RunWith(AndroidJUnit4::class)
class LostKeyInstrumentedTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val session = Session(
        DeviceState(
            server = "https://127.0.0.1:1",
            username = "lost-key-test",
            accountId = "account",
            collectionId = "collection",
            deviceId = UUID.randomUUID().toString(),
            hpkeSk = "hpke",
            mldsaSeed = "mldsa",
            ed25519Sk = "ed25519",
        ),
        collectionKey = "collection-key",
        token = "token",
    )
    private val reminder = ReminderEntry(
        key = "key",
        eventId = "event",
        fireAt = Long.MAX_VALUE,
        title = "title",
        allDay = false,
        startAt = Long.MAX_VALUE,
        endAt = null,
        location = null,
    )
    private val upload = File(app.cacheDir, "lost-key-upload")

    @Before
    fun fillEveryStore() {
        DeviceStorage(app).save(session.state)
        SyncSessionStorage(app).save(session)
        ReminderStore(app).save(listOf(reminder))
        sealPassword()
        ViewSelectionStore.init(app)
        ViewSelectionStore.save(session, ViewSelectionStore.CONTACT_BOOKS, setOf("book"))
        OfflineStore(app).run {
            assertTrue(saveVault(emptyVault()))
            saveOutbox(emptyOutbox())
        }
    }

    @After
    fun clean() {
        DeviceStorage(app).clear()
        SyncSessionStorage(app).clear()
        ReminderStore(app).clear()
        BiometricUnlockStore(app).clear()
        ViewSelectionStore.clear()
        OfflineStore(app).clear()
        upload.delete()
    }

    private fun sealPassword() {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(ByteArray(32), "AES"))
        BiometricUnlockStore(app).seal(cipher, "password")
    }

    private fun loseTheKey() {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        assertTrue(keys.containsAlias(MASTER_KEY))
        keys.deleteEntry(MASTER_KEY)
    }

    @Test
    fun everyStoreOpensEmptyAndWorksAgain() {
        loseTheKey()

        assertNull(DeviceStorage(app).load())
        assertNull(SyncSessionStorage(app).load())
        assertEquals(emptyList<ReminderEntry>(), ReminderStore(app).load())
        assertFalse(BiometricUnlockStore(app).isEnrolled)
        ViewSelectionStore.init(app)
        assertEquals(emptySet<String>(), ViewSelectionStore.load(session, ViewSelectionStore.CONTACT_BOOKS))

        fillEveryStore()
        assertEveryStoreHolds()
    }

    @Test
    fun openingAStoreWhoseKeyIsStillThereKeepsWhatItHolds() {
        ViewSelectionStore.init(app)

        assertEveryStoreHolds()
    }

    @Test
    fun theAppOpensSignedOutWithNothingLeftToFailTheNextSignIn() {
        loseTheKey()

        lateinit var viewModel: AuthViewModel
        instrumentation.runOnMainSync { viewModel = AuthViewModel(app) }

        assertNull(viewModel.uiState.value.enrolledDevice)
        val offline = OfflineStore(app)
        assertFalse(offline.hasVault)
        assertEquals(emptyOutbox(), offline.loadOutbox())
        assertTrue(offline.saveVault(emptyVault()))
        assertNotNull(offline.loadVault())
    }

    @Test
    fun anUploadCanBeSavedAgain() {
        loseTheKey()

        KeystoreSealing(app).write(upload, "record")

        assertEquals("record", KeystoreSealing(app).read(upload))
    }

    private fun assertEveryStoreHolds() {
        assertEquals(session.state.deviceId, DeviceStorage(app).load()?.deviceId)
        assertEquals(session.state.deviceId, SyncSessionStorage(app).load()?.state?.deviceId)
        assertEquals(listOf(reminder), ReminderStore(app).load())
        assertTrue(BiometricUnlockStore(app).isEnrolled)
        assertEquals(setOf("book"), ViewSelectionStore.load(session, ViewSelectionStore.CONTACT_BOOKS))
        assertNotNull(OfflineStore(app).loadVault())
        assertEquals(emptyOutbox(), OfflineStore(app).loadOutbox())
    }

    private companion object {
        const val MASTER_KEY = "_androidx_security_master_key_"
    }
}
