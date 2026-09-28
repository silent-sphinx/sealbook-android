package com.sealbook.app.data.api

import com.sealbook.app.data.model.DevicePublic
import com.sealbook.app.data.model.Session
import org.json.JSONArray
import org.json.JSONObject
import uniffi.sealbook_android.DualSigResult
import uniffi.sealbook_android.ManifestEntryIn
import uniffi.sealbook_android.RotationObject
import uniffi.sealbook_android.RotationWrap
import uniffi.sealbook_android.SignedManifest
import uniffi.sealbook_android.decryptContact
import uniffi.sealbook_android.encryptContact
import uniffi.sealbook_android.generateNewPhrase
import uniffi.sealbook_android.manifestSign
import uniffi.sealbook_android.manifestVerify
import uniffi.sealbook_android.newCollectionKey
import uniffi.sealbook_android.objectContentDigest
import uniffi.sealbook_android.rotationSign
import uniffi.sealbook_android.wrapCkForDevice
import uniffi.sealbook_android.wrapCkForPassword

/** Raised when the server serves something no device signed for. */
class ManifestException(message: String) : Exception(message)

/** A signed manifest in the shape the server expects on the wire. */
fun signedManifestJson(manifest: SignedManifest): JSONObject = JSONObject().apply {
    put("manifest_seq", manifest.manifestSeq.toLong())
    put("key_epoch", manifest.keyEpoch.toLong())
    put("latest_revision", manifest.latestRevision.toLong())
    put("object_count", manifest.objectCount.toLong())
    put("digest", manifest.digest)
    put("device_id", manifest.deviceId)
    put("signature", JSONObject().apply {
        put("mldsa", manifest.signature.mldsa)
        put("ed25519", manifest.signature.ed25519)
    })
}

/** One object exactly as stored, before its envelope is opened. */
data class SealedRow(
    val id: String,
    val revision: ULong,
    val tombstone: Boolean,
    val nonce: String,
    val ciphertext: String,
    val paddedSize: ULong,
    val contentType: String,
)

/** What a rotation leaves behind for the caller to adopt. */
data class RotationResult(
    val phrase: String,
    val collectionKey: String,
    val kdfSalt: String,
    val keyEpoch: ULong,
)

/**
 * Every read and write of the encrypted collection, in one place.
 *
 * Protocol v3 attaches two things to a write that the rest of the app should not
 * have to think about: the revision it claims, and a device signature over the
 * state the write produces. Funnelling every call site through here means there is
 * one implementation of that to get right, and one place to change when it moves
 * again.
 *
 * Reads verify what the server served against the signed manifest before anything
 * is decrypted. A mismatch means an object was withheld, rolled back or
 * substituted, and surfaces as [ManifestException] rather than as a vault that
 * quietly looks emptier than it is.
 */
class VaultClient(
    private val api: SealbookApi,
    private val session: Session,
) {
    private val server get() = session.state.server
    private val collectionId get() = session.state.collectionId
    private val token get() = session.token

    private data class ManifestState(
        val seq: ULong,
        val keyEpoch: ULong,
        val latestRevision: ULong,
        val entries: List<ManifestEntryIn>,
    )

    private fun entriesFrom(array: JSONArray): List<ManifestEntryIn> =
        (0 until array.length()).map { index ->
            val entry = array.getJSONObject(index)
            ManifestEntryIn(
                id = entry.getString("id"),
                revision = entry.getLong("revision").toULong(),
                tombstone = entry.optBoolean("tombstone", false),
                contentDigest = entry.getString("content_digest"),
            )
        }

    private fun signatureOf(manifest: JSONObject): DualSigResult {
        val signature = manifest.getJSONObject("signature")
        return DualSigResult(
            mldsa = signature.getString("mldsa"),
            ed25519 = signature.getString("ed25519"),
        )
    }

    private suspend fun devices(): List<DevicePublic> {
        val array = api.listDevices(server, token)
        return (0 until array.length()).map { index ->
            val device = array.getJSONObject(index)
            DevicePublic(
                deviceId = device.getString("device_id"),
                mldsaPk = device.getString("mldsa_pk"),
                ed25519Pk = device.getString("ed25519_pk"),
                xwingHpkePk = device.getString("xwing_hpke_pk"),
            )
        }
    }

    /**
     * Checks a manifest's signature and that it describes the given entries.
     *
     * The signature says an enrolled device vouched for this shape of the
     * collection; the digest says the shape is the one being served. A valid
     * signature over a different state is exactly what a rollback looks like, so
     * both are required.
     */
    private suspend fun verify(manifest: JSONObject, entries: List<ManifestEntryIn>) {
        val signerId = manifest.getString("device_id")
        val signer = devices().firstOrNull { it.deviceId == signerId }
            ?: throw ManifestException("The vault manifest was signed by a device this account does not have.")
        try {
            manifestVerify(
                signerMldsaPkB64 = signer.mldsaPk,
                signerEd25519PkB64 = signer.ed25519Pk,
                collectionId = collectionId,
                manifestSeq = manifest.getLong("manifest_seq").toULong(),
                keyEpoch = manifest.getLong("key_epoch").toULong(),
                latestRevision = manifest.getLong("latest_revision").toULong(),
                entries = entries,
                expectedDigestB64 = manifest.getString("digest"),
                signature = signatureOf(manifest),
            )
        } catch (t: Throwable) {
            throw ManifestException(t.message ?: "The vault does not match what any device signed for.")
        }
        if (manifest.getLong("object_count").toULong() != entries.size.toULong()) {
            throw ManifestException("The server sent a different number of objects than the manifest commits to.")
        }
    }

    private suspend fun manifestState(): ManifestState {
        val response = api.collectionManifest(server, collectionId, token)
        val entries = entriesFrom(response.optJSONArray("entries") ?: JSONArray())
        val manifest = response.optJSONObject("manifest")
            ?: // A collection no v3 client has written yet. The next write establishes
            // sequence 1; there is nothing signed to check against until then.
            return ManifestState(
                seq = 0uL,
                keyEpoch = currentKeyEpoch(),
                latestRevision = entries.maxOfOrNull { it.revision } ?: 0uL,
                entries = entries,
            )
        verify(manifest, entries)
        return ManifestState(
            seq = manifest.getLong("manifest_seq").toULong(),
            keyEpoch = manifest.getLong("key_epoch").toULong(),
            latestRevision = manifest.getLong("latest_revision").toULong(),
            entries = entries,
        )
    }

    private suspend fun currentKeyEpoch(): ULong {
        val page = api.listChanges(server, collectionId, token, after = 0, limit = 1)
        return page.optLong("key_epoch", 1L).toULong()
    }

    /**
     * Every object in the collection, checked against the signed manifest.
     *
     * The whole set is verified at once: a page on its own cannot be, because the
     * manifest commits to the collection rather than to any slice of it. Tombstoned
     * rows are included, since the manifest counts them and dropping one would
     * otherwise be invisible.
     */
    suspend fun listSealed(): List<SealedRow> {
        var after = 0L
        val rows = mutableListOf<SealedRow>()
        var manifest: JSONObject? = null
        while (true) {
            val page = api.listChanges(server, collectionId, token, after = after)
            manifest = page.optJSONObject("manifest")
            val objects = page.optJSONArray("objects") ?: JSONArray()
            var highest = after
            for (index in 0 until objects.length()) {
                val obj = objects.getJSONObject(index)
                val revision = obj.optLong("revision", 0L)
                highest = maxOf(highest, revision)
                rows.add(
                    SealedRow(
                        id = obj.getString("id"),
                        revision = revision.toULong(),
                        tombstone = obj.optBoolean("tombstone", false),
                        nonce = obj.optString("nonce", ""),
                        ciphertext = obj.optString("ciphertext", ""),
                        paddedSize = obj.optLong("padded_size", 0L).toULong(),
                        contentType = obj.optString("content_type", ""),
                    )
                )
            }
            if (!page.optBoolean("has_more", false) || highest <= after) break
            after = highest
        }

        // A later revision of the same object supersedes an earlier one.
        val latest = linkedMapOf<String, SealedRow>()
        for (row in rows.sortedBy { it.revision }) {
            latest[row.id] = row
        }
        val current = latest.values.toList()

        if (manifest != null) {
            verify(manifest, current.map {
                ManifestEntryIn(
                    id = it.id,
                    revision = it.revision,
                    tombstone = it.tombstone,
                    contentDigest = objectContentDigest(it.nonce, it.ciphertext),
                )
            })
        }
        return current
    }

    /**
     * Writes one object, signing a manifest for the state the write produces.
     *
     * A `409` means another device wrote between reading the manifest and writing,
     * so the whole thing is rebuilt against the manifest that device left and tried
     * once more.
     */
    suspend fun put(
        objectId: String,
        contentType: String,
        plaintext: String,
        tombstone: Boolean = false,
    ): Long {
        return try {
            attemptPut(objectId, contentType, plaintext, tombstone)
        } catch (error: ApiError) {
            if (error.isConflict) {
                attemptPut(objectId, contentType, plaintext, tombstone)
            } else {
                throw error
            }
        }
    }

    private suspend fun attemptPut(
        objectId: String,
        contentType: String,
        plaintext: String,
        tombstone: Boolean,
    ): Long {
        val state = manifestState()
        val revision = state.latestRevision + 1uL
        val encrypted = encryptContact(session.collectionKey, objectId, collectionId, plaintext)
        val entry = ManifestEntryIn(
            id = objectId,
            revision = revision,
            tombstone = tombstone,
            contentDigest = objectContentDigest(encrypted.nonce, encrypted.ciphertext),
        )
        val entries = state.entries.filter { it.id != objectId } + entry
        val manifest = manifestSign(
            mldsaSeedB64 = session.state.mldsaSeed,
            ed25519SkB64 = session.state.ed25519Sk,
            collectionId = collectionId,
            deviceId = session.state.deviceId,
            manifestSeq = state.seq + 1uL,
            keyEpoch = state.keyEpoch,
            latestRevision = revision,
            entries = entries,
        )

        val body = JSONObject().apply {
            put("id", objectId)
            put("revision", revision.toLong())
            put("nonce", encrypted.nonce)
            put("ciphertext", encrypted.ciphertext)
            put("padded_size", encrypted.paddedSize.toLong())
            put("content_type", contentType)
            put("tombstone", tombstone)
            put("manifest", signedManifestJson(manifest))
        }
        val response = api.putObject(server, collectionId, token, body)
        return response.optLong("revision", revision.toLong())
    }

    /**
     * Replaces the collection key, re-wrapping it for everyone who keeps access and
     * re-encrypting every object under it.
     *
     * Used for revoking a device, which already holds the old key, and for issuing a
     * new recovery phrase — replacing a phrase without rotating would leave anyone
     * who has ever seen the old one still able to decrypt, because the key their
     * wrap opens would not have changed.
     *
     * Returns the new phrase, which the caller must show to the user: no client
     * holds the old one, so it cannot be carried across.
     */
    suspend fun rotate(
        revokeDeviceId: String?,
        password: String,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): RotationResult {
        if (revokeDeviceId == session.state.deviceId) {
            throw IllegalArgumentException("You cannot revoke the device you are signed in on.")
        }

        val state = manifestState()
        val sealed = listSealed()
        val live = sealed.filter { !it.tombstone }
        val enrolled = devices()
        if (revokeDeviceId != null && enrolled.none { it.deviceId == revokeDeviceId }) {
            throw IllegalArgumentException("That device has already been removed.")
        }
        val remaining = enrolled.filter { it.deviceId != revokeDeviceId }
        if (remaining.none { it.deviceId == session.state.deviceId }) {
            throw IllegalStateException("This device is not enrolled.")
        }

        val newCk = newCollectionKey()
        val passwordWrap = wrapCkForPassword(newCk, password)
        val newPhrase = generateNewPhrase(newCk)

        val wraps = mutableListOf<RotationWrap>()
        for (device in remaining) {
            val wrap = wrapCkForDevice(newCk, device.xwingHpkePk)
            wraps.add(
                RotationWrap(
                    recipientKind = "device",
                    recipientId = device.deviceId,
                    hpkeEnc = wrap.enc,
                    wrappedCk = wrap.wrappedCk,
                    ciphersuite = wrap.ciphersuite,
                )
            )
        }
        wraps.add(
            RotationWrap(
                recipientKind = "recovery",
                recipientId = session.state.username,
                hpkeEnc = passwordWrap.recoveryNonce,
                wrappedCk = passwordWrap.recoveryWrappedCk,
                ciphersuite = passwordWrap.recoveryCiphersuite,
            )
        )
        wraps.add(
            RotationWrap(
                recipientKind = "phrase",
                recipientId = session.state.username,
                hpkeEnc = newPhrase.phraseNonce,
                wrappedCk = newPhrase.phraseWrappedCk,
                ciphersuite = newPhrase.phraseCiphersuite,
            )
        )

        // Revisions run consecutively from the collection's next one, in the order
        // the objects are sent, and the manifest commits to each of them.
        val firstRevision = state.latestRevision + 1uL
        val rotated = mutableListOf<RotationObject>()
        live.forEachIndexed { index, row ->
            val plaintext = decryptContact(
                ckB64 = session.collectionKey,
                objectId = row.id,
                collectionId = collectionId,
                nonceB64 = row.nonce,
                ciphertextB64 = row.ciphertext,
                paddedSize = row.paddedSize,
            )
            val resealed = encryptContact(newCk, row.id, collectionId, plaintext)
            rotated.add(
                RotationObject(
                    id = row.id,
                    revision = firstRevision + index.toULong(),
                    nonce = resealed.nonce,
                    ciphertext = resealed.ciphertext,
                    paddedSize = resealed.paddedSize,
                    contentType = row.contentType,
                    tombstone = false,
                )
            )
            onProgress(index + 1, live.size)
        }

        // Tombstoned rows keep their existing revision and digest, because a
        // rotation does not touch them — but the manifest still counts them.
        val untouched = state.entries.filter { entry -> rotated.none { it.id == entry.id } }
        val entries = untouched + rotated.map {
            ManifestEntryIn(
                id = it.id,
                revision = it.revision,
                tombstone = false,
                contentDigest = objectContentDigest(it.nonce, it.ciphertext),
            )
        }
        val keyEpoch = state.keyEpoch + 1uL
        val latestRevision = if (rotated.isEmpty()) {
            state.latestRevision
        } else {
            firstRevision + (rotated.size - 1).toULong()
        }
        val manifest = manifestSign(
            mldsaSeedB64 = session.state.mldsaSeed,
            ed25519SkB64 = session.state.ed25519Sk,
            collectionId = collectionId,
            deviceId = session.state.deviceId,
            manifestSeq = state.seq + 1uL,
            keyEpoch = keyEpoch,
            latestRevision = latestRevision,
            entries = entries,
        )
        val signature = rotationSign(
            mldsaSeedB64 = session.state.mldsaSeed,
            ed25519SkB64 = session.state.ed25519Sk,
            collectionId = collectionId,
            revokedDeviceId = revokeDeviceId ?: "",
            keyEpoch = keyEpoch,
            wraps = wraps,
            objects = rotated,
            manifestDigestB64 = manifest.digest,
        )

        val body = JSONObject().apply {
            put("key_epoch", keyEpoch.toLong())
            if (revokeDeviceId != null) put("revoke_device_id", revokeDeviceId) else put("revoke_device_id", JSONObject.NULL)
            put("kdf_salt", passwordWrap.kdfSalt)
            put("key_wraps", JSONArray().apply {
                wraps.forEach { wrap ->
                    put(JSONObject().apply {
                        put("recipient_kind", wrap.recipientKind)
                        put("recipient_id", wrap.recipientId)
                        put("hpke_enc", wrap.hpkeEnc)
                        put("wrapped_ck", wrap.wrappedCk)
                        put("ciphersuite", wrap.ciphersuite)
                    })
                }
            })
            put("phrase_recovery", JSONObject().apply {
                put("mldsa_pk", newPhrase.phraseMldsaPk)
                put("ed25519_pk", newPhrase.phraseEd25519Pk)
                put("lookup_id", newPhrase.phraseLookupId)
                put("scheme", newPhrase.phraseScheme)
            })
            put("objects", JSONArray().apply {
                rotated.forEach { obj ->
                    put(JSONObject().apply {
                        put("id", obj.id)
                        put("revision", obj.revision.toLong())
                        put("nonce", obj.nonce)
                        put("ciphertext", obj.ciphertext)
                        put("padded_size", obj.paddedSize.toLong())
                        put("content_type", obj.contentType)
                        put("tombstone", obj.tombstone)
                    })
                }
            })
            put("manifest", signedManifestJson(manifest))
            put("rotation_signature", JSONObject().apply {
                put("mldsa", signature.mldsa)
                put("ed25519", signature.ed25519)
            })
        }

        val response = api.rotate(server, collectionId, token, body)
        return RotationResult(
            phrase = newPhrase.phrase,
            collectionKey = newCk,
            kdfSalt = passwordWrap.kdfSalt,
            keyEpoch = response.optLong("key_epoch", keyEpoch.toLong()).toULong(),
        )
    }
}
