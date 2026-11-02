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
import uniffi.sealbook_android.RotationObject
import uniffi.sealbook_android.RotationWrap
import uniffi.sealbook_android.newCollectionKey
import uniffi.sealbook_android.objectContentDigest
import uniffi.sealbook_android.RotationRecovery
import uniffi.sealbook_android.rosterSealDevice
import uniffi.sealbook_android.rotationSign
import uniffi.sealbook_android.sealObject
import uniffi.sealbook_android.sealedContentType
import uniffi.sealbook_android.unwrapCk
import uniffi.sealbook_core.BucketedManifest
import uniffi.sealbook_core.BucketsOutcome
import uniffi.sealbook_core.CoreDevice
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CoreExportObject
import uniffi.sealbook_core.CoreManifestEntry
import uniffi.sealbook_core.CoreSealedRow
import uniffi.sealbook_core.ManifestContext
import uniffi.sealbook_core.ManifestOutcome
import uniffi.sealbook_core.ManifestPlan
import uniffi.sealbook_core.ManifestSigner
import uniffi.sealbook_core.RotationRefusal
import uniffi.sealbook_core.RotationState
import uniffi.sealbook_core.RowOutcome
import uniffi.sealbook_core.RowRef
import uniffi.sealbook_core.WalkStep
import uniffi.sealbook_core.changesPageRead
import uniffi.sealbook_core.changesRequest
import uniffi.sealbook_core.collectionBusyMessage
import uniffi.sealbook_core.latestRevisions
import uniffi.sealbook_core.manifestAbsenceOk
import uniffi.sealbook_core.manifestAccept
import uniffi.sealbook_core.manifestApply
import uniffi.sealbook_core.manifestBucketsAccept
import uniffi.sealbook_core.manifestBucketsFromWhole
import uniffi.sealbook_core.manifestBucketsRequest
import uniffi.sealbook_core.manifestEntryFor
import uniffi.sealbook_core.manifestRequest
import uniffi.sealbook_core.manifestSign
import uniffi.sealbook_core.manifestSigner
import uniffi.sealbook_core.manifestSignRoot
import uniffi.sealbook_core.manifestVerify
import uniffi.sealbook_core.openRow
import uniffi.sealbook_core.recoveryPendingMessage
import uniffi.sealbook_core.resealRow
import uniffi.sealbook_core.rotationEntries
import uniffi.sealbook_core.rotationMessage
import uniffi.sealbook_core.rotationPlan
import uniffi.sealbook_core.rotationRecipients
import uniffi.sealbook_core.writeBatches
import uniffi.sealbook_core.rotationWraps
import uniffi.sealbook_core.walkPage
import uniffi.sealbook_core.walkStart

/** Raised when the server serves something no device signed for. */
class ManifestException(message: String) : Exception(message)

/**
 * Raised where there is no offline copy of the vault to fall back on, or where
 * something is asked of one that only the server can answer.
 */
class OfflineUnavailableException(message: String) : Exception(message)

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
     * `openRow` is a pure function of its inputs, so a row whose ciphertext is
     * unchanged since the last read need not be decrypted again: a single write
     * triggers a full re-read, and without this every object is re-opened to show
     * the one that changed. A rotation re-encrypts every object, so its new
     * ciphertext misses and is opened afresh; the key never has to be tracked.
     * Rebuilt each read from the rows actually served, so it holds only live
     * ciphertexts and does not grow across refreshes. Reads are serialized by the
     * repository, so a plain field needs no further guarding.
     */
    private var openedCache: Map<String, RowOutcome> = emptyMap()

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
        val plan: ManifestPlan,
        val entries: List<CoreManifestEntry>,
    ) {
        val seq get() = plan.manifestSeq
        val keyEpoch get() = plan.keyEpoch
        val latestRevision get() = plan.latestRevision
    }

    private fun manifestContext() = ManifestContext(
        collectionId = collectionId,
        deviceId = session.state.deviceId,
        manifestSeq = session.state.manifestSeq,
    )

    /**
     * The account's devices, from the signed roster.
     *
     * Never from a list the server composes: a device the server could add to such
     * a list would be wrapped the collection key at the next rotation and its
     * manifests believed, which is the substitution the roster exists to catch.
     * The cached roster is reused only while it is the one the caller needs, which
     * means the right epoch and a roster that already lists the signer.
     */
    private suspend fun devices(keyEpoch: ULong? = null, signer: String? = null): List<DevicePublic> =
        rosterDevices(roster(keyEpoch, signer))

    private suspend fun roster(keyEpoch: ULong? = null, signer: String? = null): String {
        val cached = session.roster
        if (cached != null && rosterAnswers(cached, keyEpoch, signer)) {
            return cached
        }
        return syncRoster(api, session)
    }

    /**
     * The roster a served manifest's signature is checked against.
     *
     * Fetched here because core names the epoch and the signer but cannot go and
     * get them, and nothing is needed at all when no manifest was served.
     */
    private suspend fun devicesFor(signer: ManifestSigner?): List<CoreDevice> {
        if (signer == null) return emptyList()
        return rosterCoreDevices(roster(keyEpoch = signer.keyEpoch, signer = signer.deviceId))
    }

    /**
     * Checks a manifest's signature and that it describes the given entries.
     *
     * The signature says an enrolled device vouched for this shape of the
     * collection; the digest says the shape is the one being served. A valid
     * signature over a different state is exactly what a rollback looks like, so
     * both are required.
     */
    private suspend fun verify(manifestJson: String, entries: List<CoreManifestEntry>) {
        val context = manifestContext()
        // Read rather than reassembled: the signature covers the bytes the
        // server sent, and the manifest is what says which roster to check them
        // against.
        val manifest = JSONObject(manifestJson)
        val signer = ManifestSigner(
            keyEpoch = manifest.getLong("key_epoch").toULong(),
            deviceId = manifest.getString("device_id"),
        )
        val plan = try {
            manifestVerify(context, manifestJson, entries, devicesFor(signer))
        } catch (error: CoreException) {
            throw coreFailure(error)
        }
        pinManifest(session, plan.manifestSeq)
    }

    /** The rule for a server that served objects with no manifest at all. */
    private fun requireManifestAbsenceOk() {
        try {
            manifestAbsenceOk(manifestContext())
        } catch (error: CoreException) {
            throw coreFailure(error)
        }
    }

    /** The whole manifest and every entry it commits to, verified. */
    private suspend fun manifestState(): ManifestState {
        val context = manifestContext()
        val body = api.collectionManifest(server, manifestRequest(context).path, token)
        val outcome = try {
            manifestAccept(context, body, devicesFor(manifestSigner(body)))
        } catch (error: CoreException) {
            throw coreFailure(error)
        }
        return when (outcome) {
            is ManifestOutcome.Signed -> {
                pinManifest(session, outcome.plan.manifestSeq)
                ManifestState(outcome.plan, outcome.entries)
            }
            // A collection nothing has written a manifest for. The epoch the next
            // write signs under is the server's current one: there is no signed
            // one to read, and core will not guess.
            is ManifestOutcome.Unmanifested -> ManifestState(
                ManifestPlan(
                    manifestSeq = 0uL,
                    keyEpoch = currentKeyEpoch(),
                    latestRevision = outcome.latestRevision,
                ),
                outcome.entries,
            )
        }
    }

    /**
     * The manifest and only the buckets these objects fall in, verified.
     *
     * A write changes one bucket per object, and the root is a hash of 256 bucket
     * digests, so this is the guarantee the whole-collection read gives over a
     * fraction of the entries. It is what stops a write in a large vault moving
     * bytes proportional to the whole of it.
     */
    private suspend fun bucketState(context: ManifestContext, ids: List<String>): BucketedManifest {
        val body = api.collectionManifest(
            server,
            manifestBucketsRequest(context, ids).path,
            token,
        )
        val outcome = try {
            manifestBucketsAccept(context, ids, body, devicesFor(manifestSigner(body)))
        } catch (error: CoreException) {
            throw coreFailure(error)
        }
        return when (outcome) {
            is BucketsOutcome.Signed -> {
                pinManifest(session, outcome.held.plan.manifestSeq)
                outcome.held
            }
            // A bucket answer carries no revision for the entries it did not
            // serve, so the revision this write takes cannot be chosen from it.
            // One extra request, on a path nothing takes once anything has
            // written a manifest.
            is BucketsOutcome.Unmanifested -> {
                val whole = manifestState()
                try {
                    manifestBucketsFromWhole(whole.plan, whole.entries)
                } catch (error: CoreException) {
                    throw coreFailure(error)
                }
            }
        }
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
        val incremental = cache != null && watermark > 0L && sealedEpoch != null
        val walk = walkFeed(after = if (incremental) watermark else 0L)
        // Core says whether the rows are the whole collection or only the tail.
        // A walk that resynced part way read the whole of it, so the cache it
        // was started from must be replaced rather than merged onto.
        val rows = if (!walk.full && walk.keyEpoch == sealedEpoch) {
            // Past revisions already in hand, plus the log tail; `finalize`
            // collapses them to the latest of each and verifies the result.
            cache!! + walk.rows
        } else if (walk.full) {
            walk.rows
        } else {
            // The key epoch moved under an incremental walk, so nothing from the
            // old epoch carries over and the whole collection is read again.
            val full = walkFeed(after = 0L)
            return finalize(full.rows, full.manifestJson, full.keyEpoch)
        }
        return finalize(rows, walk.manifestJson, walk.keyEpoch)
    }

    /** A page walk's accumulated change rows and the state they were read under. */
    private data class FeedWalk(
        val rows: List<SealedRow>,
        val manifestJson: String?,
        val keyEpoch: ULong,
        /** Whether the rows are the whole collection rather than the tail. */
        val full: Boolean,
        /**
         * Below this revision no incremental answer can still carry a delete, so
         * a tombstone under it is one a rotation may retire.
         */
        val tombstoneFloor: ULong,
    )

    /**
     * Walks the change feed from `after` to its end, as one consistent read.
     *
     * Every rule the walk follows is core's: the cursor, when a page means the
     * walk has to start over, when the server has asked for the whole
     * collection instead, and when the walk is complete. This moves the bytes
     * and keeps the rows.
     */
    private suspend fun walkFeed(after: Long): FeedWalk {
        var cursor = walkStart(after.toULong())
        var rows = mutableListOf<SealedRow>()
        while (true) {
            val body = api.listChangesAt(server, changesRequest(collectionId, cursor).path, token)
            val step = try {
                walkPage(cursor, changesPageRead(body))
            } catch (error: CoreException) {
                throw walkFailure(error)
            }
            val served = rowsOf(JSONObject(body))
            when (step) {
                is WalkStep.Next -> {
                    rows.addAll(served)
                    cursor = step.cursor
                }
                is WalkStep.Restart -> {
                    // The rows read so far and the manifest that would check them
                    // describe different states, so they go.
                    rows = mutableListOf()
                    cursor = step.cursor
                }
                is WalkStep.Done -> {
                    rows.addAll(served)
                    return FeedWalk(
                        rows = rows,
                        manifestJson = step.walk.manifestJson,
                        keyEpoch = step.walk.keyEpoch,
                        full = step.walk.full,
                        tombstoneFloor = step.walk.tombstoneFloor,
                    )
                }
            }
        }
    }

    /** The rows one page served, in the shape the rest of this client holds them. */
    private fun rowsOf(page: JSONObject): List<SealedRow> {
        val objects = page.optJSONArray("objects") ?: JSONArray()
        return (0 until objects.length()).map { index ->
            val obj = objects.getJSONObject(index)
            SealedRow(
                id = obj.getString("id"),
                revision = obj.optLong("revision", 0L).toULong(),
                tombstone = obj.optBoolean("tombstone", false),
                nonce = obj.optString("nonce", ""),
                ciphertext = obj.optString("ciphertext", ""),
                paddedSize = obj.optLong("padded_size", 0L).toULong(),
                contentType = obj.optString("content_type", ""),
            )
        }
    }

    /**
     * What core refused a walk for, as the exception the app catches.
     *
     * Deliberately not a [ManifestException] for a busy collection: a write
     * between two pages is a race, and reporting it as tampering is both wrong
     * and unactionable.
     */
    /**
     * A rotation core would not plan, in this client's own words.
     *
     * The conditions and the sentence are core's, so all four clients refuse the same
     * rotations in the same words.
     */
    private fun rotationFailure(error: CoreException): Exception = when (error) {
        is CoreException.Rotation -> when (val refusal = error.refusal) {
            is RotationRefusal.RevokingSelf, is RotationRefusal.NotInRoster ->
                IllegalArgumentException(rotationMessage(refusal))
            is RotationRefusal.LastDevice, is RotationRefusal.NotEnrolled,
            is RotationRefusal.Unreadable ->
                IllegalStateException(rotationMessage(refusal))
        }
        else -> coreFailure(error)
    }

    private fun walkFailure(error: CoreException): Exception = when (error) {
        is CoreException.CollectionBusy -> IllegalStateException(collectionBusyMessage())
        else -> coreFailure(error)
    }

    /**
     * The whole collection, verified, with the floor that says which of its
     * tombstones a rotation may retire.
     *
     * A full read rather than `listSealed`: a rotation rewrites every row, so it
     * reads the collection as the server serves it rather than merging a tail
     * onto a cache.
     */
    private suspend fun readForRotation(): Pair<List<SealedRow>, ULong> {
        val walk = walkFeed(after = 0L)
        return finalize(walk.rows, walk.manifestJson, walk.keyEpoch) to walk.tombstoneFloor
    }

    /**
     * Collapses the walked rows to the latest of each object, verifies the set
     * against the manifest it was served with, and records it as the cache for
     * the next read.
     *
     * The content digest of a row whose ciphertext is unchanged is reused rather
     * than recomputed. The cache is replaced only once `verify` has passed, so a
     * failed read leaves the previous good state to be retried against.
     */
    private suspend fun finalize(
        rawRows: List<SealedRow>,
        manifestJson: String?,
        keyEpoch: ULong,
    ): List<SealedRow> {
        val keep = latestRevisions(
            rawRows.map { RowRef(id = it.id, revision = it.revision) }
        )
        val current = keep.map { rawRows[it.toInt()] }

        val nextDigests = HashMap<String, String>(current.size)
        fun digestOf(row: SealedRow): String {
            val key = cacheKey(row.id, row.ciphertext)
            val digest = digestCache[key] ?: objectContentDigest(row.nonce, row.ciphertext)
            nextDigests[key] = digest
            return digest
        }

        if (manifestJson != null) {
            verify(manifestJson, current.map {
                CoreManifestEntry(
                    id = it.id,
                    revision = it.revision,
                    tombstone = it.tombstone,
                    contentDigest = digestOf(it),
                )
            })
        } else {
            requireManifestAbsenceOk()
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
        val opened = arrayOfNulls<RowOutcome>(live.size)
        val misses = mutableListOf<Int>()
        for (index in live.indices) {
            val hit = openedCache[keys[index]]
            if (hit != null) opened[index] = hit else misses.add(index)
        }
        // openRow is stateless and CPU-bound, so the cache-miss rows open in
        // parallel on Dispatchers.Default, which runs at most one per core: a cold
        // load of a large vault then scales with the cores rather than serially.
        // Each coroutine writes its own index, so the array needs no guarding.
        if (misses.isNotEmpty()) coroutineScope {
            misses.map { index ->
                val row = live[index]
                async(Dispatchers.Default) {
                    opened[index] = openRow(
                        ckB64 = session.collectionKey,
                        collectionId = collectionId,
                        row = CoreSealedRow(
                            id = row.id,
                            revision = row.revision,
                            tombstone = row.tombstone,
                            nonce = row.nonce,
                            ciphertext = row.ciphertext,
                            paddedSize = row.paddedSize,
                        ),
                    )
                }
            }.awaitAll()
        }

        // Assembled in the rows' own order, so the result does not depend on which
        // coroutine finished first.
        val objects = mutableListOf<VaultObject>()
        val nextCache = HashMap<String, RowOutcome>(live.size)
        var unreadable = 0
        for (index in live.indices) {
            val result = opened[index] ?: continue
            nextCache[keys[index]] = result
            when (result) {
                // The manifest already verified, so this row is one a device
                // signed for and the server served faithfully: the failure is
                // local, and dropping it silently is what would make an
                // unreadable vault look like an emptied one.
                is RowOutcome.Unreadable -> unreadable += 1
                is RowOutcome.Deleted -> {}
                is RowOutcome.Object -> {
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
            }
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
        requireWritable()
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

    /** Ids of the objects live in the collection, from the verified manifest alone. */
    suspend fun liveIds(): Set<String> =
        manifestState().entries.filter { !it.tombstone }.map { it.id }.toSet()

    /**
     * Writes objects of any content type under the ids they carry, in the batches
     * core sizes, each one request and one manifest signature.
     *
     * A batch that fails leaves the batches before it written. Rerunning is
     * harmless because the ids are fixed.
     */
    suspend fun putAll(
        objects: List<CoreExportObject>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ) {
        requireWritable()
        val counts = writeBatches(objects.map { it.payload.toByteArray().size.toULong() })
        var start = 0
        for (count in counts) {
            val batch = objects.subList(start, start + count.toInt())
            try {
                attemptPutBatch(batch)
            } catch (error: ApiError) {
                if (error.isConflict) attemptPutBatch(batch) else throw error
            }
            start += batch.size
            onProgress(start, objects.size)
        }
    }

    private fun requireWritable() {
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
            throw IllegalStateException(recoveryPendingMessage())
        }
    }

    private suspend fun attemptPutBatch(batch: List<CoreExportObject>) {
        val context = manifestContext()
        val held = bucketState(context, batch.map { it.id })
        alignKeyEpoch(held.plan.keyEpoch)
        val sealed = batch.map {
            sealObject(
                ckB64 = session.collectionKey,
                objectId = it.id,
                collectionId = collectionId,
                contentType = it.contentType,
                payload = it.payload,
            )
        }
        val writtenSeq = held.plan.manifestSeq + 1uL
        val latest = held.plan.latestRevision + batch.size.toULong()
        val objects = JSONArray()
        val manifest = try {
            val entries = batch.indices.map { index ->
                val revision = held.plan.latestRevision + index.toULong() + 1uL
                objects.put(
                    JSONObject().apply {
                        put("id", batch[index].id)
                        put("revision", revision.toLong())
                        put("nonce", sealed[index].nonce)
                        put("ciphertext", sealed[index].ciphertext)
                        put("padded_size", sealed[index].paddedSize.toLong())
                        put("content_type", sealedContentType())
                        put("tombstone", false)
                    }
                )
                manifestEntryFor(
                    id = batch[index].id,
                    revision = revision,
                    tombstone = false,
                    nonceB64 = sealed[index].nonce,
                    ciphertextB64 = sealed[index].ciphertext,
                )
            }
            manifestSignRoot(
                mldsaSeedB64 = session.state.mldsaSeed,
                ed25519SkB64 = session.state.ed25519Sk,
                context = context,
                plan = ManifestPlan(
                    manifestSeq = writtenSeq,
                    keyEpoch = held.plan.keyEpoch,
                    latestRevision = latest,
                ),
                applied = manifestApply(held, entries),
            )
        } catch (error: CoreException) {
            throw coreFailure(error)
        }
        val body = JSONObject().apply {
            put("objects", objects)
            put("manifest", JSONObject(manifest.manifestJson))
        }
        api.putObjects(server, collectionId, token, body)
        pinManifest(session, writtenSeq)
    }

    private suspend fun attemptPut(
        objectId: String,
        contentType: String,
        plaintext: String,
        tombstone: Boolean,
    ): Long {
        val context = manifestContext()
        // Only the bucket this object falls in is read, so a write in a large
        // vault costs the same as a write in a small one.
        val held = bucketState(context, listOf(objectId))
        val revision = held.plan.latestRevision + 1uL
        // Before sealing, never after: this is the epoch the manifest below commits
        // to, so it is the one the ciphertext has to be made under.
        alignKeyEpoch(held.plan.keyEpoch)
        // Sealed with its type inside, so a reader parses by the authenticated
        // type rather than by the label the server serves back.
        val encrypted = sealObject(
            ckB64 = session.collectionKey,
            objectId = objectId,
            collectionId = collectionId,
            contentType = contentType,
            payload = plaintext,
        )
        val writtenSeq = held.plan.manifestSeq + 1uL
        val manifest = try {
            val entry = manifestEntryFor(
                id = objectId,
                revision = revision,
                tombstone = tombstone,
                nonceB64 = encrypted.nonce,
                ciphertextB64 = encrypted.ciphertext,
            )
            manifestSignRoot(
                mldsaSeedB64 = session.state.mldsaSeed,
                ed25519SkB64 = session.state.ed25519Sk,
                context = context,
                plan = ManifestPlan(
                    manifestSeq = writtenSeq,
                    keyEpoch = held.plan.keyEpoch,
                    latestRevision = revision,
                ),
                applied = manifestApply(held, listOf(entry)),
            )
        } catch (error: CoreException) {
            throw coreFailure(error)
        }

        val body = JSONObject().apply {
            put("id", objectId)
            put("revision", revision.toLong())
            put("nonce", encrypted.nonce)
            put("ciphertext", encrypted.ciphertext)
            put("padded_size", encrypted.paddedSize.toLong())
            put("content_type", sealedContentType())
            put("tombstone", tombstone)
            put("manifest", JSONObject(manifest.manifestJson))
        }
        val response = api.putObject(server, collectionId, token, body)
        // The server stored the manifest this device signed, so that sequence is
        // now the floor: anything older served back is a rollback.
        pinManifest(session, writtenSeq)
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
        val state = manifestState()
        // The key this rotation re-encrypts from has to be the one the collection is
        // actually on, or every object is decrypted with the wrong key.
        alignKeyEpoch(state.keyEpoch)
        // Core decides which devices keep a wrap of the new key, from the verified
        // roster rather than the server's device list. Asked before the collection
        // is read, so a rotation that cannot start does not read the whole vault
        // first.
        val currentRoster = syncRoster(api, session)
        val recipients = try {
            rotationRecipients(
                selfDeviceId = session.state.deviceId,
                revokeDeviceId = revokeDeviceId,
                devices = rosterCoreDevices(currentRoster),
            )
        } catch (error: CoreException) {
            throw rotationFailure(error)
        }
        val remaining = recipients.map { device ->
            DevicePublic(
                deviceId = device.deviceId,
                mldsaPk = device.mldsaPk,
                ed25519Pk = device.ed25519Pk,
                xwingHpkePk = device.xwingHpkePk,
            )
        }

        // The plan is what says which rows are re-sealed and at which revision,
        // which tombstones the manifest carries, and which rows this rotation
        // retires. Every client takes the same answer from it.
        val (rows, tombstoneFloor) = readForRotation()
        val plan = try {
            rotationPlan(
                ckB64 = session.collectionKey,
                collectionId = collectionId,
                state = RotationState(
                    manifestSeq = state.seq,
                    keyEpoch = state.keyEpoch,
                    latestRevision = state.latestRevision,
                    tombstoneFloor = tombstoneFloor,
                ),
                rows = rows.map { row ->
                    CoreSealedRow(
                        id = row.id,
                        revision = row.revision,
                        tombstone = row.tombstone,
                        nonce = row.nonce,
                        ciphertext = row.ciphertext,
                        paddedSize = row.paddedSize,
                    )
                },
            )
        } catch (error: CoreException) {
            throw rotationFailure(error)
        }

        val newCk = newCollectionKey()
        val rotation = rotationWraps(newCk, recipients, session.state.username, password)
        val wraps = rotation.keyWraps.map { wrap ->
            RotationWrap(
                recipientKind = wrap.recipientKind,
                recipientId = wrap.recipientId,
                hpkeEnc = wrap.hpkeEnc,
                wrappedCk = wrap.wrappedCk,
                ciphersuite = wrap.ciphersuite,
            )
        }

        val resealed = mutableListOf<CoreSealedRow>()
        val rotated = mutableListOf<RotationObject>()
        plan.reseal.forEachIndexed { index, row ->
            // Re-encrypted inside Rust, so the plaintext never becomes a Kotlin
            // string: decoding it as text would rewrite any payload that is not
            // valid UTF-8, and a rotation touches the whole vault at once.
            val sealed = try {
                resealRow(
                    oldCkB64 = session.collectionKey,
                    newCkB64 = newCk,
                    collectionId = collectionId,
                    row = row,
                )
            } catch (error: CoreException) {
                throw rotationFailure(error)
            }
            resealed.add(sealed)
            rotated.add(
                RotationObject(
                    id = sealed.id,
                    revision = sealed.revision,
                    nonce = sealed.nonce,
                    ciphertext = sealed.ciphertext,
                    paddedSize = sealed.paddedSize,
                    contentType = sealedContentType(),
                    tombstone = sealed.tombstone,
                )
            )
            onProgress(index + 1, plan.reseal.size)
        }

        val keyEpoch = plan.manifest.keyEpoch
        val manifest = manifestSign(
            mldsaSeedB64 = session.state.mldsaSeed,
            ed25519SkB64 = session.state.ed25519Sk,
            context = manifestContext(),
            plan = plan.manifest,
            entries = rotationEntries(plan, resealed),
        )
        val recovery = RotationRecovery(
            kdfSalt = rotation.kdfSalt,
            phraseMldsaPk = rotation.phraseMldsaPk,
            phraseEd25519Pk = rotation.phraseEd25519Pk,
            phraseLookupId = rotation.phraseLookupId,
            phraseScheme = rotation.phraseScheme,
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
            phraseMldsaPkB64 = rotation.phraseMldsaPk,
            phraseEd25519PkB64 = rotation.phraseEd25519Pk,
            signerDeviceId = session.state.deviceId,
            mldsaSeedB64 = session.state.mldsaSeed,
            ed25519SkB64 = session.state.ed25519Sk,
            ckB64 = newCk,
        )

        val body = JSONObject().apply {
            put("key_epoch", keyEpoch.toLong())
            if (revokeDeviceId != null) put("revoke_device_id", revokeDeviceId) else put("revoke_device_id", JSONObject.NULL)
            put("kdf_salt", rotation.kdfSalt)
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
                put("mldsa_pk", rotation.phraseMldsaPk)
                put("ed25519_pk", rotation.phraseEd25519Pk)
                put("lookup_id", rotation.phraseLookupId)
                put("scheme", rotation.phraseScheme)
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
            put("manifest", JSONObject(manifest.manifestJson))
            put("rotation_signature", JSONObject().apply {
                put("mldsa", signature.mldsa)
                put("ed25519", signature.ed25519)
            })
            put("roster", JSONObject(newRoster))
            // The rows the manifest above leaves out. It is what authorises the
            // server to retire exactly these and recompute the digest from what
            // it then holds, so a list that does not match the manifest is
            // refused.
            put("drop_tombstones", JSONArray().apply { plan.retired.forEach { put(it) } })
        }

        val response = api.rotate(server, collectionId, token, body)
        // The collection is on the new key from here, and the roster this rotation
        // carried is the one to pin. In that order: the pin is computed from the MAC
        // under the new key.
        session.collectionKey = newCk
        session.keyEpoch = response.optLong("key_epoch", keyEpoch.toLong()).toULong()
        pinManifest(session, plan.manifest.manifestSeq)
        pinSealedRoster(session, newRoster)
        // A rotation is exactly what an unfinished recovery owes, whatever prompted
        // it: a new key, a new phrase, and everything re-encrypted under it.
        session.recoveryPending = false
        return RotationResult(
            phrase = rotation.phrase,
            collectionKey = newCk,
            kdfSalt = rotation.kdfSalt,
            keyEpoch = response.optLong("key_epoch", keyEpoch.toLong()).toULong(),
        )
    }
}
