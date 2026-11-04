package com.sealbook.app.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.RemoveRedEye
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.sealbook.app.data.note.MarkdownEditing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.sealbook_core.CoreNoteAttachment
import com.sealbook.app.data.model.Note
import com.sealbook.app.data.model.NoteDraft
import com.sealbook.app.data.model.Notebook
import com.sealbook.app.data.note.NoteExport
import com.sealbook.app.data.note.NoteSerialization
import com.sealbook.app.ui.theme.*

/**
 * One note, open.
 *
 * There is no save button: the view model writes a moment after the typing
 * stops and again on the way out, which is how the web client behaves and what
 * keeps a note from being lost to a back gesture.
 */
@Composable
fun NoteEditorScreen(
    draft: NoteDraft,
    noteId: String,
    notebooks: List<Notebook>,
    notes: List<Note>,
    saving: Boolean,
    errorMessage: String?,
    onEdit: ((NoteDraft) -> NoteDraft) -> Unit,
    onClose: () -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onDismissError: () -> Unit,
    uploadingPhoto: Boolean = false,
    onToggleTask: (Int) -> Unit = {},
    onAddPhoto: (ByteArray, String, String, (String, String) -> Unit) -> Unit = { _, _, _, _ -> },
    loadPhoto: suspend (CoreNoteAttachment) -> ByteArray = { error("No photo loader") },
    onPhotoTooLarge: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf(false) }
    var showNotebookPicker by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<CoreNoteAttachment?>(null) }
    var field by remember(noteId) { mutableStateOf(TextFieldValue(draft.body)) }

    LaunchedEffect(draft.body) {
        if (draft.body != field.text) {
            val end = draft.body.length
            field = TextFieldValue(draft.body, TextRange(field.selection.start.coerceAtMost(end), field.selection.end.coerceAtMost(end)))
        }
    }

    fun apply(change: (MarkdownEditing.Edit) -> MarkdownEditing.Edit) {
        val current = field
        val result = change(MarkdownEditing.Edit(current.text, current.selection.min, current.selection.max))
        field = TextFieldValue(result.text, TextRange(result.start, result.end))
        onEdit { it.copy(body = result.text) }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val picked = withContext(Dispatchers.IO) { readPicked(context, uri) }
            val bytes = picked?.bytes
            if (picked != null && bytes == null) onPhotoTooLarge()
            if (picked == null || bytes == null) return@launch
            onAddPhoto(bytes, picked.name, picked.mime) { id, alt -> apply { MarkdownEditing.photo(it, alt, id) } }
        }
    }

    val words = remember(draft.body) { NoteSerialization.noteWordCount(draft.body) }
    val parent = remember(draft.parentId, notes) {
        draft.parentId?.let { id -> notes.firstOrNull { it.id == id } }
    }

    Scaffold(
        containerColor = Background,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(Background).statusBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to notes",
                            tint = TextPrimary,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = NoteSerialization.notebookNameById(notebooks, draft.notebookId),
                            color = TextMuted,
                            fontSize = 11.sp,
                        )
                        parent?.let {
                            Text(
                                text = "in ${it.title}",
                                color = TextMuted,
                                fontSize = 10.sp,
                            )
                        }
                    }
                    IconButton(
                        onClick = { onEdit { it.copy(pinned = !it.pinned) } },
                        modifier = Modifier.size(38.dp),
                    ) {
                        Icon(
                            Icons.Default.PushPin,
                            contentDescription = if (draft.pinned) "Unpin note" else "Pin note",
                            tint = if (draft.pinned) Accent else TextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(onClick = { preview = !preview }, modifier = Modifier.size(38.dp)) {
                        Icon(
                            Icons.Default.RemoveRedEye,
                            contentDescription = if (preview) "Edit note" else "Preview note",
                            tint = if (preview) Accent else TextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(
                        onClick = {
                            val note = Note(
                                id = noteId,
                                title = draft.title,
                                body = draft.body,
                                notebookId = draft.notebookId,
                            )
                            val data = NoteExport.generateSingle(note)
                            context.startActivity(
                                Intent.createChooser(
                                    Intent(Intent.ACTION_SEND).apply {
                                        type = data.mime
                                        putExtra(Intent.EXTRA_TITLE, data.filename)
                                        putExtra(Intent.EXTRA_SUBJECT, note.title)
                                        putExtra(Intent.EXTRA_TEXT, data.data)
                                    },
                                    "Export as Markdown",
                                )
                            )
                        },
                        modifier = Modifier.size(38.dp),
                    ) {
                        Icon(
                            Icons.Default.Share,
                            contentDescription = "Export as Markdown",
                            tint = TextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(38.dp)) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete note",
                            tint = Danger,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = Line)
            }
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Background)
                    .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
            ) {
                HorizontalDivider(thickness = 1.dp, color = Line)
                if (!preview) {
                    FormatToolbar(
                        uploadingPhoto = uploadingPhoto,
                        onHeading = { apply(MarkdownEditing::heading) },
                        onWrap = { marker -> apply { MarkdownEditing.wrap(it, marker) } },
                        onPrefix = { prefix -> apply { MarkdownEditing.linePrefix(it, prefix) } },
                        onCodeBlock = { apply(MarkdownEditing::codeBlock) },
                        onLink = { apply(MarkdownEditing::link) },
                        onTable = { apply(MarkdownEditing::table) },
                        onPhoto = {
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                    )
                    HorizontalDivider(thickness = 1.dp, color = Line)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "$words word${if (words == 1) "" else "s"}",
                        color = TextMuted,
                        fontSize = 11.sp,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = buildString {
                            append(if (saving) "Saving..." else "Saved")
                            shortDate(draft.createdAt).takeIf { it.isNotEmpty() }?.let { append(" · Created $it") }
                        },
                        color = TextMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    TextButton(onClick = { showNotebookPicker = true }) {
                        Text("Notebook", color = Accent, fontSize = 12.sp)
                    }
                }
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            errorMessage?.let {
                NoteBanner(message = it, tone = Danger, icon = Icons.Default.ErrorOutline, onDismiss = onDismissError)
            }

            BasicTextField(
                value = draft.title,
                onValueChange = { title -> onEdit { it.copy(title = title) } },
                textStyle = TextStyle(
                    color = TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                cursorBrush = SolidColor(Accent),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
                decorationBox = { field ->
                    if (draft.title.isEmpty()) {
                        Text("Untitled note", color = TextMuted, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    }
                    field()
                },
            )
            HorizontalDivider(thickness = 1.dp, color = Line)

            if (preview) {
                MarkdownBody(
                    source = draft.body,
                    attachments = draft.attachments,
                    onToggleTask = onToggleTask,
                    onOpenPhoto = { viewing = it },
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                )
            } else {
                BasicTextField(
                    value = field,
                    onValueChange = { value ->
                        field = value
                        if (value.text != draft.body) onEdit { it.copy(body = value.text) }
                    },
                    textStyle = TextStyle(
                        color = TextPrimary,
                        fontSize = 15.sp,
                        lineHeight = 23.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    cursorBrush = SolidColor(Accent),
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    decorationBox = { field ->
                        if (draft.body.isEmpty()) {
                            Text(
                                "Write in Markdown. Headings, lists, tables and links all render in preview.",
                                color = TextMuted,
                                fontSize = 14.sp,
                            )
                        }
                        field()
                    },
                )
            }
        }
    }

    viewing?.let { attachment ->
        PhotoViewer(attachment = attachment, load = loadPhoto, onDismiss = { viewing = null })
    }

    if (showNotebookPicker) {
        NotebookPickerDialog(
            notebooks = notebooks,
            selectedId = draft.notebookId,
            onSelect = { id ->
                onEdit { it.copy(notebookId = id, parentId = null) }
                showNotebookPicker = false
                onSave()
            },
            onDismiss = { showNotebookPicker = false },
        )
    }
}

@Composable
private fun NotebookPickerDialog(
    notebooks: List<Notebook>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        shape = RoundedCornerShape(14.dp),
        title = { Text("Move to notebook", color = TextPrimary, fontSize = 16.sp) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                notebooks.forEach { notebook ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (notebook.id == selectedId) AccentGlow else Panel)
                            .padding(horizontal = 10.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = notebook.id == selectedId,
                            onClick = { onSelect(notebook.id) },
                            colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = TextMuted),
                        )
                        Text(notebook.name, color = TextPrimary, fontSize = 14.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = TextMuted) }
        },
    )
}
