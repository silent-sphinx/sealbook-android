package com.sealbook.app.ui.notes

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.ArchiveState
import com.sealbook.app.data.model.*
import com.sealbook.app.data.note.NoteExport
import com.sealbook.app.data.note.NoteSerialization
import com.sealbook.app.data.note.NoteTree
import com.sealbook.app.ui.components.CollectionRow
import com.sealbook.app.ui.components.CollectionSheet
import com.sealbook.app.ui.components.CollectionView
import com.sealbook.app.ui.theme.*

/** The notebook list, on the shared [CollectionSheet], and the notebook picker. */
@Composable
fun NotebookSheet(
    notebooks: List<Notebook>,
    notes: List<Note>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onColor: (String, String?) -> Unit,
    onArchive: (String, Boolean) -> Unit,
    onHideFromAll: (String, Boolean) -> Unit,
    onDelete: (String, String?) -> Unit,
) {
    val counts = remember(notes) {
        notes.groupingBy { NoteSerialization.resolveNotebookId(it.notebookId) }.eachCount()
    }
    val rows = notebooks.map { notebook ->
        val count = counts[notebook.id] ?: 0
        CollectionRow(
            id = notebook.id,
            name = notebook.name,
            tone = Color(NoteSerialization.notebookTone(notebook)),
            caption = "$count note${if (count == 1) "" else "s"}",
            protected = notebook.id == DEFAULT_NOTEBOOK_ID,
            count = count,
            archive = if (notebook.archived) ArchiveState.ARCHIVED else ArchiveState.LIVE,
            hiddenFromAll = notebook.hideFromAll,
        )
    }
    CollectionSheet(
        title = "Notebooks",
        kind = "notebook",
        rows = rows,
        onDismiss = onDismiss,
        onCreate = { name, _ -> onCreate(name) },
        onRename = onRename,
        onColor = onColor,
        onArchive = onArchive,
        onHideFromAll = onHideFromAll,
        hideFromAllLabel = "overview",
        currentColor = { id -> notebooks.firstOrNull { it.id == id }?.color },
        selectedId = selectedId,
        onSelect = onSelect,
        views = listOf(
            CollectionView(
                ALL_NOTEBOOKS,
                "All notes",
                notes.count { note -> notebooks.none { (it.archived || it.hideFromAll) && it.id == NoteSerialization.resolveNotebookId(note.notebookId) } },
            ),
        ),
        deleteDialog = { id, close ->
            notebooks.firstOrNull { it.id == id }?.let { notebook ->
                DeleteNotebookDialog(
                    notebook = notebook,
                    noteCount = counts[notebook.id] ?: 0,
                    others = notebooks.filter { it.id != notebook.id },
                    onConfirm = { destination ->
                        onDelete(notebook.id, destination)
                        close()
                    },
                    onDismiss = close,
                )
            }
        },
    )
}

@Composable
private fun DeleteNotebookDialog(
    notebook: Notebook,
    noteCount: Int,
    others: List<Notebook>,
    onConfirm: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var destination by remember { mutableStateOf<String?>(others.firstOrNull()?.id) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        shape = RoundedCornerShape(14.dp),
        title = { Text("Delete notebook", color = TextPrimary, fontSize = 16.sp) },
        text = {
            Column {
                Text(
                    text = if (noteCount == 0) {
                        "\"${notebook.name}\" is empty."
                    } else {
                        "\"${notebook.name}\" holds $noteCount note${if (noteCount == 1) "" else "s"}."
                    },
                    color = TextMuted,
                    fontSize = 13.sp,
                )
                if (noteCount > 0) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("What should happen to them?", color = TextPrimary, fontSize = 13.sp)
                    others.forEach { other ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(selected = destination == other.id, role = Role.RadioButton) { destination = other.id }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = destination == other.id,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = TextMuted),
                            )
                            Text("Move to ${other.name}", color = TextPrimary, fontSize = 13.sp)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = destination == null, role = Role.RadioButton) { destination = null }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = destination == null,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = Danger, unselectedColor = TextMuted),
                        )
                        Text("Move them to the trash with it", color = Danger, fontSize = 13.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(if (noteCount == 0) null else destination) }) {
                Text("Delete", color = Danger)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) } },
    )
}

@Composable
fun DeleteNoteDialog(
    note: Note,
    descendants: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        shape = RoundedCornerShape(14.dp),
        title = { Text("Delete note", color = TextPrimary, fontSize = 16.sp) },
        text = {
            Text(
                text = if (descendants > 0) {
                    "\"${note.title}\" and the $descendants note${if (descendants == 1) "" else "s"} " +
                        "under it move to the trash, where they can be restored for 30 days."
                } else {
                    "\"${note.title}\" moves to the trash, where it can be restored for 30 days."
                },
                color = TextMuted,
                fontSize = 13.sp,
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Delete", color = Danger) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) } },
    )
}

/** Moves a note to another notebook, or under another note in this one. */
@Composable
fun MoveNoteDialog(
    note: Note,
    notes: List<Note>,
    notebooks: List<Notebook>,
    onMoveNotebook: (String) -> Unit,
    onReparent: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val candidates = remember(notes, note.id) {
        notes.filter {
            it.id != note.id &&
                NoteSerialization.resolveNotebookId(it.notebookId) ==
                NoteSerialization.resolveNotebookId(note.notebookId) &&
                NoteTree.canReparent(notes, note.id, it.id)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        shape = RoundedCornerShape(14.dp),
        title = { Text("Move \"${note.title}\"", color = TextPrimary, fontSize = 16.sp) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("Notebook", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                notebooks.forEach { notebook ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = NoteSerialization.resolveNotebookId(note.notebookId) == notebook.id, role = Role.RadioButton) {
                                onMoveNotebook(notebook.id)
                                onDismiss()
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = NoteSerialization.resolveNotebookId(note.notebookId) == notebook.id,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = TextMuted),
                        )
                        Text(notebook.name, color = TextPrimary, fontSize = 13.sp)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text("Place under", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = note.parentId == null, role = Role.RadioButton) {
                            onReparent(null)
                            onDismiss()
                        }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = note.parentId == null,
                        onClick = null,
                        colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = TextMuted),
                    )
                    Text("Top level", color = TextPrimary, fontSize = 13.sp)
                }
                candidates.forEach { candidate ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = note.parentId == candidate.id, role = Role.RadioButton) {
                                onReparent(candidate.id)
                                onDismiss()
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = note.parentId == candidate.id,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = TextMuted),
                        )
                        Text(candidate.title, color = TextPrimary, fontSize = 13.sp, maxLines = 1)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = TextMuted) } },
    )
}

/**
 * Notes in and out as files.
 *
 * The export goes through the system file picker rather than a share sheet: a
 * whole-notebook backup is a file someone keeps, and the markdown bundle is the
 * format `sealbook-web` reads back.
 */
@Composable
fun NotesImportExportDialog(
    notebooks: List<Notebook>,
    selectedNotebookId: String,
    noteCount: Int,
    onDismiss: () -> Unit,
    onExport: (NoteExport.Format, String?) -> NoteExport.ExportData,
    onImport: (String, String, String) -> Unit,
) {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<NoteExport.ExportData?>(null) }
    var target by remember {
        mutableStateOf(selectedNotebookId.takeIf { it != ALL_NOTEBOOKS } ?: DEFAULT_NOTEBOOK_ID)
    }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val data = pending
        if (uri != null && data != null) {
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(data.data.toByteArray(Charsets.UTF_8))
            }
        }
        pending = null
        onDismiss()
    }

    val openLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "import.md"
            val content = context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.readBytes().toString(Charsets.UTF_8)
            }
            if (content != null) onImport(name, content, target)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        shape = RoundedCornerShape(14.dp),
        title = { Text("Import and export notes", color = TextPrimary, fontSize = 16.sp) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "Export $noteCount note${if (noteCount == 1) "" else "s"}.",
                    color = TextMuted,
                    fontSize = 12.sp,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val data = onExport(NoteExport.Format.MARKDOWN, null)
                            pending = data
                            saveLauncher.launch(data.filename)
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Accent),
                        border = androidx.compose.foundation.BorderStroke(1.dp, AccentDim),
                        shape = RoundedCornerShape(10.dp),
                    ) { Text("Markdown", fontSize = 12.sp) }
                    OutlinedButton(
                        onClick = {
                            val data = onExport(NoteExport.Format.JSON, null)
                            pending = data
                            saveLauncher.launch(data.filename)
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Accent),
                        border = androidx.compose.foundation.BorderStroke(1.dp, AccentDim),
                        shape = RoundedCornerShape(10.dp),
                    ) { Text("JSON backup", fontSize = 12.sp) }
                }

                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider(thickness = 1.dp, color = Line)
                Spacer(modifier = Modifier.height(12.dp))

                Text("Import into", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                notebooks.forEach { notebook ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = target == notebook.id, role = Role.RadioButton) { target = notebook.id }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = target == notebook.id,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = TextMuted),
                        )
                        Text(notebook.name, color = TextPrimary, fontSize = 13.sp)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = {
                        openLauncher.launch(arrayOf("text/markdown", "text/plain", "application/json", "*/*"))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                    shape = RoundedCornerShape(10.dp),
                ) { Text("Choose a file", fontSize = 12.sp) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = TextMuted) } },
    )
}
