package com.sealbook.app.data.api

import com.sealbook.app.data.model.DevicePublic
import com.sealbook.app.data.model.VaultExport
import com.sealbook.app.data.model.VaultObject
import com.sealbook.app.data.model.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import uniffi.sealbook_android.DualSigResult
import uniffi.sealbook_android.ManifestEntryIn
import uniffi.sealbook_android.RotationObject
import uniffi.sealbook_android.RotationWrap
import uniffi.sealbook_android.SignedManifest
import uniffi.sealbook_android.generateNewPhrase
import uniffi.sealbook_android.manifestSign
import uniffi.sealbook_android.manifestVerify
import uniffi.sealbook_android.newCollectionKey
import uniffi.sealbook_android.objectContentDigest
import uniffi.sealbook_android.OpenedObject
import uniffi.sealbook_android.openObject
import uniffi.sealbook_android.RotationRecovery
import uniffi.sealbook_android.rosterSealDevice
import uniffi.sealbook_android.rotationSign
import uniffi.sealbook_android.resealObject
import uniffi.sealbook_android.sealObject
import uniffi.sealbook_android.sealedContentType
import uniffi.sealbook_android.unwrapCk
import uniffi.sealbook_android.wrapCkForDevice
import uniffi.sealbook_android.wrapCkForPassword

/** Raised when the server serves something no device signed for. */
class ManifestException(message: String) : Exception(message)

/**
 * Raised where there is no offline copy of the vault to fall back on, or where
 * something is asked of one that only the server can answer.
 */
class OfflineUnavailableException(message: String) : Exception(message)

/**
 * How many times a read restarts because the collection changed under it.
 *
 * Bounded so a vault being written to continuously fails plainly rather than
 * looping, and not as tampering: a write between two pages is a race, and
 * reporting it as tampering is both wrong and unactionable.
 */
private const val MAX_SYNC_RESTARTS = 3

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
 * The protocol attaches two things to a write that the rest of the app should not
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

    /**
     * Opened payloads from the last read, keyed by object id and ciphertext.
     *
     * `openObject` is a pure function of its inputs, so a row whose ciphertext is
     * unchanged since the last read need not be decrypted again: a single write
     * triggers a full re-read, and without this every object is re-opened to show
     * the one that changed. A rotation re-encrypts every object, so its new
     * ciphertext misses and is opened afresh; the key never has to be tracked.
     * Rebuilt each read from the rows actually served, so it holds only live
     * ciphertexts and does not grow across refreshes. Reads are serialized by the
     * repository, so a plain field needs no further guarding.
     */
    private var openedCache: Map<String, OpenedObject> = emptyMap()

    /**
     * The full set of sealed rows as last verified, tombstones included, and the
     * key epoch it was read under.
     *
     * A later read fetches only the change log past the highest revision here and
     * merges it, rather than re-downloading every object's ciphertext. Dropped on
     * a key-epoch change, since a rotation re-encrypts every object and may retire
     * tombstones, so nothing from the old epoch carries over. Correctness does not
     * rest on the merge: the merged set is verified against the fresh manifest
     * exactly as a full read is, so a stale or wrong merge fails `verify` loudly
     * rather than being returned. Reads are serialized by the repository.
     */
    private var sealedCache: List<SealedRow>? = null
    private var sealedEpoch: ULong? = null

    /**
     * Content digests by object id and ciphertext, so verifying the merged set
     * re-hashes only the rows whose ciphertext changed. Rebuilt each read from the
     * rows served, like [openedCache].
     */
    private var digestCache: Map<String, String> = emptyMap()

    private fun cacheKey(id: String, ciphertext: String) = "$id\u0000$ciphertext"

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

    /**
     * The account's devices, from the signed roster.
     *
     * Never from a list the server composes: a device the server could add to such
     * a list would be wrapped the collection key at the next rotation and its
     * manifests believed, which is the substitution the roster exists to catch.
     * The cached roster is reused only while it is the one the caller needs, which
     * means the right epoch and a roster that already lists the signer.
     */
    private suspend fun devices(keyEpoch: ULong? = null, signer: String? = null): List<DevicePublic> {
        val cached = session.roster
        if (cached != null &&
            (keyEpoch == null || rosterKeyEpoch(cached) == keyEpoch) &&
            (signer == null || rosterDevices(cached).any { it.deviceId == signer })
        ) {
            return rosterDevices(cached)
        }
        return rosterDevices(syncRoster(api, session))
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
        val manifestSeq = manifest.getLong("manifest_seq").toULong()
        // A sequence below the highest this device has accepted is a rollback: the
        // signature over it is genuine, which is exactly why the number has to be
        // checked separately.
        if (manifestSeq < session.state.manifestSeq) {
            throw ManifestException(
                "The vault went backwards: this device has seen manifest " +
                    "${session.state.manifestSeq} but the server served $manifestSeq."
            )
        }
        val keyEpoch = manifest.getLong("key_epoch").toULong()
        val signer = devices(keyEpoch = keyEpoch, signer = signerId).firstOrNull { it.deviceId == signerId }
            ?: throw ManifestException(
                "The vault manifest was signed by a device that is not in this account's signed roster."
            )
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
        pinManifest(session, manifestSeq)
    }

    private suspend fun manifestState(): ManifestState {
        val response = api.collectionManifest(server, collectionId, token)
        val entries = entriesFrom(response.optJSONArray("entries") ?: JSONArray())
        // A collection nothing has written to yet has no manifest. The next write
        // establishes sequence 1; until then there is nothing signed to check, which
        // is accepted only while this device has never seen one.
        val manifest = response.optJSONObject("manifest") ?: return manifestlessState(entries)
        verify(manifest, entries)
        return ManifestState(
            seq = manifest.getLong("manifest_seq").toULong(),
            keyEpoch = manifest.getLong("key_epoch").toULong(),
            latestRevision = manifest.getLong("latest_revision").toULong(),
            entries = entries,
        )
    }

    private suspend fun manifestlessState(entries: List<ManifestEntryIn>): ManifestState {
        if (session.state.manifestSeq > 0uL) {
            throw ManifestException(
                "The server has no manifest for this vault, but this device has already seen " +
                    "sequence ${session.state.manifestSeq}. Refusing to continue."
            )
        }
        return ManifestState(
            seq = 0uL,
            keyEpoch = currentKeyEpoch(),
            latestRevision = entries.maxOfOrNull { it.revision } ?: 0uL,
            entries = entries,
        )
    }

    /**
     * Brings the cached collection key up to `keyEpoch`, or refuses the write.
     *
     * The epoch a write signs comes from the server's manifest while the ciphertext
     * is sealed with whatever key this session holds, so without this a device that
     * missed a rotation seals under the old key and signs for the new epoch.
     */
    private suspend fun alignKeyEpoch(keyEpoch: ULong) {
        if (session.keyEpoch == keyEpoch) return
        val refreshed = refreshCollectionKey()
        if (refreshed != keyEpoch) {
            throw ManifestException(
                "The vault key has moved to epoch $keyEpoch and this device has epoch " +
                    "$refreshed. Nothing was saved. Sign in again and retry."
            )
        }
    }

    /** Re-reads this device's wrap of the collection key, returning its epoch. */
    private suspend fun refreshCollectionKey(): ULong {
        val response = api.collectionKeys(server, collectionId, token)
        val wraps = response.optJSONArray("key_wraps") ?: JSONArray()
        val mine = (0 until wraps.length())
            .map { wraps.getJSONObject(it) }
            .firstOrNull {
                it.optString("recipient_kind") == "device" &&
                    it.optString("recipient_id") == session.state.deviceId
            }
            ?: throw ManifestException(
                "This device no longer has access to the vault. It may have been revoked; sign in again."
            )
        // unwrapCk resolves the device wrap first and never touches the password or
        // salt, so empty values are correct here rather than a placeholder.
        session.collectionKey = unwrapCk(
            password = "",
            kdfSaltB64 = "",
            hpkeSkB64 = session.state.hpkeSk,
            deviceId = session.state.deviceId,
            wrapsJson = JSONArray().put(mine).toString(),
        )
        session.keyEpoch = response.optLong("key_epoch", 1L).toULong()
        return session.keyEpoch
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
     *
     * A device that has already read the collection fetches only the change log
     * past its last revision and merges it onto what it holds, rather than pulling
     * every ciphertext again. The merge is never trusted on its own: its result is
     * verified against the fresh manifest, so a wrong merge fails `verify` rather
     * than returning the wrong objects. The feed is walked afresh when there is
     * nothing cached, when the server retired the log past the watermark (it
     * answers `resync`), or when the key epoch moved.
     */
    suspend fun listSealed(): List<SealedRow> {
        val cache = sealedCache
        val watermark = cache?.maxOfOrNull { it.revision }?.toLong() ?: 0L
        if (cache != null && watermark > 0L && sealedEpoch != null) {
            val delta = walkFeed(after = watermark)
            if (!delta.resync && delta.keyEpoch == sealedEpoch) {
                // Past revisions already in hand, plus the log tail; `finalize`
                // collapses them to the latest of each and verifies the result.
                return finalize(cache + delta.rows, delta.manifest, delta.keyEpoch)
            }
        }
        // `after = 0` reads the live-object table, which is the whole collection
        // rather than the log, so it needs nothing retained and never resyncs.
        val full = walkFeed(after = 0L)
        return finalize(full.rows, full.manifest, full.keyEpoch)
    }

    /** A page walk's accumulated change rows and the state they were read under. */
    private data class FeedWalk(
        val rows: List<SealedRow>,
        val manifest: JSONObject?,
        val keyEpoch: ULong,
        val resync: Boolean,
    )

    /**
     * Walks the change feed from `after` to its end, as one consistent read.
     *
     * Pages come from separate transactions, so a write landing between two of
     * them leaves the accumulated set and the final manifest describing different
     * states, and the digest would then disagree. Every page carries the current
     * manifest, so a walk that sees the sequence move restarts from `after`,
     * bounded so a vault being written to continuously fails plainly rather than
     * looping. A `resync` is surfaced rather than handled here, because the caller
     * answers it by walking the whole collection from `after = 0`.
     */
    private suspend fun walkFeed(after: Long): FeedWalk {
        var moved = 0
        while (true) {
            var cursor = after
            val rows = mutableListOf<SealedRow>()
            var manifest: JSONObject? = null
            var keyEpoch = 1uL
            var expectedSeq: Long? = null
            var seenFirstPage = false
            var restart = false
            while (true) {
                val page = api.listChanges(server, collectionId, token, after = cursor)
                keyEpoch = page.optLong("key_epoch", 1L).toULong()
                if (page.optBoolean("resync", false)) {
                    return FeedWalk(emptyList(), page.optJSONObject("manifest"), keyEpoch, resync = true)
                }
                manifest = page.optJSONObject("manifest")
                val pageSeq = manifest?.getLong("manifest_seq")
                if (!seenFirstPage) {
                    expectedSeq = pageSeq
                    seenFirstPage = true
                } else if (pageSeq != expectedSeq) {
                    if (moved >= MAX_SYNC_RESTARTS) {
                        // Not a ManifestException: a write between two pages is a race,
                        // and reporting it as tampering is both wrong and unactionable.
                        throw IllegalStateException(
                            "The vault kept changing while it was being read. Another device may be " +
                                "writing to it; try again."
                        )
                    }
                    moved += 1
                    restart = true
                    break
                }
                val objects = page.optJSONArray("objects") ?: JSONArray()
                var highest = cursor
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
                if (!page.optBoolean("has_more", false) || highest <= cursor) break
                cursor = highest
            }
            if (restart) continue
            return FeedWalk(rows, manifest, keyEpoch, resync = false)
        }
    }

    /**
     * Collapses the walked rows to the latest of each object, verifies the set
     * against the manifest, and records it as the cache for the next read.
     *
     * The content digest of a row whose ciphertext is unchanged is reused rather
     * than recomputed. The cache is replaced only once `verify` has passed, so a
     * failed read leaves the previous good state to be retried against.
     */
    private suspend fun finalize(
        rawRows: List<SealedRow>,
        manifest: JSONObject?,
        keyEpoch: ULong,
    ): List<SealedRow> {
        // A later revision of the same object supersedes an earlier one.
        val latest = linkedMapOf<String, SealedRow>()
        for (row in rawRows.sortedBy { it.revision }) {
            latest[row.id] = row
        }
        val current = latest.values.toList()

        val nextDigests = HashMap<String, String>(current.size)
        fun digestOf(row: SealedRow): String {
            val key = cacheKey(row.id, row.ciphertext)
            val digest = digestCache[key] ?: objectContentDigest(row.nonce, row.ciphertext)
            nextDigests[key] = digest
            return digest
        }

        if (manifest != null) {
            verify(manifest, current.map {
                ManifestEntryIn(
                    id = it.id,
                    revision = it.revision,
                    tombstone = it.tombstone,
                    contentDigest = digestOf(it),
                )
            })
        } else {
            current.forEach { digestOf(it) }
        }
        digestCache = nextDigests
        sealedCache = current
        sealedEpoch = keyEpoch
        return current
    }

    /**
     * Every live object in the vault, opened.
     *
     * The one read path for all three screens and for a full account export, so
     * each of them sees the same objects: a screen that walked the collection
     * itself would also have to decide what to do about the ones it does not
     * parse, and an export of an account has to carry an object a newer client
     * wrote rather than quietly leaving it out of the backup.
     *
     * Offline this answers from the snapshot the last successful read left
     * behind, which is why the screens do not have to know which it was.
     */
    suspend fun readAll(): VaultExport {
        if (session.offline) {
            val cached = session.snapshotSource?.invoke()
                ?: throw OfflineUnavailableException(
                    "This device has no offline copy of the vault yet. Connect to the server once " +
                        "before using it offline."
                )
            return VaultExport(cached, 0)
        }
        val rows = listSealed()
        val live = rows.filter { !it.tombstone }
        val keys = live.map { cacheKey(it.id, it.ciphertext) }

        // Reuse the cached payload for every row whose ciphertext is unchanged;
        // the rest are opened. Resolved without a coroutine per row, so a refresh
        // that changed nothing does only lookups.
        val opened = arrayOfNulls<OpenedObject>(live.size)
        val misses = mutableListOf<Int>()
        for (index in live.indices) {
            val hit = openedCache[keys[index]]
            if (hit != null) opened[index] = hit else misses.add(index)
        }
        // openObject is stateless and CPU-bound, so the cache-miss rows open in
        // parallel on Dispatchers.Default, which runs at most one per core: a cold
        // load of a large vault then scales with the cores rather than serially.
        // Each coroutine writes its own index, so the array needs no guarding.
        if (misses.isNotEmpty()) coroutineScope {
            misses.map { index ->
                val row = live[index]
                async(Dispatchers.Default) {
                    opened[index] = try {
                        openObject(
                            ckB64 = session.collectionKey,
                            objectId = row.id,
                            collectionId = collectionId,
                            nonceB64 = row.nonce,
                            ciphertextB64 = row.ciphertext,
                            paddedSize = row.paddedSize,
                        )
                    } catch (_: Throwable) {
                        // The manifest already verified, so this row is one a
                        // device signed for and the server served faithfully: the
                        // failure is local, and dropping it silently is what would
                        // make an unreadable vault look like an emptied one.
                        null
                    }
                }
            }.awaitAll()
        }

        // Assembled in the rows' own order, so the result does not depend on which
        // coroutine finished first. A still-null entry is a row that could not be
        // opened.
        val objects = mutableListOf<VaultObject>()
        val nextCache = HashMap<String, OpenedObject>(live.size)
        var unreadable = 0
        for (index in live.indices) {
            val result = opened[index]
            if (result == null) {
                unreadable += 1
                continue
            }
            nextCache[keys[index]] = result
            if (result.tombstone) continue
            val row = live[index]
            objects.add(
                VaultObject(
                    id = row.id,
                    contentType = result.contentType,
                    payload = result.payload,
                    ciphertext = row.ciphertext,
                    paddedSize = row.paddedSize.toLong(),
                )
            )
        }
        // Only the ciphertexts just served are kept, so a superseded revision's
        // entry falls out rather than accumulating. Rows that could not be opened
        // are absent, so they are retried on the next read rather than cached.
        openedCache = nextCache
        // A read missing rows this device could not open is the worse copy: the
        // previous snapshot still holds them, so it is left alone.
        if (unreadable == 0) session.snapshotSink?.invoke(objects)
        return VaultExport(objects, unreadable)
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
        if (session.offline) {
            // Said here rather than letting the request fail: a write has to be
            // signed into a manifest the server hands back, so there is nothing
            // to queue and nothing to retry later.
            throw OfflineUnavailableException(
                "This device is offline, so the vault is open for reading only. Changes need a " +
                    "connection to the server."
            )
        }
        if (session.recoveryPending) {
            // The server refuses writes until the recovery's rotation happens and
            // would answer this with a conflict. Saying so here names what the user
            // has to do instead of reporting a failed save.
            throw IllegalStateException(
                "This vault has an unfinished recovery: its key must be replaced before anything " +
                    "can be saved, which issues a new recovery phrase."
            )
        }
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
        // Before sealing, never after: this is the epoch the manifest below commits
        // to, so it is the one the ciphertext has to be made under.
        alignKeyEpoch(state.keyEpoch)
        // Sealed with its type inside, so a reader parses by the authenticated
        // type rather than by the label the server serves back.
        val encrypted = sealObject(
            ckB64 = session.collectionKey,
            objectId = objectId,
            collectionId = collectionId,
            contentType = contentType,
            payload = plaintext,
        )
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
            put("content_type", sealedContentType())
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
        // The key this rotation re-encrypts from has to be the one the collection is
        // actually on, or every object is decrypted with the wrong key.
        alignKeyEpoch(state.keyEpoch)
        val sealed = listSealed()
        val live = sealed.filter { !it.tombstone }
        val currentRoster = syncRoster(api, session)
        val enrolled = rosterDevices(currentRoster)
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
            // Re-encrypted inside Rust, so the plaintext never becomes a Kotlin
            // string: decoding it as text would rewrite any payload that is not
            // valid UTF-8, and a rotation touches the whole vault at once.
            val resealed = resealObject(
                oldCkB64 = session.collectionKey,
                newCkB64 = newCk,
                objectId = row.id,
                collectionId = collectionId,
                nonceB64 = row.nonce,
                ciphertextB64 = row.ciphertext,
                paddedSize = row.paddedSize,
            )
            rotated.add(
                RotationObject(
                    id = row.id,
                    revision = firstRevision + index.toULong(),
                    nonce = resealed.nonce,
                    ciphertext = resealed.ciphertext,
                    paddedSize = resealed.paddedSize,
                    contentType = sealedContentType(),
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
        val recovery = RotationRecovery(
            kdfSalt = passwordWrap.kdfSalt,
            phraseMldsaPk = newPhrase.phraseMldsaPk,
            phraseEd25519Pk = newPhrase.phraseEd25519Pk,
            phraseLookupId = newPhrase.phraseLookupId,
            phraseScheme = newPhrase.phraseScheme,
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
            recovery = recovery,
        )
        // The roster the account is left on: the devices that keep access and the
        // new phrase's keys, at the new epoch, signed by this device and MAC'd under
        // the new key. Without it the server has no signed account of who the
        // rotation wrapped for.
        val newRoster = rosterSealDevice(
            collectionId = collectionId,
            rosterSeq = rosterSeq(currentRoster) + 1uL,
            keyEpoch = keyEpoch,
            devicesJson = devicesJson(remaining),
            phraseMldsaPkB64 = newPhrase.phraseMldsaPk,
            phraseEd25519PkB64 = newPhrase.phraseEd25519Pk,
            signerDeviceId = session.state.deviceId,
            mldsaSeedB64 = session.state.mldsaSeed,
            ed25519SkB64 = session.state.ed25519Sk,
            ckB64 = newCk,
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
            put("roster", JSONObject(newRoster))
        }

        val response = api.rotate(server, collectionId, token, body)
        // The collection is on the new key from here, and the roster this rotation
        // carried is the one to pin. In that order: the pin is computed from the MAC
        // under the new key.
        session.collectionKey = newCk
        session.keyEpoch = response.optLong("key_epoch", keyEpoch.toLong()).toULong()
        pinManifest(session, state.seq + 1uL)
        pinSealedRoster(session, newRoster)
        // A rotation is exactly what an unfinished recovery owes, whatever prompted
        // it: a new key, a new phrase, and everything re-encrypted under it.
        session.recoveryPending = false
        return RotationResult(
            phrase = newPhrase.phrase,
            collectionKey = newCk,
            kdfSalt = passwordWrap.kdfSalt,
            keyEpoch = response.optLong("key_epoch", keyEpoch.toLong()).toULong(),
        )
    }
}
