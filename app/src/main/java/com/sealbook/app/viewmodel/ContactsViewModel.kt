package com.sealbook.app.viewmodel

import com.sealbook.app.data.PasswordPolicy
import com.sealbook.app.data.trashIds
import com.sealbook.app.data.orderedByName
import com.sealbook.app.data.orderedContainers
import uniffi.sealbook_core.CorePayloadKind
import com.sealbook.app.data.payload.kindOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sealbook.app.data.api.AttachmentClient
import com.sealbook.app.data.api.AuthClient
import com.sealbook.app.data.api.ManifestException
import com.sealbook.app.data.api.RosterTooOldException
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.offline.Queued
import com.sealbook.app.data.repository.BULK_CHUNK
import com.sealbook.app.data.repository.VaultRepository
import com.sealbook.app.data.repository.VaultState
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.data.api.PairPreviewStep
import com.sealbook.app.data.api.pairApprove
import com.sealbook.app.data.api.pairCancel
import com.sealbook.app.data.api.pairPreviewStep
import com.sealbook.app.data.api.pairRespond
import uniffi.sealbook_core.CorePairPreview
import uniffi.sealbook_core.CorePairResponse
import com.sealbook.app.data.contact.ApartPair
import com.sealbook.app.data.contact.ContactMerge
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.contact.DuplicateReview
import com.sealbook.app.data.importer.ExportResult
import com.sealbook.app.data.settings.AccountSettingsCollector
import com.sealbook.app.data.storage.ViewSelectionStore
import com.sealbook.app.data.importer.ImportExportManager
import com.sealbook.app.data.model.*
import com.sealbook.app.data.note.PhotoPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import uniffi.sealbook_android.*
import uniffi.sealbook_core.contactDuplicates
import uniffi.sealbook_core.contactParse

/**
 * A pairing request as core checked it.
 *
 * `confirm` is the code this device computed over a verified device list, not
 * the one the server sent, which is what makes the user's comparison mean
 * something. See `data/api/Pairing.kt`.
 */
typealias PairPreview = CorePairPreview

data class ImportProgress(val current: Int, val total: Int)

/** A file picked to attach; [bytes] is null when it is over the upload ceiling and was not read. */
class PickedAttachment(val bytes: ByteArray?, val name: String, val mime: String)

data class ContactsUiState(
    val contacts: List<Contact> = emptyList(),
    val addressBooks: List<AddressBook> = emptyList(),
    /**
     * The books the list is showing, or empty for all of them.
     *
     * A set rather than one id: several books at once is the common case on a
     * phone, where "work and family but not the imported archive" otherwise
     * means switching back and forth. Empty means no filter at all, so a book
     * being deleted or renamed cannot leave the list showing nothing.
     */
    val selectedBookIds: Set<String> = emptySet(),
    /**
     * Whether the list is showing the Archive instead of the address books. A
     * view rather than another book in the filter: an archived contact is out
     * of every book until it is restored, so the two cannot both be on.
     */
    val showArchive: Boolean = false,
    val searchQuery: String = "",
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    val isAddingContact: Boolean = false,
    /** Whether the open contact's detail page is showing its edit form instead of its read-only view. */
    val isEditingContact: Boolean = false,
    val selectedContact: Contact? = null,
    val showAddressBookDialog: Boolean = false,
    val showSettingsDialog: Boolean = false,
    /**
     * This device's answer to a pairing code, holding the run's keys until the
     * approval. While it is set and [pairPreview] is not, the new device's reply
     * is awaited.
     */
    val pairResponse: CorePairResponse? = null,
    val pairPreview: PairPreview? = null,
    val isPairingBusy: Boolean = false,
    val pairError: String? = null,
    val pairSuccess: String? = null,
    val passwordChangedDevice: DeviceState? = null,
    val changingPassword: Boolean = false,
    /** Why the new password, or the current one that confirms it, was refused. */
    val passwordError: String? = null,
    val importProgress: ImportProgress? = null,
    val uploadingAttachments: Boolean = false,
    val deletingAttachmentId: String? = null,
    /** The duplicate review while its sheet is open, on the pair being looked at. */
    val duplicates: DuplicateReview? = null,
) {
    /** The one book in view, for the controls that can only take one: import and export. */
    val selectedBookId: String
        get() = selectedBookIds.singleOrNull() ?: ALL_ADDRESS_BOOKS
}

class ContactsViewModel(val session: Session) : ViewModel() {
    private val api = SealbookApi()
    // The session carries the posture pin, so a re-auth for a password change
    // checks it too, not just the first sign-in.
    private val auth = AuthClient(
        api,
        loadPosture = { session.loadServerPosture?.invoke(it) },
        savePosture = { server, posture -> session.saveServerPosture?.invoke(server, posture) },
        loadCert = { session.loadServerCert?.invoke(it) },
        saveCert = { server, fp -> session.saveServerCert?.invoke(server, fp) },
        forgetCert = { session.forgetServerCert?.invoke(it) },
        hasChosenCa = { session.hasChosenCa?.invoke(it) ?: false },
    )

    /**
     * The one vault, shared with the calendar and notes screens: a contact and
     * its address book are ordinary objects in the same sealed collection, read
     * and decrypted once for all three rather than once per screen.
     *
     * The protocol attaches a revision and a device-signed manifest to each
     * write, and verifies what a read was served against that manifest; the
     * repository is the single place that holds the client that does both.
     */
    private val vault: VaultRepository = VaultStore.of(session)
    private val attachmentClient by lazy { AttachmentClient(session) }
    var passwordChangeListener: (DeviceState) -> Unit = {}

    private val _uiState = MutableStateFlow(
        ContactsUiState(selectedBookIds = ViewSelectionStore.load(session, ViewSelectionStore.CONTACT_BOOKS))
    )
    val uiState: StateFlow<ContactsUiState> = _uiState.asStateFlow()

    init {
        observeVault()
        viewModelScope.launch {
            _uiState.map { it.selectedBookIds }.distinctUntilChanged().drop(1).collect {
                ViewSelectionStore.save(session, ViewSelectionStore.CONTACT_BOOKS, it)
            }
        }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    /** Adds or removes one book from the view. Removing the last one shows them all. */
    fun toggleSelectedBook(bookId: String) {
        _uiState.update { state ->
            val next = state.selectedBookIds.toMutableSet()
            if (!next.remove(bookId)) next.add(bookId)
            state.copy(selectedBookIds = next, showArchive = false)
        }
    }

    fun showAllBooks() {
        _uiState.update { it.copy(selectedBookIds = emptySet(), showArchive = false) }
    }

    fun setShowArchive(showing: Boolean) {
        _uiState.update { it.copy(showArchive = showing) }
    }

    /**
     * Moves one contact into the Archive, or back out of it. `archived` goes
     * back to false rather than being left set, which drops the property from
     * the card, so a restored contact reads as one that was never archived.
     */
    fun setArchived(contact: Contact, archived: Boolean) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = contact.id,
                        contentType = JSCONTACT_CONTENT_TYPE,
                        plaintext = ContactSerialization.serializeCard(
                            contact.toDraft().copy(archived = archived),
                        ),
                    )
                }
                _uiState.update {
                    it.copy(
                        selectedContact = null,
                        isEditingContact = false,
                        successMessage = if (archived) "Contact archived" else "Contact restored",
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = t.message ?: "Failed to archive contact",
                    )
                }
            }
        }
    }

    fun openAddContact() {
        _uiState.update { it.copy(isAddingContact = true, isEditingContact = false, showArchive = false) }
    }

    fun closeAddContact() {
        _uiState.update { it.copy(isAddingContact = false) }
    }

    fun setEditingContact(editing: Boolean) {
        _uiState.update { it.copy(isEditingContact = editing, errorMessage = null) }
    }

    fun selectContact(contact: Contact?) {
        _uiState.update { it.copy(selectedContact = contact, isEditingContact = false, errorMessage = null) }
    }

    fun openAddressBookDialog() {
        _uiState.update { it.copy(showAddressBookDialog = true) }
    }

    fun closeAddressBookDialog() {
        _uiState.update { it.copy(showAddressBookDialog = false) }
    }

    fun openSettingsDialog() {
        _uiState.update {
            it.copy(
                showSettingsDialog = true,
                pairResponse = null,
                pairPreview = null,
                pairError = null,
                pairSuccess = null,
                isPairingBusy = false
            )
        }
    }

    fun closeSettingsDialog() {
        _uiState.update { it.copy(showSettingsDialog = false) }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, successMessage = null, pairError = null, pairSuccess = null) }
    }

    /** Triggers a fresh read of the shared vault; the collector applies the result. */
    fun loadVault() {
        vault.refresh()
    }

    /**
     * Keeps this screen in step with the shared vault.
     *
     * The repository reads and decrypts the collection once; every emission here
     * is only the inexpensive parse of the objects that are contacts or address
     * books. [vault.start] shows this device's copy at once and kicks off the
     * first server read.
     */
    private fun observeVault() {
        val mapper = vault.mapper("contacts", ::mapContacts)
        viewModelScope.launch {
            vault.state.collect { vs ->
                val loaded = mapper.of(vs.objects)
                applyContacts(loaded, vs)
            }
        }
        vault.start()
    }

    private data class LoadedContacts(val contacts: List<Contact>, val books: List<AddressBook>)

    private fun mapContacts(objects: List<VaultObject>): LoadedContacts {
        val books = mutableListOf<AddressBook>()
        val contacts = mutableListOf<Contact>()
        // The settings object is picked up on the way past rather than in a
        // second read: this walk already sees every object in the collection.
        val settings = AccountSettingsCollector()

        for (obj in objects) {
            val id = obj.id
            val plain = obj.payload
            // The envelope's type is the authenticated one, so it is what the
            // dispatch below reads. The label the server serves back is not
            // signed by anything.
            val kind = kindOf(obj.contentType, plain)

            if (settings.offer(id, kind, plain)) {
                continue
            } else if (kind == CorePayloadKind.ADDRESS_BOOK) {
                books.add(vault.parsed.of("addressBook", obj) { ContactSerialization.parseAddressBook(it.id, it.payload) })
            } else if (kind == CorePayloadKind.CONTACT) {
                // A card with no usable name still belongs in the list: hiding
                // it made the contact look deleted while it stayed in the vault,
                // and the web client shows it.
                contacts.add(vault.parsed.of("contact", obj) { ContactSerialization.parseCard(it.id, it.payload, it.ciphertext, it.paddedSize) })
            }
        }

        settings.publish()

        if (books.none { it.id == DEFAULT_ADDRESS_BOOK_ID }) {
            books.add(0, AddressBook(id = DEFAULT_ADDRESS_BOOK_ID, name = DEFAULT_ADDRESS_BOOK_NAME))
        }

        return LoadedContacts(
            contacts = contacts.orderedByName { it.name },
            books = books.orderedContainers(DEFAULT_ADDRESS_BOOK_ID, { it.id }, { it.name }),
        )
    }

    private fun applyContacts(loaded: LoadedContacts, vs: VaultState) {
        _uiState.update {
            it.copy(
                isLoading = vs.isLoading,
                // A fresh read clears the previous load error; a failed one shows it.
                errorMessage = when {
                    vs.error != null -> vaultErrorMessage(vs.error, "Failed to load vault")
                    vs.isLoading -> null
                    else -> it.errorMessage
                },
                contacts = loaded.contacts,
                addressBooks = loaded.books,
                // A book deleted on another device must not keep a slot in the
                // filter, or its id would narrow the list to nothing with no row
                // left to switch off. Waits for a successful read so a remembered
                // selection survives the empty state before it.
                selectedBookIds = if (vs.loaded && vs.error == null) {
                    it.selectedBookIds.intersect(loaded.books.map { book -> book.id }.toSet())
                } else {
                    it.selectedBookIds
                },
                // Keeps the open detail page showing what was just saved rather
                // than the snapshot it was opened with, and backs out of a
                // contact removed elsewhere.
                selectedContact = it.selectedContact?.let { sel -> loaded.contacts.firstOrNull { c -> c.id == sel.id } },
                // A pair whose card was merged away, or removed on another device, no longer stands.
                duplicates = it.duplicates?.withoutStale(loaded.contacts),
            )
        }
    }

    /**
     * A manifest failure is not a transient network problem and must not read like
     * one: it means the server served something no device signed for.
     */
    private fun vaultErrorMessage(error: Throwable, fallback: String): String = when (error) {
        // Nothing was forged here: this device is behind the roster history the
        // server keeps, so the only way back is to pair it again.
        is RosterTooOldException -> error.message ?: fallback

        is ManifestException ->
            "This vault does not match what your devices signed for, so it was not opened. " +
                (error.message ?: "")
        else -> error.message ?: fallback
    }

    fun saveContact(draft: ContactDraft, existingId: String? = null) {
        if (draft.name.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                // Attachments are written from the detail page as they change,
                // so the stored list wins over the one the form opened with.
                val toWrite = existingId?.let(::storedContact)
                    ?.let { draft.copy(attachments = it.attachments) } ?: draft
                withContext(Dispatchers.IO) {
                    val objectId = existingId ?: newUuid()
                    vault.put(
                        objectId = objectId,
                        contentType = JSCONTACT_CONTENT_TYPE,
                        plaintext = ContactSerialization.serializeCard(toWrite),
                    )
                }

                _uiState.update {
                    it.copy(
                        isAddingContact = false,
                        isEditingContact = false,
                        successMessage = if (existingId != null) "Contact updated" else "Contact added"
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Failed to save contact") }
            }
        }
    }

    /**
     * Writes only the photo, from the stored card rather than any open form,
     * and leaves the edit mode alone so a photo changed mid-edit keeps the form.
     */
    fun saveAvatar(contact: Contact, avatar: String?) {
        val draft = contact.toDraft().let { d ->
            d.copy(
                emails = d.emails.filter { it.value.isNotBlank() },
                phones = d.phones.filter { it.value.isNotBlank() },
                avatar = avatar,
            )
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = contact.id,
                        contentType = JSCONTACT_CONTENT_TYPE,
                        plaintext = ContactSerialization.serializeCard(draft),
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Failed to save photo") }
            }
        }
    }

    /** Why attachments cannot be added or removed right now, or null when they can. */
    fun attachmentsBlockedReason(): String? = when {
        session.offline -> "Attachments need a connection to the server."
        session.rotationPending -> session.rotationOwedMessage()
        else -> null
    }

    /**
     * Uploads each file and records it on the contact as it lands, as the web
     * does, so a later failure keeps the ones already stored. Each write reads
     * the card back from the vault, so a form saved meanwhile is not undone.
     */
    fun addAttachments(contactId: String, files: List<PickedAttachment>) {
        attachmentsBlockedReason()?.let { reason ->
            _uiState.update { it.copy(errorMessage = reason) }
            return
        }
        if (files.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(uploadingAttachments = true, errorMessage = null) }
            val oversized = files.filter { it.bytes == null }.map { it.name }
            var failure: String? = null
            try {
                for (file in files) {
                    val bytes = file.bytes ?: continue
                    val preview = if (file.mime.startsWith("image/")) {
                        withContext(Dispatchers.Default) { runCatching { PhotoPreview.make(bytes) }.getOrNull() }
                    } else {
                        null
                    }
                    val uploaded = attachmentClient.upload(bytes)
                    val entry = ContactAttachment(
                        id = uploaded.plan.attachmentId,
                        filename = file.name,
                        mimeType = file.mime.ifBlank { "application/octet-stream" },
                        byteSize = bytes.size.toLong(),
                        width = preview?.width,
                        height = preview?.height,
                        adk = uploaded.plan.key,
                        contentHash = uploaded.contentHash,
                        chunkSize = uploaded.plan.chunkSize.toInt(),
                        chunkCount = uploaded.plan.chunkCount.toInt(),
                        thumbnail = preview?.thumbnail,
                    )
                    val stored = storedContact(contactId)
                    if (stored == null) {
                        runCatching { attachmentClient.delete(entry.id) }
                        failure = "This contact was removed, so the upload was not kept."
                        break
                    }
                    try {
                        writeCard(stored) { it.copy(attachments = it.attachments + entry) }
                    } catch (t: Throwable) {
                        runCatching { attachmentClient.delete(entry.id) }
                        throw t
                    }
                }
            } catch (t: Throwable) {
                failure = vaultErrorMessage(t, "Failed to upload the attachment")
            }
            val limit = AttachmentClient.MAX_SIZE / (1024 * 1024)
            val tooLarge = when (oversized.size) {
                0 -> null
                1 -> "\u201c${oversized[0]}\u201d exceeds the $limit MB limit."
                else -> oversized.joinToString(", ") { "\u201c$it\u201d" } + " exceed the $limit MB limit."
            }
            val message = listOfNotNull(tooLarge, failure).joinToString(" ").ifBlank { null }
            _uiState.update { it.copy(uploadingAttachments = false, errorMessage = message) }
            loadVault()
        }
    }

    /**
     * Takes the attachment off the card first, then deletes its bytes. A
     * failed server delete is left to the orphan sweep, since nothing names
     * the file any more.
     */
    fun deleteAttachment(contactId: String, attachmentId: String) {
        attachmentsBlockedReason()?.let { reason ->
            _uiState.update { it.copy(errorMessage = reason) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(deletingAttachmentId = attachmentId, errorMessage = null) }
            try {
                val stored = storedContact(contactId) ?: return@launch
                writeCard(stored) { d -> d.copy(attachments = d.attachments.filter { it.id != attachmentId }) }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(errorMessage = vaultErrorMessage(t, "Failed to delete the attachment"))
                }
                return@launch
            } finally {
                _uiState.update { it.copy(deletingAttachmentId = null) }
            }
            loadVault()
            runCatching { attachmentClient.delete(attachmentId) }
        }
    }

    /** The whole file, decrypted and checked; cached in memory for this session. */
    suspend fun loadAttachment(attachment: ContactAttachment): ByteArray =
        attachmentClient.download(ContactSerialization.attachmentTo(attachment))

    /** The card as the vault holds it now, which a write lands in at once. */
    private fun storedContact(contactId: String): Contact? {
        val obj = vault.state.value.objects.firstOrNull { it.id == contactId } ?: return null
        if (kindOf(obj.contentType, obj.payload) != CorePayloadKind.CONTACT) return null
        return ContactSerialization.parseCard(obj.id, obj.payload, obj.ciphertext, obj.paddedSize)
    }

    private suspend fun writeCard(contact: Contact, change: (ContactDraft) -> ContactDraft) {
        val draft = change(
            contact.toDraft().let { d ->
                d.copy(
                    emails = d.emails.filter { it.value.isNotBlank() },
                    phones = d.phones.filter { it.value.isNotBlank() },
                )
            },
        )
        withContext(Dispatchers.IO) {
            vault.put(
                objectId = contact.id,
                contentType = JSCONTACT_CONTENT_TYPE,
                plaintext = ContactSerialization.serializeCard(draft),
            )
        }
    }

    /** The pairs the person has ruled out, until this screen is left: nothing on the account records them yet. */
    private var apart: Set<ApartPair> = emptySet()

    /** Opens the review on every pair of live cards that may be one person. */
    fun findDuplicates() {
        val state = _uiState.value
        viewModelScope.launch {
            val review = withContext(Dispatchers.Default) {
                // An archived book is left out of every list, so it is left out here.
                val archivedBooks = state.addressBooks.filter { it.archived }.map { it.id }.toSet()
                val cards = state.contacts.filter { it.readable && it.addressBookId !in archivedBooks }
                val pairs = contactDuplicates(cards.map { contactParse(it.id, it.raw) })
                DuplicateReview.of(pairs, apart, cards)
            }
            _uiState.update {
                if (review == null) it.copy(successMessage = "No duplicates found") else it.copy(duplicates = review)
            }
        }
    }

    fun closeDuplicates() {
        _uiState.update { it.copy(duplicates = null) }
    }

    fun keepDuplicate(first: Boolean) = changeDuplicates { review, _ -> review.withKeep(first) }

    fun skipDuplicate() = changeDuplicates { review, contacts -> review.skipped(contacts) }

    fun ruleOutDuplicate() {
        val open = _uiState.value.duplicates?.pair ?: return
        apart = apart + DuplicateReview.keyOf(open)
        changeDuplicates { review, contacts -> review.discarded(contacts) }
    }

    private fun changeDuplicates(change: (DuplicateReview, List<Contact>) -> DuplicateReview?) {
        _uiState.update { state ->
            val review = state.duplicates ?: return@update state
            val next = change(review, state.contacts)
            state.copy(
                duplicates = next,
                successMessage = if (next == null) "No more duplicates" else state.successMessage,
            )
        }
    }

    /** Merges the open pair into the card the person kept, and moves on to the next. */
    fun mergeDuplicates() {
        val review = _uiState.value.duplicates ?: return
        val (keepId, dropId) = review.keepAndDrop() ?: return
        // The pairs that name the trashed card no longer stand. The rest stay on
        // show while the write lands.
        changeDuplicates { open, contacts -> open.merged(dropId, contacts) }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.putAll(ContactMerge.writes(vault.state.value.objects, keepId, dropId))
                }
                _uiState.update {
                    it.copy(
                        selectedContact = it.selectedContact?.takeUnless { open -> open.id == dropId },
                        successMessage = "Merged. The other contact is in the trash.",
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Failed to merge contacts") }
            }
        }
    }

    fun deleteContact(contactId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) { vault.trashIds(listOf(contactId)) }

                _uiState.update {
                    it.copy(
                        selectedContact = null,
                        isEditingContact = false,
                        successMessage = "Contact moved to the trash"
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Failed to delete contact") }
            }
        }
    }

    fun createAddressBook(name: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = newUuid(),
                        contentType = ADDRESS_BOOK_CONTENT_TYPE,
                        plaintext = ContactSerialization.serializeAddressBook(trimmed),
                    )
                }

                _uiState.update { it.copy(successMessage = "Address book created") }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Failed to create address book") }
            }
        }
    }

    fun renameAddressBook(bookId: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isBlank()) return
        val previousRaw = _uiState.value.addressBooks.firstOrNull { it.id == bookId }?.raw
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = bookId,
                        contentType = ADDRESS_BOOK_CONTENT_TYPE,
                        plaintext = ContactSerialization.serializeAddressBook(trimmed, previousRaw),
                    )
                }

                _uiState.update { it.copy(successMessage = "Address book renamed") }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Failed to rename address book") }
            }
        }
    }

    fun setAddressBookColor(bookId: String, color: String?) {
        val book = _uiState.value.addressBooks.firstOrNull { it.id == bookId } ?: return
        if (book.color == color) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = bookId,
                        contentType = ADDRESS_BOOK_CONTENT_TYPE,
                        plaintext = ContactSerialization.serializeAddressBook(book.name, book.raw, color = { color }),
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Failed to change the address book's colour") }
            }
        }
    }

    /**
     * Leaves a book's contacts out of "All contacts", or puts them back. The book
     * stays listed and can be picked, and its contacts are still searched.
     */
    fun setAddressBookHideFromAll(bookId: String, hide: Boolean) {
        val book = _uiState.value.addressBooks.firstOrNull { it.id == bookId } ?: return
        if (book.hideFromAll == hide) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = bookId,
                        contentType = ADDRESS_BOOK_CONTENT_TYPE,
                        plaintext = ContactSerialization.serializeAddressBook(book.name, book.raw, hideFromAll = hide),
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = t.message ?: "Failed to ${if (hide) "hide" else "show"} the address book")
                }
            }
        }
    }

    fun deleteAddressBook(bookId: String, destinationBookId: String?) {
        if (bookId == DEFAULT_ADDRESS_BOOK_ID) {
            _uiState.update { it.copy(errorMessage = "Default address book cannot be deleted") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    if (destinationBookId != null) {
                        val containedContacts = _uiState.value.contacts.filter { it.addressBookId == bookId }
                        vault.putAll(
                            containedContacts.map { contact ->
                                val moved = contact.toDraft().copy(addressBookId = destinationBookId)
                                Queued(contact.id, JSCONTACT_CONTENT_TYPE, ContactSerialization.serializeCard(moved))
                            }
                        )
                    }
                    // Contacts left in the book go to the trash with it.
                    vault.trashIds(listOf(bookId))
                }

                _uiState.update {
                    it.copy(
                        selectedBookIds = it.selectedBookIds - bookId,
                        successMessage = "Address book moved to the trash"
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Failed to delete address book") }
            }
        }
    }

    fun importContacts(drafts: List<ContactDraft>, targetBookId: String) {
        if (drafts.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    val bookId = resolveAddressBookId(targetBookId)
                    var written = 0
                    for (chunk in drafts.chunked(BULK_CHUNK)) {
                        vault.putAll(chunk.map {
                            Queued(newUuid(), JSCONTACT_CONTENT_TYPE, ContactSerialization.serializeCard(it.copy(addressBookId = bookId)))
                        })
                        written += chunk.size
                        _uiState.update { it.copy(importProgress = ImportProgress(written, drafts.size)) }
                    }
                }

                _uiState.update {
                    it.copy(
                        successMessage = "Successfully imported ${drafts.size} contacts",
                        importProgress = null
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, importProgress = null, errorMessage = t.message ?: "Failed to import contacts") }
            }
        }
    }

    fun exportContacts(format: String, targetBookId: String?): ExportResult {
        val contactsToExport = if (targetBookId == null || targetBookId == "all") {
            _uiState.value.contacts
        } else {
            _uiState.value.contacts.filter { it.addressBookId == targetBookId }
        }
        return ImportExportManager.generateExportData(format, contactsToExport, _uiState.value.addressBooks)
    }

    // --- Device Pairing Approval Flow ---

    /**
     * Answers a pairing code typed or scanned on this device, then waits for the
     * new device's reply. A string that is not a code is refused before anything
     * is sent. A reply that does not open means the code was mistyped or the
     * keys were swapped: the code is spent, and the user starts again on the new
     * device.
     */
    fun respondToPairCode(pairCode: String) {
        val code = pairCode.trim()
        if (code.isBlank()) {
            _uiState.update { it.copy(pairError = "Pairing code cannot be empty") }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(isPairingBusy = true, pairError = null, pairSuccess = null, pairPreview = null)
            }
            try {
                val response = withContext(Dispatchers.IO) { pairRespond(api, session, code) }
                _uiState.update { it.copy(isPairingBusy = false, pairResponse = response) }
                awaitPairReply(response)
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(isPairingBusy = false, pairResponse = null, pairError = t.message ?: "Pairing failed")
                }
            }
        }
    }

    private suspend fun awaitPairReply(response: CorePairResponse) {
        while (_uiState.value.pairResponse == response) {
            when (val next = withContext(Dispatchers.IO) { pairPreviewStep(api, session, response) }) {
                is PairPreviewStep.Preview -> {
                    _uiState.update { it.copy(pairPreview = next.preview) }
                    return
                }
                PairPreviewStep.Expired -> {
                    _uiState.update {
                        it.copy(
                            pairResponse = null,
                            pairError = "That pairing code expired. Start again on the new device.",
                        )
                    }
                    return
                }
                is PairPreviewStep.Wait -> delay(next.afterMs)
            }
        }
    }

    /** Signs in with [password] first, since the server wants a recent session for an approval. */
    fun approvePair(password: String) {
        val response = _uiState.value.pairResponse ?: return
        val preview = _uiState.value.pairPreview ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isPairingBusy = true, pairError = null) }
            try {
                withContext(Dispatchers.IO) {
                    session.adopt(auth.login(session.state, password))
                    pairApprove(api, session, response, preview)
                }
                _uiState.update {
                    it.copy(
                        isPairingBusy = false,
                        pairResponse = null,
                        pairPreview = null,
                        pairSuccess = "Device successfully approved!"
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(isPairingBusy = false, pairError = t.message ?: "Failed to approve device")
                }
            }
        }
    }

    /**
     * Leaves the approval, dropping a pairing this device answered but did not
     * approve. Best effort: the server forgets the pairing when it expires.
     */
    fun cancelPair() {
        val response = _uiState.value.pairResponse
        _uiState.update {
            it.copy(pairResponse = null, pairPreview = null, pairError = null, pairSuccess = null, isPairingBusy = false)
        }
        if (response != null) {
            viewModelScope.launch {
                withContext(Dispatchers.IO) { runCatching { pairCancel(api, session, response) } }
            }
        }
    }

    /** Whether [newPassword] can be used, checked before the current one is asked for. */
    fun canChangePasswordTo(newPassword: String, repeated: String): Boolean {
        val problem = PasswordPolicy.problem(newPassword, session.state.username)
            ?: "New passwords do not match.".takeIf { newPassword != repeated }
        _uiState.update { it.copy(passwordError = problem) }
        return problem == null
    }

    fun clearPasswordError() {
        _uiState.update { it.copy(passwordError = null) }
    }

    fun changePassword(currentPassword: String, newPassword: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(changingPassword = true, passwordError = null, successMessage = null) }
            try {
                // The password wraps nothing, so the device state is unchanged by it.
                withContext(Dispatchers.IO) {
                    auth.changePassword(session, currentPassword, newPassword)
                }
                _uiState.update {
                    it.copy(
                        changingPassword = false,
                        successMessage = "Password updated. Sign in again on this device.",
                        passwordChangedDevice = session.state,
                    )
                }
                passwordChangeListener(session.state)
            } catch (t: Throwable) {
                _uiState.update { it.copy(changingPassword = false, passwordError = t.message ?: "Failed to change password") }
            }
        }
    }
}

class ContactsViewModelFactory(
    private val session: Session,
    private val onPasswordChanged: (DeviceState) -> Unit = {}
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(ContactsViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return ContactsViewModel(session).also { viewModel ->
                viewModel.passwordChangeListener = onPasswordChanged
            } as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
