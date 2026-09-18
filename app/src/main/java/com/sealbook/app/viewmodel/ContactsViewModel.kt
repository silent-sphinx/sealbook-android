package com.sealbook.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sealbook.app.data.api.SealbookApi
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

data class ContactsUiState(
    val contacts: List<Contact> = emptyList(),
    val addressBooks: List<AddressBook> = emptyList(),
    val selectedBookId: String = "all",
    val searchQuery: String = "",
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val showAddDialog: Boolean = false,
    val selectedContact: Contact? = null,
)

class ContactsViewModel(private val session: Session) : ViewModel() {
    private val api = SealbookApi()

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

    fun openAddDialog() {
        _uiState.update { it.copy(showAddDialog = true) }
    }

    fun closeAddDialog() {
        _uiState.update { it.copy(showAddDialog = false) }
    }

    fun selectContact(contact: Contact?) {
        _uiState.update { it.copy(selectedContact = contact) }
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

                            if (contentType == ADDRESS_BOOK_CONTENT_TYPE || plain.contains("\"@type\":\"AddressBook\"") || plain.contains("\"@type\": \"AddressBook\"")) {
                                val j = JSONObject(plain)
                                val name = j.optString("name", "Untitled")
                                books.add(AddressBook(id = id, name = name))
                            } else {
                                val c = parseJsContact(id, plain, ciphertext, paddedSize)
                                contacts.add(c)
                            }
                        } catch (t: Throwable) {
                            // Skip non-decryptable or corrupted object
                        }
                    }

                    if (books.none { it.id == DEFAULT_ADDRESS_BOOK_ID }) {
                        books.add(0, AddressBook(id = DEFAULT_ADDRESS_BOOK_ID, name = DEFAULT_ADDRESS_BOOK_NAME))
                    }

                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            contacts = contacts,
                            addressBooks = books
                        )
                    }
                }
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Failed to load contacts") }
            }
        }
    }

    private fun parseJsContact(id: String, raw: String, ciphertext: String, paddedSize: Long): Contact {
        val j = JSONObject(raw)
        val nameObj = j.optJSONObject("name")
        val fullName = nameObj?.optString("full", "")?.ifBlank { "Untitled" } ?: "Untitled"
        val nickName = j.optJSONObject("nickNames")?.optJSONObject("n1")?.optString("name", null)
        val addressBookId = j.optString(ADDRESS_BOOK_ID_PROP, DEFAULT_ADDRESS_BOOK_ID)

        val emails = mutableListOf<ContactChannel>()
        j.optJSONObject("emails")?.let { ems ->
            val keys = ems.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val entry = ems.getJSONObject(k)
                val addr = entry.optString("address", "")
                if (addr.isNotBlank()) {
                    emails.add(ContactChannel(value = addr, kind = ChannelKind.HOME))
                }
            }
        }

        val phones = mutableListOf<ContactChannel>()
        j.optJSONObject("phones")?.let { phs ->
            val keys = phs.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val entry = phs.getJSONObject(k)
                val num = entry.optString("number", "")
                if (num.isNotBlank()) {
                    phones.add(ContactChannel(value = num, kind = ChannelKind.MOBILE))
                }
            }
        }

        val work = mutableListOf<ContactWork>()
        val orgs = j.optJSONObject("organizations")
        val titles = j.optJSONObject("titles")
        if (orgs != null) {
            val keys = orgs.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val org = orgs.getJSONObject(k).optString("name", "")
                var title: String? = null
                if (titles != null) {
                    val tKeys = titles.keys()
                    while (tKeys.hasNext()) {
                        val tk = tKeys.next()
                        val tEntry = titles.getJSONObject(tk)
                        if (tEntry.optString("organization") == k) {
                            title = tEntry.optString("name", null)
                            break
                        }
                    }
                }
                work.add(ContactWork(organization = org, title = title))
            }
        }

        var address: ContactAddress? = null
        j.optJSONObject("addresses")?.let { addrs ->
            val keys = addrs.keys()
            if (keys.hasNext()) {
                val k = keys.next()
                val a = addrs.getJSONObject(k)
                val streetArr = a.optJSONArray("street")
                val s1 = streetArr?.optString(0, null)
                val s2 = streetArr?.optString(1, null)
                address = ContactAddress(
                    street1 = s1,
                    street2 = s2,
                    locality = a.optString("locality", null),
                    region = a.optString("region", null),
                    postcode = a.optString("postCode", null),
                    country = a.optString("country", null)
                )
            }
        }

        return Contact(
            id = id,
            name = fullName,
            nickname = nickName,
            email = emails.firstOrNull()?.value,
            emails = emails,
            phones = phones,
            address = address,
            work = work,
            addressBookId = addressBookId,
            raw = raw
        )
    }

    fun addContact(name: String, email: String, phone: String, organization: String, title: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    val server = session.state.server
                    val collectionId = session.state.collectionId
                    val token = session.token
                    val ck = session.collectionKey
                    val objectId = newUuid()

                    val card = JSONObject().apply {
                        put("@type", "Card")
                        put("version", "1.0")
                        put("name", JSONObject().apply { put("full", name.trim()) })
                        put(ADDRESS_BOOK_ID_PROP, DEFAULT_ADDRESS_BOOK_ID)
                        if (email.isNotBlank()) {
                            put("emails", JSONObject().apply {
                                put("e1", JSONObject().apply { put("address", email.trim()) })
                            })
                        }
                        if (phone.isNotBlank()) {
                            put("phones", JSONObject().apply {
                                put("p1", JSONObject().apply {
                                    put("number", phone.trim())
                                    put("features", JSONObject().apply { put("mobile", true) })
                                })
                            })
                        }
                        if (organization.isNotBlank()) {
                            put("organizations", JSONObject().apply {
                                put("o1", JSONObject().apply { put("name", organization.trim()) })
                            })
                            if (title.isNotBlank()) {
                                put("titles", JSONObject().apply {
                                    put("t1", JSONObject().apply {
                                        put("name", title.trim())
                                        put("kind", "title")
                                        put("organization", "o1")
                                    })
                                })
                            }
                        }
                    }

                    val plaintext = card.toString()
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

                _uiState.update { it.copy(showAddDialog = false) }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Failed to save contact") }
            }
        }
    }
}

class ContactsViewModelFactory(private val session: Session) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(ContactsViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return ContactsViewModel(session) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
