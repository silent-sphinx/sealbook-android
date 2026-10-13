package com.sealbook.app.ui.notes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.model.*
import com.sealbook.app.data.note.NoteSerialization
import com.sealbook.app.data.note.NoteTree
import com.sealbook.app.ui.components.SealbookLockButton
import com.sealbook.app.ui.components.SealbookRefreshAction
import com.sealbook.app.ui.components.SealbookTab
import com.sealbook.app.ui.components.SealbookTabBar
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.ui.components.SealbookTopBarAction
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.NotesViewModel
import com.sealbook.app.viewmodel.NotesViewModelFactory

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
    onLock: () -> Unit,
    onSettings: () -> Unit,
    onNavigateTab: (SealbookTab) -> Unit,
    viewModel: NotesViewModel = viewModel(factory = NotesViewModelFactory(session)),
) {
    val uiState by viewModel.uiState.collectAsState()

    var showSearch by remember { mutableStateOf(false) }
    var showNotebookSheet by remember { mutableStateOf(false) }
    var noteToDelete by remember { mutableStateOf<Note?>(null) }
    var moveTarget by remember { mutableStateOf<Note?>(null) }

    val draft = uiState.draft
    val openId = uiState.openNoteId

    if (draft != null && openId != null) {
        NoteEditorScreen(
            draft = draft,
            noteId = openId,
            notebooks = uiState.notebooks,
            notes = uiState.notes,
            saving = uiState.savingDraft,
            errorMessage = uiState.errorMessage,
            onEdit = viewModel::editDraft,
            onClose = viewModel::closeNote,
            onSave = { viewModel.saveNow(openId, draft) },
            onDelete = { uiState.openNote?.let { noteToDelete = it } },
            onDismissError = viewModel::clearMessages,
        )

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

    Scaffold(
        containerColor = Background,
        topBar = {
            SealbookTopBar(
                title = "Notes",
                username = session.state.username,
                offline = session.offline,
                actions = {
                    SealbookTopBarAction(
                        icon = Icons.Default.Search,
                        contentDescription = "Search notes",
                        onClick = {
                            showSearch = !showSearch
                            if (!showSearch) viewModel.setSearchQuery("")
                        },
                    )
                    IconButton(
                        onClick = viewModel::togglePinnedOnly,
                        modifier = Modifier.size(38.dp),
                    ) {
                        Icon(
                            Icons.Default.PushPin,
                            contentDescription = "Pinned only",
                            tint = if (uiState.pinnedOnly) Accent else TextMuted,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    SealbookTopBarAction(
                        icon = Icons.Default.Book,
                        contentDescription = "Notebooks",
                        onClick = { showNotebookSheet = true },
                    )
                    SealbookTopBarAction(
                        icon = Icons.Default.ImportExport,
                        contentDescription = "Import and export notes",
                        onClick = viewModel::openImportExportDialog,
                    )
                    SealbookTopBarAction(
                        icon = Icons.Default.Settings,
                        contentDescription = "Settings",
                        onClick = onSettings,
                    )
                    SealbookRefreshAction(busy = uiState.isLoading, onClick = viewModel::loadVault)
                    SealbookLockButton(onClick = onLock)
                },
                content = {
                    AnimatedVisibility(visible = showSearch) {
                        NoteSearchField(
                            query = uiState.searchQuery,
                            onQueryChange = viewModel::setSearchQuery,
                            onClose = {
                                showSearch = false
                                viewModel.setSearchQuery("")
                            },
                        )
                    }
                    NotebookFilterRow(
                        notebooks = uiState.notebooks,
                        selectedId = uiState.selectedNotebookId,
                        counts = remember(uiState.notes) {
                            uiState.notes.groupingBy {
                                NoteSerialization.resolveNotebookId(it.notebookId)
                            }.eachCount()
                        },
                        total = uiState.notes.size,
                        onSelect = viewModel::selectNotebook,
                    )
                },
            )
        },
        bottomBar = {
            SealbookTabBar(
                current = SealbookTab.NOTES,
                onSelect = { tab -> if (tab != SealbookTab.NOTES) onNavigateTab(tab) },
            )
        },
        floatingActionButton = {
            Box(
                modifier = Modifier
                    .padding(bottom = 4.dp)
                    .size(52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Accent)
                    .clickable { viewModel.newNote() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = "New note",
                    tint = Background,
                    modifier = Modifier.size(26.dp),
                )
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            uiState.errorMessage?.let { message ->
                NoteBanner(message = message, tone = Danger, icon = Icons.Default.ErrorOutline) {
                    viewModel.clearMessages()
                }
            }
            uiState.successMessage?.let { message ->
                NoteBanner(message = message, tone = Success, icon = Icons.Default.CheckCircle) {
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

            val rows = remember(
                uiState.notes,
                uiState.searchQuery,
                uiState.pinnedOnly,
                uiState.selectedNotebookId,
                uiState.collapsed,
            ) { uiState.rows }
            if (rows.isEmpty()) {
                NotesEmptyState(
                    searching = uiState.searchQuery.isNotBlank(),
                    pinnedOnly = uiState.pinnedOnly,
                    loading = uiState.isLoading,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 92.dp),
                ) {
                    items(rows, key = { it.note.id }) { node ->
                        NoteRow(
                            node = node,
                            notebooks = uiState.notebooks,
                            showNotebook = uiState.selectedNotebookId == ALL_NOTEBOOKS,
                            collapsed = node.note.id in uiState.collapsed,
                            onOpen = { viewModel.openNote(node.note) },
                            onTogglePin = { viewModel.togglePinned(node.note) },
                            onToggleCollapsed = { viewModel.toggleCollapsed(node.note.id) },
                            onAddChild = { viewModel.newNote(parentId = node.note.id) },
                            onMove = { moveTarget = node.note },
                            onDelete = { noteToDelete = node.note },
                        )
                        HorizontalDivider(thickness = 1.dp, color = Line)
                    }
                }
            }
        }
    }

    if (showNotebookSheet) {
        NotebookSheet(
            notebooks = uiState.notebooks,
            notes = uiState.notes,
            onDismiss = { showNotebookSheet = false },
            onCreate = viewModel::createNotebook,
            onRename = viewModel::renameNotebook,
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
            onImport = viewModel::importNotes,
        )
    }

    moveTarget?.let { note ->
        MoveNoteDialog(
            note = note,
            notes = uiState.notes,
            notebooks = uiState.notebooks,
            onMoveNotebook = { viewModel.moveToNotebook(note, it) },
            onReparent = { viewModel.reparent(note, it) },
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

@Composable
private fun NoteSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .focusRequester(focusRequester),
        placeholder = { Text("Search notes", color = TextMuted, fontSize = 14.sp) },
        singleLine = true,
        leadingIcon = {
            Icon(Icons.Default.Search, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp))
        },
        trailingIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Close search", tint = TextMuted, modifier = Modifier.size(18.dp))
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {}),
        colors = noteFieldColors(),
        shape = RoundedCornerShape(10.dp),
    )
}

@Composable
private fun NotebookFilterRow(
    notebooks: List<Notebook>,
    selectedId: String,
    counts: Map<String, Int>,
    total: Int,
    onSelect: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        NotebookChip(
            label = "All",
            count = total,
            selected = selectedId == ALL_NOTEBOOKS,
            tone = TextMuted,
            onClick = { onSelect(ALL_NOTEBOOKS) },
        )
        notebooks.forEach { notebook ->
            NotebookChip(
                label = notebook.name,
                count = counts[notebook.id] ?: 0,
                selected = selectedId == notebook.id,
                tone = Color(NoteSerialization.notebookTone(notebook.id)),
                onClick = { onSelect(notebook.id) },
            )
        }
    }
}

@Composable
private fun NotebookChip(
    label: String,
    count: Int,
    selected: Boolean,
    tone: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) AccentGlow else Surface)
            .border(1.dp, if (selected) AccentDim else Line, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(tone))
        Text(
            text = label,
            color = if (selected) TextPrimary else TextMuted,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
        Text(text = "$count", color = TextMuted, fontSize = 10.sp)
    }
}

@Composable
private fun NoteRow(
    node: NoteTree.Node,
    notebooks: List<Notebook>,
    showNotebook: Boolean,
    collapsed: Boolean,
    onOpen: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleCollapsed: () -> Unit,
    onAddChild: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    var showActions by remember { mutableStateOf(false) }
    val note = node.note
    val preview = remember(note.body) { NoteSerialization.notePreview(note.body) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            // Indented by depth, which is how the tree reads without a second
            // pane to draw it in.
            .padding(start = (12 + node.depth * 14).dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (node.children.isNotEmpty()) {
            IconButton(onClick = onToggleCollapsed, modifier = Modifier.size(26.dp)) {
                Icon(
                    Icons.Default.ExpandMore,
                    contentDescription = if (collapsed) "Expand" else "Collapse",
                    tint = TextMuted,
                    modifier = Modifier
                        .size(17.dp)
                        .rotate(if (collapsed) -90f else 0f),
                )
            }
        } else {
            Spacer(modifier = Modifier.width(26.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (note.pinned) {
                    Icon(
                        Icons.Default.PushPin,
                        contentDescription = "Pinned",
                        tint = Accent,
                        modifier = Modifier.size(13.dp).padding(end = 1.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Text(
                    text = note.title,
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            if (preview.isNotEmpty()) {
                Text(
                    text = preview,
                    color = TextMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (showNotebook) {
                Text(
                    text = NoteSerialization.notebookNameById(notebooks, note.notebookId),
                    color = Color(NoteSerialization.notebookTone(NoteSerialization.resolveNotebookId(note.notebookId))),
                    fontSize = 10.sp,
                )
            }
        }

        IconButton(onClick = onTogglePin, modifier = Modifier.size(34.dp)) {
            Icon(
                Icons.Default.PushPin,
                contentDescription = if (note.pinned) "Unpin note" else "Pin note",
                tint = if (note.pinned) Accent else TextMuted,
                modifier = Modifier.size(16.dp),
            )
        }
        Box {
            IconButton(onClick = { showActions = true }, modifier = Modifier.size(34.dp)) {
                Icon(
                    Icons.Default.ChevronRight,
                    contentDescription = "Note actions",
                    tint = TextMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
            DropdownMenu(
                expanded = showActions,
                onDismissRequest = { showActions = false },
                containerColor = Elevated,
            ) {
                DropdownMenuItem(
                    text = { Text("Add note inside", color = TextPrimary, fontSize = 13.sp) },
                    onClick = {
                        showActions = false
                        onAddChild()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Move", color = TextPrimary, fontSize = 13.sp) },
                    onClick = {
                        showActions = false
                        onMove()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Delete", color = Danger, fontSize = 13.sp) },
                    onClick = {
                        showActions = false
                        onDelete()
                    },
                )
            }
        }
    }
}

@Composable
private fun NotesEmptyState(searching: Boolean, pinnedOnly: Boolean, loading: Boolean) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(color = Accent, strokeWidth = 2.dp)
            return@Column
        }
        Icon(
            Icons.AutoMirrored.Filled.StickyNote2,
            contentDescription = null,
            tint = TextMuted,
            modifier = Modifier.size(42.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = when {
                searching -> "No notes match that search."
                pinnedOnly -> "No pinned notes."
                else -> "No notes yet."
            },
            color = TextMuted,
            fontSize = 14.sp,
        )
        if (!searching && !pinnedOnly) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = "Tap the plus to write one.", color = TextMuted, fontSize = 12.sp)
        }
    }
}

@Composable
internal fun NoteBanner(
    message: String,
    tone: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(tone.copy(alpha = 0.12f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tone, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = message, color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
        IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextMuted, modifier = Modifier.size(15.dp))
        }
    }
}

@Composable
internal fun noteFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = AccentDim,
    unfocusedBorderColor = Line,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    cursorColor = Accent,
    focusedContainerColor = Surface,
    unfocusedContainerColor = Surface,
)
