package com.sealbook.app.ui.notes

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupProperties
import com.sealbook.app.data.TagRules
import com.sealbook.app.data.bookmark.BookmarkSerialization
import com.sealbook.app.data.model.Note
import com.sealbook.app.data.model.NoteDraft
import com.sealbook.app.data.model.Notebook
import com.sealbook.app.data.note.Markdown
import com.sealbook.app.data.note.MarkdownEditing
import com.sealbook.app.data.note.MarkdownEditing.LinePrefix
import com.sealbook.app.data.note.MarkdownHighlight
import com.sealbook.app.data.note.NoteEditSession
import com.sealbook.app.data.note.NoteExport
import com.sealbook.app.data.note.NoteFind
import com.sealbook.app.data.note.NoteLinks
import com.sealbook.app.data.note.NoteLists
import com.sealbook.app.data.note.NoteSaveState
import com.sealbook.app.data.note.NoteSegments
import com.sealbook.app.data.note.NoteSerialization
import com.sealbook.app.data.note.NoteTables
import com.sealbook.app.data.note.NoteTyping
import com.sealbook.app.data.note.NoteTree
import com.sealbook.app.data.note.TextChange
import com.sealbook.app.data.note.noteSaveLabel
import com.sealbook.app.ui.components.SealbookMenuItem
import com.sealbook.app.ui.components.SealbookMoreAction
import com.sealbook.app.ui.components.Tone
import com.sealbook.app.ui.theme.*
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import uniffi.sealbook_core.CoreNoteAttachment
import com.sealbook.app.ui.components.LocalFilePicks
import com.sealbook.app.ui.components.OnFilesPicked
import com.sealbook.app.ui.components.PickSlot

/** "Edited 14:05" today, "Edited 20 Oct" this year, the full date before that; null when never saved. */
internal fun editedLabel(iso: String?, now: ZonedDateTime = ZonedDateTime.now()): String? {
    val at = iso?.let { runCatching { OffsetDateTime.parse(it).atZoneSameInstant(now.zone) }.getOrNull() } ?: return null
    val format = when {
        at.toLocalDate() == now.toLocalDate() -> DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        at.year == now.year -> DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
        else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    }
    return "Edited ${at.format(format)}"
}

/** The block menu a `/` on an empty line opens, as the web editor's slash menu does. */
private enum class SlashBlock(val label: String) {
    TEXT("Text"),
    HEADING1("Heading 1"),
    HEADING2("Heading 2"),
    HEADING3("Heading 3"),
    BULLETS("Bulleted list"),
    NUMBERS("Numbered list"),
    TASKS("Task list"),
    QUOTE("Quote"),
    CODE("Code block"),
    TABLE("Table"),
    DIVIDER("Divider"),
    LINK("Link"),
    PHOTO("Photo"),
    ;

    /** The edit this block makes on the emptied line; links and photos are picked instead. */
    fun apply(edit: MarkdownEditing.Edit): MarkdownEditing.Edit = when (this) {
        TEXT, LINK, PHOTO -> edit
        HEADING1 -> MarkdownEditing.setHeading(edit, 1)
        HEADING2 -> MarkdownEditing.setHeading(edit, 2)
        HEADING3 -> MarkdownEditing.setHeading(edit, 3)
        BULLETS -> MarkdownEditing.linePrefix(edit, LinePrefix.BULLET)
        NUMBERS -> MarkdownEditing.linePrefix(edit, LinePrefix.NUMBERED)
        TASKS -> MarkdownEditing.linePrefix(edit, LinePrefix.TASK)
        QUOTE -> MarkdownEditing.linePrefix(edit, LinePrefix.QUOTE)
        CODE -> MarkdownEditing.codeBlock(edit)
        TABLE -> MarkdownEditing.table(edit)
        DIVIDER -> MarkdownEditing.rule(edit)
    }
}

/**
 * One note, open.
 *
 * There is no save button: the view model writes a moment after the typing
 * stops and again on the way out, which is how the web client behaves and what
 * keeps a note from being lost to a back gesture.
 *
 * The body is edited as markdown, styled as it is typed rather than switched to
 * a separate preview.
 */
@Composable
fun NoteEditorScreen(
    draft: NoteDraft,
    noteId: String,
    notebooks: List<Notebook>,
    notes: List<Note>,
    saveState: NoteSaveState,
    queuedLocally: Boolean,
    refusal: String?,
    errorMessage: String?,
    warningMessage: String?,
    onEdit: ((NoteDraft) -> NoteDraft) -> Unit,
    onClose: () -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onDismissError: () -> Unit,
    onOpenNote: (Note) -> Unit = {},
    uploadingPhoto: Boolean = false,
    onToggleTask: (Int) -> Unit = {},
    onAddPhoto: (ByteArray, String, String, (String, String) -> Unit) -> Unit = { _, _, _, _ -> },
    loadPhoto: suspend (CoreNoteAttachment) -> ByteArray = { error("No photo loader") },
    onPhotoTooLarge: () -> Unit = {},
    onBeforePickPhoto: () -> Unit = {},
    readOnly: Boolean = false,
    canUndo: Boolean = false,
    canRedo: Boolean = false,
    onUndo: () -> Unit = {},
    onRedo: () -> Unit = {},
    onOpenLinkedNote: (String) -> Unit = {},
    onError: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var showNotebookPicker by remember { mutableStateOf(false) }
    var showTags by remember(noteId) { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<CoreNoteAttachment?>(null) }
    val bodyFocus = remember { FocusRequester() }

    // The body as runs of text with each table lifted out; a text run keeps its own
    // cursor, and the one last touched is where the toolbar and slash menu act.
    val segments = remember(draft.body) { NoteSegments.split(draft.body) }
    val fields = remember(noteId) { mutableStateMapOf<Int, TextFieldValue>() }
    var activeText by remember(noteId) { mutableIntStateOf(0) }
    var focusTable by remember(noteId) { mutableStateOf<Int?>(null) }
    var awaitingTable by remember(noteId) { mutableStateOf(false) }
    var focusText by remember(noteId) { mutableStateOf<Int?>(null) }
    var awaitingPhoto by remember(noteId) { mutableStateOf<String?>(null) }
    val textFocus = remember { FocusRequester() }
    var editing by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    /** The draft an undo or redo is leaving, until the one it goes to is here. */
    var leaving by remember(noteId) { mutableStateOf<NoteDraft?>(null) }
    var linking by remember(noteId) { mutableStateOf(false) }
    var linkToOpen by remember(noteId) { mutableStateOf<NoteLinks.Target.External?>(null) }

    /** What is being looked for, or null while the find bar is closed. */
    var query by remember(noteId) { mutableStateOf<String?>(null) }
    var matchAt by remember(noteId) { mutableIntStateOf(0) }
    var matchJump by remember(noteId) { mutableIntStateOf(0) }
    var replacing by remember(noteId) { mutableStateOf(false) }
    var replacement by remember(noteId) { mutableStateOf("") }

    /** How the last replacement went, and the body it left, past which it is out of date. */
    var replaced by remember(noteId) { mutableStateOf<Pair<String, String>?>(null) }
    var visibleHeight by remember { mutableIntStateOf(0) }
    val matches = remember(segments, query) { NoteFind.matches(segments, query.orEmpty()) }
    val currentMatch = matches.getOrNull(matchAt.coerceAtMost(matches.lastIndex))

    fun foundIn(segment: Int, cell: NoteFind.Cell?): FoundHere {
        if (matches.isEmpty()) return FoundHere()
        val here = matches.filter { it.segment == segment && it.cell == cell }.map { it.range }
        return FoundHere(here, currentMatch?.takeIf { it.segment == segment && it.cell == cell }?.range, matchJump)
    }

    fun openFind(replace: Boolean) {
        query = query.orEmpty()
        replacing = replace
        replaced = null
    }

    fun stepMatch(by: Int) {
        if (matches.isEmpty()) return
        replaced = null
        matchAt = (matchAt.coerceAtMost(matches.lastIndex) + by).mod(matches.size)
        matchJump += 1
    }

    fun replaceMatch() {
        val match = currentMatch ?: return
        if (!match.whole) {
            stepMatch(1)
            replaced = "Formatted, skipped" to draft.body
            return
        }
        val looking = query.orEmpty()
        val body = NoteFind.replace(segments, listOf(match), replacement)
        // On past what was just put in, which may itself hold the query.
        val next = matches.indexOf(match) + NoteFind.hits(replacement, looking).size
        matchAt = if (next < NoteFind.matches(NoteSegments.split(body), looking).size) next else 0
        matchJump += 1
        replaced = null
        if (body != draft.body) onEdit { it.copy(body = body) }
    }

    fun replaceAll() {
        val (whole, skipped) = matches.partition { it.whole }
        val body = NoteFind.replace(segments, whole, replacement)
        replaced = "Replaced ${whole.size}${if (skipped.isEmpty()) "" else ", skipped ${skipped.size} with formatting"}" to body
        matchAt = 0
        if (body != draft.body) onEdit { it.copy(body = body) }
    }

    fun openLink(href: String) {
        when (val target = NoteLinks.target(href)) {
            null -> onError("Only web and mail links can be opened.")
            is NoteLinks.Target.External -> linkToOpen = target
            is NoteLinks.Target.ToNote -> {
                focusManager.clearFocus()
                onOpenLinkedNote(target.id)
            }
        }
    }

    fun undo() {
        leaving = draft
        onUndo()
    }

    fun redo() {
        leaving = draft
        onRedo()
    }

    fun textAt(index: Int): String? = (segments.getOrNull(index) as? NoteSegments.Segment.Text)?.text

    // An empty place beside a table or photo gets its gap when it first holds text.
    fun placeOf(index: Int): NoteTyping.Place =
        if ((segments.getOrNull(index) as? NoteSegments.Segment.Text)?.virtual == true) {
            NoteTyping.Place()
        } else {
            NoteTyping.Place(above = index > 0, below = index < segments.lastIndex)
        }

    fun valueAt(index: Int): TextFieldValue {
        val text = textAt(index).orEmpty()
        val stored = fields[index]
        return if (stored != null && stored.text == text) {
            stored
        } else {
            fun carried(offset: Int) = NoteEditSession.carryOffset(stored?.text.orEmpty(), text, offset)
            val selection = stored?.selection ?: TextRange.Zero
            val kept = TextFieldValue(text, TextRange(carried(selection.start), carried(selection.end)))
            settled(kept, kept, placeOf(index))
        }
    }

    fun commitText(index: Int, value: TextFieldValue) {
        val replacement = NoteSegments.replaceText(segments, index, value.text)
        fields[index] = if (replacement.text == value.text && replacement.caretShift == 0) {
            value
        } else {
            TextFieldValue(
                replacement.text,
                TextRange(
                    (value.selection.start + replacement.caretShift).coerceAtMost(replacement.text.length),
                    (value.selection.end + replacement.caretShift).coerceAtMost(replacement.text.length),
                ),
            )
        }
        if (replacement.body != draft.body) onEdit { it.copy(body = replacement.body) }
    }

    fun activeIndex() = if (textAt(activeText) != null) activeText else segments.indexOfLast { it is NoteSegments.Segment.Text }

    fun activeEdit(): MarkdownEditing.Edit =
        valueAt(activeIndex()).let { MarkdownEditing.Edit(it.text, it.selection.min, it.selection.max) }

    fun apply(change: (MarkdownEditing.Edit) -> MarkdownEditing.Edit) {
        val index = activeIndex()
        val result = change(activeEdit())
        commitText(index, TextFieldValue(result.text, TextRange(result.start, result.end)))
    }

    fun enterBody() {
        bodyFocus.requestFocus()
        fields[0] = valueAt(0).copy(selection = TextRange(0))
    }

    // A table just inserted takes the cursor into its first cell, as the web's does.
    LaunchedEffect(segments, awaitingTable) {
        if (!awaitingTable) return@LaunchedEffect
        val index = segments.indexOfFirst { it is NoteSegments.Segment.Table && it.text == NoteTables.TEMPLATE }
        if (index >= 0) {
            focusTable = index
            awaitingTable = false
        }
    }

    // Typing goes on below a photo just added, as on desktop.
    LaunchedEffect(segments, awaitingPhoto) {
        val index = segments.indexOfFirst { it is NoteSegments.Segment.Photo && it.id == awaitingPhoto }
        val below = textAt(index + 1)
        if (index < 0 || below == null) return@LaunchedEffect
        awaitingPhoto = null
        activeText = index + 1
        fields[index + 1] = TextFieldValue(below, TextRange(if (below.startsWith("\n")) 1 else 0))
        if (editing) focusText = index + 1
    }
    LaunchedEffect(focusText) {
        if (focusText == null) return@LaunchedEffect
        textFocus.requestFocus()
        focusText = null
    }

    // The cursor goes to what an undo or redo changed, which also scrolls to it.
    LaunchedEffect(draft, leaving) {
        val before = leaving ?: return@LaunchedEffect
        if (before == draft) return@LaunchedEffect
        leaving = null
        if (before.body == draft.body) return@LaunchedEffect
        val (index, offset) = NoteSegments.locate(segments, TextChange.between(before.body, draft.body).newEnd)
        val text = textAt(index) ?: return@LaunchedEffect
        val value = TextFieldValue(text, TextRange(offset))
        fields[index] = settled(value, value, placeOf(index))
        activeText = index
        when {
            !editing -> Unit
            index == 0 -> bodyFocus.requestFocus()
            else -> focusText = index
        }
    }

    // The upload outlasts the composition that began it, and typing goes on meanwhile.
    val insertPhoto by rememberUpdatedState { id: String, alt: String ->
        awaitingPhoto = id
        apply { MarkdownEditing.photo(it, alt, id) }
    }
    // One at a time: each is held whole in memory while it is opened.
    val photoLoads = remember { Mutex() }
    val currentLoad by rememberUpdatedState(loadPhoto)
    val loadInlinePhoto: suspend (CoreNoteAttachment) -> ByteArray =
        remember { { attachment -> photoLoads.withLock { currentLoad(attachment) } } }

    val picks = LocalFilePicks.current
    val photoTarget = picks.waiting(PickSlot.NOTE_PHOTO)?.let(PhotoTarget::of)
    OnFilesPicked(PickSlot.NOTE_PHOTO, ready = photoTarget?.noteId == noteId) { uris, saved ->
        // A reopened editor has lost the cursor, which is where the photo goes.
        val target = PhotoTarget.of(saved)
        textAt(target.segment)?.let { text ->
            activeText = target.segment
            fields[target.segment] = TextFieldValue(text, TextRange(target.cursor.coerceAtMost(text.length)))
        }
        scope.launch {
            val picked = withContext(Dispatchers.IO) { readPicked(context, uris.first()) }
            val bytes = picked?.bytes
            if (picked != null && bytes == null) onPhotoTooLarge()
            if (picked == null || bytes == null) return@launch
            onAddPhoto(bytes, picked.name, picked.mime) { id, alt -> insertPhoto(id, alt) }
        }
    }
    fun pickPhoto() {
        onBeforePickPhoto()
        val index = activeIndex()
        val target = PhotoTarget(
            noteId = noteId,
            segment = index,
            cursor = valueAt(index).selection.max,
            blank = draft.title.isBlank() && draft.body.isBlank() && notes.none { it.id == noteId },
            notebookId = draft.notebookId,
            parentId = draft.parentId,
        )
        picks.pick(PickSlot.NOTE_PHOTO, target.toList()) {
            photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }

    val words = remember(draft.body) { NoteSerialization.noteWordCount(draft.body) }
    val ancestors = remember(draft.parentId, notes) { NoteTree.ancestors(notes, draft.parentId) }
    val backlinks by produceState(emptyList<Note>(), noteId, notes) {
        value = withContext(Dispatchers.Default) { NoteLinks.backlinks(notes, noteId) }
    }
    val lastEdited = remember(noteId, notes, draft.updatedAt, draft.createdAt) {
        val stored = notes.firstOrNull { it.id == noteId }
        (stored?.updatedAt ?: stored?.createdAt) ?: (draft.updatedAt ?: draft.createdAt)
    }
    val palette = MarkdownPalette(
        accent = Accent,
        accentDim = Accent.copy(alpha = 0.55f),
        muted = TextMuted,
        text = TextPrimary,
        surface = if (SealbookTheme.colors.isDark) Color.White.copy(alpha = 0.05f) else Color.Black.copy(alpha = 0.04f),
        line = SealbookTheme.colors.divider,
        checked = Accent,
        onAccent = SealbookTheme.colors.onAccent,
    )
    val inList = editing && fields[activeText].let { it != null && it.text == textAt(activeText) } &&
        remember(draft.body, activeText, fields[activeText]?.selection) { NoteLists.inItem(activeEdit()) }
    val activeSelected = fields[activeText]?.selection?.collapsed == false

    val failed = saveState is NoteSaveState.Failed || refusal != null
    val status = when {
        failed || saveState != NoteSaveState.Clean || queuedLocally -> noteSaveLabel(saveState, queuedLocally, refusal)
        else -> editedLabel(lastEdited) ?: "Not saved yet"
    }

    BackHandler(enabled = query != null) { query = null }

    Scaffold(
        containerColor = Background,
        // Ahead of the text field, whose own undo knows only part of the note.
        modifier = Modifier.onPreviewKeyEvent { event ->
            if (!event.isCtrlPressed) return@onPreviewKeyEvent false
            val action: () -> Unit = when {
                event.key == Key.F -> { { openFind(replace = false) } }
                readOnly -> return@onPreviewKeyEvent false
                event.key == Key.H -> { { openFind(replace = true) } }
                event.key == Key.Y || event.key == Key.Z && event.isShiftPressed -> ::redo
                event.key == Key.Z -> ::undo
                else -> return@onPreviewKeyEvent false
            }
            if (event.type == KeyEventType.KeyDown) action()
            true
        },
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to notes", tint = TextPrimary)
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(Radius.Sm)
                            .clickable(enabled = !readOnly, onClickLabel = "Move to notebook") { showNotebookPicker = true }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = NoteSerialization.notebookNameById(notebooks, draft.notebookId),
                                color = TextPrimary,
                                fontSize = FontSize.Small,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(Icons.Default.ExpandMore, contentDescription = null, tint = TextMuted, modifier = Modifier.size(14.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (saveState != NoteSaveState.Clean || failed) {
                                Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(if (failed) Danger else Accent))
                                Spacer(modifier = Modifier.width(5.dp))
                            }
                            Text(
                                text = "$words word${if (words == 1) "" else "s"} · $status",
                                color = if (failed) Danger else TextMuted,
                                fontSize = FontSize.Label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (canUndo || canRedo) {
                        HistoryButton(Icons.AutoMirrored.Filled.Undo, "Undo", canUndo, ::undo)
                        HistoryButton(Icons.AutoMirrored.Filled.Redo, "Redo", canRedo, ::redo)
                    }
                    SealbookMoreAction { dismiss ->
                        SealbookMenuItem("Find in note", icon = Icons.Default.Search) {
                            dismiss()
                            openFind(replace = false)
                        }
                        if (!readOnly) {
                            SealbookMenuItem("Find and replace", icon = Icons.Default.FindReplace) {
                                dismiss()
                                openFind(replace = true)
                            }
                            SealbookMenuItem("Move to notebook", icon = Icons.AutoMirrored.Filled.DriveFileMove) {
                                dismiss()
                                showNotebookPicker = true
                            }
                        }
                        SealbookMenuItem("Export as Markdown", icon = Icons.Default.Share) {
                            dismiss()
                            val note = Note(id = noteId, title = draft.title, body = draft.body, notebookId = draft.notebookId)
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
                        }
                        SealbookMenuItem("Delete note", icon = Icons.Default.Delete) {
                            dismiss()
                            onDelete()
                        }
                    }
                }
                query?.let { looking ->
                    NoteFindBar(
                        query = looking,
                        current = matchAt.coerceIn(0, matches.lastIndex.coerceAtLeast(0)),
                        count = matches.size,
                        onQueryChange = {
                            query = it
                            matchAt = 0
                            matchJump += 1
                            replaced = null
                        },
                        onStep = ::stepMatch,
                        onClose = { query = null },
                    )
                    if (replacing && !readOnly) {
                        NoteReplaceBar(
                            replacement = replacement,
                            enabled = matches.isNotEmpty(),
                            status = replaced?.takeIf { it.second == draft.body }?.first,
                            onReplacementChange = { replacement = it },
                            onReplace = ::replaceMatch,
                            onReplaceAll = ::replaceAll,
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = SealbookTheme.colors.divider)
            }
        },
        bottomBar = {
            val belowText = WindowInsets.ime.union(WindowInsets.navigationBars)
            if (query != null && (readOnly || !editing)) {
                Spacer(modifier = Modifier.windowInsetsBottomHeight(belowText))
            } else if (!readOnly) Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SealbookTheme.colors.panel)
                    .windowInsetsPadding(belowText),
            ) {
                HorizontalDivider(thickness = 1.dp, color = SealbookTheme.colors.divider)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        FormatToolbar(
                            uploadingPhoto = uploadingPhoto,
                            hasSelection = activeSelected,
                            inList = inList,
                            onHeading = { apply(MarkdownEditing::heading) },
                            onWrap = { marker -> apply { MarkdownEditing.wrap(it, marker) } },
                            onPrefix = { prefix -> apply { MarkdownEditing.linePrefix(it, prefix) } },
                            onIndent = { deeper -> apply { NoteLists.move(it, deeper) } },
                            onCodeBlock = { apply(MarkdownEditing::codeBlock) },
                            onLink = { linking = true },
                            onTable = {
                                awaitingTable = true
                                apply(MarkdownEditing::table)
                            },
                            onPhoto = ::pickPhoto,
                        )
                    }
                    if (editing) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(Radius.Md)
                                .background(SealbookTheme.colors.accentSoft)
                                .clickable(role = Role.Button) { focusManager.clearFocus() }
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("Done", color = Accent, fontSize = FontSize.Small, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            errorMessage?.let {
                NoteBanner(message = it, tone = Tone.Error, onDismiss = onDismissError)
            }
            warningMessage?.let {
                NoteBanner(message = it, tone = Tone.Warning, onDismiss = onDismissError)
            }

            if (readOnly) {
                Text(
                    "This note was written by a newer version of Sealbook, so it can't be changed here.",
                    color = TextMuted,
                    fontSize = FontSize.Caption,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp),
                )
            }

            // Title and body scroll together, as the web's note column does.
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .onFocusChanged { editing = it.hasFocus }
                    .onSizeChanged {
                        // The keyboard can come up over the match just scrolled to.
                        if (it.height < visibleHeight && !editing) matchJump += 1
                        visibleHeight = it.height
                    }
                    .verticalScroll(key(noteId) { rememberScrollState() }),
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 768.dp)
                        .fillMaxWidth()
                        .align(Alignment.CenterHorizontally)
                        .padding(horizontal = 24.dp),
                ) {
                    if (ancestors.isNotEmpty()) {
                        Row(modifier = Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            ancestors.forEach { ancestor ->
                                Text(
                                    text = ancestor.title.ifBlank { "Untitled note" },
                                    color = TextMuted,
                                    fontSize = FontSize.Caption,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .widthIn(max = 120.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .clickable { onOpenNote(ancestor) },
                                )
                                Text(" / ", color = Faint, fontSize = FontSize.Caption)
                            }
                        }
                    }
                    BasicTextField(
                        value = draft.title,
                        readOnly = readOnly,
                        onValueChange = { title -> onEdit { it.copy(title = title.replace("\n", " ")) } },
                        textStyle = TextStyle(
                            color = TextPrimary,
                            fontFamily = Inter,
                            fontSize = FontSize.Display,
                            lineHeight = 34.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        cursorBrush = SolidColor(Accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { enterBody() }),
                        // A wrapping field would type these from a hardware keyboard.
                        modifier = Modifier.onPreviewKeyEvent { event ->
                            when (event.key) {
                                Key.Enter, Key.NumPadEnter -> if (event.type == KeyEventType.KeyDown) enterBody()
                                Key.Tab -> if (event.type == KeyEventType.KeyDown) {
                                    if (event.isShiftPressed) focusManager.moveFocus(FocusDirection.Previous) else enterBody()
                                }
                                else -> return@onPreviewKeyEvent false
                            }
                            true
                        }.fillMaxWidth().padding(top = if (ancestors.isEmpty()) 22.dp else 4.dp, bottom = 8.dp),
                        decorationBox = { inner ->
                            if (draft.title.isEmpty()) {
                                Text("Untitled note", color = Faint, fontSize = FontSize.Display, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold)
                            }
                            inner()
                        },
                    )

                    NoteTagRow(tags = draft.tags, onEdit = { showTags = true }.takeUnless { readOnly })

                    val lastIndex = segments.lastIndex
                    segments.forEachIndexed { index, segment ->
                        when (segment) {
                            is NoteSegments.Segment.Text -> NoteTextBlock(
                                value = valueAt(index),
                                readOnly = readOnly,
                                place = placeOf(index),
                                onValueChange = { typed ->
                                    val value = settled(valueAt(index), typed, placeOf(index))
                                    fields[index] = value
                                    if (value.text != segment.text) commitText(index, value)
                                },
                                palette = palette,
                                showPlaceholder = draft.body.isEmpty() && index == 0,
                                focusRequester = when (index) {
                                    0 -> bodyFocus
                                    focusText -> textFocus
                                    else -> null
                                },
                                onFocused = { activeText = index },
                                minHeight = when {
                                    index != lastIndex -> 0.dp
                                    backlinks.isEmpty() -> 320.dp
                                    else -> 96.dp
                                },
                                lastBlock = index == lastIndex,
                                onSlash = { block ->
                                    if (block == SlashBlock.TABLE) awaitingTable = true
                                    activeText = index
                                    apply { block.apply(MarkdownEditing.removeSlashCommand(it)) }
                                    if (block == SlashBlock.PHOTO) pickPhoto()
                                    if (block == SlashBlock.LINK) linking = true
                                },
                                onIndent = { deeper ->
                                    activeText = index
                                    apply { NoteLists.move(it, deeper) }
                                },
                                onToggleTask = { line -> onToggleTask(NoteSegments.lineOffset(segments, index) + line) },
                                onOpenPhoto = { id -> draft.attachments.firstOrNull { it.id == id }?.let { viewing = it } },
                                found = foundIn(index, null),
                                onOpenLink = ::openLink,
                            )

                            is NoteSegments.Segment.Table -> NoteTableBlock(
                                source = segment.text,
                                palette = palette,
                                onChange = { source ->
                                    val body = NoteSegments.replaceTable(segments, index, source)
                                    if (body != draft.body) onEdit { it.copy(body = body) }
                                },
                                onDelete = {
                                    val body = NoteSegments.remove(segments, index)
                                    onEdit { it.copy(body = body) }
                                },
                                readOnly = readOnly,
                                focusFirstCell = focusTable == index,
                                onFocusedFirstCell = { focusTable = null },
                                found = { cell -> foundIn(index, cell) },
                                onOpenLink = ::openLink,
                            )

                            is NoteSegments.Segment.Photo -> NotePhotoBlock(
                                alt = segment.alt,
                                attachment = draft.attachments.firstOrNull { it.id == segment.id },
                                palette = palette,
                                load = loadInlinePhoto,
                                onOpen = { viewing = it },
                                onResize = { width ->
                                    onEdit { current ->
                                        current.copy(
                                            attachments = current.attachments.map {
                                                if (it.id == segment.id) it.copy(displayWidth = width) else it
                                            },
                                        )
                                    }
                                },
                                onRemove = {
                                    val body = NoteSegments.remove(segments, index)
                                    onEdit { it.copy(body = body) }
                                },
                                readOnly = readOnly,
                            )
                        }
                    }
                    if (backlinks.isNotEmpty()) {
                        LinkedFrom(backlinks) {
                            focusManager.clearFocus()
                            onOpenNote(it)
                        }
                    }
                }
            }
        }
    }

    viewing?.let { attachment ->
        PhotoViewer(attachment = attachment, load = loadPhoto, onDismiss = { viewing = null })
    }

    if (linking) {
        LinkDialog(
            current = remember { MarkdownEditing.linkTarget(activeEdit()) },
            notes = remember(notes, noteId) { NoteLinks.linkable(notes, noteId) },
            notebooks = notebooks,
            onLink = { href, title ->
                linking = false
                apply { MarkdownEditing.setLink(it, href, title) }
            },
            onDismiss = { linking = false },
        )
    }

    linkToOpen?.let { link ->
        OpenLinkDialog(
            link = link,
            onFailed = { onError("No app on this device can open that link.") },
            onDismiss = { linkToOpen = null },
        )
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

    if (showTags) {
        val opened = remember { draft.tags }
        NoteTagsDialog(
            tags = opened,
            notes = notes,
            onSave = { tags ->
                onEdit { current ->
                    // One added on another device while this was open is kept.
                    val since = current.tags.filterNot { TagRules.has(opened, it) }
                    current.copy(tags = BookmarkSerialization.normalizeTags(tags + since))
                }
                showTags = false
                onSave()
            },
            onDismiss = { showTags = false },
        )
    }
}

@Composable
private fun HistoryButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(icon, contentDescription = label, tint = if (enabled) TextMuted else Faint, modifier = Modifier.size(20.dp))
    }
}

/** [new] as [NoteTyping] has it, untouched where it can be so the keyboard keeps its composition. */
private fun settled(old: TextFieldValue, new: TextFieldValue, place: NoteTyping.Place): TextFieldValue {
    fun edit(value: TextFieldValue) = MarkdownEditing.Edit(value.text, value.selection.min, value.selection.max)
    val typed = edit(new)
    val result = NoteTyping.settle(edit(old), typed, place)
    if (result == typed) return new
    val selection = if (new.selection.reversed) TextRange(result.end, result.start) else TextRange(result.start, result.end)
    return if (result.text == new.text) new.copy(selection = selection) else TextFieldValue(result.text, selection)
}

/**
 * One run of the note's text, edited as markdown and drawn as the web sets it.
 *
 * Syntax characters show only on the lines the cursor is on; elsewhere they are
 * shrunk away, and the quote bar, code box, rule, bullets and checkboxes are
 * drawn behind the text.
 */
@Composable
private fun NoteTextBlock(
    value: TextFieldValue,
    readOnly: Boolean,
    place: NoteTyping.Place,
    onValueChange: (TextFieldValue) -> Unit,
    palette: MarkdownPalette,
    showPlaceholder: Boolean,
    focusRequester: FocusRequester?,
    onFocused: () -> Unit,
    minHeight: androidx.compose.ui.unit.Dp,
    lastBlock: Boolean,
    onSlash: (SlashBlock) -> Unit,
    onIndent: (deeper: Boolean) -> Unit,
    onToggleTask: (Int) -> Unit,
    onOpenPhoto: (String) -> Unit,
    found: FoundHere,
    onOpenLink: (String) -> Unit,
) {
    val density = LocalDensity.current
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var focused by remember { mutableStateOf(false) }
    var slashDismissed by remember { mutableStateOf(false) }
    val cache = remember { MarkdownSpanCache() }
    val caretVisibility = remember { BringIntoViewRequester() }

    val text = value.text
    val active = if (focused) {
        val from = text.lastIndexOf('\n', (value.selection.min - 1).coerceAtLeast(-1)) + 1
        val to = text.indexOf('\n', value.selection.max).let { if (it == -1) text.length else it }
        from..to
    } else {
        null
    }
    val transformation = remember(palette, active, place, found) {
        MarkdownVisualTransformation(palette, cache, active, place, found)
    }

    val slashQuery = if (focused && value.selection.collapsed) MarkdownEditing.slashQuery(text, value.selection.start) else null
    LaunchedEffect(slashQuery == null) { if (slashQuery == null) slashDismissed = false }
    val slashItems = remember(slashQuery) {
        slashQuery?.let { query -> SlashBlock.entries.filter { it.label.contains(query.trim(), ignoreCase = true) } }.orEmpty()
    }

    // The scroll column does not follow the caret by itself, so a new line typed at
    // the bottom ends up under the toolbar; ask for it, with a line of slack below.
    val caretOffset = value.selection.end
    LaunchedEffect(caretOffset, layout, focused) {
        val result = layout ?: return@LaunchedEffect
        if (!focused) return@LaunchedEffect
        val caret = result.getCursorRect(caretOffset.coerceIn(0, result.layoutInput.text.length))
        val slack = with(density) { (NoteTextStyle.fontSize * NOTE_LINE).toPx() }
        caretVisibility.bringIntoView(Rect(caret.left, caret.top, caret.right, caret.bottom + slack))
    }

    RevealMatch(found, focused, { layout }, caretVisibility)

    val currentActive = rememberUpdatedState(active)
    val currentOpen = rememberUpdatedState(onOpenLink)
    val currentText = rememberUpdatedState(text)
    val currentToggle = rememberUpdatedState(onToggleTask)
    val currentPhoto = rememberUpdatedState(onOpenPhoto)

    Box(modifier = Modifier.fillMaxWidth()) {
        BasicTextField(
            value = value,
            readOnly = readOnly,
            onValueChange = onValueChange,
            textStyle = NoteTextStyle.copy(color = TextPrimary),
            cursorBrush = SolidColor(Accent),
            visualTransformation = transformation,
            onTextLayout = { layout = it },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = minHeight)
                .padding(bottom = if (lastBlock) 48.dp else 0.dp)
                .bringIntoViewRequester(caretVisibility)
                .noteBlockDecor(layout = { layout }, spans = { cache.spans(text) }, palette = palette)
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) onFocused()
                }
                .onPreviewKeyEvent { event ->
                    if (event.key != Key.Tab || readOnly) return@onPreviewKeyEvent false
                    if (!NoteLists.inItem(MarkdownEditing.Edit(text, value.selection.min, value.selection.max))) {
                        return@onPreviewKeyEvent false
                    }
                    if (event.type == KeyEventType.KeyDown) onIndent(!event.isShiftPressed)
                    true
                }
                .opensLinks(
                    layout = { layout },
                    editable = { !readOnly && currentActive.value?.contains(it) == true },
                    onOpen = { currentOpen.value(it) },
                )
                .pointerInput(Unit) {
                    // Watched on the initial pass and never consumed, so a tap on a
                    // task box or photo still places the cursor.
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val up = waitForUpOrCancellation(pass = PointerEventPass.Initial) ?: return@awaitEachGesture
                        if ((up.position - down.position).getDistance() > viewConfiguration.touchSlop) return@awaitEachGesture
                        val result = layout ?: return@awaitEachGesture
                        val source = currentText.value
                        val offset = result.getOffsetForPosition(up.position).coerceIn(0, source.length)
                        val hit = MarkdownHighlight.spans(source).firstOrNull {
                            (it.kind == MarkdownHighlight.Kind.TASK_BOX ||
                                it.kind == MarkdownHighlight.Kind.TASK_DONE ||
                                it.kind == MarkdownHighlight.Kind.IMAGE) &&
                                offset >= it.start && offset <= it.end
                        } ?: return@awaitEachGesture
                        if (hit.kind == MarkdownHighlight.Kind.IMAGE) {
                            val id = source.substring(hit.start, hit.end)
                                .substringAfter("(${Markdown.ATTACHMENT_SCHEME}", "")
                                .substringBefore(")")
                                .trim()
                            if (id.isNotEmpty()) currentPhoto.value(id)
                        } else {
                            currentToggle.value(source.take(hit.start).count { it == '\n' })
                        }
                    }
                },
            decorationBox = { inner ->
                if (showPlaceholder) {
                    Text(
                        "Write something. Press / for blocks, or type markdown.",
                        color = Faint,
                        style = NoteTextStyle,
                    )
                }
                inner()
            },
        )

        val result = layout
        if (slashQuery != null && slashItems.isNotEmpty() && !slashDismissed && result != null) {
            val caret = result.getCursorRect(value.selection.start.coerceIn(0, result.layoutInput.text.length))
            Box(
                modifier = Modifier
                    .offset { IntOffset(caret.left.roundToInt(), caret.top.roundToInt()) }
                    .size(1.dp, with(density) { caret.height.toDp() }),
            ) {
                DropdownMenu(
                    expanded = true,
                    onDismissRequest = { slashDismissed = true },
                    containerColor = Elevated,
                    // Not focusable, so the keyboard and cursor stay in the note.
                    properties = PopupProperties(focusable = false),
                ) {
                    slashItems.forEach { block ->
                        DropdownMenuItem(
                            text = { Text(block.label, color = TextPrimary, fontSize = FontSize.Body) },
                            onClick = { onSlash(block) },
                        )
                    }
                }
            }
        }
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
        shape = Radius.Lg,
        title = { Text("Move to notebook", color = TextPrimary, fontSize = FontSize.Title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                notebooks.forEach { notebook ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(Radius.Md)
                            .background(if (notebook.id == selectedId) AccentGlow else Color.Transparent)
                            .selectable(selected = notebook.id == selectedId, role = Role.RadioButton) { onSelect(notebook.id) }
                            .padding(horizontal = 10.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = notebook.id == selectedId,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = TextMuted),
                        )
                        Text(notebook.name, color = TextPrimary, fontSize = FontSize.Body)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = TextMuted) }
        },
    )
}

/** Where a picked photo goes, kept with the pick in case the editor is gone when it returns. */
internal data class PhotoTarget(
    val noteId: String,
    val segment: Int,
    val cursor: Int,
    /** A new note with nothing typed, which exists nowhere but in the editor. */
    val blank: Boolean,
    val notebookId: String,
    val parentId: String?,
) {
    fun toList(): List<String> =
        listOf(noteId, segment.toString(), cursor.toString(), blank.toString(), notebookId, parentId.orEmpty())

    companion object {
        fun of(saved: List<String>) = PhotoTarget(
            noteId = saved[0],
            segment = saved[1].toInt(),
            cursor = saved[2].toInt(),
            blank = saved[3].toBoolean(),
            notebookId = saved[4],
            parentId = saved[5].ifEmpty { null },
        )
    }
}
