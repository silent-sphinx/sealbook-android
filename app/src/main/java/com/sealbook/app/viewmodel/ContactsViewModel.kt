package com.sealbook.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sealbook.app.data.api.AuthClient
import com.sealbook.app.data.api.ManifestException
import com.sealbook.app.data.api.RosterTooOldException
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.repository.VaultRepository
import com.sealbook.app.data.repository.VaultState
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.data.api.devicesJson
import com.sealbook.app.data.api.pinSealedRoster
import com.sealbook.app.data.api.rosterDevices
import com.sealbook.app.data.api.rosterKeyEpoch
import com.sealbook.app.data.api.rosterPhraseKeys
import com.sealbook.app.data.api.rosterSeq
import com.sealbook.app.data.api.verifiedRosterChain
import uniffi.sealbook_android.pairConfirmationCode
import uniffi.sealbook_android.rosterSealDevice
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.importer.ExportResult
import com.sealbook.app.data.settings.AccountSettingsCollector
import com.sealbook.app.data.importer.ImportExportManager
import com.sealbook.app.data.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import uniffi.sealbook_android.*

data class PairPreview(
    val pairId: String,
    val confirm: String,
    val device: DevicePublic,
    /** The roster the joining device anchored on, when the server reports it. */
    val rosterSeq: ULong? = null,
)

data class ImportProgress(val current: Int, val total: Int)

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
    val showImportExportDialog: Boolean = false,
    val showSettingsDialog: Boolean = false,
    val pairPreview: PairPreview? = null,
    val isPairingBusy: Boolean = false,
    val pairError: String? = null,
    val pairSuccess: String? = null,
    val passwordChangedDevice: DeviceState? = null,
    val importProgress: ImportProgress? = null,
) {
    /** The one book in view, for the controls that can only take one: import and export. */
    val selectedBookId: String
        get() = selectedBookIds.singleOrNull() ?: ALL_ADDRESS_BOOKS
}

class ContactsViewModel(val session: Session) : ViewModel() {
    private val api = SealbookApi()
    private val auth = AuthClient(api)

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
    var passwordChangeListener: (DeviceState) -> Unit = {}

    private val _uiState = MutableStateFlow(ContactsUiState())
    val uiState: StateFlow<ContactsUiState> = _uiState.asStateFlow()

    init {
        observeVault()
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

    fun openImportExportDialog() {
        _uiState.update { it.copy(showImportExportDialog = true) }
    }

    fun closeImportExportDialog() {
        _uiState.update { it.copy(showImportExportDialog = false) }
    }

    fun openSettingsDialog() {
        _uiState.update {
            it.copy(
                showSettingsDialog = true,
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
     * books. [vault.start] shows the offline snapshot at once and kicks off the
     * first server read.
     */
    private fun observeVault() {
        viewModelScope.launch {
            vault.state.collect { vs ->
                val loaded = withContext(Dispatchers.Default) { mapContacts(vs.objects) }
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
            val effectiveContentType = obj.contentType

            if (settings.offer(id, effectiveContentType, payloadType(plain), plain)) {
                continue
            } else if (isCalendarPayload(effectiveContentType, plain)) {
                continue
            } else if (effectiveContentType == ADDRESS_BOOK_CONTENT_TYPE ||
                plain.contains("\"@type\":\"AddressBook\"") ||
                plain.contains("\"@type\": \"AddressBook\"")
            ) {
                books.add(ContactSerialization.parseAddressBook(id, plain))
            } else if (effectiveContentType == JSCONTACT_CONTENT_TYPE) {
                // A card with no usable name still belongs in the list: hiding
                // it made the contact look deleted while it stayed in the vault,
                // and the web client shows it.
                contacts.add(
                    ContactSerialization.parseCard(id, plain, obj.ciphertext, obj.paddedSize)
                )
            }
        }

        settings.publish()

        if (books.none { it.id == DEFAULT_ADDRESS_BOOK_ID }) {
            books.add(0, AddressBook(id = DEFAULT_ADDRESS_BOOK_ID, name = DEFAULT_ADDRESS_BOOK_NAME))
        }

        return LoadedContacts(
            contacts = contacts.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }),
            books = books,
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
                // left to switch off.
                selectedBookIds = it.selectedBookIds.intersect(loaded.books.map { book -> book.id }.toSet()),
                // Keeps the open detail page showing what was just saved rather
                // than the snapshot it was opened with, and backs out of a
                // contact removed elsewhere.
                selectedContact = it.selectedContact?.let { sel -> loaded.contacts.firstOrNull { c -> c.id == sel.id } },
            )
        }
    }

    private fun payloadType(raw: String): String? = try {
        JSONObject(raw).optString("@type").takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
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
                withContext(Dispatchers.IO) {
                    val objectId = existingId ?: newUuid()
                    vault.put(
                        objectId = objectId,
                        contentType = JSCONTACT_CONTENT_TYPE,
                        plaintext = ContactSerialization.serializeCard(draft),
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

    fun deleteContact(contactId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = contactId,
                        contentType = JSCONTACT_CONTENT_TYPE,
                        plaintext = "",
                        tombstone = true,
                    )
                }

                _uiState.update {
                    it.copy(
                        selectedContact = null,
                        isEditingContact = false,
                        successMessage = "Contact deleted"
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

    fun deleteAddressBook(bookId: String, destinationBookId: String?) {
        if (bookId == DEFAULT_ADDRESS_BOOK_ID) {
            _uiState.update { it.copy(errorMessage = "Default address book cannot be deleted") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    // Each write carries its own manifest, so these run one at a time
                    // rather than in parallel: the second would otherwise present a
                    // stale sequence and be rejected.
                    val containedContacts = _uiState.value.contacts.filter { it.addressBookId == bookId }
                    containedContacts.forEach { contact ->
                        if (destinationBookId != null) {
                            val moved = contact.toDraft().copy(addressBookId = destinationBookId)
                            vault.put(
                                objectId = contact.id,
                                contentType = JSCONTACT_CONTENT_TYPE,
                                plaintext = ContactSerialization.serializeCard(moved),
                            )
                        } else {
                            vault.put(
                                objectId = contact.id,
                                contentType = JSCONTACT_CONTENT_TYPE,
                                plaintext = "",
                                tombstone = true,
                            )
                        }
                    }

                    vault.put(
                        objectId = bookId,
                        contentType = ADDRESS_BOOK_CONTENT_TYPE,
                        plaintext = "",
                        tombstone = true,
                    )
                }

                _uiState.update {
                    it.copy(
                        selectedBookIds = it.selectedBookIds - bookId,
                        successMessage = "Address book deleted"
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
                    for ((index, draft) in drafts.withIndex()) {
                        val cardDraft = draft.copy(addressBookId = resolveAddressBookId(targetBookId))
                        vault.put(
                            objectId = newUuid(),
                            contentType = JSCONTACT_CONTENT_TYPE,
                            plaintext = ContactSerialization.serializeCard(cardDraft),
                        )
                        _uiState.update { it.copy(importProgress = ImportProgress(index + 1, drafts.size)) }
                    }
                }

                _uiState.update {
                    it.copy(
                        showImportExportDialog = false,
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

    fun previewPair(pairCode: String) {
        val code = pairCode.trim()
        if (code.isBlank()) {
            _uiState.update { it.copy(pairError = "Pairing code cannot be empty") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isPairingBusy = true, pairError = null, pairSuccess = null, pairPreview = null) }
            try {
                val resp = withContext(Dispatchers.IO) {
                    api.pairStatus(session.state.server, code, session.token)
                }
                val confirm = resp.getString("confirm")
                val pairId = resp.getString("pair_id")
                val devObj = resp.optJSONObject("device")
                if (devObj == null) {
                    _uiState.update { it.copy(isPairingBusy = false, pairError = "Pairing request expired or invalid") }
                    return@launch
                }
                val devicePublic = DevicePublic(
                    deviceId = devObj.getString("device_id"),
                    mldsaPk = devObj.getString("mldsa_pk"),
                    ed25519Pk = devObj.getString("ed25519_pk"),
                    xwingHpkePk = devObj.getString("xwing_hpke_pk")
                )
                _uiState.update {
                    it.copy(
                        isPairingBusy = false,
                        pairPreview = PairPreview(
                            pairId = pairId,
                            confirm = confirm,
                            device = devicePublic,
                            rosterSeq = if (resp.isNull("roster_seq")) {
                                null
                            } else {
                                resp.optLong("roster_seq", 0L).toULong()
                            },
                        )
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isPairingBusy = false,
                        pairError = t.message ?: "Failed to retrieve pairing request"
                    )
                }
            }
        }
    }

    fun approvePair() {
        val preview = _uiState.value.pairPreview ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isPairingBusy = true, pairError = null) }
            try {
                withContext(Dispatchers.IO) {
                    // The anchor is a roster this device verified, not the one the
                    // server asserts: the code is recomputed from it and the typed code
                    // compared against that.
                    val anchor = verifiedRosterChain(api, session)
                    val roster = anchor.rosterJson
                    if (rosterKeyEpoch(roster) != session.keyEpoch) {
                        throw IllegalStateException(
                            "The vault key has been rotated since this device fetched it. Sign in " +
                                "again and approve the new device after that."
                        )
                    }
                    val enrolled = rosterDevices(roster)
                    if (enrolled.any { it.deviceId == preview.device.deviceId }) {
                        throw IllegalStateException("That device is already enrolled.")
                    }
                    if (preview.rosterSeq != null && preview.rosterSeq != anchor.pin.rosterSeq) {
                        // A rotation or another pairing landed while this one waited, so
                        // the two sides would fold different anchors into the code.
                        throw IllegalStateException(
                            "The new device started pairing against roster ${preview.rosterSeq} " +
                                "but this account is now on roster ${anchor.pin.rosterSeq}. Start the " +
                                "pairing again."
                        )
                    }
                    session.roster = roster
                    val confirm = pairConfirmationCode(
                        pairId = preview.pairId,
                        deviceId = preview.device.deviceId,
                        mldsaPkB64 = preview.device.mldsaPk,
                        ed25519PkB64 = preview.device.ed25519Pk,
                        hpkePkB64 = preview.device.xwingHpkePk,
                        rosterSeq = anchor.pin.rosterSeq,
                        rosterTranscriptB64 = anchor.pin.transcript,
                    )
                    if (confirm != preview.confirm) {
                        throw IllegalStateException("Pairing confirmation mismatch")
                    }
                    val wrap = wrapCkForDevice(session.collectionKey, preview.device.xwingHpkePk)
                    val grant = pairGrantSign(
                        mldsaSeedB64 = session.state.mldsaSeed,
                        ed25519SkB64 = session.state.ed25519Sk,
                        pairId = preview.pairId,
                        approverDeviceId = session.state.deviceId,
                        newDeviceId = preview.device.deviceId,
                        mldsaPkB64 = preview.device.mldsaPk,
                        ed25519PkB64 = preview.device.ed25519Pk,
                        hpkePkB64 = preview.device.xwingHpkePk,
                        confirm = confirm
                    )

                    val (phraseMldsaPk, phraseEd25519Pk) = rosterPhraseKeys(roster)
                    val nextRoster = rosterSealDevice(
                        collectionId = session.state.collectionId,
                        rosterSeq = rosterSeq(roster) + 1uL,
                        keyEpoch = rosterKeyEpoch(roster),
                        devicesJson = devicesJson(enrolled + preview.device),
                        phraseMldsaPkB64 = phraseMldsaPk,
                        phraseEd25519PkB64 = phraseEd25519Pk,
                        signerDeviceId = session.state.deviceId,
                        mldsaSeedB64 = session.state.mldsaSeed,
                        ed25519SkB64 = session.state.ed25519Sk,
                        ckB64 = session.collectionKey,
                    )

                    val approveBody = JSONObject().apply {
                        put("wrap", JSONObject().apply {
                            put("recipient_kind", "device")
                            put("recipient_id", preview.device.deviceId)
                            put("hpke_enc", wrap.enc)
                            put("wrapped_ck", wrap.wrappedCk)
                            put("ciphersuite", wrap.ciphersuite)
                        })
                        put("grant", JSONObject().apply {
                            put("mldsa", grant.mldsa)
                            put("ed25519", grant.ed25519)
                        })
                        put("confirmation", confirm)
                        // The roster step that adds the device, signed by this one. It
                        // is what lets the joining device, and every other device,
                        // accept the new one without trusting the server's word.
                        put("roster", JSONObject(nextRoster))
                    }

                    api.pairApprove(session.state.server, preview.pairId, session.token, approveBody)
                    // The account is on the roster this device just signed, so move the
                    // pin onto it rather than waiting to be served it back.
                    pinSealedRoster(session, nextRoster)
                }

                _uiState.update {
                    it.copy(
                        isPairingBusy = false,
                        pairPreview = null,
                        pairSuccess = "Device successfully approved!"
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isPairingBusy = false,
                        pairError = t.message ?: "Failed to approve device"
                    )
                }
            }
        }
    }

    fun cancelPair() {
        _uiState.update { it.copy(pairPreview = null, pairError = null, pairSuccess = null, isPairingBusy = false) }
    }

    fun changePassword(currentPassword: String, newPassword: String) {
        if (currentPassword.isBlank() || newPassword.length < 8) {
            _uiState.update { it.copy(errorMessage = "Enter the current password and a new password of at least 8 characters") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, successMessage = null) }
            var changedKdfSalt: String? = null
            try {
                withContext(Dispatchers.IO) {
                    changedKdfSalt = auth.changePassword(session, newPassword).kdfSalt
                }
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        successMessage = "Password updated. Sign in again on this device.",
                        passwordChangedDevice = changedKdfSalt?.let { salt -> session.state.copy(kdfSalt = salt) }
                    )
                }
                changedKdfSalt?.let { passwordChangeListener(session.state.copy(kdfSalt = it)) }
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Failed to change password") }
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
