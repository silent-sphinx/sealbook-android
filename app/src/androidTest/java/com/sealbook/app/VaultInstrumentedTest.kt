package com.sealbook.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sealbook.app.data.api.AuthClient
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.api.VaultClient
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.model.ContactDraft
import com.sealbook.app.data.model.JSCONTACT_CONTENT_TYPE
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import uniffi.sealbook_android.DualSigResult
import uniffi.sealbook_android.ManifestEntryIn
import uniffi.sealbook_android.decryptContact
import uniffi.sealbook_android.manifestVerify
import uniffi.sealbook_android.objectContentDigest
import java.util.UUID

/**
 * The protocol, end to end, on a real device against a real server.
 *
 * This is the only thing that proves the Android client actually speaks
 * `sealbook-v3`: the JSON field names, the manifest arithmetic and — most of all —
 * the TLS handshake, which the server restricts to TLS 1.3 with `X25519MLKEM768`
 * and which therefore depends on what this device's TLS stack supports rather than
 * on anything in this app.
 *
 * Start a server the emulator can reach before running it:
 *
 * ```
 * SEALBOOK_BIND=0.0.0.0:18700 \
 *   SEALBOOK_CERT_EXPORT=app/src/main/res/raw/cert.pem \
 *   sealbook-server
 * ```
 *
 * Then point the device at it, which also keeps the certificate's names valid:
 *
 * ```
 * adb reverse tcp:18700 tcp:18700
 * ```
 *
 * Without a reachable server the data tests skip rather than fail, so an offline
 * build still passes; the handshake test fails outright, because a device that
 * cannot complete it cannot use Sealbook at all.
 */
@RunWith(AndroidJUnit4::class)
class VaultV3InstrumentedTest {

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
     * The handshake first, on its own, because everything else depends on it and
     * because a failure here is about the platform rather than this code.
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
            val objectId = UUID.randomUUID().toString()
            val card = ContactSerialization.serializeCard(ContactDraft(name = "Ada Lovelace"))
            vault.put(objectId = objectId, contentType = JSCONTACT_CONTENT_TYPE, plaintext = card)

            // A second write, to prove the manifest sequence and revision both advance
            // rather than the first write being the only one the server accepts.
            val secondId = UUID.randomUUID().toString()
            vault.put(
                objectId = secondId,
                contentType = JSCONTACT_CONTENT_TYPE,
                plaintext = ContactSerialization.serializeCard(ContactDraft(name = "Alan Turing")),
            )

            val rows = vault.listSealed()
            assertEquals(2, rows.size)
            val names = rows.map { row ->
                val plain = decryptContact(
                    registered.session.collectionKey,
                    row.id,
                    registered.session.state.collectionId,
                    row.nonce,
                    row.ciphertext,
                    row.paddedSize,
                )
                ContactSerialization.parseCard(row.id, plain).name
            }
            assertTrue(names.containsAll(listOf("Ada Lovelace", "Alan Turing")))

            // Deleting writes a tombstone the manifest still counts.
            vault.put(objectId = secondId, contentType = JSCONTACT_CONTENT_TYPE, plaintext = "", tombstone = true)
            val afterDelete = vault.listSealed()
            assertEquals(2, afterDelete.size)
            assertEquals(1, afterDelete.count { it.tombstone })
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
            val objectId = UUID.randomUUID().toString()
            vault.put(
                objectId = objectId,
                contentType = JSCONTACT_CONTENT_TYPE,
                plaintext = ContactSerialization.serializeCard(ContactDraft(name = "Katherine Johnson")),
            )
            // Written twice, so the object has a real earlier revision to be rolled
            // back to. The first write takes revision 1, so claiming 1 while the
            // current revision is 2 is exactly what a rollback looks like.
            vault.put(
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

            val response = api.collectionManifest(
                registered.session.state.server,
                registered.session.state.collectionId,
                registered.session.token,
            )
            val manifest = response.getJSONObject("manifest")
            val signature = manifest.getJSONObject("signature")
            val signer = api.listDevices(server, registered.session.token).getJSONObject(0)

            // Withholding the object: the manifest commits to one entry, we present none.
            val withheld = runCatching {
                manifestVerify(
                    signerMldsaPkB64 = signer.getString("mldsa_pk"),
                    signerEd25519PkB64 = signer.getString("ed25519_pk"),
                    collectionId = registered.session.state.collectionId,
                    manifestSeq = manifest.getLong("manifest_seq").toULong(),
                    keyEpoch = manifest.getLong("key_epoch").toULong(),
                    latestRevision = manifest.getLong("latest_revision").toULong(),
                    entries = emptyList(),
                    expectedDigestB64 = manifest.getString("digest"),
                    signature = DualSigResult(
                        mldsa = signature.getString("mldsa"),
                        ed25519 = signature.getString("ed25519"),
                    ),
                )
            }
            assertTrue("a withheld object must fail verification", withheld.isFailure)

            // Rolling the revision back, with everything else left alone.
            val rolledBack = runCatching {
                manifestVerify(
                    signerMldsaPkB64 = signer.getString("mldsa_pk"),
                    signerEd25519PkB64 = signer.getString("ed25519_pk"),
                    collectionId = registered.session.state.collectionId,
                    manifestSeq = manifest.getLong("manifest_seq").toULong(),
                    keyEpoch = manifest.getLong("key_epoch").toULong(),
                    latestRevision = manifest.getLong("latest_revision").toULong(),
                    entries = listOf(
                        ManifestEntryIn(
                            id = rows[0].id,
                            revision = 1uL,
                            tombstone = rows[0].tombstone,
                            contentDigest = objectContentDigest(rows[0].nonce, rows[0].ciphertext),
                        )
                    ),
                    expectedDigestB64 = manifest.getString("digest"),
                    signature = DualSigResult(
                        mldsa = signature.getString("mldsa"),
                        ed25519 = signature.getString("ed25519"),
                    ),
                )
            }
            assertTrue("a rolled-back revision must fail verification", rolledBack.isFailure)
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
            VaultClient(api, registered.session).put(
                objectId = UUID.randomUUID().toString(),
                contentType = JSCONTACT_CONTENT_TYPE,
                plaintext = ContactSerialization.serializeCard(ContactDraft(name = "Grace Hopper")),
            )

            val recovered = auth.recover(server, username, registered.phrase, password)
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
            val plain = decryptContact(
                recovered.session.collectionKey,
                rows[0].id,
                recovered.session.state.collectionId,
                rows[0].nonce,
                rows[0].ciphertext,
                rows[0].paddedSize,
            )
            assertEquals("Grace Hopper", ContactSerialization.parseCard(rows[0].id, plain).name)

            // And the phrase that was just used cannot be used again.
            val reused = runCatching { auth.recover(server, username, registered.phrase, password) }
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
            VaultClient(api, registered.session).put(
                objectId = UUID.randomUUID().toString(),
                contentType = JSCONTACT_CONTENT_TYPE,
                plaintext = ContactSerialization.serializeCard(ContactDraft(name = "Radia Perlman")),
            )

            val newPassword = "a different passphrase entirely"
            val changed = auth.changePassword(registered.session, newPassword)

            // Signing in with the new password unwraps the same collection key.
            val session = auth.login(changed, newPassword)
            assertEquals(registered.session.collectionKey, session.collectionKey)
            assertEquals(1, VaultClient(api, session).listSealed().size)
        }
    }
}
