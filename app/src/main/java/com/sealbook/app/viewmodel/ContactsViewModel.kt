package com.sealbook.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sealbook.app.data.api.SealbookApi
import com.sealbook.app.data.crypto.pairConfirmationCode
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.importer.ExportResult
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
    val device: DevicePublic
)

data class ImportProgress(val current: Int, val total: Int)

data class ContactsUiState(
    val contacts: List<Contact> = emptyList(),
    val addressBooks: List<AddressBook> = emptyList(),
    val selectedBookId: String = "all",
    val searchQuery: String = "",
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    val isAddingContact: Boolean = false,
    val editingContact: Contact? = null,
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
)

class ContactsViewModel(val session: Session) : ViewModel() {
    private val api = SealbookApi()
    var passwordChangeListener: (DeviceState) -> Unit = {}

    private val _uiState = MutableStateFlow(ContactsUiState())
    val uiState: StateFlow<ContactsUiState> = _uiState.asStateFlow()

    init {
        loadVault()
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun setSelectedBook(bookId: String) {
        _uiState.update { it.copy(selectedBookId = bookId) }
    }

    fun openAddContact() {
        _uiState.update { it.copy(isAddingContact = true, editingContact = null) }
    }

    fun closeAddContact() {
        _uiState.update { it.copy(isAddingContact = false) }
    }

    fun openEditContact(contact: Contact) {
        _uiState.update { it.copy(editingContact = contact, selectedContact = null) }
    }

    fun closeEditContact() {
        _uiState.update { it.copy(editingContact = null) }
    }

    fun selectContact(contact: Contact?) {
        _uiState.update { it.copy(selectedContact = contact) }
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

    fun loadVault() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    val server = session.state.server
                    val collectionId = session.state.collectionId
                    val token = session.token
                    val ck = session.collectionKey

                    val resp = api.listChanges(server, collectionId, token, 0)
                    val objects = resp.optJSONArray("objects") ?: JSONArray()

                    val books = mutableListOf<AddressBook>()
                    val contacts = mutableListOf<Contact>()

                    for (i in 0 until objects.length()) {
                        val obj = objects.getJSONObject(i)
                        val isTombstone = obj.optBoolean("tombstone", false)
                        if (isTombstone) continue

                        val id = obj.getString("id")
                        val nonce = obj.getString("nonce")
                        val ciphertext = obj.getString("ciphertext")
                        val paddedSize = obj.optLong("padded_size", 0L)
                        val contentType = obj.optString("content_type", "")

                        try {
                            val plain = decryptContact(
                                ckB64 = ck,
                                objectId = id,
                                collectionId = collectionId,
                                nonceB64 = nonce,
                                ciphertextB64 = ciphertext,
                                paddedSize = paddedSize.toULong()
                            )

                            if (isCalendarPayload(contentType, plain)) {
                                continue
                            } else if (contentType == ADDRESS_BOOK_CONTENT_TYPE ||
                                plain.contains("\"@type\":\"AddressBook\"") ||
                                plain.contains("\"@type\": \"AddressBook\"")
                            ) {
                                books.add(ContactSerialization.parseAddressBook(id, plain))
                            } else {
                                val c = ContactSerialization.parseCard(id, plain, ciphertext, paddedSize)
                                contacts.add(c)
                            }
                        } catch (_: Throwable) {
                            // Skip non-decryptable or corrupted object
                        }
                    }

                    if (books.none { it.id == DEFAULT_ADDRESS_BOOK_ID }) {
                        books.add(0, AddressBook(id = DEFAULT_ADDRESS_BOOK_ID, name = DEFAULT_ADDRESS_BOOK_NAME))
                    }

                    // Sort contacts alphabetically
                    val sortedContacts = contacts.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            contacts = sortedContacts,
                            addressBooks = books
                        )
                    }
                }
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Failed to load vault") }
            }
        }
    }

    fun saveContact(draft: ContactDraft, existingId: String? = null) {
        if (draft.name.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    val server = session.state.server
                    val collectionId = session.state.collectionId
                    val token = session.token
                    val ck = session.collectionKey
                    val objectId = existingId ?: newUuid()

                    val plaintext = ContactSerialization.serializeCard(draft)
                    val enc = encryptContact(ck, objectId, collectionId, plaintext)

                    val putBody = JSONObject().apply {
                        put("id", objectId)
                        put("nonce", enc.nonce)
                        put("ciphertext", enc.ciphertext)
                        put("padded_size", enc.paddedSize.toLong())
                        put("content_type", JSCONTACT_CONTENT_TYPE)
                        put("tombstone", false)
                    }

                    api.putObject(server, collectionId, token, putBody)
                }

                _uiState.update {
                    it.copy(
                        isAddingContact = false,
                        editingContact = null,
                        successMessage = if (existingId != null) "Contact updated" else "Contact added"
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Failed to save contact") }
            }
        }
    }

    fun deleteContact(contactId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    val server = session.state.server
                    val collectionId = session.state.collectionId
                    val token = session.token
                    val ck = session.collectionKey

                    val enc = encryptContact(ck, contactId, collectionId, "")

                    val putBody = JSONObject().apply {
                        put("id", contactId)
                        put("nonce", enc.nonce)
                        put("ciphertext", enc.ciphertext)
                        put("padded_size", enc.paddedSize.toLong())
                        put("content_type", JSCONTACT_CONTENT_TYPE)
                        put("tombstone", true)
                    }

                    api.putObject(server, collectionId, token, putBody)
                }

                _uiState.update {
                    it.copy(
                        selectedContact = null,
                        editingContact = null,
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
                    val server = session.state.server
                    val collectionId = session.state.collectionId
                    val token = session.token
                    val ck = session.collectionKey
                    val objectId = newUuid()

                    val plaintext = ContactSerialization.serializeAddressBook(trimmed)
                    val enc = encryptContact(ck, objectId, collectionId, plaintext)

                    val putBody = JSONObject().apply {
                        put("id", objectId)
                        put("nonce", enc.nonce)
                        put("ciphertext", enc.ciphertext)
                        put("padded_size", enc.paddedSize.toLong())
                        put("content_type", ADDRESS_BOOK_CONTENT_TYPE)
                        put("tombstone", false)
                    }

                    api.putObject(server, collectionId, token, putBody)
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
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    val server = session.state.server
                    val collectionId = session.state.collectionId
                    val token = session.token
                    val ck = session.collectionKey

                    val plaintext = ContactSerialization.serializeAddressBook(trimmed)
                    val enc = encryptContact(ck, bookId, collectionId, plaintext)

                    val putBody = JSONObject().apply {
                        put("id", bookId)
                        put("nonce", enc.nonce)
                        put("ciphertext", enc.ciphertext)
                        put("padded_size", enc.paddedSize.toLong())
                        put("content_type", ADDRESS_BOOK_CONTENT_TYPE)
                        put("tombstone", false)
                    }

                    api.putObject(server, collectionId, token, putBody)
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
                    val server = session.state.server
                    val collectionId = session.state.collectionId
                    val token = session.token
                    val ck = session.collectionKey

                    val containedContacts = _uiState.value.contacts.filter { it.addressBookId == bookId }
                    containedContacts.forEach { contact ->
                        if (destinationBookId != null) {
                            val moved = contact.toDraft().copy(addressBookId = destinationBookId)
                            val movedEnc = encryptContact(ck, contact.id, collectionId, ContactSerialization.serializeCard(moved))
                            api.putObject(server, collectionId, token, JSONObject().apply {
                                put("id", contact.id)
                                put("nonce", movedEnc.nonce)
                                put("ciphertext", movedEnc.ciphertext)
                                put("padded_size", movedEnc.paddedSize.toLong())
                                put("content_type", JSCONTACT_CONTENT_TYPE)
                                put("tombstone", false)
                            })
                        } else {
                            val contactEnc = encryptContact(ck, contact.id, collectionId, "")
                            api.putObject(server, collectionId, token, JSONObject().apply {
                                put("id", contact.id)
                                put("nonce", contactEnc.nonce)
                                put("ciphertext", contactEnc.ciphertext)
                                put("padded_size", contactEnc.paddedSize.toLong())
                                put("content_type", JSCONTACT_CONTENT_TYPE)
                                put("tombstone", true)
                            })
                        }
                    }

                    val enc = encryptContact(ck, bookId, collectionId, "")

                    val putBody = JSONObject().apply {
                        put("id", bookId)
                        put("nonce", enc.nonce)
                        put("ciphertext", enc.ciphertext)
                        put("padded_size", enc.paddedSize.toLong())
                        put("content_type", ADDRESS_BOOK_CONTENT_TYPE)
                        put("tombstone", true)
                    }

                    api.putObject(server, collectionId, token, putBody)
                }

                _uiState.update {
                    it.copy(
                        selectedBookId = if (it.selectedBookId == bookId) "all" else it.selectedBookId,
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
                    val server = session.state.server
                    val collectionId = session.state.collectionId
                    val token = session.token
                    val ck = session.collectionKey

                    for ((index, draft) in drafts.withIndex()) {
                        val objId = newUuid()
                        val cardDraft = draft.copy(addressBookId = resolveAddressBookId(targetBookId))
                        val plaintext = ContactSerialization.serializeCard(cardDraft)
                        val enc = encryptContact(ck, objId, collectionId, plaintext)

                        val putBody = JSONObject().apply {
                            put("id", objId)
                            put("nonce", enc.nonce)
                            put("ciphertext", enc.ciphertext)
                            put("padded_size", enc.paddedSize.toLong())
                            put("content_type", JSCONTACT_CONTENT_TYPE)
                            put("tombstone", false)
                        }

                        api.putObject(server, collectionId, token, putBody)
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
                        pairPreview = PairPreview(pairId = pairId, confirm = confirm, device = devicePublic)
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
                    val confirm = pairConfirmationCode(
                        preview.pairId,
                        preview.device.deviceId,
                        preview.device.mldsaPk,
                        preview.device.ed25519Pk,
                        preview.device.xwingHpkePk,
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
                    }

                    api.pairApprove(session.state.server, preview.pairId, session.token, approveBody)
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
                    val start = opaqueRegisterStart(newPassword)
                    val started = api.passwordChangeStart(session.state.server, session.token, start.request)
                    val upload = opaqueRegisterFinish(
                        start.state,
                        newPassword,
                        started.getString("response")
                    )
                    val wrap = wrapCkForPassword(session.collectionKey, newPassword)
                    changedKdfSalt = wrap.kdfSalt
                    api.passwordChange(
                        session.state.server,
                        session.token,
                        JSONObject().apply {
                            put("password_change_id", started.getString("password_change_id"))
                            put("upload", upload)
                            put("kdf_salt", wrap.kdfSalt)
                            put("recovery_nonce", wrap.recoveryNonce)
                            put("recovery_wrapped_ck", wrap.recoveryWrappedCk)
                            put("recovery_ciphersuite", wrap.recoveryCiphersuite)
                        }
                    )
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
