package com.sealbook.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_core.BucketedManifest
import uniffi.sealbook_core.BucketsOutcome
import uniffi.sealbook_core.CoreDevice
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CoreManifestEntry
import uniffi.sealbook_core.ManifestContext
import uniffi.sealbook_core.ManifestOutcome
import uniffi.sealbook_core.ManifestPlan
import uniffi.sealbook_core.manifestAbsenceOk
import uniffi.sealbook_core.manifestAccept
import uniffi.sealbook_core.manifestApply
import uniffi.sealbook_core.manifestBucketsAccept
import uniffi.sealbook_core.manifestBucketsFromWhole
import uniffi.sealbook_core.manifestBucketsRequest
import uniffi.sealbook_core.manifestEntryFor
import uniffi.sealbook_core.manifestRequest
import uniffi.sealbook_core.manifestSignRoot
import uniffi.sealbook_core.manifestSigner
import uniffi.sealbook_core.manifestVerify

/**
 * The shared manifest fixture, through the same core the CLI and the web client
 * run.
 *
 * Held to the same bytes as `sealbook-core/tests/manifest.rs` and
 * `sealbook-web/src/lib/manifestParity.test.ts`, so a verdict that differs here
 * differs from the other two clients rather than from a copy of their output.
 */
class ManifestChainTest {

    private val fixture = JSONObject(SharedFixtures.read("manifests/one-write.json"))
    private val collectionId: String = fixture.getString("collection_id")
    private val deviceId: String = fixture.getString("device_id")
    private val keyEpoch: ULong = fixture.getLong("key_epoch").toULong()
    private val wholeBody: String = fixture.getJSONObject("manifest_response").toString()
    private val bucketsBody: String = fixture.getJSONObject("buckets_response").toString()
    private val nextRoot: String = fixture.getString("next_root")
    private val nextObjectCount: ULong = fixture.getLong("next_object_count").toULong()

    private val devices: List<CoreDevice> = fixture.getJSONArray("devices").let { array ->
        (0 until array.length()).map { index ->
            val device = array.getJSONObject(index)
            CoreDevice(
                deviceId = device.getString("device_id"),
                mldsaPk = device.getString("mldsa_pk"),
                ed25519Pk = device.getString("ed25519_pk"),
                xwingHpkePk = device.getString("xwing_hpke_pk"),
            )
        }
    }

    private fun entriesOf(array: JSONArray): List<CoreManifestEntry> =
        (0 until array.length()).map { index ->
            val entry = array.getJSONObject(index)
            CoreManifestEntry(
                id = entry.getString("id"),
                revision = entry.getLong("revision").toULong(),
                tombstone = entry.getBoolean("tombstone"),
                contentDigest = entry.getString("content_digest"),
            )
        }

    private val write = entriesOf(fixture.getJSONArray("write"))
    private val wanted: List<Int> = fixture.getJSONArray("wanted").let { array ->
        (0 until array.length()).map { array.getInt(it) }
    }
    private val ids = write.map { it.id }

    private fun context(seq: Long = 0): ManifestContext = ManifestContext(
        collectionId = collectionId,
        deviceId = deviceId,
        manifestSeq = seq.toULong(),
    )

    private fun held(): BucketedManifest =
        when (val outcome = manifestBucketsAccept(context(), ids, bucketsBody, devices)) {
            is BucketsOutcome.Signed -> outcome.held
            is BucketsOutcome.Unmanifested -> error("the fixture carries a signed manifest")
        }

    @Test
    fun theRequestsNameTheCollectionAndTheBucketsAWriteTouches() {
        assertEquals("/v1/collections/$collectionId/manifest", manifestRequest(context()).path)
        val query = wanted.joinToString("") { String.format("%02x", it) }
        assertTrue(manifestBucketsRequest(context(), ids).path.endsWith("buckets=$query"))
    }

    @Test
    fun theSignerIsNamedBeforeTheRosterIsFetched() {
        val signer = manifestSigner(wholeBody)
        assertEquals(deviceId, signer?.deviceId)
        assertEquals(keyEpoch, signer?.keyEpoch)
        assertNull(manifestSigner(JSONObject().apply {
            put("manifest", JSONObject.NULL)
            put("entries", JSONArray())
        }.toString()))
    }

    @Test
    fun theWholeCollectionVerifiesAgainstWhatTheManifestCommitsTo() {
        val outcome = manifestAccept(context(), wholeBody, devices)
        val signed = outcome as ManifestOutcome.Signed
        assertEquals(7uL, signed.plan.manifestSeq)
        assertEquals(5, signed.entries.size)
    }

    @Test
    fun aManifestSignedByADeviceTheRosterDoesNotListIsRefused() {
        try {
            manifestAccept(context(), wholeBody, emptyList())
            error("accepted a manifest signed by an unknown device")
        } catch (error: CoreException.Manifest) {
            // The roster is what says which devices may sign for the account.
        }
    }

    @Test
    fun aManifestOlderThanTheOneThisDeviceHasSeenIsRefused() {
        try {
            manifestAccept(context(99), wholeBody, devices)
            error("accepted a manifest older than the pin")
        } catch (error: CoreException.Manifest) {
            // The signature over it is genuine, which is why the sequence has to
            // be checked separately.
        }
    }

    @Test
    fun objectsServedWithNoManifestAreRefusedOnceThisDeviceHasSeenOne() {
        manifestAbsenceOk(context())
        try {
            manifestAbsenceOk(context(1))
            error("accepted an absent manifest after seeing one")
        } catch (error: CoreException.Manifest) {
            // Otherwise a server could hide a vault by claiming it was never
            // written.
        }
    }

    @Test
    fun theWriteFoldedInProducesTheRootTheServerWillRecompute() {
        val state = held()
        // `held` is a Vec<u8> in core, which uniffi renders as a ByteArray, so a
        // bucket above 0x7f reads back signed here.
        assertEquals(wanted.map { it.toByte() }, state.held.toList())
        val applied = manifestApply(state, write)
        assertEquals(nextObjectCount, applied.objectCount)
        assertEquals(nextRoot, applied.root)
    }

    @Test
    fun theBucketPathAndTheWholePathAgreeOnTheRoot() {
        val signed = manifestAccept(context(), wholeBody, devices) as ManifestOutcome.Signed
        val whole = manifestBucketsFromWhole(signed.plan, signed.entries)
        assertEquals(nextRoot, manifestApply(whole, write).root)
    }

    @Test
    fun anAnswerForOtherBucketsThanWereAskedForIsRefused() {
        val body = JSONObject(bucketsBody).apply {
            put("served", JSONArray().put(wanted.first()))
        }
        try {
            manifestBucketsAccept(context(), ids, body.toString(), devices)
            error("accepted an answer for buckets this write never asked for")
        } catch (error: CoreException.Manifest) {
            // A bucket whose entries the write never checked cannot be folded in.
        }
    }

    @Test
    fun anObjectWithheldFromAServedBucketIsRefused() {
        val entries = JSONObject(bucketsBody).getJSONArray("entries")
        entries.remove(0)
        val body = JSONObject(bucketsBody).apply { put("entries", entries) }
        try {
            manifestBucketsAccept(context(), ids, body.toString(), devices)
            error("accepted a bucket missing one of its entries")
        } catch (error: CoreException.Manifest) {
            // The bucket digest is what makes a withheld object visible.
        }
    }

    @Test
    fun aBucketAnswerWithNoManifestSendsTheHostToTheWholeRead() {
        val body = JSONObject(bucketsBody).apply { put("manifest", JSONObject.NULL) }
        assertEquals(
            BucketsOutcome.Unmanifested,
            manifestBucketsAccept(context(), ids, body.toString(), devices),
        )
        try {
            manifestBucketsAccept(context(7), ids, body.toString(), devices)
            error("accepted an absent manifest after seeing one")
        } catch (error: CoreException.Manifest) {
            // The rule still applies on the bucket path.
        }
    }

    @Test
    fun theNextManifestIsSignedOverTheRootTheWriteProduced() {
        val applied = manifestApply(held(), write)
        val signed = manifestSignRoot(
            mldsaSeedB64 = fixture.getString("mldsa_seed"),
            ed25519SkB64 = fixture.getString("ed25519_sk"),
            context = context(),
            plan = ManifestPlan(manifestSeq = 8uL, keyEpoch = keyEpoch, latestRevision = 13uL),
            applied = applied,
        )
        assertEquals(nextRoot, signed.digest)
        assertEquals(nextObjectCount, signed.objectCount)
        val wire = JSONObject(signed.manifestJson)
        assertEquals(8L, wire.getLong("manifest_seq"))
        assertEquals(nextRoot, wire.getString("digest"))
        assertEquals(deviceId, wire.getString("device_id"))
    }

    @Test
    fun aWalkIsCheckedAgainstTheManifestItWasServedWith() {
        val response = fixture.getJSONObject("manifest_response")
        val manifest = response.getJSONObject("manifest").toString()
        val entries = entriesOf(response.getJSONArray("entries"))
        assertEquals(7uL, manifestVerify(context(), manifest, entries, devices).manifestSeq)
        try {
            manifestVerify(context(), manifest, entries.drop(1), devices)
            error("accepted a walk missing an object the manifest commits to")
        } catch (error: CoreException.Manifest) {
            // One object dropped from the walk is the rollback this check is for.
        }
    }

    @Test
    fun anEntryCommitsToTheBytesThatWereSealed() {
        val id = write.first().id
        assertTrue(
            manifestEntryFor(id, 13uL, false, "AQID", "BAUG").contentDigest !=
                manifestEntryFor(id, 13uL, false, "CQkJ", "BAUG").contentDigest
        )
    }
}
