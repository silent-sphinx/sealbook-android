package com.sealbook.app.data.offline

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import uniffi.sealbook_core.FailedWrite
import uniffi.sealbook_core.LocalObject
import uniffi.sealbook_core.LocalVault
import uniffi.sealbook_core.Outbox
import uniffi.sealbook_core.PendingWrite
import uniffi.sealbook_core.localView
import uniffi.sealbook_core.outboxPush
import java.time.Instant

data class Queued(
    val id: String,
    val contentType: String,
    val payload: String,
    val tombstone: Boolean = false,
)

data class QueueState(
    val pending: Int = 0,
    val failed: List<FailedWrite> = emptyList(),
)

/**
 * One session's vault copy and outbox, in memory and on disk. Every change to
 * the outbox is stored before it is adopted, so an edit reported as saved
 * survives the app closing.
 */
class OfflineQueue(private val store: OfflinePersistence) {

    private val queueLock = Mutex()
    /** Held for a whole flush, so two never send one queue. */
    val flushLock = Mutex()

    @Volatile
    var vault: LocalVault = store.loadVault() ?: emptyVault()
        private set

    @Volatile
    var outbox: Outbox = store.loadOutbox()
        private set

    private val _state = MutableStateFlow(stateOf(outbox))
    val state: StateFlow<QueueState> = _state.asStateFlow()

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 16)
    /** What a flush has to tell the person: a merge that overwrote, a conflicted copy. */
    val notices: SharedFlow<String> = _notices.asSharedFlow()

    val hasCopy: Boolean get() = vault.objects.isNotEmpty() || outbox.writes.isNotEmpty()

    private fun stateOf(outbox: Outbox) = QueueState(outbox.writes.size, outbox.failed)

    /** The live objects to list: the vault copy with the queue laid over it. */
    fun view(): List<LocalObject> {
        // In this order, as a flush updates the copy and then empties the queue:
        // the other way round could list a sent write as neither.
        val outbox = outbox
        val vault = vault
        // Core's view of an empty outbox is the live stored objects. Taking them
        // here keeps the very instances, rather than a copy of the whole vault
        // through the bridge on every listing, which also lets parses be reused.
        if (outbox.writes.isEmpty()) return vault.objects.filter { !it.tombstone }
        return localView(vault, outbox)
    }

    /** `persist` is false for a read missing rows this device could not open. */
    fun setVault(next: LocalVault, persist: Boolean = true) {
        vault = next
        if (persist) store.saveVault(next)
    }

    suspend fun mutate(change: (Outbox) -> Outbox): Outbox = queueLock.withLock {
        val next = change(outbox)
        store.saveOutbox(next)
        outbox = next
        _state.value = stateOf(next)
        next
    }

    /** Queues one write against the object as this device last saw it. */
    suspend fun queue(id: String, contentType: String, tombstone: Boolean, payload: String) {
        val base = vault.objects.firstOrNull { it.id == id && !it.tombstone }
        val write = PendingWrite(
            id = id,
            contentType = contentType,
            tombstone = tombstone,
            payload = if (tombstone) "" else payload,
            base = base,
            queuedAt = Instant.now().toString(),
        )
        mutate { outboxPush(it, write) }
    }

    /** Queues several writes in one outbox change, so the outbox is stored once. */
    suspend fun queueAll(writes: List<Queued>) {
        if (writes.isEmpty()) return
        val now = Instant.now().toString()
        val live = vault.objects.filter { !it.tombstone }.associateBy { it.id }
        mutate { current ->
            writes.fold(current) { next, write ->
                outboxPush(
                    next,
                    PendingWrite(
                        id = write.id,
                        contentType = write.contentType,
                        tombstone = write.tombstone,
                        payload = if (write.tombstone) "" else write.payload,
                        base = live[write.id],
                        queuedAt = now,
                    ),
                )
            }
        }
    }

    fun announce(notice: String) {
        _notices.tryEmit(notice)
    }
}
