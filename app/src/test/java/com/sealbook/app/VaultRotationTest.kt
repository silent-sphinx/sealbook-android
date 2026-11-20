package com.sealbook.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import uniffi.sealbook_core.CoreDevice
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CoreSealedRow
import uniffi.sealbook_core.RotationPlan
import uniffi.sealbook_core.RotationRefusal
import uniffi.sealbook_core.RotationState
import uniffi.sealbook_core.RowOutcome
import uniffi.sealbook_core.UnreadableReason
import uniffi.sealbook_core.manifestEntryFor
import uniffi.sealbook_core.openRow
import uniffi.sealbook_core.resealRow
import uniffi.sealbook_core.rotationEntries
import uniffi.sealbook_core.rotationPlan
import uniffi.sealbook_core.rotationRecipients

/**
 * The shared rotation fixture, through the same core the CLI and the web client
 * run.
 *
 * Held to the same document as `sealbook-core/tests/rotation.rs` and
 * `sealbook-web/src/lib/rotationParity.test.ts`, so a rotation that differs
 * here differs from the other two clients rather than from a copy of their
 * output.
 */
class VaultRotationTest {

    private val fixture = JSONObject(SharedFixtures.read("rotation/plan.json"))
    private val collectionId: String = fixture.getString("collection_id")
    private val deviceId: String = fixture.getString("device_id")
    private val collectionKey: String = fixture.getString("collection_key")
    private val newCollectionKey: String = fixture.getString("new_collection_key")
    private val expected: JSONObject = fixture.getJSONObject("plan")

    private val state = fixture.getJSONObject("state").let { state ->
        RotationState(
            manifestSeq = state.getLong("manifest_seq").toULong(),
            keyEpoch = state.getLong("key_epoch").toULong(),
            latestRevision = state.getLong("latest_revision").toULong(),
            tombstoneFloor = state.getLong("tombstone_floor").toULong(),
        )
    }

    private fun rowOf(row: JSONObject) = CoreSealedRow(
        id = row.getString("id"),
        revision = row.getLong("revision").toULong(),
        tombstone = row.getBoolean("tombstone"),
        nonce = row.getString("nonce"),
        ciphertext = row.getString("ciphertext"),
        paddedSize = row.getLong("padded_size").toULong(),
    )

    private fun rowsOf(array: JSONArray): List<CoreSealedRow> =
        (0 until array.length()).map { rowOf(array.getJSONObject(it)) }

    private val rows = rowsOf(fixture.getJSONArray("rows"))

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

    private fun ids(array: JSONArray): List<String> =
        (0 until array.length()).map { array.getString(it) }

    /** The plan, driven as [com.sealbook.app.data.api.VaultClient] drives it. */
    private fun plan(rows: List<CoreSealedRow> = this.rows): RotationPlan =
        rotationPlan(collectionKey, collectionId, state, rows)

    private fun resealAll(plan: RotationPlan): List<CoreSealedRow> =
        plan.reseal.map { resealRow(collectionKey, newCollectionKey, collectionId, it) }

    /** The refusal core raised, as the name the fixture records it under. */
    private fun refusalName(refusal: RotationRefusal): String = when (refusal) {
        is RotationRefusal.RevokingSelf -> "RevokingSelf"
        is RotationRefusal.NotInRoster -> "NotInRoster"
        is RotationRefusal.LastDevice -> "LastDevice"
        is RotationRefusal.NotEnrolled -> "NotEnrolled"
        is RotationRefusal.Unreadable -> "Unreadable"
        is RotationRefusal.RevokedOutOfOrder -> "RevokedOutOfOrder"
    }

    private fun refusalOf(call: () -> Unit): RotationRefusal {
        try {
            call()
        } catch (error: CoreException.Rotation) {
            return error.refusal
        }
        fail("the call was expected to refuse")
        error("unreachable")
    }

    @Test
    fun `plans the rows, the tombstones and the revisions the fixture names`() {
        val plan = plan()
        val planned = expected.getJSONArray("reseal")
        assertEquals(planned.length(), plan.reseal.size)
        plan.reseal.forEachIndexed { index, row ->
            val want = planned.getJSONObject(index)
            assertEquals(want.getString("id"), row.id)
            assertEquals(want.getLong("revision").toULong(), row.revision)
        }
        val carried = expected.getJSONArray("carried")
        assertEquals(carried.length(), plan.carried.size)
        plan.carried.forEachIndexed { index, entry ->
            val want = carried.getJSONObject(index)
            assertEquals(want.getString("id"), entry.id)
            assertEquals(want.getLong("revision").toULong(), entry.revision)
            assertTrue(entry.tombstone)
        }
        assertEquals(ids(expected.getJSONArray("retired")), plan.retired)
        val manifest = expected.getJSONObject("manifest")
        assertEquals(manifest.getLong("manifest_seq").toULong(), plan.manifest.manifestSeq)
        assertEquals(manifest.getLong("key_epoch").toULong(), plan.manifest.keyEpoch)
        assertEquals(manifest.getLong("latest_revision").toULong(), plan.manifest.latestRevision)
    }

    /**
     * A sealed tombstone has a row-level flag of false, so it is a row with
     * bytes like any other and the rotation re-seals it. Classifying by the
     * envelope would leave it out of the request and short in the manifest.
     */
    @Test
    fun `re-seals a sealed tombstone and leaves a row-level one alone`() {
        val resealed = plan().reseal.map { it.id }
        for (row in rows) {
            assertEquals(!row.tombstone, resealed.contains(row.id))
        }
    }

    /** The server refuses a rotation whose revisions have a gap in them. */
    @Test
    fun `assigns consecutive revisions from the collection's next one`() {
        val plan = plan()
        val first = state.latestRevision + 1uL
        plan.reseal.forEachIndexed { offset, row ->
            assertEquals(first + offset.toULong(), row.revision)
        }
        assertEquals(first + (plan.reseal.size - 1).toULong(), plan.manifest.latestRevision)
    }

    @Test
    fun `commits to the resealed rows and the carried tombstones, and to nothing else`() {
        val plan = plan()
        val resealed = resealAll(plan)
        val entries = rotationEntries(plan, resealed)
        assertEquals(
            (plan.reseal.map { it.id } + plan.carried.map { it.id }).sorted(),
            entries.map { it.id }.sorted(),
        )
        for (retired in plan.retired) {
            assertFalse(entries.any { it.id == retired })
        }
        resealed.forEachIndexed { index, sealed ->
            assertEquals(
                manifestEntryFor(sealed.id, sealed.revision, false, sealed.nonce, sealed.ciphertext)
                    .contentDigest,
                entries[index].contentDigest,
            )
        }
    }

    @Test
    fun `re-seals every planned row onto the new key and off the old one`() {
        for (sealed in resealAll(plan())) {
            assertFalse(
                openRow(newCollectionKey, collectionId, sealed) is RowOutcome.Unreadable,
            )
            assertTrue(
                openRow(collectionKey, collectionId, sealed) is RowOutcome.Unreadable,
            )
        }
    }

    /**
     * The 2026-10-20 bug: a read counts a row it cannot open and carries on,
     * which for a rotation would leave the row sealed under the retired key and
     * drop the object from the vault for good.
     */
    @Test
    fun `refuses the whole rotation on a row this device cannot open`() {
        val unreadable = rowOf(fixture.getJSONObject("unreadable"))
        val refusal = refusalOf { plan(rows + unreadable) }
        val want = fixture.getJSONObject("refusal")
        assertEquals(want.getString("refusal"), refusalName(refusal))
        refusal as RotationRefusal.Unreadable
        assertEquals(want.getString("object"), refusal.`object`)
        assertEquals(UnreadableReason.KEY, refusal.reason)
        // The same row through the read path is counted rather than raised.
        val read = openRow(collectionKey, collectionId, unreadable)
        assertTrue(read is RowOutcome.Unreadable && read.reason == UnreadableReason.KEY)
    }

    @Test
    fun `answers each roster case the way the fixture names`() {
        val cases = fixture.getJSONArray("recipients")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val roster = ids(case.getJSONArray("roster")).map { id ->
                devices.first { it.deviceId == id }
            }
            val revoke = ids(case.getJSONArray("revoke"))
            val call = { rotationRecipients(deviceId, revoke, roster) }
            if (case.isNull("keep")) {
                assertEquals(
                    case.getJSONObject("refusal").getString("refusal"),
                    refusalName(refusalOf { call() }),
                )
            } else {
                assertEquals(ids(case.getJSONArray("keep")), call().map { it.deviceId })
            }
        }
    }
}
