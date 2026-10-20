package com.sealbook.app.sync

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

enum class ContactSyncPhase { IDLE, QUEUED, FETCHING, WRITING }

data class BookSyncStatus(
    val phase: ContactSyncPhase = ContactSyncPhase.IDLE,
    val done: Int = 0,
    val total: Int = 0,
    val lastSyncedAt: Long? = null,
    val contactCount: Int? = null,
    val added: Int = 0,
    val updated: Int = 0,
    val removed: Int = 0,
    val unreadable: Int = 0,
    val error: String? = null,
    val errorAt: Long? = null,
) {
    val running: Boolean get() = phase != ContactSyncPhase.IDLE
}

/**
 * Per address book sync status, shared between the sync adapter and the UI.
 * Both run in the app's process, so progress flows through memory; only the
 * outcome of each run is persisted, so a run cut short by the process dying
 * reads as the last one that finished.
 */
object ContactSyncStatus {
    private const val PREFS = "sealbook_contacts_sync_status"
    private const val KEY = "books"

    private val _books = MutableStateFlow<Map<String, BookSyncStatus>>(emptyMap())
    val books: StateFlow<Map<String, BookSyncStatus>> = _books.asStateFlow()

    @Volatile
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val store = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            _books.value = decode(store.getString(KEY, null))
            prefs = store
        }
    }

    fun queued(context: Context, bookIds: Collection<String>) = editAll(context, bookIds) {
        it.copy(phase = ContactSyncPhase.QUEUED, done = 0, total = 0)
    }

    fun fetching(context: Context, bookIds: Collection<String>) = editAll(context, bookIds) {
        it.copy(phase = ContactSyncPhase.FETCHING, done = 0, total = 0)
    }

    /** Returns books still waiting on a run that will no longer happen to idle. */
    fun settleQueued(context: Context) {
        init(context)
        _books.update { books ->
            books.mapValues { (_, status) ->
                if (status.phase == ContactSyncPhase.QUEUED) status.copy(phase = ContactSyncPhase.IDLE) else status
            }
        }
    }

    fun queuedBookIds(context: Context): Set<String> {
        init(context)
        return _books.value.filterValues { it.phase == ContactSyncPhase.QUEUED }.keys
    }

    fun syncedSince(context: Context, bookIds: Collection<String>, since: Long): Boolean {
        init(context)
        val books = _books.value
        return bookIds.all { id ->
            val status = books[id] ?: return@all false
            !status.running && status.error == null && (status.lastSyncedAt ?: 0) >= since
        }
    }

    fun writing(context: Context, bookId: String, done: Int, total: Int) = edit(context, bookId, persist = false) {
        it.copy(phase = ContactSyncPhase.WRITING, done = done, total = total)
    }

    fun finished(
        context: Context,
        bookId: String,
        count: Int,
        added: Int,
        updated: Int,
        removed: Int,
        unreadable: Int = 0,
    ) =
        edit(context, bookId, persist = true) {
            BookSyncStatus(
                lastSyncedAt = System.currentTimeMillis(),
                contactCount = count,
                added = added,
                updated = updated,
                removed = removed,
                unreadable = unreadable,
            )
        }

    fun failed(context: Context, bookId: String, message: String) = edit(context, bookId, persist = true) {
        it.copy(
            phase = ContactSyncPhase.IDLE,
            done = 0,
            total = 0,
            error = message,
            errorAt = System.currentTimeMillis(),
        )
    }

    fun forget(context: Context, bookIds: Set<String>) {
        init(context)
        _books.update { it - bookIds }
        save()
    }

    fun clear(context: Context) {
        init(context)
        _books.value = emptyMap()
        save()
    }

    private fun editAll(
        context: Context,
        bookIds: Collection<String>,
        transform: (BookSyncStatus) -> BookSyncStatus,
    ) {
        init(context)
        _books.update { books -> books + bookIds.associateWith { transform(books[it] ?: BookSyncStatus()) } }
    }

    private fun edit(
        context: Context,
        bookId: String,
        persist: Boolean,
        transform: (BookSyncStatus) -> BookSyncStatus,
    ) {
        init(context)
        _books.update { it + (bookId to transform(it[bookId] ?: BookSyncStatus())) }
        if (persist) save()
    }

    private fun save() {
        val encoded = JSONObject().apply {
            _books.value.forEach { (id, status) ->
                put(id, JSONObject().apply {
                    status.lastSyncedAt?.let { put("last_synced_at", it) }
                    status.contactCount?.let { put("contact_count", it) }
                    put("added", status.added)
                    put("updated", status.updated)
                    put("removed", status.removed)
                    put("unreadable", status.unreadable)
                    status.error?.let { put("error", it) }
                    status.errorAt?.let { put("error_at", it) }
                })
            }
        }.toString()
        prefs?.edit()?.putString(KEY, encoded)?.apply()
    }

    private fun decode(raw: String?): Map<String, BookSyncStatus> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val root = JSONObject(raw)
            root.keys().asSequence().associateWith { id ->
                val value = root.getJSONObject(id)
                BookSyncStatus(
                    lastSyncedAt = value.optLong("last_synced_at").takeIf { value.has("last_synced_at") },
                    contactCount = value.optInt("contact_count").takeIf { value.has("contact_count") },
                    added = value.optInt("added"),
                    updated = value.optInt("updated"),
                    removed = value.optInt("removed"),
                    unreadable = value.optInt("unreadable"),
                    error = value.optString("error").takeIf { value.has("error") },
                    errorAt = value.optLong("error_at").takeIf { value.has("error_at") },
                )
            }
        } catch (_: Throwable) {
            emptyMap()
        }
    }
}
