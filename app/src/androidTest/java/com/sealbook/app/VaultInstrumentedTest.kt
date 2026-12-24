package com.sealbook.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sealbook.app.data.api.AuthClient
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.api.VaultClient
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.api.rosterCoreDevices
import com.sealbook.app.data.api.syncRoster
import com.sealbook.app.data.model.ContactDraft
import com.sealbook.app.data.model.JSCONTACT_CONTENT_TYPE
import com.sealbook.app.data.offline.MemoryOfflineStore
import com.sealbook.app.data.offline.OfflineQueue
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import uniffi.sealbook_android.openObject
import uniffi.sealbook_android.sealedContentType
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CoreManifestEntry
import uniffi.sealbook_core.ManifestContext
import uniffi.sealbook_core.manifestEntryFor
import uniffi.sealbook_core.manifestRequest
import uniffi.sealbook_core.manifestVerify
import java.util.UUID

/** Writes as the app does: queued, then sent through the flush. */
private class QueuedWriter(private val client: VaultClient) {
    private val queue = OfflineQueue(MemoryOfflineStore())

    suspend fun put(objectId: String, contentType: String, plaintext: String, tombstone: Boolean = false) {
        queue.queue(objectId, contentType, tombstone, plaintext)
        val report = client.flush(queue)
        check(report.stopped == null && report.refused.isEmpty()) { "write not sent: $report" }
    }
}

/**
 * The protocol, end to end, on a real device against a real server.
 *
 * This is the only thing that proves the Android client actually speaks
 * `sealbook-v1`: the JSON field names, the manifest arithmetic and — most of all —
 * the TLS handshake, which the server restricts to TLS 1.3 with `X25519MLKEM768`.
 *
 * That handshake is done by rustls inside the app's own native library, not by the
 * platform, because Android's TLS stack does not offer that key exchange and is
 * turned away at the ClientHello. So this test exercises what the app ships rather
 * than what the device happens to support — which is the point, but also means a
 * pass here says nothing about the platform stack.
 *
 * Start a server the emulator can reach before running it:
 *
 * ```
 * SEALBOOK_BIND=0.0.0.0:18700 \
 *   SEALBOOK_CERT_EXPORT=app/src/debug/res/raw/cert.pem \
 *   sealbook-server
 * ```
 *
 * Then point the device at it, which also keeps the certificate's names valid:
 *
 * ```
 * adb reverse tcp:18700 tcp:18700
 * ```
 *
 * Run this class on its own. The server limits sign-ins per address, and the whole
 * suite against one server can go over that and fail with "rate limited".
 *
 * Without a reachable server the data tests skip rather than fail, so an offline
 * build still passes; the handshake test fails outright, because a device that
 * cannot complete it cannot use Sealbook at all.
 */
@RunWith(AndroidJUnit4::class)
class VaultInstrumentedTest {

    /**
     * The server to test against, overridable so this can be pointed at whichever
     * one is running:
     *
     * ```
     * ./gradlew :app:connectedDebugAndroidTest \
     *   -Pandroid.testInstrumentationRunnerArguments.sealbookServer=https://localhost:8443
     * ```
     */
    private val server: String =
        InstrumentationRegistry.getArguments().getString("sealbookServer")
            ?: "https://127.0.0.1:18700"
    private val password = "correct horse battery staple"

    private fun uniqueUsername(prefix: String) =
        "$prefix${UUID.randomUUID().toString().take(8).replace("-", "")}"

    private var lastFailure: Throwable? = null

    private fun serverReachable(): Boolean {
        val result = runCatching { runBlocking { SealbookApi().checkHealth(server) } }
        lastFailure = result.exceptionOrNull()
        return result.isSuccess
    }

    /** Names the cause, so a skip does not hide a handshake this device cannot do. */
    private fun whyUnreachable(): String {
        val chain = generateSequence(lastFailure) { it.cause }.toList()
        return chain.joinToString(" <- ") { "${it.javaClass.name}: ${it.message}" }
            .ifBlank { "no exception recorded" }
    }

    /**
     * The handshake first, on its own, because everything else depends on it.
     *
     * A failure here is now about this code — the bundled rustls client and the
     * certificate it was given — rather than about the device, which is a change
     * from when the platform stack made the request.
     */
    @Test
    fun androidCanNegotiateThePostQuantumOnlyHandshake() {
        val reachable = serverReachable()
        // Deliberately a hard failure, not a skip: if this device cannot do the
        // handshake the server requires, the whole client is unusable and that is a
        // result worth seeing rather than passing over.
        assertTrue(
            "health check over TLS 1.3 + X25519MLKEM768 failed: ${whyUnreachable()}",
            reachable,
        )
    }

    @Test
    fun registerWriteAndReadBackThroughTheSignedManifest() {
        assumeTrue("no Sealbook server on $server (${whyUnreachable()})", serverReachable())
        runBlocking {
            val api = SealbookApi()
            val username = uniqueUsername("droidwrite")
            val registered = AuthClient(api).register(server, username, password)
            assertEquals(24, registered.phrase.trim().split(Regex("\\s+")).size)

            val vault = VaultClient(api, registered.session)
            val writer = QueuedWriter(vault)
            val objectId = UUID.randomUUID().toString()
            val card = ContactSerialization.serializeCard(ContactDraft(name = "Ada Lovelace"))
            writer.put(objectId = objectId, contentType = JSCONTACT_CONTENT_TYPE, plaintext = card)

            // A second write, to prove the manifest sequence and revision both advance
            // rather than the first write being the only one the server accepts.
            val secondId = UUID.randomUUID().toString()
            writer.put(
                objectId = secondId,
                contentType = JSCONTACT_CONTENT_TYPE,
                plaintext = ContactSerialization.serializeCard(ContactDraft(name = "Alan Turing")),
            )

            val rows = vault.listSealed()
            assertEquals(2, rows.size)
            val names = rows.map { row ->
                val opened = openObject(
                    registered.session.collectionKey,
                    row.id,
                    registered.session.state.collectionId,
                    row.nonce,
                    row.ciphertext,
                    row.paddedSize,
                )
                // The type travels in the envelope, so the row's label says only
                // that something sealed is there.
                assertEquals(JSCONTACT_CONTENT_TYPE, opened.contentType)
                assertEquals(sealedContentType(), row.contentType)
                ContactSerialization.parseCard(row.id, opened.payload).name
            }
            assertTrue(names.containsAll(listOf("Ada Lovelace", "Alan Turing")))

            // Deleting writes a tombstone the manifest still counts.
            writer.put(objectId = secondId, contentType = JSCONTACT_CONTENT_TYPE, plaintext = "", tombstone = true)
            val afterDelete = vault.listSealed()
            assertEquals(2, afterDelete.size)
            assertEquals(1, afterDelete.count { it.tombstone })
        }
    }

    /**
     * A second read serves the decrypt cache without going stale.
     *
     * `readAll` caches opened payloads by id and ciphertext, so an unchanged
     * object is not decrypted again while a changed one, whose ciphertext is new,
     * is opened afresh. This pins the correctness that buys: the unchanged object
     * still reads, and the rewritten one reflects its new content rather than the
     * cached payload.
     */
    @Test
    fun readAllReflectsAChangedObjectWithoutServingStaleCache() {
        assumeTrue("no Sealbook server on $server (${whyUnreachable()})", serverReachable())
        runBlocking {
            val api = SealbookApi()
            val username = uniqueUsername("droidcache")
            val registered = AuthClient(api).register(server, username, password)
            val vault = VaultClient(api, registered.session)
            val writer = QueuedWriter(vault)

            val stableId = UUID.randomUUID().toString()
            val changingId = UUID.randomUUID().toString()
            writer.put(stableId, JSCONTACT_CONTENT_TYPE, ContactSerialization.serializeCard(ContactDraft(name = "Ada Lovelace")))
            writer.put(changingId, JSCONTACT_CONTENT_TYPE, ContactSerialization.serializeCard(ContactDraft(name = "Alan Turing")))

            fun names(objects: List<com.sealbook.app.data.model.VaultObject>) =
                objects.associate { it.id to ContactSerialization.parseCard(it.id, it.payload).name }

            val first = names(vault.readAll().objects)
            assertEquals("Ada Lovelace", first[stableId])
            assertEquals("Alan Turing", first[changingId])

            // Rewriting one object gives it a new ciphertext, so the cache entry
            // keyed by the old one misses and it is opened afresh.
            writer.put(changingId, JSCONTACT_CONTENT_TYPE, ContactSerialization.serializeCard(ContactDraft(name = "Alan M. Turing")))

            val second = names(vault.readAll().objects)
            // The untouched object still reads correctly from cache.
            assertEquals("Ada Lovelace", second[stableId])
            // The rewritten one reflects its new content rather than the stale payload.
            assertEquals("Alan M. Turing", second[changingId])
        }
    }

    /**
     * An incremental read merges a new object and a tombstone onto what it holds.
     *
     * After the first read `listSealed` fetches only the change log past its last
     * revision rather than every ciphertext, and merges it onto the cached set.
     * This pins that a brand-new object appears, a tombstoned one disappears, and
     * an untouched one survives the merge, since the merged set is what is then
     * verified against the manifest.
     */
    @Test
    fun anIncrementalReadMergesNewAndTombstonedObjects() {
        assumeTrue("no Sealbook server on $server (${whyUnreachable()})", serverReachable())
        runBlocking {
            val api = SealbookApi()
            val username = uniqueUsername("droidincr")
            val registered = AuthClient(api).register(server, username, password)
            val vault = VaultClient(api, registered.session)
            val writer = QueuedWriter(vault)

            val keepId = UUID.randomUUID().toString()
            val dropId = UUID.randomUUID().toString()
            val addId = UUID.randomUUID().toString()
            writer.put(keepId, JSCONTACT_CONTENT_TYPE, ContactSerialization.serializeCard(ContactDraft(name = "Grace Hopper")))
            writer.put(dropId, JSCONTACT_CONTENT_TYPE, ContactSerialization.serializeCard(ContactDraft(name = "Radia Perlman")))

            // Seeds the cache and the watermark from a full read.
            val first = vault.readAll().objects.map { it.id }.toSet()
            assertEquals(setOf(keepId, dropId), first)

            // A write past the watermark: one object added, one tombstoned. The next
            // read fetches only these from the log and merges them onto the cache.
            writer.put(addId, JSCONTACT_CONTENT_TYPE, ContactSerialization.serializeCard(ContactDraft(name = "Katherine Johnson")))
            writer.put(dropId, JSCONTACT_CONTENT_TYPE, plaintext = "", tombstone = true)

            val second = vault.readAll().objects.associate {
                it.id to ContactSerialization.parseCard(it.id, it.payload).name
            }
            assertEquals(setOf(keepId, addId), second.keys)
            assertEquals("Grace Hopper", second[keepId])
            assertEquals("Katherine Johnson", second[addId])
        }
    }

    /**
     * An entry set that does not match the signed manifest must be refused.
     *
     * This is what a withheld, rolled-back or substituted object looks like from the
     * client's side. The manifest here is a real one the server issued for a real
     * write; only the entry list handed to the verifier is wrong.
     */
    @Test
    fun anEntrySetThatDoesNotMatchTheManifestIsRefused() {
        assumeTrue("no Sealbook server on $server (${whyUnreachable()})", serverReachable())
        runBlocking {
            val api = SealbookApi()
            val username = uniqueUsername("droidtamper")
            val registered = AuthClient(api).register(server, username, password)
            val vault = VaultClient(api, registered.session)
            val writer = QueuedWriter(vault)
            val objectId = UUID.randomUUID().toString()
            writer.put(
                objectId = objectId,
                contentType = JSCONTACT_CONTENT_TYPE,
                plaintext = ContactSerialization.serializeCard(ContactDraft(name = "Katherine Johnson")),
            )
            // Written twice, so the object has a real earlier revision to be rolled
            // back to. The first write takes revision 1, so claiming 1 while the
            // current revision is 2 is exactly what a rollback looks like.
            writer.put(
                objectId = objectId,
                contentType = JSCONTACT_CONTENT_TYPE,
                plaintext = ContactSerialization.serializeCard(
                    ContactDraft(name = "Katherine Johnson", notes = "NASA")
                ),
            )

            // Reading normally verifies and succeeds.
            val rows = vault.listSealed()
            assertEquals(1, rows.size)
            assertEquals(2uL, rows[0].revision)

            val session = registered.session
            val context = ManifestContext(
                collectionId = session.state.collectionId,
                deviceId = session.state.deviceId,
                manifestSeq = session.state.manifestSeq,
            )
            val response = api.collectionManifest(session.state.server, manifestRequest(context).path, session.token)
            val manifest = JSONObject(response).getJSONObject("manifest").toString()
            // From the signed roster: the account's own word for which devices exist,
            // which is the only one there is now.
            val devices = rosterCoreDevices(syncRoster(api, session))
            fun verify(entries: List<CoreManifestEntry>) = manifestVerify(context, manifest, entries, devices)
            fun entry(revision: ULong) =
                manifestEntryFor(rows[0].id, revision, rows[0].tombstone, rows[0].nonce, rows[0].ciphertext)

            // What was really written verifies, so the refusals below are for the entries alone.
            assertEquals(2uL, verify(listOf(entry(revision = 2uL))).latestRevision)

            // Withholding the object: the manifest commits to one entry, we present none.
            assertThrows(CoreException::class.java) { verify(emptyList()) }

            // Rolling the revision back, with everything else left alone.
            assertThrows(CoreException::class.java) { verify(listOf(entry(revision = 1uL))) }
        }
    }

    @Test
    fun recoveryRotatesTheKeyAndRetiresThePhraseItUsed() {
        assumeTrue("no Sealbook server on $server (${whyUnreachable()})", serverReachable())
        runBlocking {
            val api = SealbookApi()
            val auth = AuthClient(api)
            val username = uniqueUsername("droidrecover")
            val registered = auth.register(server, username, password)
            QueuedWriter(VaultClient(api, registered.session)).put(
                objectId = UUID.randomUUID().toString(),
                contentType = JSCONTACT_CONTENT_TYPE,
                plaintext = ContactSerialization.serializeCard(ContactDraft(name = "Grace Hopper")),
            )

            var confirmed: String? = null
            val recovered = auth.recover(server, username, registered.phrase, password) { confirmed = it }
            assertEquals("the new phrase must be shown before it replaces the old one", recovered.phrase, confirmed)
            assertNotEquals(
                "recovery must issue a new phrase, because it rotates the key",
                registered.phrase,
                recovered.phrase,
            )
            assertNotEquals(
                "the collection key must have changed",
                registered.session.collectionKey,
                recovered.session.collectionKey,
            )

            // The recovered device reads the vault under the new key.
            val rows = VaultClient(api, recovered.session).listSealed()
            assertEquals(1, rows.size)
            val opened = openObject(
                recovered.session.collectionKey,
                rows[0].id,
                recovered.session.state.collectionId,
                rows[0].nonce,
                rows[0].ciphertext,
                rows[0].paddedSize,
            )
            assertEquals(
                "Grace Hopper",
                ContactSerialization.parseCard(rows[0].id, opened.payload).name,
            )

            // And the phrase that was just used cannot be used again.
            val reused = runCatching { auth.recover(server, username, registered.phrase, password) {} }
            assertTrue("the retired phrase must stop working", reused.isFailure)
        }
    }

    @Test
    fun changingThePasswordKeepsTheVaultReadable() {
        assumeTrue("no Sealbook server on $server (${whyUnreachable()})", serverReachable())
        runBlocking {
            val api = SealbookApi()
            val auth = AuthClient(api)
            val username = uniqueUsername("droidpassword")
            val registered = auth.register(server, username, password)
            QueuedWriter(VaultClient(api, registered.session)).put(
                objectId = UUID.randomUUID().toString(),
                contentType = JSCONTACT_CONTENT_TYPE,
                plaintext = ContactSerialization.serializeCard(ContactDraft(name = "Radia Perlman")),
            )

            val newPassword = "a different passphrase entirely"
            val changed = auth.changePassword(registered.session, password, newPassword)

            // Signing in with the new password unwraps the same collection key.
            val session = auth.login(changed, newPassword)
            assertEquals(registered.session.collectionKey, session.collectionKey)
            assertEquals(1, VaultClient(api, session).listSealed().size)
        }
    }
}
