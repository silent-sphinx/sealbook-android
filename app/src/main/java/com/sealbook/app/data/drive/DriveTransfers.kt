package com.sealbook.app.data.drive

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import com.sealbook.app.data.UnlockRules
import com.sealbook.app.data.api.ApiError
import com.sealbook.app.data.api.AttachmentClient
import com.sealbook.app.data.api.ChunkSource
import com.sealbook.app.data.api.SourceChangedException
import com.sealbook.app.data.api.contentHashOf
import com.sealbook.app.data.model.DEFAULT_DRIVE_FOLDER_ID
import com.sealbook.app.data.model.DRIVE_FILE_CONTENT_TYPE
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.payload.kindOf
import com.sealbook.app.data.repository.VaultRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import uniffi.sealbook_android.newUuid
import uniffi.sealbook_core.CoreNoteAttachment
import uniffi.sealbook_core.CorePayloadKind
import uniffi.sealbook_core.attachmentLimits
import uniffi.sealbook_core.fileAttachmentPlan
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.ByteBuffer
import java.time.Instant
import kotlin.coroutines.coroutineContext

enum class TransferState { QUEUED, RUNNING, PAUSED, DONE, SKIPPED, FAILED }

/** One upload or download, as the transfers sheet shows it. */
data class DriveTransfer(
    val id: String,
    val name: String,
    val upload: Boolean,
    val done: Int = 0,
    val total: Int = 0,
    val state: TransferState = TransferState.RUNNING,
    val error: String? = null,
    /** The name an upload was stored under, when its own was taken. */
    val storedAs: String? = null,
    /** A download that is only to be opened, rather than saved. */
    val opens: Boolean = false,
    val canRetry: Boolean = true,
    /** Running, but waiting for the server to be reached. */
    val stalled: Boolean = false,
) {
    val fraction: Float get() = if (total == 0) 0f else done.toFloat() / total
    val finished: Boolean get() = state == TransferState.DONE || state == TransferState.SKIPPED
    val failed: Boolean get() = state == TransferState.FAILED
    val paused: Boolean get() = state == TransferState.PAUSED
    val active: Boolean get() = state == TransferState.QUEUED || state == TransferState.RUNNING
}

/** What the line above the transfers says and offers. */
data class TransferSummary(
    val text: String,
    val canRetryAll: Boolean,
    /** Whether anything is waiting or running, so that clearing the list stops it. */
    val active: Boolean,
    /** Whether clearing the list gives up an upload, which is asked about first. */
    val dropsUploads: Boolean,
) {
    companion object {
        fun of(transfers: List<DriveTransfer>): TransferSummary {
            fun part(what: String, of: List<DriveTransfer>): String? {
                if (of.isEmpty()) return null
                val failed = of.count { it.failed }
                val paused = of.count { it.paused }
                return "${of.size} $what${if (of.size == 1) "" else "s"}" +
                    (if (paused > 0) ", $paused paused" else "") + if (failed > 0) ", $failed failed" else ""
            }
            val (finished, open) = transfers.partition { it.finished }
            val (uploads, downloads) = open.partition { it.upload }
            return TransferSummary(
                text = listOfNotNull(
                    part("upload", uploads),
                    part("download", downloads),
                    finished.size.takeIf { it > 0 }?.let { "$it finished" },
                ).joinToString(" · "),
                canRetryAll = transfers.any(::retriedWithAll),
                active = open.any { it.active },
                dropsUploads = uploads.isNotEmpty(),
            )
        }

        /** Downloads to be opened are left out, or they would all open at once. */
        fun retriedWithAll(transfer: DriveTransfer): Boolean =
            (transfer.failed || transfer.paused) && transfer.canRetry && !transfer.opens
    }
}

/**
 * Moves drive files in the background of whichever screen is up.
 *
 * An upload is saved as it joins the queue, so one that a lock or the end of the
 * process interrupts carries on after the next unlock, from the chunks the server
 * already holds. Downloads are not saved.
 *
 * Uploads wait their turn by [UploadQueue]'s rule. One whose folder already holds
 * the same name and content is skipped, and one whose name is taken there is
 * numbered as it is written.
 */
object DriveTransfers {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Guards [jobs], [retries] and [waiting], which the main thread and finished jobs both change. */
    private val lock = Any()
    private val jobs = HashMap<String, Job>()
    private val retries = HashMap<String, () -> Unit>()

    /** Queued uploads in the order they were picked, with what starts each. */
    private val waiting = LinkedHashMap<String, Pair<UploadSlot, () -> Job>>()
    private val runningUploads = HashMap<String, UploadSlot>()

    /** Every upload still to finish, waiting, running or failed. One that is not here has been stopped. */
    private val records = HashMap<String, UploadRecord>()

    /** Uploads whose drive file has been handed to the vault, so what they stored is no longer theirs to delete. */
    private val written = HashSet<String>()

    /** The lasting permission of each folder being read, and of a file about to be queued. */
    private val listings = HashMap<String, String>()

    /** Uploads told to stop, which may not have noticed yet. */
    private val stopping = ArrayList<Job>()

    /** The session the uploads run under, and the one whose saved uploads have been picked up. */
    private var owner: Session? = null
    private var resumed: Session? = null

    /** One at a time and in order, so that a save never lands after the delete that follows it. */
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private lateinit var resolver: ContentResolver
    private lateinit var store: UploadStore

    /** Counts the reasons to think the server can be reached again. */
    private val chances = MutableStateFlow(0)

    /** Paused by Android rather than by the person, so they go on when the app is next opened. */
    private var pausedUntilOpened = false

    private var locked = false
    private val _awaitingUnlock = MutableStateFlow<Int?>(null)
    /** How many uploads the last lock stopped that an unlock will carry on. Null until this run of the app knows. */
    val awaitingUnlock: StateFlow<Int?> = _awaitingUnlock.asStateFlow()

    fun init(context: Context) {
        val app = context.applicationContext
        resolver = app.contentResolver
        app.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = tryServerAgain()
            },
        )
        store = UploadStore(File(app.noBackupFilesDir, UploadStore.DIR), KeystoreSealing(app))
    }

    private val _all = MutableStateFlow<List<DriveTransfer>>(emptyList())
    val all: StateFlow<List<DriveTransfer>> = _all.asStateFlow()

    /** Downloads of several files that are under way, with how each has gone so far. */
    private val exports = HashMap<String, ExportResult>()

    private val _exported = MutableStateFlow<ExportResult?>(null)
    /** How the last download of several files went, until it is dismissed. */
    val exported: StateFlow<ExportResult?> = _exported.asStateFlow()

    private val _leftOut = MutableStateFlow(LeftOut())
    val leftOut: StateFlow<LeftOut> = _leftOut.asStateFlow()

    fun dismissExported() { _exported.value = null }

    fun dismissLeftOut() { _leftOut.value = LeftOut() }

    private fun update(id: String, change: (DriveTransfer) -> DriveTransfer) =
        _all.update { list -> list.map { if (it.id == id) change(it) else it } }

    /** Starts every waiting upload that can run beside those running now. */
    private fun pump(): Unit = synchronized(lock) {
        while (true) {
            val slot = UploadQueue.next(waiting.values.map { it.first }, runningUploads.values.toList()) ?: break
            val start = waiting.remove(slot.id)!!.second
            runningUploads[slot.id] = slot
            update(slot.id) { it.copy(state = TransferState.RUNNING, error = null) }
            val job = start()
            jobs[slot.id] = job
            job.invokeOnCompletion {
                synchronized(lock) {
                    // One stopped by a lock may end after it was started again.
                    if (runningUploads[slot.id] === slot) runningUploads.remove(slot.id)
                    if (jobs[slot.id] === job) jobs.remove(slot.id)
                }
                pump()
            }
        }
    }

    /**
     * Uploads every file under the picked folder [tree] into [folderId], in folders
     * of the same names. Its own row lasts while the folder is being read.
     */
    fun uploadFolder(session: Session, vault: VaultRepository, tree: Uri, folderId: String) {
        claim(session)
        val id = newUuid()
        val grant = takeGrant(tree)
        val run = {
            update(id) { it.copy(state = TransferState.RUNNING, error = null) }
            synchronized(lock) {
                jobs[id] = scope.launch {
                    try {
                        val picked = DocumentFolders.list(resolver, tree)
                        update(id) { it.copy(name = picked.name) }
                        if (picked.folders.isEmpty() && picked.files.isEmpty()) {
                            picked.unreadable.firstOrNull()?.let { error("This folder could not be read: ${it.reason}") }
                        }
                        val ids = vault.makeFolders(picked, folderId.takeIf { it != DEFAULT_DRIVE_FOLDER_ID })
                        val leftOut = picked.unreadable.toMutableList()
                        val folderJob = coroutineContext.job
                        for (file in picked.files) {
                            folderJob.ensureActive()
                            try {
                                upload(session, vault, file.uri, ids.getValue(file.path.dropLast(1)), grant) { folderJob.isActive }
                            } catch (error: RuntimeException) {
                                if (error is CancellationException) throw error
                                leftOut += LeftOutItem(file.path, DocumentFolders.reasonOf(error))
                            } catch (error: IOException) {
                                leftOut += LeftOutItem(file.path, DocumentFolders.reasonOf(error))
                            }
                        }
                        synchronized(lock) {
                            folderJob.ensureActive()
                            _leftOut.update { it.plus(picked.name, leftOut) }
                            forget(id)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (t: Throwable) {
                        update(id) { it.copy(state = TransferState.FAILED, error = t.message ?: "The folder could not be uploaded") }
                    }
                }
            }
        }
        synchronized(lock) {
            retries[id] = run
            grant?.let { listings[id] = it }
        }
        _all.update { it + DriveTransfer(id, DocumentFolders.roughName(tree), upload = true) }
        run()
    }

    /** Uploads each of [uris] into [folderId]. */
    fun uploadFiles(session: Session, vault: VaultRepository, uris: List<Uri>, folderId: String) {
        claim(session)
        val picking = newUuid()
        scope.launch {
            for (uri in uris) {
                val grant = takeGrant(uri)
                // Until the upload is queued, nothing else says that the permission is in use.
                synchronized(lock) { grant?.let { listings[picking] = it } }
                try {
                    upload(session, vault, uri, folderId, grant)
                } catch (error: RuntimeException) {
                    refuse(uri.lastPathSegment ?: "File", uploadError(error))
                } catch (error: IOException) {
                    refuse(uri.lastPathSegment ?: "File", uploadError(error))
                }
                synchronized(lock) { listings.remove(picking) }
                releaseGrant(grant)
            }
        }
    }

    /** Shows an upload that cannot be started. */
    private fun refuse(name: String, why: String) = _all.update {
        it + DriveTransfer(newUuid(), name, upload = true, state = TransferState.FAILED, error = why, canRetry = false)
    }

    /**
     * Queues [uri] to go into [folderId]. [wanted] is asked as it joins the queue,
     * so that a folder's files stop joining once the folder is cancelled.
     */
    private fun upload(
        session: Session,
        vault: VaultRepository,
        uri: Uri,
        folderId: String,
        grant: String?,
        wanted: () -> Boolean = { true },
    ) {
        val meta = describe(resolver, uri)
        val size = meta.size
        if (size == null || size > maxFileSize) {
            val why = if (size == null) "This file's size is not known." else "This file is larger than 4 GiB, the most that can be uploaded."
            synchronized(lock) { if (wanted() && owner === session) refuse(meta.name, why) }
            return
        }
        val record = UploadRecord(
            id = newUuid(),
            accountId = session.state.accountId,
            uri = uri.toString(),
            grant = grant,
            folderId = folderId,
            name = meta.name,
            mime = meta.mime,
            modifiedAt = meta.modifiedAt,
            plan = fileAttachmentPlan(size.toULong()),
        )
        synchronized(lock) {
            // Locked since it was picked.
            if (!wanted() || owner !== session) return
            enqueue(session, vault, record)
        }
        scope.launch(disk) { save(record.id) }
    }

    /** Called with [lock] held. */
    private fun enqueue(session: Session, vault: VaultRepository, record: UploadRecord) {
        val id = record.id
        records[id] = record
        val slot = UploadSlot(id, record.folderId, record.name, record.plan.chunkCount.toInt())
        val start = {
            scope.launch {
                awaitStopped()
                send(session, vault, id)
            }
        }
        val queue = {
            synchronized(lock) { waiting[id] = slot to start }
            update(id) { it.copy(state = TransferState.QUEUED, error = null) }
            pump()
        }
        _all.update {
            it + DriveTransfer(id, record.name, upload = true, total = slot.chunks, state = TransferState.QUEUED)
        }
        retries[id] = queue
        queue()
    }

    /**
     * Carries on with the uploads an earlier session or run of the app left. [vault]
     * must have read the server, as what the drive holds decides what is still to do.
     */
    suspend fun resume(session: Session, vault: VaultRepository) {
        claim(session)
        tryServerAgain()
        if (synchronized(lock) { resumed === session }) return
        awaitStopped()
        val (saved, foreign) = withContext(disk) { store.load() }.partition { it.accountId == session.state.accountId }
        foreign.forEach(::deleteSaved)
        val held = resolver.persistedUriPermissions.map { it.uri.toString() }
        synchronized(lock) {
            if (owner !== session || resumed === session) return
            resumed = session
            saved.filter { it.id !in records }.forEach { enqueue(session, vault, it) }
        }
        // Left by a folder whose reading was cut short.
        held.forEach(::releaseGrant)
    }

    /** Waits for uploads told to stop. One still finishing a request would otherwise run beside its own resumption. */
    private suspend fun awaitStopped() = synchronized(lock) {
        stopping.removeAll { it.isCompleted }
        stopping.toList()
    }.joinAll()

    private fun tryServerAgain() = chances.update { it + 1 }

    /** Makes [session] the one uploads run under, stopping any of a session that was never locked. */
    private fun claim(session: Session) = synchronized(lock) {
        if (owner === session) return@synchronized
        stopUploads()
        owner = session
    }

    /** Stops every upload and takes it off the list, but keeps it saved. Called with [lock] held. */
    private fun stopUploads() {
        val ids = _all.value.filter { it.upload }.mapTo(HashSet()) { it.id }
        waiting.clear()
        runningUploads.clear()
        retries.keys.removeAll(ids)
        ids.mapNotNull { jobs.remove(it) }.forEach {
            it.cancel()
            stopping += it
        }
        records.clear()
        written.clear()
        listings.clear()
        owner = null
        resumed = null
        _all.update { list -> list.filterNot { it.upload } }
    }

    /** Every attachment an unfinished upload may have at the server, which nothing in the vault names yet. */
    suspend fun attachmentIds(): Set<String> {
        val saved = withContext(disk) { store.load() }
        return (saved + synchronized(lock) { records.values.toList() }).flatMapTo(HashSet()) { it.attachmentIds }
    }

    /** Forgets every saved upload, for a device that is signing out. */
    fun forgetSaved() {
        synchronized(lock) { stopUploads() }
        scope.launch(disk) {
            store.clear()
            _awaitingUnlock.value = 0
            resolver.persistedUriPermissions.forEach { releaseGrant(it.uri.toString()) }
        }
    }

    /** Changes an upload's record, or ends the coroutine that asked if the upload has been stopped. */
    private fun change(id: String, edit: (UploadRecord) -> UploadRecord): UploadRecord = synchronized(lock) {
        val record = records[id] ?: throw CancellationException("The upload was stopped.")
        edit(record).also { records[id] = it }
    }

    /**
     * Stores the record as it now is. Runs on [disk]. A failure only means that the
     * upload does not outlive the app, so it goes on.
     */
    private fun save(id: String) {
        val record = synchronized(lock) { records[id] }?.takeIf { it.grant != null } ?: return
        try {
            store.save(record)
        } catch (error: IOException) {
            Log.w("SealbookDrive", "an upload could not be saved", error)
        }
    }

    private fun deleteSaved(record: UploadRecord) {
        scope.launch(disk) { store.delete(record.id) }
        releaseGrant(record.grant)
    }

    /** Drops the record of an upload with nothing more to do. */
    private fun settle(id: String): UploadRecord? {
        val record = synchronized(lock) {
            written.remove(id)
            records.remove(id)
        }
        record?.let(::deleteSaved)
        return record
    }

    /**
     * Keeps access to [uri] past this run of the app, and gives it back as a string.
     * Null when its provider does not allow that, or when Android would drop an older
     * one to make room.
     */
    private fun takeGrant(uri: Uri): String? {
        val held = resolver.persistedUriPermissions
        if (held.none { it.uri == uri && it.isReadPermission }) {
            if (held.size >= MAX_GRANTS) return null
            try {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
                return null
            }
        }
        return uri.toString()
    }

    /** Gives up a permission once no upload reads under it. */
    private fun releaseGrant(grant: String?) {
        if (grant == null) return
        synchronized(lock) { if (grant in listings.values || records.values.any { it.grant == grant }) return }
        try {
            resolver.releasePersistableUriPermission(Uri.parse(grant), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // Already gone, as when the file was deleted.
        }
    }

    /** Runs one upload, for as long as it takes to reach the server. */
    private suspend fun send(session: Session, vault: VaultRepository, id: String) {
        var misses = 0
        while (true) {
            val seen = chances.value
            val sent = change(id) { it }.digests.size
            try {
                // It has no token until it signs in, and only then is it known what the drive holds.
                if (!session.offline) return sendOnce(AttachmentClient(session), vault, id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                // One stopped meanwhile may have been started again, and the row is no longer its own.
                coroutineContext.ensureActive()
                if (error !is ApiError || !error.isUnreachable) {
                    update(id) { it.copy(state = TransferState.FAILED, error = uploadError(error)) }
                    return
                }
            }
            if (change(id) { it }.digests.size > sent) misses = 0
            update(id) { it.copy(stalled = true) }
            withTimeoutOrNull(UnlockRules.reconnectDelayMs(misses++)) { chances.first { it != seen } }
            update(id) { it.copy(stalled = false) }
        }
    }

    /** Carries an upload on from wherever it had got to. */
    private suspend fun sendOnce(client: AttachmentClient, vault: VaultRepository, id: String) {
        // Written just before the app closed, or queued by a write that then failed.
        if (vault.state.value.let { state -> (state.objects + state.trash.objects).any { it.id == id } }) {
            settle(id)
            forget(id)
            return
        }
        var record = change(id) { it }
        if (record.stored == null || !record.attachmentIds.all { client.isStored(it) }) {
            record = store(client, vault, id) ?: return
        }
        val stored = checkNotNull(record.stored)
        val entry = CoreNoteAttachment(
            id = record.plan.attachmentId,
            filename = record.name,
            mimeType = record.mime,
            byteSize = record.plan.byteSize,
            width = stored.preview?.width,
            height = stored.preview?.height,
            adk = record.plan.key,
            contentHash = stored.contentHash,
            chunkSize = record.plan.chunkSize,
            chunkCount = record.plan.chunkCount,
            displayWidth = null,
            thumbnail = null,
            extra = "{}",
        )
        val storedAs = driveNaming.withLock {
            val name = DriveNames.forNewFile(vault.driveNames(), id, record.name, record.folderId)
            withContext(NonCancellable) {
                // Once its object is queued the file is in the drive, so a cancel must not delete the content.
                synchronized(lock) {
                    change(id) { it }
                    written += id
                }
                vault.put(
                    objectId = id,
                    contentType = DRIVE_FILE_CONTENT_TYPE,
                    plaintext = DriveSerialization.serializeFile(
                        name = name,
                        folderId = record.folderId,
                        file = entry,
                        preview = stored.preview,
                        modifiedAt = record.modifiedAt,
                    ),
                )
                settle(id)
            }
            name
        }
        vault.refresh()
        // The file shows in its folder now, so its row only stays to say it was renamed.
        if (storedAs == record.name.trim()) {
            forget(id)
        } else {
            update(id) { it.copy(state = TransferState.DONE, storedAs = storedAs) }
        }
    }

    /** Sends the file and its preview. Null when the folder already holds the file. */
    private suspend fun store(client: AttachmentClient, vault: VaultRepository, id: String): UploadRecord? {
        val uri = Uri.parse(change(id) { it.copy(stored = null) }.uri)
        val meta = describe(resolver, uri)
        var record = change(id) { it.copy(modifiedAt = meta.modifiedAt ?: it.modifiedAt) }
        if (meta.size != null && meta.size.toULong() != record.plan.byteSize) record = startOver(client, record, meta.size)
        if (alreadyStored(vault, uri, record)) {
            settle(id)?.takeIf { it.digests.isNotEmpty() }?.let { release(client, it) }
            update(id) { it.copy(state = TransferState.SKIPPED) }
            return null
        }
        val content = try {
            sendContent(client, uri, record)
        } catch (_: SourceChangedException) {
            val size = describe(resolver, uri).size ?: record.plan.byteSize.toLong()
            sendContent(client, uri, startOver(client, record, size))
        }
        val preview = previewOf(resolver, uri, record.mime, client)
        return change(id) { it.copy(stored = StoredUpload(content.contentHash, preview)) }
            .also { withContext(disk) { save(id) } }
    }

    private suspend fun sendContent(client: AttachmentClient, uri: Uri, record: UploadRecord): AttachmentClient.Uploaded {
        val id = record.id
        return client.uploadFile(
            record.plan,
            uriSource(resolver, uri),
            sent = record.digests,
            onSending = { index, digest ->
                change(id) { it.withDigest(index, digest) }
                // A file of one chunk has nothing to resume from.
                if (record.plan.chunkCount > 1u) withContext(disk) { save(id) }
            },
        ) { done, total -> update(id) { it.copy(done = done, total = total) } }
    }

    /** Gives a file that has changed a new plan, as the chunks already sent are not its own. */
    private suspend fun startOver(client: AttachmentClient, old: UploadRecord, size: Long): UploadRecord {
        val fresh = change(old.id) { it.copy(plan = fileAttachmentPlan(size.toULong()), digests = emptyList(), stored = null) }
        withContext(disk) { save(old.id) }
        // Even with no digest noted, as one chunk's is not saved and may be all that was sent.
        release(client, old)
        return fresh
    }

    /** Gives back what an upload holds at the server. The orphan sweep finds anything this misses. */
    private suspend fun release(client: AttachmentClient, record: UploadRecord) {
        for (attachment in record.attachmentIds) {
            try {
                client.delete(attachment)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("SealbookDrive", "an upload's content was left for the sweep", error)
            }
        }
    }

    /** What a failed upload says. A file that could not be read keeps its own reason. */
    internal fun uploadError(error: Throwable): String = when {
        error is ApiError && error.isUnreachable -> "The server could not be reached. Try again once you are online."
        error is SecurityException || error is FileNotFoundException ->
            "This file can no longer be read. It may have been moved or deleted."
        else -> error.message ?: "The upload failed"
    }

    /** Whether the record's folder holds this file already, under its name or a numbered one. */
    private suspend fun alreadyStored(vault: VaultRepository, uri: Uri, record: UploadRecord): Boolean {
        val state = vault.state.value
        val folders = HashSet<String>()
        val files = state.objects.mapNotNull { obj ->
            when (kindOf(obj.contentType, obj.payload)) {
                CorePayloadKind.DRIVE_FOLDER -> { folders += obj.id; null }
                CorePayloadKind.DRIVE_FILE -> vault.parsed.of("driveFile", obj) { DriveSerialization.parseFile(it.id, it.payload) }
                else -> null
            }
        }
        val plan = record.plan
        val hashes = DriveDuplicates.candidates(files, folders, record.folderId, record.name, plan.byteSize.toLong(), plan.chunkSize)
        return hashes.isNotEmpty() && contentHashOf(plan, uriSource(resolver, uri)) in hashes
    }

    /**
     * Fetches [file] into the private open folder and, once it is verified, hands
     * it to [deliver] on this background thread. The transfer is done only once
     * [deliver] returns, and fails with its message if it throws. One that [opens]
     * the file leaves the list by itself.
     */
    fun download(
        context: Context,
        session: Session,
        file: DriveFile,
        opens: Boolean = false,
        deliver: suspend (File) -> Unit,
    ) {
        val id = newUuid()
        _all.update { it + DriveTransfer(id, file.name, upload = false, opens = opens) }
        val run: () -> Unit = { fetch(context, session, id, file, leaves = opens, deliver) }
        synchronized(lock) { retries[id] = run }
        run()
    }

    /**
     * Saves files and folders of [tree] into the picked folder [destination], one
     * file at a time. A file that fails stays in the list to be retried, and the
     * rest go on.
     */
    fun export(context: Context, session: Session, tree: DriveTree, ids: Collection<String>, destination: Uri) {
        val plan = ExportPlan.of(tree, ids)
        if (plan.files.isEmpty() && plan.folders.isEmpty()) return
        val into = DocumentFolders.Destination(context.applicationContext.contentResolver, destination)
        val export = newUuid()
        val files = plan.files.map { (path, file) ->
            val id = newUuid()
            Triple(id, path, tree.file(file)!!)
        }
        dismissExported()
        synchronized(lock) {
            exports[export] = ExportResult(total = files.size)
            _all.update { list -> list + files.map { (id, _, file) -> DriveTransfer(id, file.name, upload = false, state = TransferState.QUEUED) } }
            val starts = files.associate { (id, path, file) ->
                id to { fetch(context, session, id, file, leaves = true) { copy -> saveInto(into, path, copy) } }
            }
            starts.forEach { (id, start) -> retries[id] = { start() } }
            jobs[export] = scope.launch {
                for (folder in plan.folders) {
                    ensureActive()
                    val made = runCatching { into.folder(folder) }.isSuccess
                    count(export) { if (made) it.copy(foldersMade = it.foldersMade + 1) else it.copy(foldersFailed = it.foldersFailed + 1) }
                }
                for ((id, start) in starts) {
                    val fetching = synchronized(lock) {
                        ensureActive()
                        // Taken off the list while it waited.
                        if (id in retries) start() else null
                    }
                    fetching?.join()
                    val saved = fetching?.takeUnless { it.isCancelled }?.await()
                    count(export) {
                        when (saved) {
                            true -> it.copy(saved = it.saved + 1)
                            false -> it.copy(failed = it.failed + 1)
                            null -> it.copy(total = it.total - 1)
                        }
                    }
                }
                synchronized(lock) {
                    jobs.remove(export)
                    exports.remove(export)?.let { _exported.value = it.takeUnless { files.isNotEmpty() && it.total == 0 } }
                }
            }
        }
    }

    private fun count(export: String, change: (ExportResult) -> ExportResult) = synchronized(lock) {
        exports[export]?.let { exports[export] = change(it) }
    }

    private fun saveInto(into: DocumentFolders.Destination, path: FolderPath, copy: File) = try {
        into.save(path, copy)
    } finally {
        copy.parentFile?.deleteRecursively()
    }

    /** Runs one download, and gives whether it was delivered. One that [leaves] goes from the list once it is. */
    private fun fetch(
        context: Context,
        session: Session,
        id: String,
        file: DriveFile,
        leaves: Boolean,
        deliver: suspend (File) -> Unit,
    ): Deferred<Boolean> {
        val app = context.applicationContext
        update(id) { it.copy(state = TransferState.RUNNING, error = null) }
        return synchronized(lock) {
            scope.async {
                val dir = File(openDir(app), id).apply { mkdirs() }
                val target = File(dir, DriveFileNames.forDisk(file.name))
                try {
                    val attachment = checkNotNull(file.file) { "This file has no content." }
                    target.outputStream().buffered().use { sink ->
                        AttachmentClient(session).downloadFile(attachment, sink) { done, total ->
                            update(id) { it.copy(done = done, total = total) }
                        }
                    }
                    deliver(target)
                    if (leaves) forget(id) else update(id) { it.copy(state = TransferState.DONE) }
                    true
                } catch (cancelled: CancellationException) {
                    dir.deleteRecursively()
                    throw cancelled
                } catch (t: Throwable) {
                    // A file that did not verify is never left where something could open it.
                    dir.deleteRecursively()
                    coroutineContext.ensureActive()
                    update(id) { it.copy(state = TransferState.FAILED, error = t.message ?: "The download failed") }
                    false
                }
            }.also { jobs[id] = it }
        }
    }

    /** Drops a transfer that has ended, with what would start it again. */
    private fun forget(id: String) {
        val grant = synchronized(lock) {
            retries.remove(id)
            jobs.remove(id)
            listings.remove(id)
        }
        releaseGrant(grant)
        _all.update { list -> list.filterNot { it.id == id } }
    }

    fun cancel(id: String) {
        val (job, grant) = synchronized(lock) {
            waiting.remove(id)
            retries.remove(id)
            abandon(listOfNotNull(records[id]), listOfNotNull(jobs[id]) + stopping)
            jobs.remove(id) to listings.remove(id)
        }
        job?.cancel()
        releaseGrant(grant)
        _all.update { list -> list.filterNot { it.id == id } }
    }

    /**
     * Forgets [dropped], and once [running] have ended deletes what they had at the
     * server. Called with [lock] held.
     */
    private fun abandon(dropped: List<UploadRecord>, running: List<Job>): Job {
        val session = owner
        // Most of a long queue never reached the server, and each delete counts against its rate limit.
        val unwritten = dropped.filter { it.id !in written && it.digests.isNotEmpty() }
        dropped.forEach { settle(it.id) }
        return scope.launch {
            running.joinAll()
            if (session != null && !session.offline) unwritten.forEach { release(AttachmentClient(session), it) }
        }
    }

    fun retry(id: String) {
        synchronized(lock) { retries[id] }?.invoke()
    }

    /**
     * Stops everything under way and keeps it in the list to be started again: an
     * upload from where it had got to, a download from the beginning.
     */
    fun pause(untilOpened: Boolean = false): Unit = synchronized(lock) {
        val ids = _all.value.filter { it.active }.mapTo(HashSet()) { it.id }
        waiting.clear()
        runningUploads.clear()
        (ids + exports.keys).mapNotNull { jobs.remove(it) }.forEach {
            it.cancel()
            stopping += it
        }
        exports.values.lastOrNull()?.let { _exported.value = it.copy(stopped = true) }
        exports.clear()
        pausedUntilOpened = untilOpened
        _all.update { list -> list.map { if (it.id in ids) it.copy(state = TransferState.PAUSED, stalled = false) else it } }
    }

    /** Starts what Android paused, and tries the server at once for anything waiting for it. */
    fun onAppShown() {
        tryServerAgain()
        val paused = synchronized(lock) { pausedUntilOpened.also { pausedUntilOpened = false } }
        if (paused) _all.value.filter { it.paused }.forEach { retry(it.id) }
    }

    /** Tries every failed upload and save again. */
    fun retryAll() = _all.value.filter(TransferSummary.Companion::retriedWithAll).forEach { retry(it.id) }

    /** Stops what is waiting or running and empties the list. The job ends once the server has been told. */
    fun cancelAll(): Job = synchronized(lock) {
        val running = jobs.values + stopping
        abandon(records.values.toList(), running).also {
            waiting.clear()
            listings.clear()
            stopRest()
        }
    }

    /** Stops every job that is left and empties the list. Called with [lock] held. */
    private fun stopRest() {
        retries.clear()
        // Under the lock, so that a folder being read cannot add another file afterwards.
        jobs.values.toList().also { jobs.clear() }.forEach { it.cancel() }
        exports.values.lastOrNull()?.let { _exported.value = it.copy(stopped = true) }
        exports.clear()
        _all.value = emptyList()
    }

    /**
     * Stops everything, keeping the uploads for the next unlock, and removes every
     * decrypted copy. The job ends once nothing is using the session any more.
     */
    fun onLock(context: Context): Job {
        val (running, failed) = synchronized(lock) {
            locked = true
            (jobs.values + stopping) to _all.value.filter { it.failed }.mapTo(HashSet()) { it.id }.also {
                stopUploads()
                stopRest()
            }
        }
        dismissExported()
        dismissLeftOut()
        wipeOpened(context)
        // Counted from disk, as an unlock without the server never picked the saved ones up.
        scope.launch(disk) {
            val left = (store.ids() - failed).size
            synchronized(lock) { if (locked) _awaitingUnlock.value = left }
        }
        return scope.launch { running.joinAll() }
    }

    fun onUnlock() = synchronized(lock) {
        locked = false
        _awaitingUnlock.value = 0
    }

    /** Decrypted copies live under the cache, which a backup skips, and nowhere else. */
    fun openDir(context: Context): File =
        File(context.applicationContext.cacheDir, OPEN_DIR).apply { mkdirs() }

    fun wipeOpened(context: Context) {
        File(context.applicationContext.cacheDir, OPEN_DIR).deleteRecursively()
    }

    private const val OPEN_DIR = "drive-open"

    /** Below what Android keeps for one app, which was 128 before Android 11. Past that it drops the oldest. */
    private val MAX_GRANTS = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) 500 else 120

    private class Described(val name: String, val size: Long?, val mime: String, val modifiedAt: String?)

    private fun describe(resolver: ContentResolver, uri: Uri): Described {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        var size: Long? = null
        var modified: Long? = null
        // Every column is asked for, since a provider may refuse to be asked for one it lacks.
        resolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                fun column(name: String) = c.getColumnIndex(name).takeIf { it >= 0 && !c.isNull(it) }
                column(OpenableColumns.DISPLAY_NAME)?.let { c.getString(it) }?.let { name = it }
                column(OpenableColumns.SIZE)?.let { size = c.getLong(it) }
                column(DocumentsContract.Document.COLUMN_LAST_MODIFIED)?.let { modified = c.getLong(it) }
            }
        }
        if (size == null) size = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length.takeIf { n -> n >= 0 } }
        return Described(name, size, resolver.getType(uri) ?: "application/octet-stream", modifiedStamp(modified))
    }

    /** A provider's last-modified time as a stamp, where 0 means it does not know. */
    internal fun modifiedStamp(millis: Long?): String? =
        millis?.takeIf { it > 0 }?.let { Instant.ofEpochSecond(it / 1000).toString() }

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
        mime: String,
        client: AttachmentClient,
    ): CoreNoteAttachment? {
        if (!mime.startsWith("image/")) return null
        val made = withContext(Dispatchers.Default) { DriveThumbnail.make(resolver, uri) } ?: return null
        val uploaded = client.upload(made.jpeg)
        return CoreNoteAttachment(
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
    }

    val maxFileSize: Long get() = attachmentLimits().maxFileSize.toLong()
}
