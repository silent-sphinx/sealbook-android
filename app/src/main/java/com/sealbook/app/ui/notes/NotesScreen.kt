package com.sealbook.app.ui.notes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.model.*
import com.sealbook.app.data.note.NoteSerialization
import com.sealbook.app.data.note.NoteTree
import com.sealbook.app.ui.components.RotationOwedBanner
import com.sealbook.app.ui.components.CappedFontScale
import com.sealbook.app.ui.components.PrimaryAction
import com.sealbook.app.ui.components.SearchField
import com.sealbook.app.ui.components.SealbookMoreAction
import com.sealbook.app.ui.components.SealbookMenuItem
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.ui.components.SealbookTopBarAction
import com.sealbook.app.ui.components.TagFilterRow
import com.sealbook.app.ui.components.Tone
import com.sealbook.app.ui.components.color
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.NotesViewModel
import com.sealbook.app.viewmodel.PendingNoteOpen
import com.sealbook.app.viewmodel.NotesViewModelFactory
import com.sealbook.app.ui.components.LocalFilePicks
import com.sealbook.app.ui.components.OnFilesPicked
import com.sealbook.app.ui.components.PickSlot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.LaunchedEffect

/**
 * The notes list, and the editor it opens into.
 *
 * Shares its chrome with contacts and calendar: search is a panel under the
 * header rather than a permanent field, the notebook filter is a sheet behind
 * one header button, and the one way to add something is the floating square.
 *
 * The editor takes the whole screen rather than sitting beside the list as it
 * does on the web: a phone has no room for two panes, and a note is read and
 * written one at a time.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(
    session: Session,
    viewModel: NotesViewModel = viewModel(factory = NotesViewModelFactory(session)),
) {
    val uiState by viewModel.uiState.collectAsState()

    var showNotebookSheet by remember { mutableStateOf(false) }
    var noteToDelete by remember { mutableStateOf<Note?>(null) }
    var moveTarget by remember { mutableStateOf<Note?>(null) }

    val draft = uiState.draft
    val openId = uiState.openNoteId

    // After a lock, reopens the note that a picked photo is waiting for.
    val picks = LocalFilePicks.current
    val photoTarget = picks.waiting(PickSlot.NOTE_PHOTO)?.let(PhotoTarget::of)
    LaunchedEffect(photoTarget, uiState.notes, uiState.notebooks, uiState.isLoading) {
        if (photoTarget == null || uiState.openNoteId == photoTarget.noteId) return@LaunchedEffect
        // The cached copy shows first, and editing from it could undo a newer change.
        if (uiState.isLoading) return@LaunchedEffect
        val note = uiState.notes.firstOrNull { it.id == photoTarget.noteId }
        if (note != null) {
            viewModel.openNote(note)
        } else if (photoTarget.blank && uiState.notebooks.isNotEmpty()) {
            // A note with nothing in it was never written, so it is started again.
            viewModel.newNote(photoTarget.noteId, photoTarget.notebookId)
        }
    }

    val pendingOpen by PendingNoteOpen.id.collectAsState()
    LaunchedEffect(pendingOpen, uiState.notes, uiState.isLoading) {
        val id = pendingOpen ?: return@LaunchedEffect
        // Not in the cached copy, a note may still come with the server's.
        if (uiState.isLoading && uiState.notes.none { it.id == id }) return@LaunchedEffect
        PendingNoteOpen.id.value = null
        viewModel.openFromElsewhere(id)
    }

    val context = LocalContext.current
    OnFilesPicked(PickSlot.NOTES_FILE, ready = uiState.notebooks.isNotEmpty()) { uris, (notebookId) ->
        val uri = uris.first()
        val name = uri.lastPathSegment?.substringAfterLast('/') ?: "import.md"
        val content = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        if (content != null) viewModel.importNotes(name, content, notebookId)
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.saveUnsavedDraft() }

    // The editor takes the list's place, so the list's scroll position has to outlast it.
    val lists = rememberSaveableStateHolder()

    if (draft != null && openId != null) {
        BackHandler(onBack = viewModel::goBack)
        NoteEditorScreen(
            draft = draft,
            noteId = openId,
            notebooks = uiState.notebooks,
            notes = uiState.notes,
            saveState = uiState.saveState,
            queuedLocally = uiState.queuedLocally,
            refusal = uiState.refusal,
            errorMessage = uiState.errorMessage,
            warningMessage = uiState.warningMessage,
            onEdit = viewModel::editDraft,
            onClose = viewModel::closeNote,
            onOpenNote = viewModel::openNoteFromEditor,
            onSave = viewModel::saveUnsavedDraft,
            onDelete = { uiState.openNote?.let { noteToDelete = it } },
            onDismissError = viewModel::clearMessages,
            uploadingPhoto = uiState.uploadingPhoto,
            onToggleTask = viewModel::toggleTask,
            onAddPhoto = viewModel::addPhoto,
            loadPhoto = viewModel::loadPhoto,
            onPhotoTooLarge = viewModel::photoTooLarge,
            onBeforePickPhoto = viewModel::saveUnsavedDraft,
            readOnly = uiState.readOnly,
            canUndo = uiState.canUndo,
            canRedo = uiState.canRedo,
            onUndo = viewModel::undo,
            onRedo = viewModel::redo,
            onOpenLinkedNote = viewModel::openLinkedNote,
            onError = viewModel::showError,
        )

        if (uiState.confirmDiscard) {
            DiscardLargeNoteDialog(onDiscard = viewModel::discardAndClose, onDismiss = viewModel::keepEditing)
        }

        noteToDelete?.let { note ->
            DeleteNoteDialog(
                note = note,
                descendants = NoteTree.subtree(uiState.notes, note.id).size - 1,
                onConfirm = {
                    viewModel.deleteNote(note)
                    noteToDelete = null
                },
                onDismiss = { noteToDelete = null },
            )
        }
        return
    }

    val selectedNotebook = uiState.notebooks.firstOrNull { it.id == uiState.selectedNotebookId }
    BackHandler(enabled = selectedNotebook != null, onBack = viewModel::leaveNotebook)
    val counts = remember(uiState.notes) {
        uiState.notes.groupingBy { NoteSerialization.resolveNotebookId(it.notebookId) }.eachCount()
    }

    val noteActions = NoteActions(
        onDuplicate = viewModel::duplicateNote,
        onMove = { moveTarget = it },
        onDelete = { noteToDelete = it },
    )

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            SealbookTopBar(
                title = selectedNotebook?.name ?: "All notes",
                busy = uiState.isLoading,
                onTitleClick = { showNotebookSheet = true },
                titleCount = selectedNotebook?.let { counts[it.id] ?: 0 } ?: uiState.overviewNotes.size,
                onBack = viewModel::leaveNotebook.takeIf { selectedNotebook != null },
                actions = {
                    if (selectedNotebook != null) {
                        SealbookTopBarAction(
                            icon = if (uiState.grid) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                            contentDescription = if (uiState.grid) "Show as a list" else "Show as a grid",
                            onClick = { viewModel.setGrid(!uiState.grid) },
                        )
                    }
                    NoteSortAction(uiState.sort, viewModel::setSort)
                    SealbookMoreAction { dismiss ->
                        SealbookMenuItem("Import and export") {
                            dismiss()
                            viewModel.openImportExportDialog()
                        }
                    }
                },
            ) {
                CappedFontScale {
                    SearchField(
                        query = uiState.searchQuery,
                        onQueryChange = viewModel::setSearchQuery,
                        placeholder = "Search notes",
                        modifier = Modifier.padding(start = Space.Lg, end = Space.Lg, top = Space.Xs, bottom = 10.dp),
                    )
                    val tags = remember(uiState.notes, uiState.notebooks, uiState.selectedNotebookId) { uiState.tags }
                    if (tags.isNotEmpty()) {
                        TagFilterRow(tags = tags, selected = uiState.selectedTag, onSelect = viewModel::selectTag)
                    }
                }
            }
        },
        floatingActionButton = {
            PrimaryAction(text = "New note", icon = Icons.Default.Add, onClick = { viewModel.newNote() })
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            RotationOwedBanner(session)
            uiState.errorMessage?.let { message ->
                NoteBanner(message = message, tone = Tone.Error) {
                    viewModel.clearMessages()
                }
            }
            uiState.warningMessage?.let { message ->
                NoteBanner(message = message, tone = Tone.Warning) {
                    viewModel.clearMessages()
                }
            }
            uiState.successMessage?.let { message ->
                NoteBanner(message = message, tone = Tone.Success) {
                    viewModel.clearMessages()
                }
            }
            uiState.importProgress?.let { progress ->
                LinearProgressIndicator(
                    progress = { if (progress.total == 0) 0f else progress.current.toFloat() / progress.total },
                    modifier = Modifier.fillMaxWidth(),
                    color = Accent,
                    trackColor = Surface,
                )
            }

            lists.SaveableStateProvider(uiState.selectedNotebookId) {
                NotesList(
                    state = uiState,
                    counts = counts,
                    onOpenNotebook = viewModel::selectNotebook,
                    onOpenNote = viewModel::openNote,
                    onToggleCollapsed = viewModel::toggleCollapsed,
                    noteActions = noteActions,
                )
            }
        }
    }

    if (showNotebookSheet) {
        NotebookSheet(
            notebooks = uiState.notebooks,
            notes = uiState.notes,
            selectedId = uiState.selectedNotebookId,
            onSelect = viewModel::selectNotebook,
            onDismiss = { showNotebookSheet = false },
            onCreate = viewModel::createNotebook,
            onRename = viewModel::renameNotebook,
            onColor = viewModel::setNotebookColor,
            onMove = viewModel::moveNotebook,
            onArchive = viewModel::setNotebookArchived,
            onHideFromAll = viewModel::setNotebookHideFromAll,
            onDelete = viewModel::deleteNotebook,
        )
    }

    if (uiState.showImportExportDialog) {
        NotesImportExportDialog(
            notebooks = uiState.notebooks,
            selectedNotebookId = uiState.selectedNotebookId,
            noteCount = uiState.notes.size,
            onDismiss = viewModel::closeImportExportDialog,
            onExport = viewModel::exportNotes,
        )
    }

    moveTarget?.let { note ->
        MoveNoteDialog(
            note = note,
            notes = uiState.notes,
            notebooks = uiState.liveNotebooks,
            onMoveNotebook = { viewModel.moveToNotebook(note, it) },
            onMoveToTopLevel = { viewModel.moveToTopLevel(note) },
            onDismiss = { moveTarget = null },
        )
    }

    noteToDelete?.let { note ->
        DeleteNoteDialog(
            note = note,
            descendants = NoteTree.subtree(uiState.notes, note.id).size - 1,
            onConfirm = {
                viewModel.deleteNote(note)
                noteToDelete = null
            },
            onDismiss = { noteToDelete = null },
        )
    }
}

/** The header's sort button, with the current order ticked in its menu. */
@Composable
private fun NoteSortAction(current: NoteSort, onSelect: (NoteSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        SealbookTopBarAction(Icons.AutoMirrored.Filled.Sort, "Sort notes: ${current.label}") { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Elevated) {
            NoteSort.entries.forEach { sort ->
                SealbookMenuItem(sort.label, checked = sort == current) {
                    open = false
                    onSelect(sort)
                }
            }
        }
    }
}

@Composable
internal fun NoteBanner(
    message: String,
    tone: Tone,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(tone.color.copy(alpha = 0.12f))
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(tone.icon, contentDescription = null, tint = tone.color, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = message, color = TextPrimary, fontSize = FontSize.Caption, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
        IconButton(onClick = onDismiss) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextMuted, modifier = Modifier.size(15.dp))
        }
    }
}
