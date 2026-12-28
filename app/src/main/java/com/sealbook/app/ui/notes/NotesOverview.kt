package com.sealbook.app.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.model.Note
import com.sealbook.app.data.model.Notebook
import com.sealbook.app.data.note.NoteSerialization
import com.sealbook.app.data.note.NotebookTree
import com.sealbook.app.ui.components.SectionLabel
import com.sealbook.app.ui.theme.*
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val RECENT_LIMIT = 12
private const val COVERS_PER_ROW = 3

/** The web's `NotesOverview`: notebook covers, then the recently modified notes. */
@Composable
fun NotesOverview(
    notebooks: List<Notebook>,
    notes: List<Note>,
    onOpenNotebook: (String) -> Unit,
    onOpenNote: (Note) -> Unit,
    noteActions: NoteActions,
) {
    val counts = remember(notes, notebooks) {
        val own = notes.groupingBy { NoteSerialization.resolveNotebookId(it.notebookId) }.eachCount()
        notebooks.associate { notebook ->
            notebook.id to NotebookTree.subtree(notebooks, notebook.id).sumOf { own[it] ?: 0 }
        }
    }
    val covers = remember(notebooks) { notebooks.filter { it.parentId == null } }
    val recent = remember(notes) { NoteSerialization.sortNotes(notes).take(RECENT_LIMIT) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 92.dp),
    ) {
        item { SectionLabel("Notebooks", Modifier.padding(bottom = 10.dp)) }
        items(covers.chunked(COVERS_PER_ROW)) { row ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                row.forEach { notebook ->
                    NotebookCover(
                        notebook = notebook,
                        tone = Color(NoteSerialization.notebookTone(notebooks, notebook)),
                        count = counts[notebook.id] ?: 0,
                        onOpen = { onOpenNotebook(notebook.id) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(COVERS_PER_ROW - row.size) { Spacer(modifier = Modifier.weight(1f)) }
            }
        }
        item { SectionLabel("Recently modified", Modifier.padding(top = 10.dp, bottom = 8.dp)) }
        if (recent.isEmpty()) {
            item { Text("No notes yet. Tap the plus to write one.", color = TextMuted, fontSize = FontSize.Body) }
        }
        items(recent, key = { it.id }) { note ->
            RecentRow(
                note = note,
                notebookName = NoteSerialization.notebookNameById(notebooks, note.notebookId),
                onOpen = { onOpenNote(note) },
                actions = noteActions,
            )
            HorizontalDivider(thickness = 1.dp, color = Divider)
        }
    }
}

@Composable
private fun NotebookCover(notebook: Notebook, tone: Color, count: Int, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(topStart = 2.dp, bottomStart = 2.dp, topEnd = 12.dp, bottomEnd = 12.dp)
    Box(
        modifier = modifier
            .aspectRatio(3f / 4f)
            .clip(shape)
            .background(Surface)
            .border(1.dp, DividerStrong, shape)
            .clickable(onClick = onOpen),
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxHeight().width(10.dp).background(tone.copy(alpha = 0.8f)))
            Box(modifier = Modifier.fillMaxHeight().width(1.dp).background(Color.Black.copy(alpha = 0.3f)))
            Column(
                modifier = Modifier.weight(1f).fillMaxHeight().padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 16.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = notebook.name,
                    color = TextPrimary,
                    fontSize = FontSize.Caption,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 15.sp,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(2.dp))
                        .background(Background.copy(alpha = 0.6f))
                        .border(1.dp, DividerStrong, RoundedCornerShape(2.dp))
                        .padding(6.dp),
                )
                Text(text = "$count note${if (count == 1) "" else "s"}", color = TextMuted, fontSize = FontSize.Caption)
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 8.dp)
                .fillMaxHeight(0.8f)
                .width(5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(tone.copy(alpha = 0.5f)),
        )
    }
}

@Composable
private fun RecentRow(note: Note, notebookName: String, onOpen: () -> Unit, actions: NoteActions) {
    var showActions by remember { mutableStateOf(false) }
    val preview = remember(note.body) { NoteSerialization.notePreview(note.body, 100) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onOpen,
                onLongClick = { showActions = true },
                onLongClickLabel = "Note actions",
            )
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(note.title, color = TextPrimary, fontSize = FontSize.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = preview.ifEmpty { "Empty note" },
                color = TextMuted,
                fontSize = FontSize.Caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(shortDate(note.updatedAt ?: note.createdAt), color = TextMuted, fontSize = FontSize.Caption)
            Text(notebookName, color = TextMuted, fontSize = FontSize.Caption, maxLines = 1, modifier = Modifier.widthIn(max = 110.dp), overflow = TextOverflow.Ellipsis)
        }
        Box {
            NoteActionsMenu(note, actions, expanded = showActions, onDismiss = { showActions = false })
        }
    }
}

private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

internal fun shortDate(iso: String?): String =
    iso?.let {
        runCatching { OffsetDateTime.parse(it).atZoneSameInstant(ZoneId.systemDefault()).format(DAY_FORMAT) }.getOrNull()
    }.orEmpty()
