package com.sealbook.app

import com.sealbook.app.data.api.FlushStop
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.api.VaultClient
import com.sealbook.app.data.api.WrongCollectionKeyException
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.NOTE_CONTENT_TYPE
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.offline.MemoryOfflineStore
import com.sealbook.app.data.offline.OfflineQueue
import com.sealbook.app.data.offline.Queued
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_android.HttpClient
import uniffi.sealbook_android.HttpResponse
import uniffi.sealbook_android.NoHandle
import uniffi.sealbook_android.newCollectionKey
import uniffi.sealbook_android.objectContentDigest
import uniffi.sealbook_android.openObject
import uniffi.sealbook_android.rosterSealDevice
import uniffi.sealbook_android.sealObject
import uniffi.sealbook_android.sealedContentType
import uniffi.sealbook_core.CoreManifestEntry
import uniffi.sealbook_core.ManifestContext
import uniffi.sealbook_core.ManifestPlan
import uniffi.sealbook_core.manifestBucketsFromWhole
import uniffi.sealbook_core.manifestSign
import uniffi.sealbook_core.newDevice
import uniffi.sealbook_core.wrongCollectionKeyMessage
import java.util.UUID

/**
 * The flush against a collection that takes writes as the server does: the
 * next revision at the next manifest sequence, or a 409. Sealing, signing and
 * the manifest checks are the real ones.
 */
class FlushTest {

    private val device = newDevice()
    private val phrase = newDevice()
    private val collectionId = UUID.randomUUID().toString()
    private val collectionKey = newCollectionKey()

    private val roster = rosterSealDevice(
        collectionId = collectionId,
        rosterSeq = 1uL,
        keyEpoch = 1uL,
        devicesJson = JSONArray().put(
            JSONObject()
                .put("device_id", device.device.deviceId)
                .put("mldsa_pk", device.device.mldsaPk)
                .put("ed25519_pk", device.device.ed25519Pk)
                .put("xwing_hpke_pk", device.device.xwingHpkePk)
        ).toString(),
        phraseMldsaPkB64 = phrase.device.mldsaPk,
        phraseEd25519PkB64 = phrase.device.ed25519Pk,
        signerDeviceId = device.device.deviceId,
        mldsaSeedB64 = device.mldsaSeed,
        ed25519SkB64 = device.ed25519Sk,
        ckB64 = collectionKey,
    )

    private data class Row(
        val id: String,
        val revision: Long,
        val nonce: String,
        val ciphertext: String,
        val paddedSize: Long,
        val tombstone: Boolean,
    )

    /** Answers the routes a flush and a read use, from one row log. */
    private inner class Server : HttpClient(NoHandle) {
        val rows = mutableListOf<Row>()
        var manifest: JSONObject? = null
        var seq = 1L
        /** Runs before a write is taken; a non-null answer replaces it. */
        var onWrite: (() -> HttpResponse?)? = null
        val asked = mutableListOf<String>()

        private fun latest() = rows.maxOfOrNull { it.revision } ?: 0L
        private fun current() = rows.associateBy { it.id }.values.toList()
        private fun entries() = current().map {
            CoreManifestEntry(
                id = it.id,
                revision = it.revision.toULong(),
                tombstone = it.tombstone,
                contentDigest = objectContentDigest(it.nonce, it.ciphertext),
            )
        }

        fun remote(id: String, payload: String) {
            val sealed = sealObject(collectionKey, id, collectionId, NOTE_CONTENT_TYPE, payload)
            rows.add(Row(id, latest() + 1, sealed.nonce, sealed.ciphertext, sealed.paddedSize.toLong(), false))
            seq += 1
            manifest = JSONObject(
                manifestSign(
                    device.mldsaSeed,
                    device.ed25519Sk,
                    ManifestContext(collectionId, device.device.deviceId, seq.toULong()),
                    ManifestPlan(seq.toULong(), 1uL, latest().toULong()),
                    entries(),
                ).manifestJson
            )
        }

        fun payloadOf(id: String): JSONObject {
            val row = current().first { it.id == id }
            return JSONObject(
                openObject(collectionKey, id, collectionId, row.nonce, row.ciphertext, row.paddedSize.toULong()).payload
            )
        }

        fun ids() = current().map { it.id }

        private fun ok(body: JSONObject) = HttpResponse(200u, body.toString())

        private fun rowJson(row: Row) = JSONObject()
            .put("id", row.id)
            .put("revision", row.revision)
            .put("tombstone", row.tombstone)
            .put("nonce", row.nonce)
            .put("ciphertext", row.ciphertext)
            .put("padded_size", row.paddedSize)
            .put("content_type", sealedContentType())

        private fun take(objects: List<JSONObject>, signed: JSONObject): HttpResponse {
            if (objects[0].getLong("revision") != latest() + 1 || signed.getLong("manifest_seq") != seq + 1) {
                return HttpResponse(409u, JSONObject().put("error", "stale revision").toString())
            }
            for (obj in objects) {
                rows.add(
                    Row(
                        obj.getString("id"),
                        obj.getLong("revision"),
                        obj.getString("nonce"),
                        obj.getString("ciphertext"),
                        obj.getLong("padded_size"),
                        obj.getBoolean("tombstone"),
                    )
                )
            }
            seq += 1
            manifest = signed
            return ok(JSONObject().put("revision", latest()).put("latest_revision", latest()))
        }

        override fun request(method: String, url: String, body: String?, bearer: String?): HttpResponse {
            val path = url.substringAfter("://").substringAfter("/").let { "/$it" }
            val route = path.substringBefore("?")
            asked.add(path)
            return when {
                method == "PUT" && (route.endsWith("/objects") || route.endsWith("/objects/batch")) -> {
                    onWrite?.invoke()?.let { return it }
                    val json = JSONObject(body!!)
                    val signed = json.getJSONObject("manifest")
                    val objects = json.optJSONArray("objects")
                        ?.let { array -> (0 until array.length()).map { array.getJSONObject(it) } }
                        ?: listOf(json)
                    take(objects, signed)
                }
                route.endsWith("/manifest/buckets") -> {
                    val all = entries()
                    // A bucket is the id's first byte, asked for as hex pairs.
                    val asked = Regex("buckets=([0-9a-f]*)").find(path)?.groupValues?.get(1).orEmpty()
                    val served = asked.chunked(2).map { it.toInt(16) }.distinct().sorted()
                    val held = all.filter { it.id.substring(0, 2).toInt(16) in served }
                    val whole = manifestBucketsFromWhole(
                        ManifestPlan(seq.toULong(), 1uL, latest().toULong()),
                        all,
                    )
                    ok(
                        JSONObject()
                            .put("manifest", manifest ?: JSONObject.NULL)
                            .put("buckets", whole.buckets)
                            .put("object_count", all.size)
                            .put("served", JSONArray(served))
                            .put("entries", JSONArray(held.map {
                                JSONObject()
                                    .put("id", it.id)
                                    .put("revision", it.revision.toLong())
                                    .put("tombstone", it.tombstone)
                                    .put("content_digest", it.contentDigest)
                            }))
                    )
                }
                route.endsWith("/changes") -> {
                    val after = Regex("after=(\\d+)").find(path)?.groupValues?.get(1)?.toLong() ?: 0L
                    ok(
                        JSONObject()
                            .put("latest_revision", latest())
                            .put("key_epoch", 1)
                            .put("objects", JSONArray(current().filter { it.revision > after }.map(::rowJson)))
                            .put("has_more", false)
                            .put("manifest", manifest ?: JSONObject.NULL)
                            .put("resync", false)
                            .put("tombstone_floor", 0)
                    )
                }
                else -> error("no route for $method $path")
            }
        }
    }

    private val server = Server()

    private val session = Session(
        state = DeviceState(
            server = "https://vault.example.com",
            username = "ada",
            accountId = UUID.randomUUID().toString(),
            collectionId = collectionId,
            deviceId = device.device.deviceId,
            hpkeSk = device.hpkeSk,
            mldsaSeed = device.mldsaSeed,
            ed25519Sk = device.ed25519Sk,
            manifestSeq = 1uL,
        ),
        collectionKey = collectionKey,
        token = "t",
        keyEpoch = 1uL,
    ).apply { this.roster = this@FlushTest.roster }

    private val client = VaultClient(SealbookApi(server), session)
    private val queue = OfflineQueue(MemoryOfflineStore())
    private val id = UUID.randomUUID().toString()

    private fun note(title: String, body: String, updatedAt: String) = JSONObject()
        .put("@type", "Note")
        .put("body", body)
        .put("createdAt", "2026-11-01T08:00:00.000Z")
        .put("notebookId", "00000000-0000-0000-0000-000000000010")
        .put("title", title)
        .put("updatedAt", updatedAt)
        .put("version", "1.0")
        .toString()

    /** One note on the server, and this device's copy of it. */
    private suspend fun opened() {
        server.remote(id, note("Plan", "one\ntwo", "2026-11-01T08:00:00.000Z"))
        queue.setVault(client.readVault().first)
    }

    @Test
    fun anOfflineEditMergesWithAnotherDevicesEditToAnotherField() = runBlocking {
        opened()
        queue.queue(id, NOTE_CONTENT_TYPE, false, note("Plan A", "one\ntwo", "2026-11-02T09:00:00.000Z"))
        server.remote(id, note("Plan", "one\nTWO", "2026-11-02T10:00:00.000Z"))

        val report = client.flush(queue)

        assertNull(report.stopped)
        val stored = server.payloadOf(id)
        assertEquals("Plan A", stored.getString("title"))
        assertEquals("one\nTWO", stored.getString("body"))
        assertEquals("2026-11-02T10:00:00.000Z", stored.getString("updatedAt"))
        assertTrue(queue.outbox.writes.isEmpty())
        assertEquals(3uL, queue.vault.objects.first { it.id == id }.revision)
    }

    @Test
    fun aSameFieldEditKeepsTheOtherDevicesAndWritesThisOneAsACopy() = runBlocking {
        opened()
        queue.queue(id, NOTE_CONTENT_TYPE, false, note("Mine", "one\ntwo", "2026-11-02T09:00:00.000Z"))
        server.remote(id, note("Theirs", "one\ntwo", "2026-11-02T10:00:00.000Z"))

        client.flush(queue)

        assertEquals("Theirs", server.payloadOf(id).getString("title"))
        val copy = server.ids().first { it != id }
        assertTrue(Regex("^Mine \\(conflict, \\d{4}-\\d{2}-\\d{2}\\)$").matches(server.payloadOf(copy).getString("title")))
        assertTrue(queue.outbox.writes.isEmpty())
    }

    @Test
    fun aWriteThatCannotReachTheServerStaysQueued() = runBlocking {
        opened()
        server.onWrite = { throw RuntimeException("connection refused") }
        queue.queue(id, NOTE_CONTENT_TYPE, false, note("Plan B", "one\ntwo", "2026-11-02T09:00:00.000Z"))

        assertEquals(FlushStop.RETRY, client.flush(queue).stopped)
        assertEquals(listOf(id), queue.outbox.writes.map { it.id })

        server.onWrite = null
        assertNull(client.flush(queue).stopped)
        assertEquals("Plan B", server.payloadOf(id).getString("title"))
        assertTrue(queue.outbox.writes.isEmpty())
    }

    @Test
    fun aRefusedWriteMovesToTheFailedList() = runBlocking {
        opened()
        server.onWrite = { HttpResponse(413u, JSONObject().put("error", "object too large").toString()) }
        queue.queue(id, NOTE_CONTENT_TYPE, false, note("Big", "x", "2026-11-02T09:00:00.000Z"))

        val report = client.flush(queue)

        assertEquals("object too large", report.refused[id])
        assertTrue(queue.outbox.writes.isEmpty())
        assertEquals(listOf(id), queue.outbox.failed.map { it.write.id })
    }

    @Test
    fun anEditMadeWhileItsEarlierVersionWasSentIsSentOnTopOfIt() = runBlocking {
        opened()
        var edited = false
        server.onWrite = {
            if (!edited) {
                edited = true
                runBlocking {
                    queue.queue(id, NOTE_CONTENT_TYPE, false, note("Two", "one\ntwo", "2026-11-02T09:01:00.000Z"))
                }
            }
            null
        }
        queue.queue(id, NOTE_CONTENT_TYPE, false, note("One", "one\ntwo", "2026-11-02T09:00:00.000Z"))

        assertNull(client.flush(queue).stopped)

        assertEquals("Two", server.payloadOf(id).getString("title"))
        assertTrue(queue.outbox.writes.isEmpty())
    }

    @Test
    fun anEditMadeWhileAMergeIsSentKeepsTheOtherDevicesChange() = runBlocking {
        opened()
        queue.queue(id, NOTE_CONTENT_TYPE, false, note("Plan A", "one\ntwo", "2026-11-02T09:00:00.000Z"))
        server.remote(id, note("Plan", "one\nTWO", "2026-11-02T10:00:00.000Z"))
        var edited = false
        server.onWrite = {
            if (!edited) {
                edited = true
                runBlocking {
                    queue.queue(id, NOTE_CONTENT_TYPE, false, note("Plan AB", "one\ntwo", "2026-11-02T09:01:00.000Z"))
                }
            }
            null
        }

        assertNull(client.flush(queue).stopped)

        val stored = server.payloadOf(id)
        assertEquals("Plan AB", stored.getString("title"))
        assertEquals("one\nTWO", stored.getString("body"))
        assertTrue(queue.outbox.writes.isEmpty())
    }

    @Test
    fun aRelaunchedClientReadsOnlyTheTailAndKeepsEveryObject() = runBlocking {
        val store = MemoryOfflineStore()
        val first = server.ids().size
        server.remote(id, note("One", "a", "2026-11-01T08:00:00.000Z"))
        val other = UUID.randomUUID().toString()
        server.remote(other, note("Two", "b", "2026-11-01T08:00:00.000Z"))
        val before = VaultClient(SealbookApi(server), session, store).readVault().first
        val third = UUID.randomUUID().toString()
        server.remote(third, note("Three", "c", "2026-11-01T08:00:00.000Z"))
        server.asked.clear()

        val (after, unreadable) = VaultClient(SealbookApi(server), session, store).readVault(before)

        assertEquals(0, first)
        assertEquals(0, unreadable)
        assertTrue(server.asked.any { it.contains("/changes") && it.contains("after=2") })
        assertTrue(server.asked.none { it.contains("/changes") && it.contains("after=0") })
        assertEquals(
            mapOf(id to "One", other to "Two", third to "Three"),
            after.objects.associate { it.id to JSONObject(it.payload).getString("title") },
        )
    }

    /**
     * A key the server sealed to this device opens none of the vault. That has
     * to stop the read rather than show the vault as emptied.
     */
    @Test
    fun aKeyThatOpensNoneOfTheVaultIsRefusedRatherThanReadAsEmpty() = runBlocking {
        server.remote(id, note("One", "a", "2026-11-01T08:00:00.000Z"))
        server.remote(UUID.randomUUID().toString(), note("Two", "b", "2026-11-01T08:00:00.000Z"))
        val substituted = session.copy(collectionKey = newCollectionKey()).apply { roster = session.roster }
        val reader = VaultClient(SealbookApi(server), substituted)

        for (read in listOf<suspend () -> Unit>({ reader.readVault() }, { reader.readAll() })) {
            val refused = try {
                read()
                null
            } catch (error: WrongCollectionKeyException) {
                error
            }
            assertEquals(wrongCollectionKeyMessage(), refused?.message)
        }
        assertEquals(2, client.readVault().first.objects.count { !it.tombstone })
    }

    @Test
    fun aStoredSnapshotThatDoesNotVerifyFallsBackToAFullRead() = runBlocking {
        val store = MemoryOfflineStore()
        server.remote(id, note("One", "a", "2026-11-01T08:00:00.000Z"))
        VaultClient(SealbookApi(server), session, store).readVault()
        val snapshot = JSONObject(store.readSealed { it.readBytes().toString(Charsets.UTF_8) }!!)
        snapshot.getJSONArray("rows").getJSONObject(0).put("revision", 7)
        store.saveSealed { it.write(snapshot.toString().toByteArray(Charsets.UTF_8)) }
        server.remote(UUID.randomUUID().toString(), note("Two", "b", "2026-11-01T08:00:00.000Z"))
        server.asked.clear()

        val (after, _) = VaultClient(SealbookApi(server), session, store).readVault()

        assertTrue(server.asked.any { it.contains("/changes") && it.contains("after=0") })
        assertEquals(2, after.objects.count { !it.tombstone })
    }

    @Test
    fun queuedTogetherWritesGoOutInOneRequest() = runBlocking {
        opened()
        val ids = List(3) { UUID.randomUUID().toString() }
        queue.queueAll(ids.map { Queued(it, NOTE_CONTENT_TYPE, note(it, "x", "2026-11-02T09:00:00.000Z")) })
        server.asked.clear()

        val report = client.flush(queue)

        assertNull(report.stopped)
        assertEquals(1, server.asked.count { it.contains("/objects") })
        assertTrue(server.ids().containsAll(ids))
        assertTrue(queue.outbox.writes.isEmpty())
    }
}
