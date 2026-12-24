package com.sealbook.app

import android.Manifest
import android.accounts.Account
import android.app.Application
import android.content.ContentValues
import android.provider.ContactsContract.RawContacts
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sealbook.app.data.Sessions
import com.sealbook.app.data.drive.UploadStore
import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.offline.OfflineStore
import com.sealbook.app.data.offline.OutboxStorageException
import com.sealbook.app.data.offline.emptyOutbox
import com.sealbook.app.data.offline.emptyVault
import com.sealbook.app.data.storage.BiometricUnlockStore
import com.sealbook.app.data.storage.DeviceStorage
import com.sealbook.app.sync.SealbookContactSources
import com.sealbook.app.sync.SyncSessionStorage
import com.sealbook.app.sync.asSyncAdapter
import com.sealbook.app.viewmodel.AuthViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/** Every store here is sealed by the Keystore, and the synced contacts are the phone's own, so this needs a device. */
@RunWith(AndroidJUnit4::class)
class SignOutInstrumentedTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val book = AddressBook("book-1", "Friends")
    private val session = sessionOf(UUID.randomUUID().toString())
    private val uploads = File(app.noBackupFilesDir, UploadStore.DIR)

    // Nothing listens on this port, so the sync that enabling asks for fails without a server.
    private fun sessionOf(deviceId: String) = Session(
        DeviceState(
            server = "https://127.0.0.1:1",
            username = "sign-out-test",
            accountId = "account",
            collectionId = "collection",
            deviceId = deviceId,
            hpkeSk = "hpke",
            mldsaSeed = "mldsa",
            ed25519Sk = "ed25519",
        ),
        collectionKey = "collection-key",
        token = "token",
    )

    @Before
    fun allowContacts() {
        listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS).forEach {
            instrumentation.uiAutomation.grantRuntimePermission(app.packageName, it)
        }
    }

    @After
    fun clean() {
        SealbookContactSources.disable(app)
        DeviceStorage(app).clear()
        BiometricUnlockStore(app).clear()
        OfflineStore(app).clear()
        uploads.deleteRecursively()
    }

    private fun viewModel(): AuthViewModel {
        lateinit var created: AuthViewModel
        instrumentation.runOnMainSync { created = AuthViewModel(app) }
        return created
    }

    private fun AuthViewModel.signOutOnMain() = instrumentation.runOnMainSync { signOut() }

    private fun await(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 15_000
        while (!done()) {
            assertTrue("timed out waiting: $what", System.currentTimeMillis() < deadline)
            Thread.sleep(50)
        }
    }

    /** Turns contact sync on and puts one synced contact on the phone. */
    private fun syncContacts(): Account {
        SealbookContactSources.enable(app, session, listOf(book))
        val account = SealbookContactSources.accountsByBook(app).getValue(book.id)
        app.contentResolver.insert(
            asSyncAdapter(RawContacts.CONTENT_URI, account),
            ContentValues().apply {
                put(RawContacts.ACCOUNT_NAME, account.name)
                put(RawContacts.ACCOUNT_TYPE, account.type)
            },
        )
        assertEquals(1, SealbookContactSources.deviceContactCount(app, account))
        return account
    }

    private fun assertContactSyncGone(account: Account) {
        await("the sync session to be cleared") { SyncSessionStorage(app).load() == null }
        await("the accounts to be removed") { !SealbookContactSources.isEnabled(app) }
        await("the contacts to be removed") { SealbookContactSources.deviceContactCount(app, account) == 0 }
    }

    @Test
    fun signingOutEmptiesEveryStoreThatHoldsKeys() {
        val device = DeviceStorage(app)
        device.save(session.state)
        device.savePasswordCheck(session.state.deviceId, "check")
        device.saveLockName("Ada")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(ByteArray(32), "AES"))
        val biometrics = BiometricUnlockStore(app)
        biometrics.seal(cipher, "password")
        val offline = OfflineStore(app)
        offline.saveVault(emptyVault())
        offline.saveOutbox(emptyOutbox())
        offline.saveSealed { it.write("rows".toByteArray()) }
        uploads.mkdirs()
        File(uploads, "upload").writeText("record")
        val account = syncContacts()
        assertNotNull(SyncSessionStorage(app).load())

        viewModel().signOutOnMain()

        assertNull(device.load())
        assertNull(device.loadPasswordCheck())
        assertNull(device.loadLockName())
        assertNull("a late update brought the name back", device.updateLockName("Ada"))
        assertFalse(biometrics.isEnrolled)
        await("the vault copy, the outbox and the sealed rows to be deleted") {
            app.filesDir.listFiles().orEmpty().none { it.name.endsWith(".enc") }
        }
        await("the saved uploads to be deleted") { !uploads.exists() }
        assertContactSyncGone(account)
    }

    @Test
    fun aSessionStillInUseCannotTurnContactSyncBackOn() {
        DeviceStorage(app).save(session.state)
        val account = syncContacts()
        viewModel().signOutOnMain()
        assertContactSyncGone(account)

        SealbookContactSources.syncNow(app, session)
        SealbookContactSources.enable(app, session, listOf(book))

        assertNull(SyncSessionStorage(app).load())
        assertFalse(SealbookContactSources.isEnabled(app))
    }

    @Test
    fun aLockForgetsTheSyncKeysAndKeepsTheContacts() {
        val account = syncContacts()
        assertNotNull(SyncSessionStorage(app).load())

        Sessions.close(session)

        assertNull(SyncSessionStorage(app).load())
        assertTrue(SealbookContactSources.isEnabled(app))
        assertEquals(1, SealbookContactSources.deviceContactCount(app, account))
    }

    @Test
    fun workLeftFromALockedSessionCannotSaveTheSyncKeys() {
        syncContacts()
        Sessions.close(session)

        SealbookContactSources.syncNow(app, session)
        SealbookContactSources.enable(app, session, listOf(book))
        assertNull(SyncSessionStorage(app).load())

        val unlocked = sessionOf(session.state.deviceId)
        SealbookContactSources.syncNow(app, unlocked)
        assertNotNull(SyncSessionStorage(app).load())
    }

    @Test
    fun aSyncStillRunningCannotSaveTheKeysAgain() {
        syncContacts()
        val sessions = SyncSessionStorage(app)
        sessions.replace(session)
        assertNotNull(sessions.load())

        SealbookContactSources.disable(app)
        sessions.replace(session)

        assertNull(sessions.load())
    }

    @Test
    fun workLeftFromASignedOutSessionStoresNothing() {
        val device = DeviceStorage(app)
        device.save(session.state)
        val offline = OfflineStore(app)
        viewModel().signOutOnMain()

        device.save(session.state)
        device.savePasswordCheck(session.state.deviceId, "check")

        assertNull(device.load())
        assertNull(device.loadPasswordCheck())
        assertFalse(offline.saveVault(emptyVault()))
        assertThrows(OutboxStorageException::class.java) { offline.saveOutbox(emptyOutbox()) }
        assertThrows(IOException::class.java) { offline.saveSealed { it.write("rows".toByteArray()) } }
        assertFalse(offline.hasVault)
        assertTrue(OfflineStore(app).saveVault(emptyVault()))
    }

    @Test
    fun aSnapshotBeingWrittenDuringASignOutIsDropped() {
        DeviceStorage(app).save(session.state)
        val offline = OfflineStore(app)
        val viewModel = viewModel()

        assertThrows(IOException::class.java) {
            offline.saveSealed {
                it.write("rows".toByteArray())
                viewModel.signOutOnMain()
            }
        }

        assertNull(OfflineStore(app).readSealed { it.readBytes() })
    }

    @Test
    fun theNextDeviceToSignInCanSyncContacts() {
        DeviceStorage(app).save(session.state)
        val account = syncContacts()
        viewModel().signOutOnMain()
        assertContactSyncGone(account)

        val next = sessionOf(UUID.randomUUID().toString())
        SealbookContactSources.enable(app, next, listOf(book))

        assertEquals(next.state.deviceId, SyncSessionStorage(app).load()?.state?.deviceId)
        assertTrue(SealbookContactSources.isEnabled(app))
    }

    @Test
    fun openingTheAppSignedOutRemovesWhatAnEarlierSignOutLeft() {
        val account = syncContacts()

        viewModel()

        assertContactSyncGone(account)
    }
}
