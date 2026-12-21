package com.sealbook.app.data.api

import android.util.LruCache
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.offline.ChunkCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.withContext
import org.json.JSONObject
import uniffi.sealbook_android.HttpBytesResponse
import uniffi.sealbook_android.HttpClient
import uniffi.sealbook_android.HttpHeader
import uniffi.sealbook_core.AttachmentPlan
import uniffi.sealbook_core.AttachmentRow
import uniffi.sealbook_core.ChunkRange
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CoreNoteAttachment
import uniffi.sealbook_core.HttpRequest
import uniffi.sealbook_core.attachmentChallengeRequest
import uniffi.sealbook_core.attachmentChunkDigest
import uniffi.sealbook_core.attachmentChunkNonce
import uniffi.sealbook_core.attachmentChunkPath
import uniffi.sealbook_core.attachmentCommitAccept
import uniffi.sealbook_core.attachmentCommitRequest
import uniffi.sealbook_core.attachmentContentHash
import uniffi.sealbook_core.attachmentCreateAccept
import uniffi.sealbook_core.attachmentMetaRequest
import uniffi.sealbook_core.attachmentReceivedChunks
import uniffi.sealbook_core.attachmentCreateRequest
import uniffi.sealbook_core.attachmentDeleteRequest
import uniffi.sealbook_core.attachmentLimits
import uniffi.sealbook_core.attachmentPlan
import uniffi.sealbook_core.attachmentRanges
import uniffi.sealbook_core.attachmentReadLen
import uniffi.sealbook_core.attachmentSweepOrphans
import uniffi.sealbook_core.attachmentSweepPage
import uniffi.sealbook_core.attachmentSweepRequest
import uniffi.sealbook_core.attachmentSweepStart
import uniffi.sealbook_core.attachmentUploadHeader
import uniffi.sealbook_core.attachmentUploadSecret
import uniffi.sealbook_core.attachmentVerify
import uniffi.sealbook_core.openAttachmentChunk
import uniffi.sealbook_core.sealAttachmentChunk
import java.io.IOException
import java.util.Base64

/**
 * Note photos, uploaded and downloaded the way the web client's `attachments.ts`
 * does: chunks sealed under the photo's own key, outside the sealed-object set.
 * Every request and every check is core's; this only moves the bytes.
 */
class AttachmentClient(
    private val session: Session,
    private val injected: HttpClient? = null,
) {
    private val client: HttpClient get() = injected ?: SealbookHttp.attachmentClient()

    /** What one upload produced, before the caller adds a preview. */
    data class Uploaded(val plan: AttachmentPlan, val contentHash: String)

    suspend fun upload(bytes: ByteArray): Uploaded = withContext(Dispatchers.IO) {
        val collectionId = session.state.collectionId
        val plan = attachmentPlan(bytes.size.toULong())
        val created = sendCore(
            attachmentCreateRequest(session.state.core(), collectionId, plan, challenge()),
        )
        attachmentCreateAccept(plan, created)
        // Without it the server takes no chunk, whatever the session token.
        val capability = listOfNotNull(
            attachmentUploadSecret(created)?.let { HttpHeader(attachmentUploadHeader(), it) },
        )
        try {
            val nonceLen = attachmentLimits().nonceLen.toInt()
            val header = attachmentLimits().nonceHeader
            val digests = mutableListOf<String>()
            for (range in attachmentRanges(plan)) {
                val plaintext = chunkPlaintext(bytes, range)
                digests += attachmentChunkDigest(plaintext)
                val sealed = sealAttachmentChunk(
                    plan.key, plan.attachmentId, collectionId, range.index, plan.chunkCount, plaintext,
                )
                val nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(sealed.copyOfRange(0, nonceLen))
                check(
                    send(
                        "PUT",
                        attachmentChunkPath(collectionId, plan.attachmentId, range.index),
                        sealed.copyOfRange(nonceLen, sealed.size),
                        listOf(HttpHeader(header, nonce)) + capability,
                    ),
                )
            }
            attachmentCommitAccept(
                plan.attachmentId,
                sendCore(
                    attachmentCommitRequest(session.state.core(), collectionId, plan.attachmentId, challenge()),
                ),
            )
            Uploaded(plan, attachmentContentHash(digests))
        } catch (t: Throwable) {
            // The client orphan sweep is the backstop if this fails too.
            runCatching { delete(plan.attachmentId) }
            throw t
        }
    }

    /**
     * The whole photo, checked against the hash the note carries. A drive
     * [thumbnail] is also kept on this device, as the drive's files are.
     */
    suspend fun download(attachment: CoreNoteAttachment, thumbnail: Boolean = false): ByteArray = withContext(Dispatchers.IO) {
        cache.get(attachment.id)?.let { return@withContext it }
        val out = java.io.ByteArrayOutputStream(attachment.byteSize.toInt())
        val digests = mutableListOf<String>()
        for (index in 0u until attachment.chunkCount) {
            val plaintext = if (thumbnail) {
                driveChunk(attachment, index, retries = false)
            } else {
                open(attachment, index, fetch(attachment, index))
            }
            digests += attachmentChunkDigest(plaintext)
            out.write(plaintext)
        }
        attachmentVerify(attachment.id, attachment.contentHash, digests)
        // The hash covers the padded chunks, so the padding comes off only after
        // it has matched.
        unpadded(attachment.id, attachment.byteSize, out.toByteArray())
            .also { if (it.size <= MAX_CACHED_SIZE) cache.put(attachment.id, it) }
    }

    /**
     * Uploads a file of any size one chunk at a time, and commits it.
     *
     * Running it again with the same [plan] resumes: the server says which
     * chunks it holds and only the rest are sent. The source is read in full
     * either way, since the content hash covers every chunk. A failure or a
     * cancel leaves the reservation in place for that resume; only [delete]
     * cancels it.
     *
     * [sent] holds the digests [onSending] gave in earlier runs. A chunk the
     * server holds that no longer matches its own means the source has changed,
     * and [SourceChangedException] is thrown rather than two versions joined.
     */
    suspend fun uploadFile(
        plan: AttachmentPlan,
        source: ChunkSource,
        sent: List<String> = emptyList(),
        onSending: suspend (index: Int, digest: String) -> Unit = { _, _ -> },
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Uploaded = withContext(Dispatchers.IO) {
        val collectionId = session.state.collectionId
        val created = sendCore(
            attachmentCreateRequest(session.state.core(), collectionId, plan, challenge()),
        )
        // A commit whose answer was lost leaves the file committed, and there is then
        // nothing more to send; any other state is not one an upload can continue.
        val reply = JSONObject(created)
        check(reply.optString("attachment_id") == plan.attachmentId) { "The server answered for a different file." }
        val committed = when (reply.optString("state")) {
            "pending" -> false
            "committed" -> true
            else -> error("The server did not accept the upload.")
        }
        val capability = listOfNotNull(
            attachmentUploadSecret(created)?.let { HttpHeader(attachmentUploadHeader(), it) },
        )
        val held = attachmentReceivedChunks(
            plan.attachmentId,
            plan.chunkCount,
            sendCore(attachmentMetaRequest(collectionId, plan.attachmentId)),
        ).toSet()
        val limits = attachmentLimits()
        val nonceLen = limits.nonceLen.toInt()
        val digests = mutableListOf<String>()
        for (range in attachmentRanges(plan)) {
            coroutineContext.ensureActive()
            val plaintext = source.read(range.start.toLong(), range.end.toLong()).copyOf(range.len.toInt())
            val digest = attachmentChunkDigest(plaintext)
            digests += digest
            if (range.index in held) {
                if (sent.getOrNull(range.index.toInt()) != digest) throw SourceChangedException()
            } else {
                onSending(range.index.toInt(), digest)
                val sealed = sealAttachmentChunk(
                    plan.key, plan.attachmentId, collectionId, range.index, plan.chunkCount, plaintext,
                )
                val nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(sealed.copyOfRange(0, nonceLen))
                val body = sealed.copyOfRange(nonceLen, sealed.size)
                retrying {
                    check(
                        send(
                            "PUT",
                            attachmentChunkPath(collectionId, plan.attachmentId, range.index),
                            body,
                            listOf(HttpHeader(limits.nonceHeader, nonce)) + capability,
                        ),
                    )
                }
            }
            onProgress(range.index.toInt() + 1, plan.chunkCount.toInt())
        }
        if (!committed) {
            attachmentCommitAccept(
                plan.attachmentId,
                sendCore(
                    attachmentCommitRequest(session.state.core(), collectionId, plan.attachmentId, challenge()),
                ),
            )
        }
        Uploaded(plan, attachmentContentHash(digests))
    }

    /** Whether the server holds the whole of [attachmentId], as it may have swept one that nothing named. */
    suspend fun isStored(attachmentId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val meta = sendCore(attachmentMetaRequest(session.state.collectionId, attachmentId))
            JSONObject(meta).optString("state") == "committed"
        } catch (error: ApiError) {
            if (error.status != 404) throw error
            false
        }
    }

    /**
     * Streams a file into [sink] one chunk at a time and checks the whole
     * against the hash the record carries once the last chunk is in.
     *
     * Every chunk is authentic when [sink] gets it, but only the whole is known
     * to be the file: one may be withheld or the file cut short. So the caller
     * writes to a scratch place and keeps the result only when this returns.
     */
    suspend fun downloadFile(
        attachment: CoreNoteAttachment,
        sink: java.io.OutputStream,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        val digests = mutableListOf<String>()
        var decrypted = 0UL
        var written = 0UL
        for (index in 0u until attachment.chunkCount) {
            coroutineContext.ensureActive()
            val plaintext = driveChunk(attachment, index)
            digests += attachmentChunkDigest(plaintext)
            decrypted += plaintext.size.toULong()
            // The hash covers the padded chunks, so the padding is left off here
            // and the whole is still checked below.
            val keep = minOf(plaintext.size.toULong(), attachment.byteSize - written).toInt()
            sink.write(plaintext, 0, keep)
            written += keep.toULong()
            onProgress(index.toInt() + 1, attachment.chunkCount.toInt())
        }
        attachmentVerify(attachment.id, attachment.contentHash, digests)
        attachmentReadLen(attachment.id, attachment.byteSize, decrypted)
    }

    /**
     * The first [limit] bytes of a file, for a preview. Each chunk is authentic,
     * but the whole is never checked, so this must not be taken for the file:
     * [Prefix.truncated] says whether more follows.
     */
    suspend fun readPrefix(attachment: CoreNoteAttachment, limit: Int): Prefix = withContext(Dispatchers.IO) {
        val out = java.io.ByteArrayOutputStream()
        var index = 0u
        while (index < attachment.chunkCount && out.size().toULong() < minOf(limit.toULong(), attachment.byteSize)) {
            coroutineContext.ensureActive()
            out.write(driveChunk(attachment, index))
            index++
        }
        val bytes = out.toByteArray()
        val keep = minOf(bytes.size.toULong(), attachment.byteSize, limit.toULong()).toInt()
        Prefix(bytes.copyOf(keep), truncated = keep.toULong() < attachment.byteSize)
    }

    class Prefix(val bytes: ByteArray, val truncated: Boolean)

    private fun fetch(attachment: CoreNoteAttachment, index: UInt): ChunkCache.Sealed {
        val path = attachmentChunkPath(session.state.collectionId, attachment.id, index)
        val response = check(send("GET", path, null, emptyList(), attachmentLimits().nonceHeader))
        return ChunkCache.Sealed(attachmentChunkNonce(response.header), response.body)
    }

    private fun open(attachment: CoreNoteAttachment, index: UInt, sealed: ChunkCache.Sealed): ByteArray =
        openAttachmentChunk(
            attachment.adk, attachment.id, session.state.collectionId, index, attachment.chunkCount,
            sealed.nonce, sealed.ciphertext,
        )

    /** One chunk of a drive file, from this device or the server. A kept one that does not open is fetched again. */
    private suspend fun driveChunk(attachment: CoreNoteAttachment, index: UInt, retries: Boolean = true): ByteArray {
        val kept = session.driveChunks
        kept?.get(attachment.id, index.toInt())?.let { sealed ->
            try {
                return open(attachment, index, sealed)
            } catch (_: CoreException) {
                kept.remove(attachment.id, index.toInt())
            }
        }
        if (session.offline) throw NotOnDeviceException()
        val sealed = try {
            if (retries) retrying { fetch(attachment, index) } else fetch(attachment, index)
        } catch (error: ApiError) {
            if (error.isUnreachable) throw NotOnDeviceException(error)
            throw error
        }
        val plaintext = open(attachment, index, sealed)
        kept?.put(attachment.id, index.toInt(), sealed)
        return plaintext
    }

    /** Retries a request the network or the server's rate limit turned away, a few times. */
    private suspend fun <T> retrying(block: () -> T): T {
        var wait = 1_000L
        repeat(RETRIES) {
            try {
                return block()
            } catch (e: ApiError) {
                if (!e.isUnreachable && e.status != 429 && e.status < 500) throw e
            }
            delay(wait)
            wait *= 2
        }
        return block()
    }

    suspend fun delete(attachmentId: String) {
        cache.remove(attachmentId)
        withContext(Dispatchers.IO) {
            sendCore(
                attachmentDeleteRequest(session.state.core(), session.state.collectionId, attachmentId, challenge()),
            )
        }
    }

    /**
     * A fresh single-use challenge. Create, commit and delete are authorised by a
     * device signature over it, so a bearer token alone cannot change what the
     * account stores.
     */
    private fun challenge(): String = sendCore(attachmentChallengeRequest())

    /**
     * Deletes every stored photo older than core's grace period that
     * [referenced] does not name. One that fails to delete is left for the
     * next sweep.
     */
    suspend fun sweepOrphans(referenced: Set<String>, nowSecs: Long): Int = withContext(Dispatchers.IO) {
        val collectionId = session.state.collectionId
        val rows = mutableListOf<AttachmentRow>()
        var cursor = attachmentSweepStart()
        while (true) {
            val page = attachmentSweepPage(cursor, sendCore(attachmentSweepRequest(collectionId, cursor)))
            rows += page.rows
            cursor = page.next ?: break
        }
        attachmentSweepOrphans(rows, referenced.toList(), nowSecs).count { id ->
            runCatching { delete(id) }.isSuccess
        }
    }

    private fun sendCore(request: HttpRequest): String {
        val response = check(
            send(
                request.method.name,
                request.path,
                request.body.takeIf { it.isNotEmpty() },
                request.headers.map { HttpHeader(it.name, it.value) },
            ),
        )
        return response.body.decodeToString()
    }

    private fun send(
        method: String,
        path: String,
        body: ByteArray?,
        headers: List<HttpHeader>,
        readHeader: String? = null,
    ): HttpBytesResponse = try {
        client.requestBytes(method, "${session.state.server}$path", body, headers, readHeader, session.token)
    } catch (t: Throwable) {
        throw transportError(t)
    }

    private fun check(response: HttpBytesResponse): HttpBytesResponse {
        val status = response.status.toInt()
        if (status in 200..299) return response
        val text = response.body.decodeToString()
        val message = runCatching { JSONObject(text).optString("error", text) }.getOrDefault(text)
        throw ApiError(message.ifBlank { "Request failed ($status)" }, status)
    }

    companion object {
        /** This client's own ceiling, as the web's `MAX_ATTACHMENT_SIZE`: a photo is held whole in memory. */
        const val MAX_SIZE = 64 * 1024 * 1024
        private const val RETRIES = 3
        private const val MAX_CACHED_SIZE = 16 * 1024 * 1024

        /** Opened photos, in memory only, so nothing decrypted is written to disk. */
        private val cache = object : LruCache<String, ByteArray>(48 * 1024 * 1024) {
            override fun sizeOf(key: String, value: ByteArray): Int = value.size
        }
    }
}

/** A drive file is needed from the server, which cannot be reached. */
class NotOnDeviceException(cause: Throwable? = null) :
    IOException("This file is not on this device. Try again once you are online.", cause)

/** A file is not the one whose first chunks the server holds. */
class SourceChangedException : IOException("The file changed while it was being uploaded.")

/** A file read in byte ranges, so an upload never holds more than one chunk. */
fun interface ChunkSource {
    fun read(start: Long, end: Long): ByteArray
}

/**
 * One chunk's plaintext: its slice of the file, zero filled to the padded
 * length, so the server does not learn the file's exact size.
 */
internal fun chunkPlaintext(file: ByteArray, range: ChunkRange): ByteArray =
    file.copyOfRange(range.start.toInt(), range.end.toInt()).copyOf(range.len.toInt())

/** The file within what a download decrypted to, refusing any other length. */
internal fun unpadded(attachmentId: String, byteSize: ULong, decrypted: ByteArray): ByteArray {
    val length = attachmentReadLen(attachmentId, byteSize, decrypted.size.toULong()).toInt()
    return if (length == decrypted.size) decrypted else decrypted.copyOf(length)
}

/**
 * The content hash an upload of [source] under [plan] would store, worked out
 * without sending anything, to tell whether the file is stored already.
 */
internal suspend fun contentHashOf(plan: AttachmentPlan, source: ChunkSource): String = withContext(Dispatchers.IO) {
    val digests = attachmentRanges(plan).map { range ->
        coroutineContext.ensureActive()
        attachmentChunkDigest(source.read(range.start.toLong(), range.end.toLong()).copyOf(range.len.toInt()))
    }
    attachmentContentHash(digests)
}
