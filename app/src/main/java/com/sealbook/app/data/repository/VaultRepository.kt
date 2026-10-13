package com.sealbook.app.data.repository

import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.api.VaultClient
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.model.VaultObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The decrypted collection the three screens share, and how it was obtained. */
data class VaultState(
    val objects: List<VaultObject> = emptyList(),
    val isLoading: Boolean = true,
    /** True once a read has completed, so an empty vault reads as empty rather than loading. */
    val loaded: Boolean = false,
    /** The last load's failure, formatted per screen by the caller. */
    val error: Throwable? = null,
)

/**
 * The vault, read and decrypted once and shared by every screen.
 *
 * Contacts, calendar and notes are the same objects in one sealed collection,
 * so each screen asking the vault client for them separately meant the whole
 * collection was fetched, manifest-verified and decrypted three times over, and
 * again on every tab switch that recreated a screen's view model. This holds the
 * opened objects in memory behind a [StateFlow]: the first screen triggers the
 * read, the rest filter the result, and a tab switch costs nothing.
 *
 * One session, one repository: [VaultStore] keeps it alive for as long as the
 * session is, independent of any single screen, so a load in flight when a tab
 * is left survives to update every screen that reads from it.
 */
class VaultRepository(val session: Session) {

    private val vault = VaultClient(SealbookApi(), session)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(VaultState())
    val state: StateFlow<VaultState> = _state.asStateFlow()

    private var started = false
    private var loadJob: Job? = null
    /** A refresh asked for while one was in flight, so a write's reload is never lost. */
    private var refreshPending = false

    /**
     * Shows the offline snapshot at once, then reads the server.
     *
     * Idempotent: the first screen to come up starts the read, and the others
     * attach to the same flow rather than starting their own.
     */
    @Synchronized
    fun start() {
        if (started) return
        started = true
        // Off the main thread: the snapshot is an encrypted file on disk, and
        // reading it where the caller lives is the jank this class exists to end.
        scope.launch { seedFromSnapshot() }
        refresh()
    }

    /** Paints the last successful read before the network one returns. */
    private fun seedFromSnapshot() {
        // A read that already landed is the authoritative copy; the snapshot
        // only fills the gap before the first one returns.
        if (_state.value.loaded || _state.value.objects.isNotEmpty()) return
        val cached = session.snapshotSource?.invoke() ?: return
        _state.update { current ->
            if (current.loaded || current.objects.isNotEmpty()) current
            else current.copy(objects = cached)
        }
    }

    /**
     * Re-reads the collection, collapsing concurrent callers into one read.
     *
     * A read already running is left to finish and asked to run once more after,
     * so a screen refreshing just after a write still sees the write land.
     */
    @Synchronized
    fun refresh() {
        if (loadJob?.isActive == true) {
            refreshPending = true
            return
        }
        loadJob = scope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            try {
                val objects = vault.readAll().objects
                _state.update { it.copy(objects = objects, isLoading = false, loaded = true, error = null) }
            } catch (t: Throwable) {
                // The objects already shown are the better copy, so an errored
                // read keeps them and reports the failure alongside.
                _state.update { it.copy(isLoading = false, loaded = true, error = t) }
            } finally {
                maybeRunPendingRefresh()
            }
        }
    }

    @Synchronized
    private fun maybeRunPendingRefresh() {
        if (!refreshPending) return
        refreshPending = false
        refresh()
    }

    /**
     * Writes one object through the shared client.
     *
     * The write is not reflected until [refresh] is called, so a screen making
     * several writes reloads once after them rather than after each.
     */
    suspend fun put(
        objectId: String,
        contentType: String,
        plaintext: String,
        tombstone: Boolean = false,
    ): Long = vault.put(objectId, contentType, plaintext, tombstone)

    fun close() {
        scope.cancel()
    }
}
