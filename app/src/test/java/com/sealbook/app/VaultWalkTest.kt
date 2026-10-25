package com.sealbook.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_core.ChangesPage
import uniffi.sealbook_core.CoreDevice
import uniffi.sealbook_core.CoreManifestEntry
import uniffi.sealbook_core.CoreSealedRow
import uniffi.sealbook_core.ManifestContext
import uniffi.sealbook_core.RowOutcome
import uniffi.sealbook_core.RowRef
import uniffi.sealbook_core.UnreadableReason
import uniffi.sealbook_core.WalkOutcome
import uniffi.sealbook_core.WalkStep
import uniffi.sealbook_core.changesRequest
import uniffi.sealbook_core.latestRevisions
import uniffi.sealbook_core.manifestEntryFor
import uniffi.sealbook_core.manifestVerify
import uniffi.sealbook_core.openRow
import uniffi.sealbook_core.walkPage
import uniffi.sealbook_core.walkStart

/**
 * The shared change-feed fixture, through the same core the CLI and the web
 * client run.
 *
 * Held to the same document as `sealbook-core/tests/sync.rs` and
 * `sealbook-web/src/lib/syncParity.test.ts`, so a read that differs here
 * differs from the other two clients rather than from a copy of their output.
 */
class VaultWalkTest {

    private val fixture = JSONObject(SharedFixtures.read("changes/paged-walk.json"))
    private val collectionId: String = fixture.getString("collection_id")
    private val keyEpoch = fixture.getLong("key_epoch").toULong()
    private val collectionKey: String = fixture.getString("collection_key")
    private val pages: JSONArray = fixture.getJSONArray("pages")

    private val context = ManifestContext(
        collectionId = collectionId,
        deviceId = fixture.getString("device_id"),
        manifestSeq = 0uL,
    )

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

    private fun rowsOf(page: JSONObject): List<CoreSealedRow> {
        val objects = page.getJSONArray("objects")
        return (0 until objects.length()).map { index ->
            val row = objects.getJSONObject(index)
            CoreSealedRow(
                id = row.getString("id"),
                revision = row.getLong("revision").toULong(),
                tombstone = row.getBoolean("tombstone"),
                nonce = row.getString("nonce"),
                ciphertext = row.getString("ciphertext"),
                paddedSize = row.getLong("padded_size").toULong(),
            )
        }
    }

    private fun facts(page: JSONObject, served: List<CoreSealedRow>) = ChangesPage(
        manifestJson = page.optJSONObject("manifest")?.toString(),
        keyEpoch = page.getLong("key_epoch").toULong(),
        latestRevision = page.getLong("latest_revision").toULong(),
        tombstoneFloor = page.optLong("tombstone_floor", 0L).toULong(),
        hasMore = page.getBoolean("has_more"),
        resync = page.optBoolean("resync", false),
        highestRevision = served.maxOfOrNull { it.revision } ?: 0uL,
    )

    /** The whole walk, driven as [com.sealbook.app.data.api.VaultClient] drives it. */
    private fun walk(): Pair<List<CoreSealedRow>, WalkOutcome> {
        var cursor = walkStart(0uL)
        var index = 0
        var rows = mutableListOf<CoreSealedRow>()
        while (true) {
            val page = pages.getJSONObject(index)
            assertEquals(
                page.getString("request_path"),
                changesRequest(collectionId, cursor).path,
            )
            val served = rowsOf(page)
            when (val step = walkPage(cursor, facts(page, served))) {
                is WalkStep.Next -> {
                    rows.addAll(served)
                    cursor = step.cursor
                    index += 1
                }
                is WalkStep.Restart -> {
                    rows = mutableListOf()
                    cursor = step.cursor
                    index += 1
                }
                is WalkStep.Done -> {
                    rows.addAll(served)
                    return rows to step.walk
                }
            }
        }
    }

    /** The walk collapsed to the newest revision of each object. */
    private fun current(): List<CoreSealedRow> {
        val (rows, _) = walk()
        return latestRevisions(rows.map { RowRef(id = it.id, revision = it.revision) })
            .map { rows[it.toInt()] }
    }

    @Test
    fun `a read asks for the live rows from the start`() {
        assertEquals(
            "/v1/collections/$collectionId/changes?after=0&limit=500&snapshot=true",
            changesRequest(collectionId, walkStart(0uL)).path,
        )
    }

    @Test
    fun `the walk pages to the end and keeps what it was served`() {
        val (rows, outcome) = walk()
        assertEquals(6, rows.size)
        assertEquals(keyEpoch, outcome.keyEpoch)
        assertEquals(7uL, outcome.latestRevision)
        assertTrue("a walk from nothing is the whole collection", outcome.full)
    }

    /**
     * The log still carries a superseded revision, so a read that kept both
     * would commit to one object twice and the digest would disagree with the
     * manifest.
     */
    @Test
    fun `only the newest revision of each object survives the walk`() {
        val rows = current()
        assertEquals(5, rows.size)
        assertTrue(rows.none { it.revision == 2uL })
    }

    /**
     * The manifest commits to the collection rather than to any page of it, so
     * it is the assembled set that has to satisfy it.
     */
    @Test
    fun `the assembled set satisfies the manifest the pages carried`() {
        val (_, outcome) = walk()
        val entries: List<CoreManifestEntry> = current().map {
            manifestEntryFor(it.id, it.revision, it.tombstone, it.nonce, it.ciphertext)
        }
        val plan = manifestVerify(context, outcome.manifestJson!!, entries, devices)
        assertEquals(keyEpoch, plan.keyEpoch)
        assertEquals(7uL, plan.latestRevision)
    }

    @Test
    fun `the read yields the objects the fixture names`() {
        val expected = fixture.getJSONArray("objects").let { array ->
            (0 until array.length()).map { index ->
                val object_ = array.getJSONObject(index)
                Triple(
                    object_.getString("id"),
                    object_.getString("content_type"),
                    object_.getString("payload"),
                )
            }
        }
        val read = current().mapNotNull { row ->
            val result = openRow(collectionKey, collectionId, row)
            if (result is RowOutcome.Object) {
                Triple(row.id, result.contentType, result.payload)
            } else {
                null
            }
        }
        assertEquals(expected, read)
    }

    /**
     * A row-level tombstone and a sealed one are the same verdict: a delete
     * with nothing to read, and not a row this device has lost access to.
     */
    @Test
    fun `both kinds of tombstone are deletes`() {
        val expected = fixture.getJSONArray("deleted").let { array ->
            (0 until array.length()).map { array.getString(it) }
        }
        val deleted = current()
            .filter { openRow(collectionKey, collectionId, it) is RowOutcome.Deleted }
            .map { it.id }
        assertEquals(expected, deleted)
    }

    @Test
    fun `a row this key does not open is reported with its reason`() {
        val expected = fixture.getJSONArray("unreadable").let { array ->
            (0 until array.length()).map { index ->
                val row = array.getJSONObject(index)
                row.getString("id") to UnreadableReason.valueOf(row.getString("reason").uppercase())
            }
        }
        val unreadable = current().mapNotNull { row ->
            val result = openRow(collectionKey, collectionId, row)
            if (result is RowOutcome.Unreadable) row.id to result.reason else null
        }
        assertEquals(expected, unreadable)
    }
}
