package com.sealbook.app.viewmodel

import uniffi.sealbook_core.CorePayloadKind
import com.sealbook.app.data.ArchiveRules
import com.sealbook.app.data.TagRules
import com.sealbook.app.data.trashIds
import com.sealbook.app.data.payload.kindOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sealbook.app.data.api.AttachmentClient
import com.sealbook.app.data.api.ManifestException
import com.sealbook.app.data.api.RosterTooOldException
import com.sealbook.app.data.model.*
import com.sealbook.app.data.model.VaultObject
import com.sealbook.app.data.offline.Queued
import com.sealbook.app.data.repository.BULK_CHUNK
import com.sealbook.app.data.repository.VaultRepository
import com.sealbook.app.data.repository.VaultState
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.data.note.Markdown
import com.sealbook.app.data.note.NoteAutosave
import com.sealbook.app.data.note.NoteEditSession
import com.sealbook.app.data.note.NoteExport
import com.sealbook.app.data.note.NoteHistory
import com.sealbook.app.data.note.NoteSaveState
import com.sealbook.app.data.note.PhotoPreview
import com.sealbook.app.data.note.NoteSerialization
import com.sealbook.app.data.note.NoteTree
import com.sealbook.app.data.note.NotebookTree
import com.sealbook.app.data.settings.AccountSettingsCollector
import com.sealbook.app.data.storage.ViewSelectionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import uniffi.sealbook_android.newUuid
import uniffi.sealbook_core.CoreNoteAttachment

/** A note another screen asked the Notes tab to open, such as a recent one on Home. */
object PendingNoteOpen {
    val id = MutableStateFlow<String?>(null)
}

data class NotesUiState(
    val notes: List<Note> = emptyList(),
    val notebooks: List<Notebook> = emptyList(),
    /** The notebook in view, or [ALL_NOTEBOOKS] for every note at once. */
    val selectedNotebookId: String = ALL_NOTEBOOKS,
    val searchQuery: String = "",
    /** The one tag the list is narrowed to, or null for all of them. */
    val selectedTag: String? = null,
    /** The note open in the editor, by id, so a reload keeps the right one. */
    val openNoteId: String? = null,
    val draft: NoteDraft? = null,
    val saveState: NoteSaveState = NoteSaveState.Clean,
    /** A write for the open note is queued on this device, not yet sent. */
    val queuedLocally: Boolean = false,
    /** Why the server refused the open note's write, while it is still refused. */
    val refusal: String? = null,
    val sort: NoteSort = NoteSort.UPDATED,
    /** The choice between cards and rows; [asCards] says where it applies. */
    val grid: Boolean = false,
    /** Collapsed subtrees in the list, by note id. */
    val collapsed: Set<String> = emptySet(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    /** Something done only in part, or that has to wait. */
    val warningMessage: String? = null,
    val successMessage: String? = null,
    val showNotebookDialog: Boolean = false,
    val showImportExportDialog: Boolean = false,
    val importProgress: ImportProgress? = null,
    val uploadingPhoto: Boolean = false,
    /** The open note is too large to save, and closing it would drop what was typed. */
    val confirmDiscard: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
) {
    /** Archived notebooks, and any nested under one: out of every overview and every search. */
    val awayNotebookIds: Set<String>
        get() = ArchiveRules.away(notebooks, { it.id }, { it.parentId }, { it.archived })

    val liveNotebooks: List<Notebook>
        get() = notebooks.filter { it.id !in awayNotebookIds }

    /** Archived or hidden notebooks: out of the overview, though a hidden one is still searched. */
    val overviewAwayNotebookIds: Set<String>
        get() = awayNotebookIds +
            ArchiveRules.away(notebooks, { it.id }, { it.parentId }, { it.hideFromAll })

    /** Notes outside the archive, which a search reads. */
    val liveNotes: List<Note>
        get() = awayNotebookIds.let { away ->
            notes.filter { NoteSerialization.resolveNotebookId(it.notebookId) !in away }
        }

    /** Notes in the overview, which "All notes" counts: outside the archive and not hidden. */
    val overviewNotes: List<Note>
        get() = overviewAwayNotebookIds.let { away ->
            notes.filter { NoteSerialization.resolveNotebookId(it.notebookId) !in away }
        }

    /** Every tag on the notes of the notebook or overview in view, for the filter row. */
    val tags: List<String>
        get() {
            val inView = if (selectedNotebookId == ALL_NOTEBOOKS) {
                overviewNotes
            } else {
                notes.filter { NoteSerialization.resolveNotebookId(it.notebookId) == selectedNotebookId }
            }
            return TagRules.byUse(inView.map { it.tags })
        }

    /**
     * The notes the list shows, after the notebook, tag and search filters. An
     * archived notebook can be opened from the archive, but a search never
     * reaches into it. A hidden notebook is left out of "All notes" but a search
     * still reaches it.
     */
    val visibleNotes: List<Note>
        get() {
            val away = awayNotebookIds
            val searching = searchQuery.isNotBlank()
            val overviewAway = if (searching) away else overviewAwayNotebookIds
            return notes.filter { note ->
                val notebookId = NoteSerialization.resolveNotebookId(note.notebookId)
                val inScope = if (selectedNotebookId == ALL_NOTEBOOKS) {
                    notebookId !in overviewAway
                } else {
                    notebookId == selectedNotebookId
                }
                inScope &&
                    !(searching && notebookId in away) &&
                    (selectedTag == null || TagRules.has(note.tags, selectedTag)) &&
                    NoteSerialization.noteMatches(note, searchQuery)
            }
        }

    /** The list is narrowed to what a search or a tag matches. */
    val filtered: Boolean get() = searchQuery.isNotBlank() || selectedTag != null

    /** The notes are drawn as cards, which only a notebook's own list offers. */
    val asCards: Boolean get() = grid && selectedNotebookId != ALL_NOTEBOOKS

    /**
     * The notebooks to show above the notes: the top-level ones in the overview,
     * and in a notebook the ones directly inside it. An archived one shows only
     * inside another. None show while the list is [filtered], which is about notes.
     */
    val notebookCards: List<Notebook>
        get() {
            if (filtered) return emptyList()
            if (selectedNotebookId == ALL_NOTEBOOKS) {
                val away = overviewAwayNotebookIds
                return NotebookTree.build(notebooks).map { it.item }.filter { it.id !in away }
            }
            val away = awayNotebookIds
            return NotebookTree.children(notebooks, selectedNotebookId)
                .filter { it.id !in away || selectedNotebookId in away }
        }

    /** Where going back from the notebook in view leads: the one it is in, or every note. */
    val notebookAbove: String
        get() = NotebookTree.parent(notebooks, selectedNotebookId)?.id ?: ALL_NOTEBOOKS

    /**
     * The rows to draw.
     *
     * A search or a tag flattens the tree: a match whose parent does not
     * match would otherwise be hidden by its own ancestor being filtered out.
     * Cards have no way to open a collapsed note, so they flatten it too.
     */
    val rows: List<NoteTree.Node>
        get() {
            if (filtered || asCards || selectedNotebookId == ALL_NOTEBOOKS) {
                return NoteSerialization.sortNotes(visibleNotes, sort).map {
                    NoteTree.Node(note = it, depth = 0, children = emptyList())
                }
            }
            return visibleRows(NoteTree.build(visibleNotes, selectedNotebookId, sort))
        }

    private fun visibleRows(nodes: List<NoteTree.Node>): List<NoteTree.Node> {
        val out = mutableListOf<NoteTree.Node>()
        for (node in nodes) {
            out.add(node)
            if (node.note.id !in collapsed) out.addAll(visibleRows(node.children))
        }
        return out
    }

    /** Drops a tag filter that no note in view carries any more. */
    fun withoutLostTag(): NotesUiState =
        if (selectedTag == null || TagRules.has(tags, selectedTag)) this else copy(selectedTag = null)

    val openNote: Note? get() = notes.firstOrNull { it.id == openNoteId }

    /** The open note was written by a newer version, which core refuses to write over. */
    val readOnly: Boolean get() = openNote?.readable == false
}

class NotesViewModel(val session: Session) : ViewModel() {

    /**
     * The one vault, shared with the contacts and calendar screens: a note is an
     * ordinary object in the same sealed collection, read and decrypted once for
     * all three rather than once per screen.
     */
    private val vault: VaultRepository = VaultStore.of(session)

    private val attachments by lazy { AttachmentClient(session) }

    private val _uiState = MutableStateFlow(
        NotesUiState(
            sort = NoteSort.fromKey(ViewSelectionStore.loadChoice(session, ViewSelectionStore.NOTE_SORT)),
            grid = ViewSelectionStore.loadChoice(session, ViewSelectionStore.NOTE_GRID) == "grid",
        ),
    )
    val uiState: StateFlow<NotesUiState> = _uiState.asStateFlow()

    /** Set on the first attempt, successful or not. See [ensureDefaultNotebook]. */
    private var ensuredDefaultNotebook = false

    private var autosave: Job? = null

    /** When the open note first went unsaved, for the typing cap on autosave. */
    private var dirtySince: Long? = null

    /** The open draft as last opened or handed to the vault; null for a new note never saved. */
    private var saved: NoteDraft? = null

    /** The open draft as the vault last accepted it, which a failed save goes back to. */
    private var accepted: NoteDraft? = null

    /** Whether the open note was edited since it was opened. */
    private var edited = false

    /** What the open note can go back to, for as long as it stays open. */
    private val history = NoteHistory()

    /** The notes gone through to reach the open one, which going back returns to. */
    private val trail = ArrayDeque<String>()

    /** The note this screen is moving to the trash. */
    private var deleting: String? = null

    /** Writes not yet back from the vault, by note id. */
    private val saving = mutableMapOf<String, Int>()

    init {
        observeVault()
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, warningMessage = null, successMessage = null) }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun setSort(sort: NoteSort) {
        _uiState.update { it.copy(sort = sort) }
        ViewSelectionStore.saveChoice(session, ViewSelectionStore.NOTE_SORT, sort.key)
    }

    fun setGrid(grid: Boolean) {
        _uiState.update { it.copy(grid = grid) }
        ViewSelectionStore.saveChoice(session, ViewSelectionStore.NOTE_GRID, if (grid) "grid" else "list")
    }

    fun selectNotebook(notebookId: String) {
        _uiState.update { it.copy(selectedNotebookId = notebookId, selectedTag = null) }
    }

    fun leaveNotebook() = selectNotebook(_uiState.value.notebookAbove)

    fun selectTag(tag: String?) {
        _uiState.update { it.copy(selectedTag = tag?.takeUnless { _ -> tag.equals(it.selectedTag, ignoreCase = true) }) }
    }

    fun toggleCollapsed(noteId: String) {
        _uiState.update {
            it.copy(
                collapsed = if (noteId in it.collapsed) it.collapsed - noteId else it.collapsed + noteId
            )
        }
    }

    fun openNotebookDialog() {
        _uiState.update { it.copy(showNotebookDialog = true) }
    }

    fun closeNotebookDialog() {
        _uiState.update { it.copy(showNotebookDialog = false) }
    }

    fun openImportExportDialog() {
        _uiState.update { it.copy(showImportExportDialog = true) }
    }

    fun closeImportExportDialog() {
        _uiState.update { it.copy(showImportExportDialog = false) }
    }

    /** Triggers a fresh read of the shared vault; the collector applies the result. */
    fun loadVault() {
        vault.refresh()
    }

    /**
     * Keeps this screen in step with the shared vault.
     *
     * The repository reads and decrypts the collection once; every emission here
     * is only the inexpensive parse of the objects that are notes. [vault.start]
     * shows this device's copy at once and kicks off the first server read.
     */
    private fun observeVault() {
        val mapper = vault.mapper("notes", ::mapNotes)
        viewModelScope.launch {
            vault.state.collect { vs ->
                val loaded = mapper.of(vs.objects)
                applyLoaded(loaded, vs)
                if (vs.synced && vs.error == null) ensureDefaultNotebook()
            }
        }
        vault.start()
    }

    private data class LoadedNotes(val notes: List<Note>, val notebooks: List<Notebook>)

    private fun mapNotes(objects: List<VaultObject>): LoadedNotes {
        val notes = mutableListOf<Note>()
        val notebooks = mutableListOf<Notebook>()
        val settings = AccountSettingsCollector()

        for (obj in objects) {
            val kind = kindOf(obj.contentType, obj.payload)
            when {
                settings.offer(obj.id, kind, obj.payload) -> Unit

                kind == CorePayloadKind.NOTE ->
                    notes.add(vault.parsed.of("note", obj) { NoteSerialization.parseNote(it.id, it.payload) })

                kind == CorePayloadKind.NOTEBOOK ->
                    notebooks.add(vault.parsed.of("notebook", obj) { NoteSerialization.parseNotebook(it.id, it.payload) })

                // Contacts, address books and calendars share the collection and
                // are simply not ours.
                else -> Unit
            }
        }

        settings.publish()
        return LoadedNotes(
            notes = NoteSerialization.sortNotes(notes),
            notebooks = NoteSerialization.sortNotebooks(notebooks),
        )
    }

    private fun applyLoaded(loaded: LoadedNotes, vs: VaultState) {
        val open = _uiState.value.openNoteId
        if (open != null && NoteTree.wasRemoved(open, _uiState.value.notes, loaded.notes)) keepUnsavedOfRemoved(open, vs)
        _uiState.update { state ->
            val ids = loaded.notebooks.map { it.id }.toSet()
            val openRemoved = state.openNoteId?.let { NoteTree.wasRemoved(it, state.notes, loaded.notes) } == true
            state.copy(
                isLoading = vs.isLoading,
                // A fresh read clears the previous load error; a failed one shows it.
                // A write failure's own message is left untouched, as no read is running.
                errorMessage = when {
                    vs.error != null -> vaultErrorMessage(vs.error, "Failed to load notes")
                    vs.isLoading -> null
                    else -> state.errorMessage
                },
                notes = loaded.notes,
                notebooks = loaded.notebooks,
                queuedLocally = vs.pending > 0,
                refusal = vs.failed.firstOrNull { it.write.id == state.openNoteId }?.reason,
                // A notebook deleted on another device must not keep the filter
                // pointed at an id that is gone, which would show no notes with
                // no row left to switch off.
                selectedNotebookId = if (
                    state.selectedNotebookId == ALL_NOTEBOOKS || state.selectedNotebookId in ids
                ) {
                    state.selectedNotebookId
                } else {
                    ALL_NOTEBOOKS
                },
                // Likewise a note deleted elsewhere closes the editor rather
                // than leaving it on a note that no longer exists.
                openNoteId = state.openNoteId.takeUnless { openRemoved },
                draft = state.draft.takeUnless { openRemoved },
            ).withoutLostTag()
        }
        rebaseOpenNote()
    }

    /**
     * Takes a change made elsewhere into the open draft. Without it the next save
     * would count as made on top of that change, and so undo it.
     */
    private fun rebaseOpenNote() {
        val state = _uiState.value
        val id = state.openNoteId ?: return
        val draft = state.draft ?: return
        // Until a write is back, the listing may still hold what it replaces.
        if (id in saving) return
        val vs = vault.state.value
        // Nor does the listing hold a write refused later, once it was queued.
        if (vs.failed.any { it.write.id == id && it.write.payload == draft.raw }) return
        val obj = vs.objects.firstOrNull { it.id == id } ?: return
        if (obj.payload == draft.raw) return
        val stored = vault.parsed.of("note", obj) { NoteSerialization.parseNote(it.id, it.payload) }
        val rebased = rebasedOnto(stored, draft)
        saved = stored.toDraft()
        accepted = saved
        // An earlier step does not hold that change, so going back to it would undo it.
        val changed = rebased.draft.run { title != draft.title || body != draft.body || attachments != draft.attachments }
        if (changed) history.clear()
        _uiState.update { it.copy(draft = rebased.draft).withHistory() }
        rebased.conflictCopy?.let { copy ->
            vault.putBehind(newUuid(), NOTE_CONTENT_TYPE, copy)
            vault.queue.announce("This note was also changed on another device. Your version was kept as a copy.")
        }
    }

    private fun rebasedOnto(stored: Note, draft: NoteDraft): NoteEditSession.Rebased =
        if (stored.readable) {
            NoteEditSession.rebase(draft, stored, LocalDate.now().toString())
        } else {
            // Core will not write over a newer version, so what was typed goes beside it.
            val unsaved = NoteEditSession.needsSaving(draft, saved)
            NoteEditSession.Rebased(stored.toDraft(), if (unsaved) NoteSerialization.serializeNote(draft) else null)
        }

    /**
     * Saves what was typed into the open note [id] since it was last written,
     * now that the note is gone from the list. One in the trash takes it in and
     * stays there. One deleted for good is written again, as core does with any
     * edit that meets a deletion.
     */
    private fun keepUnsavedOfRemoved(id: String, vs: VaultState) {
        val state = _uiState.value
        if (state.readOnly || !edited) return
        val draft = withoutUnshownPhotos(state.draft ?: return)
        if (!NoteEditSession.needsSaving(draft, saved)) return
        if (!NoteSerialization.noteFitsObjectLimit(draft)) {
            vault.queue.announce("This note was deleted on another device, and your changes were too large to save.")
            return
        }
        val trashed = vs.trash.objects.firstOrNull { it.id == id }?.let { NoteSerialization.parseNote(it.id, it.payload) }
        if (trashed == null) {
            vault.putBehind(id, NOTE_CONTENT_TYPE, NoteSerialization.serializeNote(draft))
            vault.queue.announce("This note was deleted on another device. It was kept because you were editing it.")
            return
        }
        val rebased = rebasedOnto(trashed, draft)
        if (NoteEditSession.needsSaving(rebased.draft, trashed.toDraft())) {
            vault.putBehind(id, NOTE_CONTENT_TYPE, NoteSerialization.serializeNote(rebased.draft))
        }
        rebased.conflictCopy?.let { vault.putBehind(newUuid(), NOTE_CONTENT_TYPE, it) }
        if (deleting == id) return
        vault.queue.announce(
            if (rebased.conflictCopy == null) {
                "This note was moved to the trash on another device. What you typed was saved with it."
            } else {
                "This note was moved to the trash on another device. Your version was kept as a copy."
            },
        )
    }

    private fun openDraft(note: Note) {
        val draft = note.toDraft()
        saved = draft
        accepted = draft
        history.clear()
        _uiState.update { it.copy(draft = draft).withHistory() }
    }

    private fun NotesUiState.withHistory() = copy(canUndo = history.canUndo, canRedo = history.canRedo)

    /**
     * Creates the reserved default notebook if the collection has none, so a
     * note has somewhere to live on an account nobody has set a notebook up on.
     *
     * Attempted once per session: a write can fail where the read did not, and
     * retrying on every refresh would turn one failure into a loop.
     */
    private suspend fun ensureDefaultNotebook() {
        // Offline the copy may predate the default, and a write at its fixed id
        // would merge over a rename made elsewhere. A vault awaiting recovery
        // refuses every write until its key is replaced.
        if (ensuredDefaultNotebook || session.offline || session.rotationPending) return
        ensuredDefaultNotebook = true
        if (_uiState.value.notebooks.any { it.id == DEFAULT_NOTEBOOK_ID }) return
        try {
            withContext(Dispatchers.IO) {
                vault.put(
                    objectId = DEFAULT_NOTEBOOK_ID,
                    contentType = NOTEBOOK_CONTENT_TYPE,
                    plaintext = NoteSerialization.serializeNotebook(DEFAULT_NOTEBOOK_NAME),
                )
            }
            vault.refresh()
        } catch (t: Throwable) {
            _uiState.update {
                it.copy(errorMessage = vaultErrorMessage(t, "Failed to create the default notebook"))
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
     * Opens a new note in the editor without writing it.
     *
     * The id is issued here rather than on the first save, so autosave's
     * repeated writes are updates to one object instead of a race to create
     * several.
     */
    fun newNote(
        id: String = newUuid(),
        notebookId: String = _uiState.value.selectedNotebookId.takeIf { it != ALL_NOTEBOOKS }
            ?: DEFAULT_NOTEBOOK_ID,
    ) {
        trail.clear()
        saved = null
        accepted = null
        edited = false
        dirtySince = null
        history.clear()
        _uiState.update {
            it.withHistory().copy(
                openNoteId = id,
                draft = NoteSerialization.emptyNoteDraft(notebookId),
                errorMessage = null,
                saveState = NoteSaveState.Clean,
            )
        }
    }

    fun openNote(note: Note) {
        trail.clear()
        show(note)
    }

    /** Opens the note another screen asked for, in place of any left open here. */
    fun openFromElsewhere(id: String) {
        if (id == _uiState.value.openNoteId) return
        val note = _uiState.value.notes.firstOrNull { it.id == id }
        when {
            note == null -> showError("That note is no longer there.")
            saveBeforeLeaving() -> openNote(note)
        }
    }

    private fun show(note: Note) {
        autosave?.cancel()
        dirtySince = null
        edited = false
        openDraft(note)
        _uiState.update {
            it.copy(openNoteId = note.id, errorMessage = null, saveState = NoteSaveState.Clean)
        }
    }

    /** Opens another note from inside the editor, saving this one first. */
    fun openNoteFromEditor(note: Note) {
        val from = _uiState.value.openNoteId
        if (note.id == from || !saveBeforeLeaving()) return
        from?.let(trail::addLast)
        show(note)
    }

    /** Leaves the open note for the one it was opened from, or for the list. */
    fun goBack() {
        if (!saveBeforeLeaving()) return
        while (trail.isNotEmpty()) {
            val id = trail.removeLast()
            val note = _uiState.value.notes.firstOrNull { it.id == id } ?: continue
            show(note)
            return
        }
        leaveNote()
    }

    /** Follows a link in the open note to another one. */
    fun openLinkedNote(id: String) {
        val note = _uiState.value.notes.firstOrNull { it.id == id }
        if (note == null) showError("That note is no longer there.") else openNoteFromEditor(note)
    }

    fun showError(message: String) {
        _uiState.update { it.copy(errorMessage = message) }
    }

    fun closeNote() {
        if (saveBeforeLeaving()) leaveNote()
    }

    /** Closes a note that cannot be saved, without what was typed since it last was. */
    fun discardAndClose() = leaveNote()

    fun keepEditing() {
        _uiState.update { it.copy(confirmDiscard = false) }
    }

    private fun leaveNote() {
        autosave?.cancel()
        dirtySince = null
        _uiState.update {
            it.copy(openNoteId = null, draft = null, saveState = NoteSaveState.Clean, confirmDiscard = false)
        }
    }

    /**
     * Saves the open note if it was changed: the editor has no save button, so
     * leaving is the commit. False when it is too large to be saved and has to
     * stay open.
     */
    private fun saveBeforeLeaving(): Boolean {
        autosave?.cancel()
        val (id, draft) = unsavedOnLeaving() ?: return true
        if (!NoteSerialization.noteFitsObjectLimit(draft)) {
            _uiState.update { it.copy(confirmDiscard = true) }
            return false
        }
        saveOpen(id, draft)
        return true
    }

    /** The open note as it should be left, when that is not what is stored. */
    private fun unsavedOnLeaving(): Pair<String, NoteDraft>? {
        rebaseOpenNote()
        val state = _uiState.value
        val id = state.openNoteId ?: return null
        val draft = state.draft ?: return null
        if (state.readOnly || !edited) return null
        return (id to withoutUnshownPhotos(draft)).takeIf { NoteEditSession.needsSaving(it.second, saved) }
    }

    /** The back stack can drop this screen with an autosave still waiting, and its scope with it. */
    override fun onCleared() {
        val (id, draft) = unsavedOnLeaving() ?: return
        if (!NoteSerialization.noteFitsObjectLimit(draft)) return
        vault.putBehind(id, NOTE_CONTENT_TYPE, NoteSerialization.serializeNote(draft))
    }

    fun editDraft(update: (NoteDraft) -> NoteDraft) {
        val state = _uiState.value
        val draft = state.draft ?: return
        if (state.readOnly) return
        val next = update(draft)
        history.record(draft, next, System.currentTimeMillis())
        showEdited(next)
    }

    fun undo() = goThroughHistory(history::undo)

    fun redo() = goThroughHistory(history::redo)

    private fun goThroughHistory(step: (NoteDraft) -> NoteDraft?) {
        val state = _uiState.value
        if (state.readOnly) return
        state.draft?.let(step)?.let(::showEdited)
    }

    private fun showEdited(draft: NoteDraft) {
        edited = true
        _uiState.update { it.copy(draft = draft, saveState = NoteSaveState.Pending).withHistory() }
        scheduleAutosave()
    }

    /**
     * Writes the draft a moment after the typing stops.
     *
     * Debounced rather than written per keystroke: each save is a sealed object
     * and a signed manifest, so a note the length of a page would otherwise be
     * hundreds of uploads.
     */
    private fun scheduleAutosave() {
        autosave?.cancel()
        val now = System.currentTimeMillis()
        val since = dirtySince ?: now.also { dirtySince = it }
        autosave = viewModelScope.launch {
            delay(NoteAutosave.delayMs(since, now))
            saveUnsavedDraft()
        }
    }

    /**
     * Drops photo entries the body no longer shows, as the web does when an
     * editing session ends. The bytes are left for the daily orphan sweep.
     */
    private fun withoutUnshownPhotos(draft: NoteDraft): NoteDraft {
        if (draft.attachments.isEmpty()) return draft
        val shown = Markdown.attachmentIds(draft.body)
        val kept = draft.attachments.filter { it.id in shown }
        return if (kept.size == draft.attachments.size) draft else draft.copy(attachments = kept)
    }

    /** Writes anything unsaved now, rather than when the typing stops. */
    fun saveUnsavedDraft() {
        autosave?.cancel()
        rebaseOpenNote()
        val state = _uiState.value
        val draft = state.draft ?: return
        val id = state.openNoteId ?: return
        if (state.readOnly) return
        if (NoteEditSession.needsSaving(draft, saved)) {
            saveOpen(id, draft)
        } else {
            dirtySince = null
            if (id !in saving) _uiState.update { it.copy(saveState = NoteSaveState.Clean) }
        }
    }

    /** Flips the task on [line] of the open note's body. */
    fun toggleTask(line: Int) {
        editDraft { it.copy(body = Markdown.toggleTask(it.body, line)) }
    }

    /**
     * Uploads a photo to the attachment store and records it on the open
     * draft. [onAdded] gets the id and alt text to put in the body.
     */
    fun addPhoto(bytes: ByteArray, filename: String, mimeType: String, onAdded: (String, String) -> Unit) {
        when {
            session.offline -> {
                _uiState.update { it.copy(warningMessage = "Adding a photo needs a connection to the server.") }
                return
            }
            session.rotationPending -> {
                _uiState.update { it.copy(errorMessage = session.rotationOwedMessage()) }
                return
            }
            bytes.size > AttachmentClient.MAX_SIZE -> {
                photoTooLarge()
                return
            }
        }
        val noteId = _uiState.value.openNoteId ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(uploadingPhoto = true, errorMessage = null) }
            try {
                val preview = withContext(Dispatchers.Default) { runCatching { PhotoPreview.make(bytes) }.getOrNull() }
                val uploaded = attachments.upload(bytes)
                val entry = CoreNoteAttachment(
                    id = uploaded.plan.attachmentId,
                    filename = filename,
                    mimeType = mimeType.ifBlank { "application/octet-stream" },
                    byteSize = bytes.size.toULong(),
                    width = preview?.width?.toUInt(),
                    height = preview?.height?.toUInt(),
                    adk = uploaded.plan.key,
                    contentHash = uploaded.contentHash,
                    chunkSize = uploaded.plan.chunkSize,
                    chunkCount = uploaded.plan.chunkCount,
                    displayWidth = null,
                    thumbnail = preview?.thumbnail,
                    extra = "{}",
                )
                _uiState.update { it.copy(uploadingPhoto = false) }
                if (_uiState.value.openNoteId != noteId) return@launch
                editDraft { it.copy(attachments = it.attachments + entry) }
                onAdded(entry.id, filename)
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(uploadingPhoto = false, errorMessage = vaultErrorMessage(t, "Failed to upload the photo"))
                }
            }
        }
    }

    fun photoTooLarge() {
        _uiState.update {
            it.copy(errorMessage = "That photo is larger than the ${AttachmentClient.MAX_SIZE / (1024 * 1024)} MB limit.")
        }
    }

    /** The full photo, decrypted and checked; cached in memory for this session. */
    suspend fun loadPhoto(attachment: CoreNoteAttachment): ByteArray = attachments.download(attachment)

    /** Writes the open note as [draft], which later edits are then measured against. */
    private fun saveOpen(id: String, draft: NoteDraft) {
        val payload = payloadOf(draft) ?: return
        val written = draft.copy(raw = payload, createdAt = NoteSerialization.parseNote(id, payload).createdAt)
        saved = written
        dirtySince = null
        _uiState.update {
            it.copy(
                draft = it.draft?.copy(raw = written.raw, createdAt = written.createdAt),
                saveState = NoteSaveState.Saving,
            )
        }
        write(id, payload) { accepted = written }
    }

    /** What to write for [draft], or null having said why it cannot be. */
    private fun payloadOf(draft: NoteDraft): String? {
        val problem = try {
            if (NoteSerialization.noteFitsObjectLimit(draft)) return NoteSerialization.serializeNote(draft)
            "This note is larger than the 8 MB limit for one note."
        } catch (t: Throwable) {
            vaultErrorMessage(t, "Failed to save note")
        }
        _uiState.update {
            it.copy(
                errorMessage = problem,
                saveState = if (it.draft == null) it.saveState else NoteSaveState.Failed(problem),
            )
        }
        return null
    }

    private fun write(noteId: String, payload: String, onAccepted: () -> Unit = {}) {
        saving.merge(noteId, 1, Int::plus)
        viewModelScope.launch {
            val failure = try {
                // Leaving the screen ends this scope, which must not take the write with it.
                withContext(Dispatchers.IO + NonCancellable) { vault.put(noteId, NOTE_CONTENT_TYPE, payload) }
                null
            } catch (t: Throwable) {
                vaultErrorMessage(t, "Failed to save note")
            }
            saving.computeIfPresent(noteId) { _, count -> (count - 1).takeIf { it > 0 } }
            val open = _uiState.value.openNoteId == noteId
            if (failure == null) {
                if (open) {
                    onAccepted()
                    _uiState.update {
                        it.copy(
                            // An edit made while this write was in flight is still unsaved.
                            saveState = when {
                                noteId in saving -> NoteSaveState.Saving
                                dirtySince != null -> NoteSaveState.Pending
                                else -> NoteSaveState.Clean
                            },
                        )
                    }
                    rebaseOpenNote()
                }
                vault.refresh()
            } else {
                if (open) {
                    saved = accepted
                    _uiState.update {
                        it.copy(draft = it.draft?.copy(raw = accepted?.raw), saveState = NoteSaveState.Failed(failure))
                    }
                }
                _uiState.update { it.copy(errorMessage = failure) }
            }
        }
    }

    /** Copies a note beside the original. The notes under it are not copied. */
    fun duplicateNote(note: Note) {
        val payload = payloadOf(note.toDuplicate()) ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) { vault.put(newUuid(), NOTE_CONTENT_TYPE, payload) }
                _uiState.update { it.copy(successMessage = "Note duplicated") }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = vaultErrorMessage(t, "Failed to duplicate note"))
                }
            }
        }
    }

    fun moveToNotebook(note: Note, notebookId: String) {
        // The parent goes with the move only if it came too: a parent left in
        // the old notebook would read as no parent anyway, so it is cleared
        // rather than left dangling.
        val keepParent = note.parentId?.let { parent ->
            _uiState.value.notes.any {
                it.id == parent && NoteSerialization.resolveNotebookId(it.notebookId) == notebookId
            }
        } ?: false
        val draft = note.toDraft().copy(
            notebookId = notebookId,
            parentId = if (keepParent) note.parentId else null,
        )
        payloadOf(draft)?.let { write(note.id, it) }
    }

    /** Takes a note out of the one it sits under. */
    fun moveToTopLevel(note: Note) {
        payloadOf(note.toDraft().copy(parentId = null))?.let { write(note.id, it) }
    }

    /**
     * Moves a note to the trash with everything under it, in one write: the
     * children are hidden through it and come back with it.
     */
    fun deleteNote(note: Note) {
        val ids = NoteTree.subtree(_uiState.value.notes, note.id)
        viewModelScope.launch {
            autosave?.cancel()
            deleting = note.id
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) { vault.trashIds(listOf(note.id)) }
                // The new listing may not have closed the note yet, which is what saves its last words.
                if (_uiState.value.openNoteId == note.id) keepUnsavedOfRemoved(note.id, vault.state.value)
                _uiState.update {
                    it.copy(
                        openNoteId = null,
                        draft = null,
                        successMessage = if (ids.size > 1) {
                            "Note and ${ids.size - 1} below it moved to the trash"
                        } else {
                            "Note moved to the trash"
                        },
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = vaultErrorMessage(t, "Failed to delete note"))
                }
                deleting = null
            }
        }
    }

    // --- Notebooks -----------------------------------------------------------

    fun createNotebook(name: String, parentId: String? = null) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = newUuid(),
                        contentType = NOTEBOOK_CONTENT_TYPE,
                        plaintext = NoteSerialization.serializeNotebook(
                            trimmed, parentId = parentId, moveParent = true,
                        ),
                    )
                }
                _uiState.update { it.copy(successMessage = "Notebook created") }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = vaultErrorMessage(t, "Failed to create notebook"))
                }
            }
        }
    }

    fun renameNotebook(notebookId: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        val previous = _uiState.value.notebooks.firstOrNull { it.id == notebookId }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = notebookId,
                        contentType = NOTEBOOK_CONTENT_TYPE,
                        plaintext = NoteSerialization.serializeNotebook(trimmed, previous?.raw, previous?.color),
                    )
                }
                _uiState.update { it.copy(successMessage = "Notebook renamed") }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = vaultErrorMessage(t, "Failed to rename notebook"))
                }
            }
        }
    }

    fun moveNotebook(notebookId: String, parentId: String?) {
        val previous = _uiState.value.notebooks.firstOrNull { it.id == notebookId } ?: return
        if (previous.parentId == parentId) return
        if (!NotebookTree.canMove(_uiState.value.notebooks, notebookId, parentId)) {
            _uiState.update { it.copy(errorMessage = "A notebook cannot be moved inside itself.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = notebookId,
                        contentType = NOTEBOOK_CONTENT_TYPE,
                        plaintext = NoteSerialization.serializeNotebook(
                            previous.name, previous.raw, previous.color, parentId = parentId, moveParent = true,
                        ),
                    )
                }
                _uiState.update { it.copy(successMessage = "Notebook moved") }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = vaultErrorMessage(t, "Failed to move the notebook"))
                }
            }
        }
    }

    fun setNotebookHideFromAll(notebookId: String, hide: Boolean) {
        val previous = _uiState.value.notebooks.firstOrNull { it.id == notebookId } ?: return
        if (previous.hideFromAll == hide || !NotebookTree.canToggleHidden(_uiState.value.notebooks, previous)) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = notebookId,
                        contentType = NOTEBOOK_CONTENT_TYPE,
                        plaintext = NoteSerialization.serializeNotebook(
                            previous.name, previous.raw, previous.color, hideFromAll = hide,
                        ),
                    )
                }
                _uiState.update { it.copy(successMessage = if (hide) "Notebook hidden" else "Notebook shown") }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = vaultErrorMessage(t, "Failed to ${if (hide) "hide" else "show"} the notebook"),
                    )
                }
            }
        }
    }

    fun setNotebookArchived(notebookId: String, archived: Boolean) {
        val previous = _uiState.value.notebooks.firstOrNull { it.id == notebookId } ?: return
        if (previous.archived == archived || notebookId == DEFAULT_NOTEBOOK_ID) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = notebookId,
                        contentType = NOTEBOOK_CONTENT_TYPE,
                        plaintext = NoteSerialization.serializeNotebook(
                            previous.name, previous.raw, previous.color, archived,
                        ),
                    )
                }
                _uiState.update {
                    it.copy(
                        selectedNotebookId = if (archived && it.selectedNotebookId == notebookId) ALL_NOTEBOOKS else it.selectedNotebookId,
                        successMessage = if (archived) "Notebook archived" else "Notebook restored",
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = vaultErrorMessage(t, "Failed to ${if (archived) "archive" else "restore"} the notebook"),
                    )
                }
            }
        }
    }

    fun setNotebookColor(notebookId: String, color: String?) {
        val previous = _uiState.value.notebooks.firstOrNull { it.id == notebookId } ?: return
        if (previous.color == color) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = notebookId,
                        contentType = NOTEBOOK_CONTENT_TYPE,
                        plaintext = NoteSerialization.serializeNotebook(previous.name, previous.raw, color),
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = vaultErrorMessage(t, "Failed to change the notebook's colour"))
                }
            }
        }
    }

    /**
     * Moves a notebook and the notebooks inside it to the trash, first moving
     * their notes to [destinationNotebookId] if one is given; otherwise they go
     * with them.
     *
     * The default notebook cannot go: it is the id every client falls back to,
     * so a note written by one that has never seen this notebook would land in
     * a notebook that does not exist.
     */
    fun deleteNotebook(notebookId: String, destinationNotebookId: String?) {
        if (notebookId == DEFAULT_NOTEBOOK_ID) {
            _uiState.update { it.copy(errorMessage = "The default notebook cannot be deleted.") }
            return
        }
        val going = NotebookTree.subtree(_uiState.value.notebooks, notebookId).toSet()
        val affected = _uiState.value.notes.filter {
            NoteSerialization.resolveNotebookId(it.notebookId) in going
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    if (destinationNotebookId != null) {
                        vault.putAll(
                            affected.map { note ->
                                Queued(
                                    note.id,
                                    NOTE_CONTENT_TYPE,
                                    NoteSerialization.serializeNote(
                                        note.toDraft().copy(
                                            notebookId = destinationNotebookId,
                                            // The tree does not survive the move:
                                            // its parents are in the notebook being
                                            // deleted.
                                            parentId = null,
                                        )
                                    ),
                                )
                            }
                        )
                    }
                    vault.trashIds(listOf(notebookId))
                }
                _uiState.update {
                    it.copy(
                        selectedNotebookId = if (it.selectedNotebookId in going) ALL_NOTEBOOKS else it.selectedNotebookId,
                        successMessage = "Notebook moved to the trash",
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = vaultErrorMessage(t, "Failed to delete notebook"))
                }
            }
        }
    }

    // --- Import and export ---------------------------------------------------

    fun exportNotes(format: NoteExport.Format, notebookId: String?): NoteExport.ExportData {
        val state = _uiState.value
        val notes = if (notebookId == null || notebookId == ALL_NOTEBOOKS) {
            state.notes
        } else {
            state.notes.filter { NoteSerialization.resolveNotebookId(it.notebookId) == notebookId }
        }
        return NoteExport.generate(format, notes, state.notebooks)
    }

    fun exportOneNote(note: Note): NoteExport.ExportData = NoteExport.generateSingle(note)

    fun importNotes(filename: String, content: String, targetNotebookId: String) {
        viewModelScope.launch {
            val result = try {
                NoteExport.parseImport(filename, content, targetNotebookId)
            } catch (t: Throwable) {
                _uiState.update { it.copy(errorMessage = t.message ?: "Failed to read the import file") }
                return@launch
            }
            if (result.notes.isEmpty()) {
                _uiState.update {
                    it.copy(
                        errorMessage = if (result.skipped.isEmpty()) {
                            "No notes were found in that file."
                        } else {
                            "Nothing could be imported: ${result.skipped.size} note(s) were too large."
                        }
                    )
                }
                return@launch
            }
            _uiState.update {
                it.copy(
                    isLoading = true,
                    errorMessage = null,
                    importProgress = ImportProgress(0, result.notes.size),
                )
            }
            try {
                withContext(Dispatchers.IO) {
                    var written = 0
                    for (chunk in result.notes.chunked(BULK_CHUNK)) {
                        vault.putAll(chunk.map { Queued(newUuid(), NOTE_CONTENT_TYPE, NoteSerialization.serializeNote(it)) })
                        written += chunk.size
                        _uiState.update {
                            it.copy(importProgress = ImportProgress(written, result.notes.size))
                        }
                    }
                }
                val skipped = if (result.skipped.isEmpty()) {
                    ""
                } else {
                    ", ${result.skipped.size} skipped as too large"
                }
                val done = "Imported ${result.notes.size} note(s) from ${result.format}$skipped"
                _uiState.update {
                    it.copy(
                        importProgress = null,
                        showImportExportDialog = false,
                        warningMessage = done.takeIf { result.skipped.isNotEmpty() },
                        successMessage = done.takeIf { result.skipped.isEmpty() },
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        importProgress = null,
                        errorMessage = vaultErrorMessage(t, "Failed to import notes"),
                    )
                }
            }
        }
    }

}

class NotesViewModelFactory(private val session: Session) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(NotesViewModel::class.java)) {
            return NotesViewModel(session) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
