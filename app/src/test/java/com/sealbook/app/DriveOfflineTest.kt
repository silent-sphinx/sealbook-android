package com.sealbook.app

import com.sealbook.app.data.api.ApiError
import com.sealbook.app.data.api.AttachmentClient
import com.sealbook.app.data.api.NotOnDeviceException
import com.sealbook.app.data.drive.DrivePreview
import com.sealbook.app.data.drive.DriveTransfers
import com.sealbook.app.data.drive.ThumbFetches
import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_ID
import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.offline.ChunkCache
import com.sealbook.app.data.offline.HeldFiles
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import uniffi.sealbook_core.AttachmentPlan
import uniffi.sealbook_core.CoreNoteAttachment
import uniffi.sealbook_core.attachmentChunkDigest
import uniffi.sealbook_core.attachmentContentHash
import uniffi.sealbook_core.attachmentLimits
import uniffi.sealbook_core.attachmentRanges
import uniffi.sealbook_core.fileAttachmentPlan
import uniffi.sealbook_core.sealAttachmentChunk
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.Base64

/** Drive files kept on the device, and what they save fetching. */
class DriveOfflineTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val dir get() = File(folder.root, "chunks")
    private val ids = (1..3).map { "00000000-0000-4000-8000-00000000000$it" }

    private fun chunk(size: Int) = ChunkCache.Sealed("n", ByteArray(size - 2) { 7 })

    private fun content(id: String, chunks: Int = 1) = CoreNoteAttachment(
        id = id, filename = "f", mimeType = "", byteSize = 1u, width = null, height = null, adk = "", contentHash = "",
        chunkSize = 1u, chunkCount = chunks.toUInt(), displayWidth = null, thumbnail = null, extra = "{}",
    )

    @Test
    fun aChunkComesBackAsItWasAndAFileIsHeldOnceAllOfItIs() {
        val cache = ChunkCache(dir)
        val sealed = ChunkCache.Sealed("nonce", byteArrayOf(1, '\n'.code.toByte(), 2))
        cache.put(ids[0], 0, sealed)
        assertEquals("nonce", cache.get(ids[0], 0)?.nonce)
        assertArrayEquals(sealed.ciphertext, cache.get(ids[0], 0)?.ciphertext)
        assertNull(cache.get(ids[0], 1))
        assertFalse(cache.held.value.whole(content(ids[0], chunks = 2)))
        cache.put(ids[0], 1, sealed)
        assertTrue(cache.held.value.whole(content(ids[0], chunks = 2)))
        assertFalse(cache.held.value.whole(null))
    }

    @Test
    fun theLeastRecentlyUsedGoFirstAndTakeTheMarkWithThem() {
        val cache = ChunkCache(dir, budget = 200)
        cache.put(ids[0], 0, chunk(100))
        cache.put(ids[1], 0, chunk(100))
        assertNotNull(cache.get(ids[0], 0))
        cache.put(ids[2], 0, chunk(100))
        assertEquals(listOf(true, false, true), ids.map { cache.held.value.whole(content(it)) })
        assertFalse(File(dir, ids[1]).exists())
    }

    @Test
    fun aLaterRunFindsWhatWasKeptInTheOrderItWasUsed() {
        val first = ChunkCache(dir, budget = 200)
        first.put(ids[0], 0, chunk(100))
        first.put(ids[1], 0, chunk(100))
        File(dir, "${ids[0]}/0").setLastModified(2_000_000)
        File(dir, "${ids[1]}/0").setLastModified(1_000_000)
        File(dir, "${ids[0]}/1.tmp").writeText("half")

        val later = ChunkCache(dir, budget = 200)
        later.load()
        assertTrue(later.held.value.whole(content(ids[0])))
        assertFalse(File(dir, "${ids[0]}/1.tmp").exists())
        later.put(ids[2], 0, chunk(100))
        assertEquals(listOf(true, false, true), ids.map { later.held.value.whole(content(it)) })
    }

    @Test
    fun aSignOutLeavesNothingAndADownloadStillRunningAddsNothing() {
        val cache = ChunkCache(dir)
        cache.put(ids[0], 0, chunk(100))
        cache.close()
        cache.put(ids[1], 0, chunk(100))
        assertFalse(dir.exists())
        assertEquals(HeldFiles(), cache.held.value)
        assertNull(cache.get(ids[0], 0))
    }

    @Test
    fun anIdThatIsNotOneIsNeverMadeAFolder() {
        val cache = ChunkCache(dir)
        cache.put("../outside", 0, chunk(100))
        assertFalse(File(folder.root, "outside").exists())
        assertEquals(HeldFiles(), cache.held.value)
    }

    private val collection = "33333333-3333-4333-8333-333333333333"

    private fun session(cache: ChunkCache) = Session(
        state = DeviceState(
            server = "https://example.test", username = "alice", accountId = "a", collectionId = collection, deviceId = "d",
            hpkeSk = "", mldsaSeed = "", ed25519Sk = "",
        ),
        collectionKey = "", token = "",
    ).apply { driveChunks = cache }

    /** Holds one sealed file, and counts what is asked of it. */
    private inner class Server(private val bytes: ByteArray) : HttpClient(NoHandle) {
        private val plan: AttachmentPlan = fileAttachmentPlan(bytes.size.toULong())
        private val plain = attachmentRanges(plan).map { bytes.copyOfRange(it.start.toInt(), it.end.toInt()).copyOf(it.len.toInt()) }
        var asked = 0

        val entry = CoreNoteAttachment(
            id = plan.attachmentId, filename = "f", mimeType = "", byteSize = bytes.size.toULong(), width = null, height = null,
            adk = plan.key, contentHash = attachmentContentHash(plain.map { attachmentChunkDigest(it) }),
            chunkSize = plan.chunkSize, chunkCount = plan.chunkCount, displayWidth = null, thumbnail = null, extra = "{}",
        )

        override fun requestBytes(
            method: String, url: String, body: ByteArray?, headers: List<HttpHeader>, readHeader: String?, bearer: String?,
        ): HttpBytesResponse {
            asked++
            val index = url.substringAfterLast('/').toInt()
            val nonceLen = attachmentLimits().nonceLen.toInt()
            val sealed = sealAttachmentChunk(plan.key, plan.attachmentId, collection, index.toUInt(), plan.chunkCount, plain[index])
            val nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(sealed.copyOfRange(0, nonceLen))
            return HttpBytesResponse(200u, sealed.copyOfRange(nonceLen, sealed.size), nonce)
        }
    }

    private suspend fun AttachmentClient.read(entry: CoreNoteAttachment) =
        ByteArrayOutputStream().also { downloadFile(entry, it) }.toByteArray()

    @Test
    fun aFileOpenedOnceOpensAgainOfflineAndATamperedCopyIsFetchedAgain() = runBlocking {
        val bytes = ByteArray(attachmentLimits().chunkSize.toInt() + 100) { (it % 251).toByte() }
        val server = Server(bytes)
        val cache = ChunkCache(dir)
        val session = session(cache)
        val client = AttachmentClient(session, server)
        assertArrayEquals(bytes, client.read(server.entry))
        assertEquals(2, server.asked)
        assertTrue(cache.held.value.whole(server.entry))
        // What is on disk is not the file.
        assertFalse(File(dir, "${server.entry.id}/1").readBytes().decodeToString().contains(bytes.copyOfRange(0, 50).decodeToString()))

        session.offline = true
        assertArrayEquals(bytes, client.read(server.entry))
        assertEquals(2, server.asked)

        val kept = File(dir, "${server.entry.id}/1")
        kept.writeBytes(kept.readBytes().also { it[it.size - 1] = (it.last() + 1).toByte() })
        assertThrows(NotOnDeviceException::class.java) { runBlocking { client.read(server.entry) } }
        assertFalse(cache.held.value.whole(server.entry))

        session.offline = false
        assertArrayEquals(bytes, client.read(server.entry))
        assertEquals(3, server.asked)
        assertTrue(cache.held.value.whole(server.entry))
    }

    /** Every request fails before an answer comes, with [message]. */
    private class Unanswered(private val message: String) : HttpClient(NoHandle) {
        override fun requestBytes(
            method: String, url: String, body: ByteArray?, headers: List<HttpHeader>, readHeader: String?, bearer: String?,
        ): HttpBytesResponse = throw IOException(message)
    }

    private fun failureOf(message: String, request: suspend AttachmentClient.() -> Unit): Throwable =
        assertThrows(Exception::class.java) {
            runBlocking { AttachmentClient(session(ChunkCache(dir)), Unanswered(message)).request() }
        }

    @Test
    fun anUploadThatGetsNoAnswerSaysTheServerCouldNotBeReached() {
        val failure = failureOf("tcp connect error") { uploadFile(fileAttachmentPlan(1u), { _, _ -> ByteArray(1) }) }
        assertEquals("The server could not be reached. Try again once you are online.", DriveTransfers.uploadError(failure))
    }

    @Test
    fun anUploadThatFailsOtherwiseKeepsItsOwnReason() {
        assertEquals("Storage is full", DriveTransfers.uploadError(ApiError("Storage is full", 507)))
        assertEquals("This file cannot be opened.", DriveTransfers.uploadError(IOException("This file cannot be opened.")))
        assertEquals("The upload failed", DriveTransfers.uploadError(IOException()))
        val gone = "This file can no longer be read. It may have been moved or deleted."
        assertEquals(gone, DriveTransfers.uploadError(FileNotFoundException("open failed: ENOENT")))
        assertEquals(gone, DriveTransfers.uploadError(SecurityException("Permission Denial")))
    }

    @Test
    fun aRejectedCertificateIsNotTakenForBeingOffline() {
        val rejected = "invalid peer certificate: UnknownIssuer"
        val upload = failureOf(rejected) { uploadFile(fileAttachmentPlan(1u), { _, _ -> ByteArray(1) }) }
        assertTrue(DriveTransfers.uploadError(upload).startsWith("Can't verify the server's certificate"))
        val download = failureOf(rejected) { read(content(ids[0])) }
        assertTrue(download.message.orEmpty().startsWith("Can't verify the server's certificate"))
    }

    @Test
    fun thumbnailsAreFetchedFourAtATime() = runBlocking {
        val thumbs = ThumbFetches()
        val gate = CompletableDeferred<Unit>()
        var started = 0
        val all = (1..6).map { async { thumbs.get("$it") { started++; gate.await(); it } } }
        repeat(20) { yield() }
        assertEquals(4, started)
        gate.complete(Unit)
        assertEquals((1..6).toList(), all.awaitAll())
    }

    @Test
    fun aDamagedThumbnailIsNotFetchedAgainUntilBackOnlineButOneOutOfReachIs() = runBlocking {
        val thumbs = ThumbFetches()
        var tries = 0
        repeat(2) { assertNull(thumbs.get<Int>("damaged") { tries++; error("no") }) }
        repeat(2) { assertNull(thumbs.get<Int>("unreadable") { tries++; null }) }
        assertEquals(2, tries)
        repeat(2) { assertNull(thumbs.get<Int>("away") { tries++; throw NotOnDeviceException() }) }
        assertEquals(4, tries)
        thumbs.backOnline()
        assertEquals(1, thumbs.round.value)
        assertEquals(5, thumbs.get("damaged") { 5 })
    }

    @Test
    fun theViewerStepsThroughWhatItCanShowAndHas() {
        fun file(name: String, held: Boolean = true) =
            DriveFile(id = name, name = name, folderId = DEFAULT_DRIVE_FOLDER_ID, file = content(if (held) "here" else "away"), preview = null)
        val listed = listOf(file("a.png"), file("b.zip"), file("run.sh"), file("c.txt"), file("d.jpg", held = false))
        fun steps(opened: DriveFile, offline: Boolean = false) =
            DrivePreview.stepsThrough(listed, opened) { !offline || it.file?.id == "here" }.map { it.name }
        assertEquals(listOf("a.png", "c.txt", "d.jpg"), steps(listed[0]))
        assertEquals(listOf("a.png", "c.txt"), steps(listed[0], offline = true))
        assertEquals(listOf("a.png", "c.txt", "d.jpg"), steps(listed[4], offline = true))
        assertEquals(listOf("gone.png"), steps(file("gone.png")))
    }
}
