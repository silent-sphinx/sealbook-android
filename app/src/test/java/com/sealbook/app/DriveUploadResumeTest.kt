package com.sealbook.app

import com.sealbook.app.data.api.AttachmentClient
import com.sealbook.app.data.api.SourceChangedException
import com.sealbook.app.data.drive.RecordSealing
import com.sealbook.app.data.drive.StoredUpload
import com.sealbook.app.data.drive.UploadRecord
import com.sealbook.app.data.drive.UploadStore
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.Session
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.sealbook_android.HttpBytesResponse
import uniffi.sealbook_android.HttpClient
import uniffi.sealbook_android.HttpHeader
import uniffi.sealbook_android.NoHandle
import uniffi.sealbook_core.CoreNoteAttachment
import uniffi.sealbook_core.attachmentLimits
import uniffi.sealbook_core.fileAttachmentPlan
import java.io.File
import java.io.IOException
import java.util.Base64

/** Uploads that carry on after the app has closed. */
class DriveUploadResumeTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val dir get() = File(folder.root, "uploads")

    /** Stands in for the keystore: turned round, so that nothing is read back by accident. */
    private val sealing = object : RecordSealing {
        var fails = false

        override fun write(file: File, text: String) {
            file.writeText(text.reversed())
            if (fails) throw IOException("disk full")
        }

        override fun read(file: File): String = file.readText().reversed()
    }

    private val store get() = UploadStore(dir, sealing)
    private val chunk = attachmentLimits().chunkSize.toInt()

    private val preview = CoreNoteAttachment(
        id = "00000000-0000-4000-8000-000000000009", filename = "preview.jpg", mimeType = "image/jpeg", byteSize = 10u,
        width = 4u, height = 3u, adk = "pk", contentHash = "ph", chunkSize = 5u, chunkCount = 2u,
        displayWidth = null, thumbnail = null, extra = "{}",
    )

    private fun record(id: String, name: String = "a.txt") = UploadRecord(
        id = id, accountId = "account", uri = "content://docs/1", grant = "content://docs/1", folderId = "f", name = name,
        mime = "text/plain", modifiedAt = "2026-12-20T10:00:00Z", plan = fileAttachmentPlan(4_000_000_000uL),
    )

    @Test
    fun aRecordComesBackAsItWas() {
        val full = record("1", "caf\u00e9 \"x\".txt").copy(digests = listOf("d0", "d1"), stored = StoredUpload("hash", preview))
        val bare = record("2", "b").copy(grant = null, modifiedAt = null, stored = StoredUpload("hash", preview.copy(width = null, height = null)))
        store.save(full)
        store.save(bare)
        assertEquals(listOf(bare, full), store.load())
        assertEquals(setOf("1", "2"), store.ids())
        assertEquals(listOf(full.plan.attachmentId, preview.id), full.attachmentIds)
        store.delete("1")
        assertEquals(listOf(bare), store.load())
        store.clear()
        assertFalse(dir.exists())
        assertEquals(emptySet<String>(), store.ids())
        assertEquals(emptyList<UploadRecord>(), store.load())
    }

    @Test
    fun aSaveThatFailsKeepsTheRecordBeforeIt() {
        val first = record("1")
        store.save(first)
        sealing.fails = true
        assertThrows(IOException::class.java) { store.save(first.withDigest(0, "d0")) }
        assertEquals(listOf(first), store.load())
    }

    @Test
    fun aRecordThatCannotBeReadIsDroppedAndTheRestAreKept() {
        store.save(record("1"))
        File(dir, "2").writeText("not a record")
        File(dir, "3").writeText(JSONObject(record("3").toJson()).put("version", 2).toString().reversed())
        assertEquals(listOf("1"), store.load().map { it.id })
        assertFalse(File(dir, "2").exists())
        assertNull(UploadRecord.parse("{}"))
    }

    @Test
    fun aDigestReplacesTheOneNotedBeforeAndWhatFollowedIt() {
        val sent = record("1").withDigest(0, "a").withDigest(1, "b").withDigest(2, "c")
        assertEquals(listOf("a", "b", "c"), sent.digests)
        assertEquals(listOf("a", "x"), sent.withDigest(1, "x").digests)
    }

    private fun b64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private val session = Session(
        state = DeviceState(
            server = "https://example.test", username = "alice", accountId = "55555555-5555-4555-8555-555555555555",
            collectionId = "33333333-3333-4333-8333-333333333333", deviceId = "66666666-6666-4666-8666-666666666666",
            hpkeSk = b64(ByteArray(32) { 7 }), mldsaSeed = b64(ByteArray(32) { 1 }), ed25519Sk = b64(ByteArray(32) { 11 }),
            rosterTranscript = b64(ByteArray(32) { 6 }),
        ),
        collectionKey = "", token = "",
    )

    /** Answers one upload as the server does, and refuses chunk [refuses] for good. */
    private inner class Server(private val id: String, private val chunks: Int, var refuses: Int? = null) : HttpClient(NoHandle) {
        val held = sortedSetOf<Int>()
        val put = mutableListOf<Int>()
        var state: String? = null

        private fun answer(status: Int, body: JSONObject) = HttpBytesResponse(status.toUShort(), body.toString().toByteArray(), null)

        override fun requestBytes(
            method: String, url: String, body: ByteArray?, headers: List<HttpHeader>, readHeader: String?, bearer: String?,
        ): HttpBytesResponse {
            val answer = JSONObject().put("attachment_id", id)
            return when {
                url.endsWith("challenge") -> answer(
                    200, JSONObject().put("challenge_id", "44444444-4444-4444-8444-444444444444").put("challenge", b64(ByteArray(32) { 5 })),
                )
                method == "PUT" -> {
                    val index = url.substringAfterLast('/').toInt()
                    if (index == refuses) return answer(400, JSONObject().put("error", "refused"))
                    put += index
                    held += index
                    answer(200, answer)
                }
                method == "POST" && url.endsWith("commit") -> {
                    state = "committed"
                    answer(200, answer.put("state", state))
                }
                method == "POST" -> {
                    state = state ?: "pending"
                    answer(200, answer.put("state", state).put("upload_secret", "s"))
                }
                state == null -> answer(404, JSONObject().put("error", "attachment"))
                else -> answer(
                    200,
                    answer.put("state", state).put("chunk_size", chunk).put("chunk_count", chunks)
                        .put("total_ciphertext_size", 1).put("created_at", 1)
                        .put("received_chunks", JSONArray(if (state == "pending") held else emptyList<Int>())),
                )
            }
        }
    }

    private fun source(bytes: ByteArray): (Long, Long) -> ByteArray = { start, end -> bytes.copyOfRange(start.toInt(), end.toInt()) }

    private fun send(server: Server, record: UploadRecord, bytes: ByteArray): Pair<UploadRecord, Result<AttachmentClient.Uploaded>> {
        var now = record
        val result = runCatching {
            runBlocking {
                AttachmentClient(session, server).uploadFile(
                    record.plan, source(bytes), sent = record.digests, onSending = { index, digest -> now = now.withDigest(index, digest) },
                )
            }
        }
        return now to result
    }

    private val bytes = ByteArray(chunk * 2 + 100) { (it % 251).toByte() }

    @Test
    fun aResumedUploadSendsOnlyWhatIsMissing() {
        val start = record("1").copy(plan = fileAttachmentPlan(bytes.size.toULong()))
        val server = Server(start.plan.attachmentId, chunks = 3, refuses = 1)
        val (stopped, failed) = send(server, start, bytes)
        assertTrue(failed.isFailure)
        // Noted before it is sent, so a chunk that did arrive is never without its digest.
        assertEquals(2, stopped.digests.size)

        store.save(stopped)
        server.refuses = null
        val (done, resumed) = send(server, store.load().single(), bytes)
        assertEquals(listOf(0, 1, 2), server.put)
        assertEquals("committed", server.state)
        assertEquals(3, done.digests.size)

        // The answer to the commit was lost, or the app closed just after it.
        val (_, again) = send(server, done, bytes)
        assertEquals(resumed.getOrThrow().contentHash, again.getOrThrow().contentHash)
        assertEquals(3, server.put.size)
    }

    @Test
    fun aFileChangedSinceItsFirstChunksWereSentIsNotJoinedToThem() {
        val start = record("1").copy(plan = fileAttachmentPlan(bytes.size.toULong()))
        val server = Server(start.plan.attachmentId, chunks = 3, refuses = 1)
        val (stopped, _) = send(server, start, bytes)
        server.refuses = null

        val edited = bytes.clone().also { it[0] = 99 }
        assertTrue(send(server, stopped, edited).second.exceptionOrNull() is SourceChangedException)
        // A chunk whose digest was never saved cannot be vouched for either.
        assertTrue(send(server, stopped.copy(digests = emptyList()), bytes).second.exceptionOrNull() is SourceChangedException)
        assertEquals("pending", server.state)

        // A change further on is in a chunk still to be sent.
        val later = bytes.clone().also { it[bytes.size - 1] = 99 }
        assertTrue(send(server, stopped, later).second.isSuccess)
    }

    @Test
    fun anUploadTheServerHasDroppedIsSentAgain() = runBlocking {
        val start = record("1").copy(plan = fileAttachmentPlan(bytes.size.toULong()))
        val server = Server(start.plan.attachmentId, chunks = 3)
        val client = AttachmentClient(session, server)
        val (done, _) = send(server, start, bytes)
        assertTrue(client.isStored(start.plan.attachmentId))

        server.state = null
        server.held.clear()
        server.put.clear()
        assertFalse(client.isStored(start.plan.attachmentId))
        assertTrue(send(server, done, bytes).second.isSuccess)
        assertEquals(listOf(0, 1, 2), server.put)
        assertTrue(client.isStored(start.plan.attachmentId))
    }
}
