package com.sealbook.app.viewmodel

import android.app.Application
import android.content.ContentResolver
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.model.UNNAMED_CONTACT_NAME
import com.sealbook.app.sync.BookSyncStatus
import com.sealbook.app.sync.ContactSyncField
import com.sealbook.app.sync.ContactSyncFields
import com.sealbook.app.sync.ContactSyncPhase
import com.sealbook.app.sync.ContactSyncStatus
import com.sealbook.app.sync.SealbookContactSources
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class BookSyncRow(
    val book: AddressBook,
    val selected: Boolean,
    val status: BookSyncStatus,
    val pending: Boolean,
    val vaultCount: Int,
    val phoneCount: Int?,
) {
    val syncing: Boolean get() = status.phase == ContactSyncPhase.FETCHING || status.phase == ContactSyncPhase.WRITING
}

data class ContactSyncUiState(
    val enabled: Boolean = false,
    val hasPermission: Boolean = false,
    val autoSyncOn: Boolean = true,
    val booksLoaded: Boolean = false,
    val books: List<BookSyncRow> = emptyList(),
    val fields: Set<ContactSyncField> = ContactSyncFields.fields.value,
    val message: String? = null,
) {
    val selected: List<BookSyncRow> get() = books.filter { it.selected }
    val syncingCount: Int get() = selected.count { it.syncing }
    val queuedCount: Int get() = selected.count { it.pending && !it.syncing }
    val failed: List<BookSyncRow> get() = selected.filter { it.status.error != null && !it.syncing }
    val busy: Boolean get() = syncingCount > 0 || queuedCount > 0
    val lastSyncedAt: Long? get() = selected.mapNotNull { it.status.lastSyncedAt }.minOrNull()

    /** Write progress across every book that is writing, or null while none has a total yet. */
    val overallProgress: Float?
        get() {
            val writing = selected.filter { it.syncing && it.status.total > 0 }
            if (writing.isEmpty()) return null
            return writing.sumOf { it.status.done }.toFloat() / writing.sumOf { it.status.total }
        }
}

private data class PhoneSyncState(
    val enabled: Boolean = false,
    val hasPermission: Boolean = false,
    val autoSyncOn: Boolean = true,
    val selectedIds: Set<String> = emptySet(),
    val pendingIds: Set<String> = emptySet(),
    val phoneCounts: Map<String, Int?> = emptyMap(),
)

private data class VaultState(
    val loaded: Boolean = false,
    val books: List<AddressBook> = emptyList(),
    val counts: Map<String, Int> = emptyMap(),
)

class ContactSyncViewModel(
    application: Application,
    private val session: Session,
) : AndroidViewModel(application) {
    private val context get() = getApplication<Application>()
    private val device = MutableStateFlow(PhoneSyncState())
    private val vault = MutableStateFlow(VaultState())
    private val message = MutableStateFlow<String?>(null)
    private val accountsLock = Mutex()
    private var knownBookIds: Set<String>? = null
    private val failures = CoroutineExceptionHandler { _, error ->
        Log.e("SealbookSync", "Phone Contacts sync settings failed", error)
        message.value = "Couldn't update phone Contacts sync: ${error.message ?: error.javaClass.simpleName}"
    }

    val uiState: StateFlow<ContactSyncUiState> = combine(
        device, vault, ContactSyncStatus.books, message, ContactSyncFields.fields
    ) { device, vault, statuses, message, fields ->
        ContactSyncUiState(
            enabled = device.enabled,
            hasPermission = device.hasPermission,
            autoSyncOn = device.autoSyncOn,
            booksLoaded = vault.loaded,
            books = vault.books.map { book ->
                BookSyncRow(
                    book = book,
                    selected = device.enabled && book.id in device.selectedIds,
                    status = statuses[book.id] ?: BookSyncStatus(),
                    pending = statusPending(statuses[book.id], book.id in device.pendingIds),
                    vaultCount = vault.counts[book.id] ?: 0,
                    phoneCount = device.phoneCounts[book.id],
                )
            },
            fields = fields,
            message = message,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ContactSyncUiState())

    private val statusListener = ContentResolver.addStatusChangeListener(
        ContentResolver.SYNC_OBSERVER_TYPE_PENDING or
            ContentResolver.SYNC_OBSERVER_TYPE_ACTIVE or
            ContentResolver.SYNC_OBSERVER_TYPE_SETTINGS
    ) { refresh() }

    init {
        ContactSyncStatus.init(context)
        ContactSyncFields.init(context)
        refresh()
    }

    override fun onCleared() {
        ContentResolver.removeStatusChangeListener(statusListener)
    }

    /**
     * Feeds in the vault's books. The first time, existing accounts are
     * reconciled (which also refreshes the stored session and drops accounts
     * left behind by a renamed book); after that, a book that appears while
     * sync is on joins the selection.
     */
    fun setVault(books: List<AddressBook>, contacts: List<Contact>, loaded: Boolean) {
        val counts = contacts
            .filter { !it.archived && it.name != UNNAMED_CONTACT_NAME }
            .groupingBy { it.addressBookId }
            .eachCount()
        vault.value = VaultState(loaded, books, counts)
        if (!loaded || books.isEmpty()) return

        val currentIds = books.map { it.id }.toSet()
        val known = knownBookIds
        knownBookIds = currentIds
        val added = if (known == null) emptySet() else currentIds - known
        if (known != null && added.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO + failures) {
            accountsLock.withLock {
                if (!SealbookContactSources.hasWriteContactsPermission(context)) return@withLock
                val selected = SealbookContactSources.enabledBookIds(context)
                if (selected.isEmpty()) return@withLock
                SealbookContactSources.enable(context, session, books, selected.intersect(currentIds) + added)
                if (added.isNotEmpty()) message.value = "New address books added to phone Contacts."
            }
            refresh()
        }
    }

    fun enable() {
        apply(vault.value.books.map { it.id }.toSet(), "Syncing your address books to phone Contacts.")
    }

    fun disable() {
        viewModelScope.launch(Dispatchers.IO + failures) {
            accountsLock.withLock { SealbookContactSources.disable(context) }
            message.value = "Sealbook contacts removed from this phone."
            refresh()
        }
    }

    fun toggleBook(bookId: String) {
        val current = device.value.selectedIds
        val updated = if (bookId in current) current - bookId else current + bookId
        if (updated.isEmpty()) {
            disable()
        } else {
            apply(updated, if (bookId in updated) "Adding address book to phone Contacts." else "Address book removed from phone Contacts.")
        }
    }

    fun toggleField(field: ContactSyncField) {
        val current = ContactSyncFields.fields.value
        ContactSyncFields.set(context, if (field in current) current - field else current + field)
        if (device.value.enabled) {
            message.value = "Updating phone Contacts with your choices."
            syncNow()
        }
    }

    fun syncNow(bookId: String? = null) {
        viewModelScope.launch(Dispatchers.IO + failures) {
            SealbookContactSources.syncNow(context, session, bookId?.let(::setOf))
            message.value = null
            refresh()
        }
    }

    fun cancel() {
        viewModelScope.launch(Dispatchers.IO + failures) {
            SealbookContactSources.cancel(context)
            refresh()
        }
    }

    fun permissionDenied() {
        message.value = "Contacts permission is needed to show Sealbook contacts on this phone."
        refresh()
    }

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO + failures) {
            val accounts = SealbookContactSources.accountsByBook(context)
            device.update {
                PhoneSyncState(
                    enabled = accounts.isNotEmpty(),
                    hasPermission = SealbookContactSources.hasWriteContactsPermission(context),
                    autoSyncOn = SealbookContactSources.isAutoSyncOn(),
                    selectedIds = accounts.keys,
                    pendingIds = accounts.filterValues(SealbookContactSources::isPending).keys,
                    phoneCounts = accounts.mapValues { (_, account) ->
                        runCatching { SealbookContactSources.deviceContactCount(context, account) }.getOrNull()
                    },
                )
            }
        }
    }

    private fun apply(selectedIds: Set<String>, notice: String?) {
        val books = vault.value.books
        viewModelScope.launch(Dispatchers.IO + failures) {
            accountsLock.withLock { SealbookContactSources.enable(context, session, books, selectedIds) }
            if (notice != null) message.value = notice
            refresh()
        }
    }
}

/**
 * A job Android still holds for a book that synced moments ago is one the
 * adapter will skip, so it does not count as waiting.
 */
private fun statusPending(status: BookSyncStatus?, systemPending: Boolean): Boolean {
    if (status?.phase == ContactSyncPhase.QUEUED) return true
    if (!systemPending) return false
    val synced = status?.lastSyncedAt ?: return true
    return System.currentTimeMillis() - synced > RECENT_SYNC_MS
}

private const val RECENT_SYNC_MS = 2 * 60 * 1000L

class ContactSyncViewModelFactory(
    private val application: Application,
    private val session: Session,
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(ContactSyncViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return ContactSyncViewModel(application, session) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
