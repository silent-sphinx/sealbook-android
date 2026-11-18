package com.sealbook.app.viewmodel

import uniffi.sealbook_core.CorePayloadKind
import com.sealbook.app.data.payload.kindOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sealbook.app.data.ArchiveRules
import com.sealbook.app.data.api.ManifestException
import com.sealbook.app.data.api.RosterTooOldException
import com.sealbook.app.data.bookmark.BookmarkExport
import com.sealbook.app.data.bookmark.BookmarkSerialization
import com.sealbook.app.data.bookmark.CollectionTree
import com.sealbook.app.data.model.*
import com.sealbook.app.data.offline.Queued
import com.sealbook.app.data.repository.BULK_CHUNK
import com.sealbook.app.data.repository.VaultRepository
import com.sealbook.app.data.repository.VaultState
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.data.settings.AccountSettingsCollector
import com.sealbook.app.data.storage.ViewSelectionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import uniffi.sealbook_android.newUuid
import uniffi.sealbook_core.CoreBookmarkImportOptions
import uniffi.sealbook_core.recoveryPendingMessage

data class BookmarksUiState(
    val bookmarks: List<Bookmark> = emptyList(),
    val collections: List<BookmarkCollection> = emptyList(),
    /** The collection in view, or [ALL_COLLECTIONS] for every bookmark at once. */
    val selectedCollectionId: String = ALL_COLLECTIONS,
    val searchQuery: String = "",
    /** The one tag the list is narrowed to, or null for all of them. */
    val selectedTag: String? = null,
    val sort: BookmarkSort = BookmarkSort.UPDATED,
    /** The bookmark open in the form, by id, so a reload keeps the right one. */
    val editingId: String? = null,
    val draft: BookmarkDraft? = null,
    val savingDraft: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    val importProgress: ImportProgress? = null,
    /** A file with folders, waiting for the person to choose what becomes of each. */
    val pendingImport: PendingBookmarkImport? = null,
) {
    /**
     * The bookmarks the list shows, after the collection, tag and search
     * filters.
     *
     * A collection filter takes the subtree rather than the one collection: a
     * bookmark filed in a nested collection belongs to the one above it too, and
     * showing nothing for a collection whose children hold everything reads as
     * data loss.
     */
    val visibleBookmarks: List<Bookmark>
        get() {
            val scope = if (selectedCollectionId == ALL_COLLECTIONS) {
                null
            } else {
                CollectionTree.subtree(collections, selectedCollectionId).toSet()
            }
            // "All bookmarks" leaves hidden collections out, but a search reaches them.
            val hidden = if (scope == null && searchQuery.isBlank()) hiddenFromAll else emptySet()
            // An archived collection can be opened from the archive, but a
            // search never reaches into it.
            val barred = if (searchQuery.isNotBlank()) archivedCollectionIds else emptySet()
            return BookmarkSerialization.sortBookmarksBy(
                bookmarks.filter { bookmark ->
                    val id = BookmarkSerialization.resolveCollectionId(bookmark.collectionId)
                    (scope == null || id in scope) && id !in hidden && id !in barred &&
                        (selectedTag == null ||
                            bookmark.tags.any { it.equals(selectedTag, ignoreCase = true) }) &&
                        BookmarkSerialization.bookmarkMatches(bookmark, searchQuery)
                },
                sort,
            )
        }

    /** Archived collections, and every one nested under them. */
    val archivedCollectionIds: Set<String>
        get() = ArchiveRules.away(collections, { it.id }, { it.parentId }, { it.archived })

    /** Collections flagged hide-from-all, or archived, and every one nested under them. */
    val hiddenFromAll: Set<String>
        get() = collections.filter { it.hideFromAll }
            .flatMapTo(mutableSetOf()) { CollectionTree.subtree(collections, it.id) } + archivedCollectionIds

    /** Bookmarks outside the archive, which "All bookmarks" counts. */
    val liveBookmarks: List<Bookmark>
        get() = archivedCollectionIds.let { away ->
            bookmarks.filter { BookmarkSerialization.resolveCollectionId(it.collectionId) !in away }
        }

    /** Every tag in use, for the filter row. Most used first, then alphabetical. */
    val tags: List<String>
        get() {
            // Counted by lower case so two casings are one tag, but shown in the
            // casing it was first typed in rather than lowercased.
            val counts = linkedMapOf<String, Int>()
            val labels = mutableMapOf<String, String>()
            for (bookmark in liveBookmarks) {
                for (tag in bookmark.tags) {
                    val key = tag.lowercase()
                    counts[key] = (counts[key] ?: 0) + 1
                    labels.putIfAbsent(key, tag)
                }
            }
            return counts.entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .mapNotNull { labels[it.key] }
        }

    val rows: List<CollectionTree.Node> get() = CollectionTree.flatten(CollectionTree.build(collections))
}

class BookmarksViewModel(val session: Session) : ViewModel() {

    /**
     * The one vault, shared with the other screens: a bookmark is an ordinary
     * object in the same sealed collection, read and decrypted once for all of
     * them rather than once per screen.
     */
    private val vault: VaultRepository = VaultStore.of(session)

    private val _uiState = MutableStateFlow(
        BookmarksUiState(
            sort = BookmarkSort.fromKey(ViewSelectionStore.loadChoice(session, ViewSelectionStore.BOOKMARK_SORT)),
        ),
    )
    val uiState: StateFlow<BookmarksUiState> = _uiState.asStateFlow()

    /** Set on the first attempt, successful or not. See [ensureDefaultCollection]. */
    private var ensuredDefaultCollection = false

    init {
        observeVault()
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, successMessage = null) }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun selectCollection(collectionId: String) {
        _uiState.update { it.copy(selectedCollectionId = collectionId) }
    }

    fun setSort(sort: BookmarkSort) {
        _uiState.update { it.copy(sort = sort) }
        ViewSelectionStore.saveChoice(session, ViewSelectionStore.BOOKMARK_SORT, sort.key)
    }

    fun selectTag(tag: String?) {
        _uiState.update { it.copy(selectedTag = if (it.selectedTag == tag) null else tag) }
    }

    /** Triggers a fresh read of the shared vault; the collector applies the result. */
    fun loadVault() {
        vault.refresh()
    }

    private fun observeVault() {
        val mapper = vault.mapper("bookmarks", ::mapBookmarks)
        viewModelScope.launch {
            vault.state.collect { vs ->
                val loaded = mapper.of(vs.objects)
                applyLoaded(loaded, vs)
                if (vs.loaded && vs.error == null) ensureDefaultCollection()
            }
        }
        vault.start()
    }

    private data class LoadedBookmarks(
        val bookmarks: List<Bookmark>,
        val collections: List<BookmarkCollection>,
    )

    private fun mapBookmarks(objects: List<VaultObject>): LoadedBookmarks {
        val bookmarks = mutableListOf<Bookmark>()
        val collections = mutableListOf<BookmarkCollection>()
        val settings = AccountSettingsCollector()

        for (obj in objects) {
            val kind = kindOf(obj.contentType, obj.payload)
            when {
                settings.offer(obj.id, kind, obj.payload) -> Unit

                kind == CorePayloadKind.BOOKMARK ->
                    bookmarks.add(vault.parsed.of("bookmark", obj) { BookmarkSerialization.parseBookmark(it.id, it.payload) })

                kind == CorePayloadKind.BOOKMARK_COLLECTION ->
                    collections.add(vault.parsed.of("bookmarkCollection", obj) { BookmarkSerialization.parseCollection(it.id, it.payload) })

                // Contacts, calendars and notes share the collection and are
                // simply not ours.
                else -> Unit
            }
        }

        settings.publish()
        return LoadedBookmarks(
            bookmarks = BookmarkSerialization.sortBookmarks(bookmarks),
            collections = BookmarkSerialization.sortCollections(collections),
        )
    }

    private fun applyLoaded(loaded: LoadedBookmarks, vs: VaultState) {
        _uiState.update { state ->
            val ids = loaded.collections.map { it.id }.toSet()
            state.copy(
                isLoading = vs.isLoading,
                // A fresh read clears the previous load error; a failed one shows it.
                // A write failure's own message is left untouched, as no read is running.
                errorMessage = when {
                    vs.error != null -> vaultErrorMessage(vs.error, "Failed to load bookmarks")
                    vs.isLoading -> null
                    else -> state.errorMessage
                },
                bookmarks = loaded.bookmarks,
                collections = loaded.collections,
                // A collection deleted on another device must not keep the
                // filter pointed at an id that is gone, which would show no
                // bookmarks with no row left to switch off.
                selectedCollectionId = if (
                    state.selectedCollectionId == ALL_COLLECTIONS ||
                    state.selectedCollectionId in ids
                ) {
                    state.selectedCollectionId
                } else {
                    ALL_COLLECTIONS
                },
                // Likewise a tag that no bookmark carries any more.
                selectedTag = state.selectedTag?.takeIf { tag ->
                    loaded.bookmarks.any { bookmark ->
                        bookmark.tags.any { it.equals(tag, ignoreCase = true) }
                    }
                },
                // A bookmark deleted elsewhere closes the form rather than
                // leaving it on one that no longer exists. A draft being
                // created has no stored bookmark yet, so it is left alone.
                editingId = state.editingId?.takeIf { id ->
                    state.draft?.raw == null || loaded.bookmarks.any { it.id == id }
                },
                draft = if (
                    state.editingId != null &&
                    state.draft?.raw != null &&
                    loaded.bookmarks.none { it.id == state.editingId }
                ) {
                    null
                } else {
                    state.draft
                },
            )
        }
    }

    /**
     * Creates the reserved default collection if the vault has none, so a
     * bookmark has somewhere to live on an account nobody has set one up on.
     *
     * Attempted once per session: a write can fail where the read did not, and
     * retrying on every refresh would turn one failure into a loop.
     */
    private suspend fun ensureDefaultCollection() {
        // Offline the copy may predate the default, and a write at its fixed id
        // would merge over a rename made elsewhere. A vault awaiting recovery
        // refuses every write until its key is replaced.
        if (ensuredDefaultCollection || session.offline || session.recoveryPending) return
        ensuredDefaultCollection = true
        if (_uiState.value.collections.any { it.id == DEFAULT_BOOKMARK_COLLECTION_ID }) return
        try {
            withContext(Dispatchers.IO) {
                vault.put(
                    objectId = DEFAULT_BOOKMARK_COLLECTION_ID,
                    contentType = BOOKMARK_COLLECTION_CONTENT_TYPE,
                    plaintext = BookmarkSerialization.serializeCollection(
                        DEFAULT_BOOKMARK_COLLECTION_NAME,
                    ),
                )
            }
            vault.refresh()
        } catch (t: Throwable) {
            _uiState.update {
                it.copy(
                    errorMessage = vaultErrorMessage(t, "Failed to create the default collection"),
                )
            }
        }
    }

    /**
     * A manifest failure is not a transient network problem and must not read
     * like one: it means the server served something no device signed for.
     */
    private fun vaultErrorMessage(error: Throwable, fallback: String): String = when (error) {
        is RosterTooOldException -> error.message ?: fallback
        is ManifestException ->
            "This vault does not match what your devices signed for, so it was not opened. " +
                (error.message ?: "")
        else -> error.message ?: fallback
    }

    // --- Editing -------------------------------------------------------------

    /**
     * Opens an empty form without writing anything.
     *
     * The id is issued here rather than on save so the form has one object to
     * write to however many times it is saved.
     */
    fun newBookmark() {
        val collectionId = _uiState.value.selectedCollectionId.takeIf { it != ALL_COLLECTIONS }
            ?: DEFAULT_BOOKMARK_COLLECTION_ID
        _uiState.update {
            it.copy(
                editingId = newUuid(),
                draft = BookmarkSerialization.emptyBookmarkDraft(collectionId),
                errorMessage = null,
            )
        }
    }

    fun editBookmark(bookmark: Bookmark) {
        _uiState.update {
            it.copy(editingId = bookmark.id, draft = bookmark.toDraft(), errorMessage = null)
        }
    }

    fun editDraft(update: (BookmarkDraft) -> BookmarkDraft) {
        val draft = _uiState.value.draft ?: return
        _uiState.update { it.copy(draft = update(draft)) }
    }

    /** Closes the form without writing: a bookmark is short, so it has a save button. */
    fun closeForm() {
        _uiState.update { it.copy(editingId = null, draft = null) }
    }

    fun saveDraft() {
        val state = _uiState.value
        val draft = state.draft ?: return
        val id = state.editingId ?: return
        if (!BookmarkSerialization.isValidUrl(draft.url)) {
            _uiState.update { it.copy(errorMessage = "That does not look like a web address.") }
            return
        }
        if (!BookmarkSerialization.bookmarkFitsObjectLimit(draft)) {
            _uiState.update {
                it.copy(errorMessage = "This bookmark is larger than the 8 MB limit for one object.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(savingDraft = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = id,
                        contentType = BOOKMARK_CONTENT_TYPE,
                        plaintext = BookmarkSerialization.serializeBookmark(draft),
                    )
                }
                _uiState.update {
                    it.copy(
                        savingDraft = false,
                        editingId = null,
                        draft = null,
                        successMessage = if (draft.raw == null) "Bookmark saved" else "Bookmark updated",
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        savingDraft = false,
                        errorMessage = vaultErrorMessage(t, "Failed to save bookmark"),
                    )
                }
            }
        }
    }

    fun moveToCollection(bookmark: Bookmark, collectionId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = bookmark.id,
                        contentType = BOOKMARK_CONTENT_TYPE,
                        plaintext = BookmarkSerialization.serializeBookmark(
                            bookmark.toDraft().copy(collectionId = collectionId),
                        ),
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = vaultErrorMessage(t, "Failed to move bookmark"),
                    )
                }
            }
        }
    }

    fun deleteBookmark(bookmark: Bookmark) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = bookmark.id,
                        contentType = BOOKMARK_CONTENT_TYPE,
                        plaintext = "",
                        tombstone = true,
                    )
                }
                _uiState.update {
                    it.copy(
                        editingId = it.editingId?.takeIf { id -> id != bookmark.id },
                        draft = if (it.editingId == bookmark.id) null else it.draft,
                        successMessage = "Bookmark deleted",
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = vaultErrorMessage(t, "Failed to delete bookmark"),
                    )
                }
            }
        }
    }

    // --- Collections ---------------------------------------------------------

    fun createCollection(name: String, parentId: String? = null) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = newUuid(),
                        contentType = BOOKMARK_COLLECTION_CONTENT_TYPE,
                        plaintext = BookmarkSerialization.serializeCollection(trimmed, parentId),
                    )
                }
                _uiState.update { it.copy(successMessage = "Collection created") }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = vaultErrorMessage(t, "Failed to create collection"),
                    )
                }
            }
        }
    }

    /**
     * Renames a collection, carrying its stored payload through.
     *
     * `parentId` is written from the stored collection rather than left to the
     * merge, so a rename here keeps its place in the tree.
     */
    fun renameCollection(collectionId: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        val existing = _uiState.value.collections.firstOrNull { it.id == collectionId }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = collectionId,
                        contentType = BOOKMARK_COLLECTION_CONTENT_TYPE,
                        plaintext = BookmarkSerialization.serializeCollection(
                            trimmed,
                            existing?.parentId,
                            existing?.raw,
                        ),
                    )
                }
                _uiState.update { it.copy(successMessage = "Collection renamed") }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = vaultErrorMessage(t, "Failed to rename collection"),
                    )
                }
            }
        }
    }

    fun setCollectionColor(collectionId: String, color: String?) {
        val existing = _uiState.value.collections.firstOrNull { it.id == collectionId } ?: return
        if (existing.color == color) return
        writeCollection(existing, "Failed to change the collection's colour") {
            BookmarkSerialization.serializeCollection(existing.name, existing.parentId, existing.raw, color = { color })
        }
    }

    fun setCollectionArchived(collectionId: String, archived: Boolean) {
        val existing = _uiState.value.collections.firstOrNull { it.id == collectionId } ?: return
        if (existing.archived == archived || collectionId == DEFAULT_BOOKMARK_COLLECTION_ID) return
        writeCollection(existing, "Failed to ${if (archived) "archive" else "restore"} the collection") {
            BookmarkSerialization.serializeCollection(
                existing.name, existing.parentId, existing.raw, archived = archived,
            )
        }
        if (archived) {
            _uiState.update {
                val away = ArchiveRules.away(
                    it.collections.map { c -> if (c.id == collectionId) c.copy(archived = true) else c },
                    { c -> c.id }, { c -> c.parentId }, { c -> c.archived },
                )
                it.copy(
                    selectedCollectionId = if (it.selectedCollectionId in away) ALL_COLLECTIONS else it.selectedCollectionId,
                )
            }
        }
    }

    fun setCollectionHideFromAll(collectionId: String, hide: Boolean) {
        val existing = _uiState.value.collections.firstOrNull { it.id == collectionId } ?: return
        writeCollection(existing, "Failed to update the collection") {
            BookmarkSerialization.serializeCollection(existing.name, existing.parentId, existing.raw, hideFromAll = hide)
        }
    }

    private fun writeCollection(existing: BookmarkCollection, failure: String, plaintext: () -> String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = existing.id,
                        contentType = BOOKMARK_COLLECTION_CONTENT_TYPE,
                        plaintext = plaintext(),
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = vaultErrorMessage(t, failure)) }
            }
        }
    }

    fun moveCollection(collectionId: String, parentId: String?) {
        val collections = _uiState.value.collections
        if (!CollectionTree.canMove(collections, collectionId, parentId)) {
            _uiState.update {
                it.copy(
                    errorMessage = if (collectionId == DEFAULT_BOOKMARK_COLLECTION_ID) {
                        "The default collection stays at the top level."
                    } else {
                        "A collection cannot be moved inside itself."
                    },
                )
            }
            return
        }
        val existing = collections.firstOrNull { it.id == collectionId } ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = collectionId,
                        contentType = BOOKMARK_COLLECTION_CONTENT_TYPE,
                        plaintext = BookmarkSerialization.serializeCollection(
                            existing.name,
                            parentId,
                            existing.raw,
                        ),
                    )
                }
                _uiState.update { it.copy(successMessage = "Collection moved") }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = vaultErrorMessage(t, "Failed to move collection"),
                    )
                }
            }
        }
    }

    /**
     * Deletes a collection, keeping what was in it.
     *
     * Its children are promoted to its parent and its bookmarks reassigned
     * there, which is what the web client does: taking a subtree of saved links
     * out behind one confirm dialog is the wrong default when the vault has no
     * undo, so the collection goes and its contents stay.
     *
     * The default collection cannot go: it is the id every client falls back to,
     * so a bookmark written by one that has never seen this collection would
     * land in a collection that does not exist.
     */
    fun deleteCollection(collectionId: String) {
        if (collectionId == DEFAULT_BOOKMARK_COLLECTION_ID) {
            _uiState.update { it.copy(errorMessage = "The default collection cannot be deleted.") }
            return
        }
        val state = _uiState.value
        val parentId = CollectionTree.parentOf(state.collections, collectionId)
        val children = state.collections.filter { it.parentId == collectionId }
        val affected = state.bookmarks.filter {
            BookmarkSerialization.resolveCollectionId(it.collectionId) == collectionId
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.putAll(
                        children.map {
                            Queued(
                                it.id,
                                BOOKMARK_COLLECTION_CONTENT_TYPE,
                                BookmarkSerialization.serializeCollection(it.name, parentId, it.raw),
                            )
                        } + affected.map {
                            Queued(
                                it.id,
                                BOOKMARK_CONTENT_TYPE,
                                BookmarkSerialization.serializeBookmark(
                                    it.toDraft().copy(collectionId = parentId ?: DEFAULT_BOOKMARK_COLLECTION_ID),
                                ),
                            )
                        } + Queued(collectionId, BOOKMARK_COLLECTION_CONTENT_TYPE, "", tombstone = true)
                    )
                }
                _uiState.update {
                    it.copy(
                        selectedCollectionId = parentId ?: ALL_COLLECTIONS,
                        successMessage = "Collection deleted",
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = vaultErrorMessage(t, "Failed to delete collection"),
                    )
                }
            }
        }
    }

    // --- Import and export ---------------------------------------------------

    /** The bookmarks filed directly in [collectionId], or every one for null, as the web exports them. */
    fun exportBookmarks(collectionId: String?): BookmarkExportFile {
        val state = _uiState.value
        val chosen = state.bookmarks.filter {
            collectionId == null || BookmarkSerialization.resolveCollectionId(it.collectionId) == collectionId
        }
        val now = java.time.Instant.now()
        return BookmarkExportFile(
            filename = "sealbook-bookmarks-${now.toString().take(10)}.json",
            data = BookmarkExport.write(BookmarkSerialization.sortBookmarks(chosen), state.collections, now.toString()),
        )
    }

    /**
     * Reads a bookmark file to import into [collectionId], or into a new collection when
     * [newCollectionName] is set. A file with folders waits in [BookmarksUiState.pendingImport]
     * for the person to say what becomes of each; one without is written at once.
     */
    fun importBookmarks(content: String, collectionId: String, newCollectionName: String?) {
        if (session.recoveryPending) {
            _uiState.update { it.copy(errorMessage = recoveryPendingMessage()) }
            return
        }
        val read = try {
            BookmarkExport.read(content, collectionId)
        } catch (t: Throwable) {
            _uiState.update { it.copy(errorMessage = "Failed to read file: ${t.message ?: "not a bookmarks file."}") }
            return
        }
        if (read.bookmarks.isEmpty()) {
            _uiState.update {
                it.copy(
                    errorMessage = if (read.skipped > 0) {
                        "Nothing in that file could be imported: every entry was missing a URL or was not a web page."
                    } else {
                        "No bookmarks could be read from that file. Expected a browser bookmarks export, a Sealbook export or a JSON array of bookmarks."
                    },
                )
            }
            return
        }
        val pending = PendingBookmarkImport(read, collectionId, newCollectionName?.trim().orEmpty())
        if (BookmarkExport.hasFolders(read)) {
            _uiState.update { it.copy(pendingImport = pending, errorMessage = null, successMessage = null) }
        } else {
            runImport(pending)
        }
    }

    fun setImportOptions(options: CoreBookmarkImportOptions) {
        _uiState.update { state -> state.copy(pendingImport = state.pendingImport?.copy(options = options)) }
    }

    fun cancelImport() {
        _uiState.update { it.copy(pendingImport = null) }
    }

    fun confirmImport() {
        val pending = _uiState.value.pendingImport ?: return
        _uiState.update { it.copy(pendingImport = null) }
        runImport(pending)
    }

    private fun runImport(pending: PendingBookmarkImport) {
        val state = _uiState.value
        val target = if (pending.newCollectionName.isNotEmpty()) newUuid() else pending.collectionId
        val plan = BookmarkExport.plan(pending.read, state.collections, target, pending.options)
        val total = plan.bookmarks.size
        if (total == 0) {
            _uiState.update { it.copy(errorMessage = "Every bookmark in that file is in a skipped folder, so nothing was imported.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(importProgress = ImportProgress(0, total), errorMessage = null, successMessage = null) }
            var written = 0
            val targetName = pending.newCollectionName.ifEmpty {
                BookmarkSerialization.collectionNameById(state.collections, pending.collectionId)
            }
            try {
                withContext(Dispatchers.IO) {
                    if (pending.newCollectionName.isNotEmpty()) {
                        vault.put(
                            objectId = target,
                            contentType = BOOKMARK_COLLECTION_CONTENT_TYPE,
                            plaintext = BookmarkSerialization.serializeCollection(pending.newCollectionName),
                        )
                    }
                    for (collection in plan.collections) {
                        vault.put(
                            objectId = collection.id,
                            contentType = BOOKMARK_COLLECTION_CONTENT_TYPE,
                            plaintext = BookmarkSerialization.serializeCollection(collection.name, collection.parentId),
                        )
                    }
                    for (chunk in plan.bookmarks.chunked(BULK_CHUNK)) {
                        vault.putAll(chunk.map {
                            Queued(newUuid(), BOOKMARK_CONTENT_TYPE, BookmarkSerialization.serializeBookmark(it))
                        })
                        written += chunk.size
                        _uiState.update { it.copy(importProgress = ImportProgress(written, total)) }
                    }
                }
                val made = plan.collections.size
                val skipped = pending.read.skipped
                _uiState.update {
                    it.copy(
                        importProgress = null,
                        successMessage = "Imported $written bookmark${if (written == 1) "" else "s"} into " +
                            (if (made > 0) "$made new collection${if (made == 1) "" else "s"}" else "\"$targetName\"") + "." +
                            (if (skipped > 0) " $skipped entr${if (skipped == 1) "y was" else "ies were"} missing a URL or not a web page, and skipped." else "") +
                            (if (plan.excluded > 0) " ${plan.excluded} in skipped folders ${if (plan.excluded == 1) "was" else "were"} left out." else ""),
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        importProgress = null,
                        errorMessage = "Import stopped after $written of $total: ${vaultErrorMessage(t, "the write failed")}",
                    )
                }
            }
            loadVault()
        }
    }
}

/** A read bookmark file and how its folders will be imported, until the person confirms. */
data class PendingBookmarkImport(
    val read: BookmarkExport.ImportResult,
    val collectionId: String,
    /** Empty when the bookmarks go in [collectionId]. */
    val newCollectionName: String,
    val options: CoreBookmarkImportOptions = BookmarkExport.NO_FOLDERS,
)

/** A finished export, waiting for the file picker to say where it goes. */
data class BookmarkExportFile(val filename: String, val data: String)

class BookmarksViewModelFactory(private val session: Session) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(BookmarksViewModel::class.java)) {
            return BookmarksViewModel(session) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
