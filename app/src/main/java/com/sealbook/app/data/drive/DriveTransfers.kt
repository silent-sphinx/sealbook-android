package com.sealbook.app.data.drive

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.sealbook.app.data.api.AttachmentClient
import com.sealbook.app.data.api.ChunkSource
import com.sealbook.app.data.model.DRIVE_FILE_CONTENT_TYPE
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.repository.VaultRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.sealbook_android.newUuid
import uniffi.sealbook_core.AttachmentPlan
import uniffi.sealbook_core.CoreNoteAttachment
import uniffi.sealbook_core.attachmentLimits
import uniffi.sealbook_core.fileAttachmentPlan
import java.io.File
import java.nio.ByteBuffer

enum class TransferState { RUNNING, DONE, FAILED }

/** One upload or download, as the transfers sheet shows it. */
data class DriveTransfer(
    val id: String,
    val name: String,
    val upload: Boolean,
    val done: Int = 0,
    val total: Int = 0,
    val state: TransferState = TransferState.RUNNING,
    val error: String? = null,
) {
    val fraction: Float get() = if (total == 0) 0f else done.toFloat() / total
}

/**
 * Moves drive files in the background of whichever screen is up. Nothing here
 * outlives the process: a transfer interrupted by the app closing leaves its
 * reservation on the server, which the orphan sweep clears, and is started again
 * from the picker.
 */
object DriveTransfers {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<String, Job>()
    private val retries = HashMap<String, () -> Unit>()

    private val _all = MutableStateFlow<List<DriveTransfer>>(emptyList())
    val all: StateFlow<List<DriveTransfer>> = _all.asStateFlow()

    private fun update(id: String, change: (DriveTransfer) -> DriveTransfer) =
        _all.update { list -> list.map { if (it.id == id) change(it) else it } }

    /** Uploads [uri] into [folderId], then writes the file's object once every chunk is in. */
    fun upload(context: Context, session: Session, vault: VaultRepository, uri: Uri, folderId: String): String {
        val resolver = context.applicationContext.contentResolver
        val id = newUuid()
        val meta = describe(resolver, uri)
        _all.update { it + DriveTransfer(id, meta.name, upload = true) }
        // The plan carries the file key, so it lives in memory only and is what a retry reuses.
        var plan: AttachmentPlan? = null
        val run = {
            update(id) { it.copy(state = TransferState.RUNNING, error = null) }
            jobs[id] = scope.launch {
                val client = AttachmentClient(session)
                try {
                    val size = meta.size ?: error("This file's size is not known.")
                    val chosen = plan ?: fileAttachmentPlan(size.toULong()).also { plan = it }
                    val file = client.uploadFile(chosen, uriSource(resolver, uri)) { done, total ->
                        update(id) { it.copy(done = done, total = total) }
                    }
                    val preview = previewOf(resolver, uri, meta, client)
                    vault.put(
                        objectId = id,
                        contentType = DRIVE_FILE_CONTENT_TYPE,
                        plaintext = DriveSerialization.serializeFile(
                            name = meta.name,
                            folderId = folderId,
                            file = CoreNoteAttachment(
                                id = chosen.attachmentId,
                                filename = meta.name,
                                mimeType = meta.mime,
                                byteSize = size.toULong(),
                                width = preview?.second?.width?.toUInt(),
                                height = preview?.second?.height?.toUInt(),
                                adk = chosen.key,
                                contentHash = file.contentHash,
                                chunkSize = chosen.chunkSize,
                                chunkCount = chosen.chunkCount,
                                displayWidth = null,
                                thumbnail = null,
                                extra = "{}",
                            ),
                            preview = preview?.first,
                        ),
                    )
                    vault.refresh()
                    update(id) { it.copy(state = TransferState.DONE) }
                } catch (cancelled: CancellationException) {
                    // A cancel from the sheet gives the reservation back; a lock keeps it for a retry.
                    plan?.let { held -> withContext(NonCancellable) { runCatching { client.delete(held.attachmentId) } } }
                    throw cancelled
                } catch (t: Throwable) {
                    update(id) { it.copy(state = TransferState.FAILED, error = t.message ?: "The upload failed") }
                }
            }
        }
        retries[id] = run
        run()
        return id
    }

    /** Fetches [file] into the private open folder and hands the result to [then] once it is verified. */
    fun download(context: Context, session: Session, file: DriveFile, then: (File) -> Unit): String {
        val app = context.applicationContext
        val attachment = file.file ?: error("This file has no content.")
        val id = newUuid()
        _all.update { it + DriveTransfer(id, file.name, upload = false) }
        val run = {
            update(id) { it.copy(state = TransferState.RUNNING, error = null) }
            jobs[id] = scope.launch {
                val dir = File(openDir(app), id).apply { mkdirs() }
                val target = File(dir, DriveFileNames.forDisk(file.name))
                try {
                    target.outputStream().buffered().use { sink ->
                        AttachmentClient(session).downloadFile(attachment, sink) { done, total ->
                            update(id) { it.copy(done = done, total = total) }
                        }
                    }
                    update(id) { it.copy(state = TransferState.DONE) }
                    withContext(Dispatchers.Main) { then(target) }
                } catch (cancelled: CancellationException) {
                    dir.deleteRecursively()
                    throw cancelled
                } catch (t: Throwable) {
                    // A file that did not verify is never left where something could open it.
                    dir.deleteRecursively()
                    update(id) { it.copy(state = TransferState.FAILED, error = t.message ?: "The download failed") }
                }
            }
        }
        retries[id] = run
        run()
        return id
    }

    fun cancel(id: String) {
        jobs.remove(id)?.cancel()
        retries.remove(id)
        _all.update { list -> list.filterNot { it.id == id } }
    }

    fun retry(id: String) {
        retries[id]?.invoke()
    }

    fun clearFinished() {
        _all.update { list -> list.filter { it.state == TransferState.RUNNING || it.state == TransferState.FAILED } }
    }

    /** Stops everything and removes every decrypted copy, as a lock must. */
    fun onLock(context: Context) {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        retries.clear()
        _all.value = emptyList()
        wipeOpened(context)
    }

    /** Decrypted copies live under the cache, which a backup skips, and nowhere else. */
    fun openDir(context: Context): File =
        File(context.applicationContext.cacheDir, OPEN_DIR).apply { mkdirs() }

    fun wipeOpened(context: Context) {
        File(context.applicationContext.cacheDir, OPEN_DIR).deleteRecursively()
    }

    private const val OPEN_DIR = "drive-open"

    private class Described(val name: String, val size: Long?, val mime: String)

    private fun describe(resolver: ContentResolver, uri: Uri): Described {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        var size: Long? = null
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(0)?.let { name = it }
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
        if (size == null) size = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length.takeIf { n -> n >= 0 } }
        return Described(name, size, resolver.getType(uri) ?: "application/octet-stream")
    }

    private fun uriSource(resolver: ContentResolver, uri: Uri): ChunkSource {
        val pfd = resolver.openFileDescriptor(uri, "r") ?: error("This file cannot be opened.")
        // The stream must own the descriptor: an unreferenced one is closed by the
        // garbage collector, partway through the upload.
        val channel = ParcelFileDescriptor.AutoCloseInputStream(pfd).channel
        return ChunkSource { start, end ->
            val buffer = ByteBuffer.allocate((end - start).toInt())
            var at = start
            while (buffer.hasRemaining()) {
                val read = channel.read(buffer, at)
                if (read < 0) error("The file changed size while it was being uploaded.")
                at += read
            }
            buffer.array()
        }
    }

    private suspend fun previewOf(
        resolver: ContentResolver,
        uri: Uri,
        meta: Described,
        client: AttachmentClient,
    ): Pair<CoreNoteAttachment, DriveThumbnail.Made>? {
        if (!meta.mime.startsWith("image/")) return null
        val made = withContext(Dispatchers.Default) { DriveThumbnail.make(resolver, uri) } ?: return null
        val uploaded = client.upload(made.jpeg)
        val entry = CoreNoteAttachment(
            id = uploaded.plan.attachmentId,
            filename = "preview.jpg",
            mimeType = "image/jpeg",
            byteSize = made.jpeg.size.toULong(),
            width = made.width.toUInt(),
            height = made.height.toUInt(),
            adk = uploaded.plan.key,
            contentHash = uploaded.contentHash,
            chunkSize = uploaded.plan.chunkSize,
            chunkCount = uploaded.plan.chunkCount,
            displayWidth = null,
            thumbnail = null,
            extra = "{}",
        )
        return entry to made
    }

    val maxFileSize: Long get() = attachmentLimits().maxFileSize.toLong()
}
