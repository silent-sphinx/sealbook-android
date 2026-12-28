package com.sealbook.app.data.repository

import android.util.Log
import com.sealbook.app.data.TrashRules
import com.sealbook.app.data.TrashState
import com.sealbook.app.data.TrashSweep
import com.sealbook.app.data.api.ApiError
import com.sealbook.app.data.api.AttachmentSweep
import com.sealbook.app.data.api.FlushStop
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.api.VaultClient
import com.sealbook.app.data.devices.DeviceLabels
import com.sealbook.app.data.drive.DriveTransfers
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.model.VaultObject
import com.sealbook.app.data.offline.MemoryOfflineStore
import com.sealbook.app.data.offline.OfflineQueue
import com.sealbook.app.data.offline.Queued
import com.sealbook.app.reminders.ReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import uniffi.sealbook_core.FailedWrite
import uniffi.sealbook_core.LocalObject
import uniffi.sealbook_core.outboxPush
import uniffi.sealbook_core.outboxSettle

/** Writes per [VaultRepository.putAll] call for an import, so progress still moves. */
const val BULK_CHUNK = 100

private const val REMINDER_DEBOUNCE_MS = 500L

/** The decrypted collection the screens share, and how it was obtained. */
data class VaultState(
    val objects: List<VaultObject> = emptyList(),
    val isLoading: Boolean = true,
    /**
     * True once there is something to show: this device's vault copy or a
     * completed read. An empty vault then reads as empty rather than loading.
     */
    val loaded: Boolean = false,
    /**
     * True once this session has read the server. A write decided from
     * [objects], such as creating a missing default, waits for it, since the
     * vault copy may predate what another device has written since.
     */
    val synced: Boolean = false,
    /** True while the session that opened from the vault copy signs in behind it. */
    val connecting: Boolean = false,
    /** The last load's failure, formatted per screen by the caller. */
    val error: Throwable? = null,
    /** Whether the session holds no connection, so writes only queue. */
    val offline: Boolean = false,
    /** True when the last sync of a session that is not [offline] got no answer from the server. */
    val unreachable: Boolean = false,
    /** Writes queued on this device and not yet sent. */
    val pending: Int = 0,
    /** Writes the server refused, kept until retried or discarded. */
    val failed: List<FailedWrite> = emptyList(),
    /** Set when a flush was refused for an expired session. */
    val signInNeeded: Boolean = false,
    /** What is in the trash, left out of [objects]. */
    val trash: TrashState = TrashState(),
)

/**
 * The vault, read and decrypted once and shared by every screen.
 *
 * Every write is queued on this device first and sent at once when the session
 * is online, so offline and online edits share one set of conflict rules. The
 * screens list this device's vault copy with the queue laid over it.
 *
 * One session, one repository: [VaultStore] keeps it alive for as long as the
 * session is, independent of any single screen.
 */
class VaultRepository(val session: Session) {

    private val store = session.offlineStore ?: MemoryOfflineStore()
    private val vault = VaultClient(SealbookApi(), session, store)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Lazy, so the stored copy is decrypted on the IO scope rather than the screen's thread. */
    val queue by lazy { OfflineQueue(store) }

    /** Shared by every screen's mapping, so each object is parsed once per payload. */
    val parsed = ParseMemo()
    private val slots = ConcurrentHashMap<String, MapperSlot>()

    /** A mapper whose last result survives its screen, keyed by [key]. */
    fun <T : Any> mapper(key: String, map: (List<VaultObject>) -> T): ObjectsMapper<T> =
        ObjectsMapper(slots.getOrPut(key) { MapperSlot() }, map)

    private val _state = MutableStateFlow(VaultState(offline = session.offline))
    val state: StateFlow<VaultState> = _state.asStateFlow()

    /** What a flush has to tell the person. */
    val notices: Flow<String> = flow { emitAll(queue.notices) }.flowOn(Dispatchers.IO)

    private val listing = Any()
    private var started = false
    /** One read at a time; one asked for meanwhile, by a write or a reconnect, runs after it. */
    private val reads = CoalescedRunner(scope, ::load)
    private var retryJob: Job? = null
    /** Whether this session has checked its device label against the server's copy. */
    private var labelled = false

    init {
        scope.launch {
            state
                .filter { it.loaded }
                .map { it.objects }
                .distinctUntilChanged()
                .collectLatest {
                    delay(REMINDER_DEBOUNCE_MS)
                    ReminderScheduler.refresh(it)
                }
        }
        scope.launch {
            queue.state.collect { queued ->
                _state.update { it.copy(pending = queued.pending, failed = queued.failed) }
                scheduleRetry(queued.pending)
            }
        }
    }

    /**
     * Shows this device's copy at once, as loaded when there is one, then reads
     * the server.
     *
     * Idempotent: the first screen to come up starts the read, and the others
     * attach to the same flow rather than starting their own.
     */
    @Synchronized
    fun start() {
        if (started) return
        started = true
        // An offline session's read is this same listing, so a second one alongside
        // it would only double the work and the memory at the busiest moment.
        if (!session.offline) scope.launch { showLocal(loaded = store.hasVault) }
        refresh()
    }

    /** One at a time, so a listing taken earlier cannot replace a later one. */
    private fun showLocal(loaded: Boolean = true) = synchronized(listing) {
        val listed = queue.view().map { it.toVaultObject() }
        parsed.retain(listed)
        // Every screen, the reminders and search read `objects`, so the trash
        // is left out here once rather than by each of them.
        val (objects, trash) = TrashRules.split(listed, parsed)
        _state.update { current ->
            current.copy(
                objects = if (objects == current.objects) current.objects else objects,
                trash = if (trash == current.trash) current.trash else trash,
                loaded = current.loaded || loaded,
                offline = session.offline,
            )
        }
    }

    /**
     * Sends what is queued, then re-reads the collection, collapsing concurrent
     * callers into one read. Offline, or with the server unreachable, it lists
     * this device's copy instead.
     */
    fun refresh() = reads.request()

    private suspend fun load() {
        _state.update { it.copy(isLoading = true, error = null) }
        try {
            var unreadable = 0
            // Taken once: a reconnect can bring the session online mid-read.
            val read = !session.offline
            if (read) {
                sendQueued()
                // Under the flush's lock, so a read never overlaps a write's
                // manifest and mistakes the older sequence for a rollback.
                val (copy, skipped) = queue.flushLock.withLock { vault.readVault(queue.vault) }
                unreadable = skipped
                if (copy != queue.vault) queue.setVault(copy)
            }
            showLocal()
            _state.update { it.copy(isLoading = false, error = null, synced = it.synced || read, unreachable = false) }
            if (read) {
                labelThisDevice()
                // A row this device could not open may reference a photo.
                if (unreadable == 0) {
                    sweepAttachments()
                    sweepTrash()
                }
            }
        } catch (t: Throwable) {
            // The objects already shown are the better copy, so an errored
            // read keeps them; an unreachable server is not an error here, but
            // a rejected certificate is, or the user is left with a sync that
            // never works and never says why.
            showLocal()
            val unreachable = t is ApiError && t.isUnreachable
            _state.update {
                it.copy(isLoading = false, loaded = true, error = if (unreachable) null else t, unreachable = unreachable)
            }
        }
    }

    /** Best effort: a device that cannot write its label shows its generated name. */
    private fun labelThisDevice() {
        if (labelled) return
        labelled = true
        scope.launch {
            try {
                val label = DeviceLabels.ensure(session, _state.value.objects) ?: return@launch
                put(label.objectId, DeviceLabels.CONTENT_TYPE, label.payload)
            } catch (t: Throwable) {
                Log.w("SealbookVault", "this device's label could not be written", t)
            }
        }
    }

    private fun sweepAttachments() {
        scope.launch {
            try {
                AttachmentSweep.sweepIfDue(
                    session,
                    queue.vault.objects + queue.view(),
                    uploading = DriveTransfers::attachmentIds,
                )
            } catch (t: Throwable) {
                Log.w("SealbookVault", "the attachment sweep failed", t)
            }
        }
    }

    private fun sweepTrash() {
        scope.launch {
            try {
                TrashSweep.sweepIfDue(this@VaultRepository)
            } catch (t: Throwable) {
                Log.w("SealbookVault", "the trash sweep failed", t)
            }
        }
    }

    private suspend fun sendQueued(): Map<String, String> {
        if (queue.outbox.writes.isEmpty()) return emptyMap()
        val report = vault.flush(queue)
        _state.update {
            it.copy(
                signInNeeded = report.stopped == FlushStop.SIGN_IN,
                unreachable = it.unreachable && report.stopped != null,
            )
        }
        return report.refused
    }

    /**
     * Queues one write and, online, sends the queue. A write the server refuses
     * for good raises; one that could not be sent yet stays queued.
     *
     * The write is reflected in the listing at once, without a server read.
     */
    suspend fun put(
        objectId: String,
        contentType: String,
        plaintext: String,
        tombstone: Boolean = false,
    ) {
        queue.queue(objectId, contentType, tombstone, plaintext)
        showLocal()
        if (session.offline) return
        val refused = try {
            sendQueued()
        } catch (t: ApiError) {
            if (t.status == 0) emptyMap() else throw t
        }
        // Sending can merge in another device's change, which the next edit has to start from.
        showLocal()
        refused[objectId]?.let { throw IllegalStateException(it) }
    }

    /** [put] for a screen that is going away, which has nowhere left to show a failure. */
    fun putBehind(objectId: String, contentType: String, plaintext: String) {
        scope.launch {
            try {
                put(objectId, contentType, plaintext)
            } catch (t: Throwable) {
                queue.announce(t.message ?: "A change could not be saved.")
            }
        }
    }

    /**
     * Queues several writes at once and sends them in as few batches as core
     * sizes, rather than one request and one stored copy per object. Outbox
     * order is kept, so a write sent after another still lands after it.
     */
    suspend fun putAll(writes: List<Queued>) {
        if (writes.isEmpty()) return
        queue.queueAll(writes)
        showLocal()
        if (session.offline) return
        val refused = try {
            sendQueued()
        } catch (t: ApiError) {
            if (t.status == 0) emptyMap() else throw t
        }
        writes.firstNotNullOfOrNull { refused[it.id] }?.let { throw IllegalStateException(it) }
    }

    /** Sends what is queued, from a reconnect or the retry timer. */
    fun sync() {
        scope.launch {
            try {
                sendQueued()
            } catch (_: Throwable) {
                // Left queued for the next attempt.
            }
            showLocal()
        }
    }

    /** Shows a sign-in running behind the vault copy as a sync in progress. */
    fun connecting(running: Boolean) {
        _state.update { it.copy(connecting = running) }
    }

    /** Takes a reconnected session's credentials, then sends and re-reads. */
    fun reconnect(fresh: Session) {
        session.adopt(fresh)
        _state.update { it.copy(offline = false, signInNeeded = false, connecting = false) }
        refresh()
    }

    /** Puts a refused write back in the queue and sends it again. */
    suspend fun retryFailed() {
        val failed = queue.outbox.failed
        queue.mutate { current ->
            failed.fold(current) { next, entry ->
                outboxPush(outboxSettle(next, listOf(entry.write.id)), entry.write)
            }
        }
        sync()
    }

    suspend fun discardFailed(ids: List<String>) {
        queue.mutate { outboxSettle(it, ids) }
        showLocal()
    }

    /** Retries every minute while anything is queued and the session is online. */
    private fun scheduleRetry(pending: Int) {
        if (pending == 0) {
            retryJob?.cancel()
            retryJob = null
            return
        }
        if (retryJob?.isActive == true) return
        retryJob = scope.launch {
            while (isActive && queue.outbox.writes.isNotEmpty()) {
                delay(RETRY_INTERVAL_MS)
                if (!session.offline) sync()
            }
        }
    }

    fun close() {
        scope.cancel()
    }

    private companion object {
        const val RETRY_INTERVAL_MS = 60_000L
    }
}

private fun LocalObject.toVaultObject() = VaultObject(
    id = id,
    contentType = contentType,
    payload = payload,
)
