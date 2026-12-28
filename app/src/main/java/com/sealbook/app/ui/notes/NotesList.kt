package com.sealbook.app.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.model.ALL_NOTEBOOKS
import com.sealbook.app.data.model.Note
import com.sealbook.app.data.model.NoteSort
import com.sealbook.app.data.model.Notebook
import com.sealbook.app.data.note.NoteSerialization
import com.sealbook.app.data.note.NoteTree
import com.sealbook.app.ui.components.CollectionCard
import com.sealbook.app.ui.components.EmptyState
import com.sealbook.app.ui.components.ListRow
import com.sealbook.app.ui.components.SectionLabel
import com.sealbook.app.ui.components.outset
import com.sealbook.app.ui.tasks.ToneDot
import com.sealbook.app.ui.theme.Control
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.IconSize
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.ui.theme.Space
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary
import com.sealbook.app.ui.theme.toneOnSurface
import com.sealbook.app.viewmodel.NotesUiState

/** The narrowest a card gets, which puts two across a phone. */
private val CARD_WIDTH = 150.dp

/** Enough text to fill a card's lines at its widest. */
private const val CARD_PREVIEW = 240

private val DOT = 8.dp

/**
 * The notebook in view, or every note: the notebooks in it as cards, then its notes.
 * One grid draws both layouts, so switching between them keeps the place in the list.
 */
@Composable
internal fun NotesList(
    state: NotesUiState,
    /** Each notebook's own notes, by its id. */
    counts: Map<String, Int>,
    onOpenNotebook: (String) -> Unit,
    onOpenNote: (Note) -> Unit,
    onToggleCollapsed: (String) -> Unit,
    noteActions: NoteActions,
) {
    val rows = remember(
        state.notes,
        state.notebooks,
        state.searchQuery,
        state.selectedNotebookId,
        state.selectedTag,
        state.collapsed,
        state.sort,
        state.asCards,
    ) { state.rows }
    val cards = remember(state.notebooks, state.selectedNotebookId, state.filtered) { state.notebookCards }

    if (rows.isEmpty() && cards.isEmpty()) {
        EmptyState(
            icon = Icons.AutoMirrored.Filled.StickyNote2,
            title = if (state.filtered) "No notes match that." else "No notes yet.",
            body = if (!state.filtered) "Tap New note to write one." else null,
            loading = state.isLoading,
        )
        return
    }

    val wide: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    // A heading or a row has room above it already, and a card has none.
    val top = if (cards.isEmpty() && state.asCards) Space.Sm else 0.dp
    LazyVerticalGrid(
        columns = GridCells.Adaptive(CARD_WIDTH),
        state = key(state.sort) { rememberLazyGridState() },
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Space.Lg, top = top, end = Space.Lg, bottom = 92.dp),
        horizontalArrangement = Arrangement.spacedBy(Space.Sm),
    ) {
        if (cards.isNotEmpty()) {
            item(span = wide) { SectionLabel("Notebooks", Modifier.padding(top = 12.dp, bottom = 8.dp)) }
            items(cards, key = { it.id }) { notebook ->
                CollectionCard(
                    name = notebook.name,
                    tone = Color(NoteSerialization.notebookTone(state.notebooks, notebook)),
                    count = counts[notebook.id] ?: 0,
                    onClick = { onOpenNotebook(notebook.id) },
                    modifier = Modifier.padding(bottom = Space.Sm),
                    icon = Icons.Default.Book,
                )
            }
            item(span = wide) {
                SectionLabel("Notes", Modifier.padding(top = 8.dp, bottom = if (state.asCards) 8.dp else 2.dp))
            }
            if (rows.isEmpty()) {
                item(span = wide) {
                    Text(
                        text = "No notes yet. Tap New note to write one.",
                        color = TextMuted,
                        fontSize = FontSize.Body,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
            }
        }
        items(rows, key = { it.note.id }, span = { if (state.asCards) GridItemSpan(1) else wide() }) { node ->
            val note = node.note
            if (state.asCards) {
                NoteCard(note, noteDate(note, state.sort), onOpen = { onOpenNote(note) }, noteActions)
            } else {
                NoteRow(
                    node = node,
                    notebooks = state.notebooks,
                    showNotebook = state.selectedNotebookId == ALL_NOTEBOOKS,
                    date = noteDate(note, state.sort),
                    collapsed = note.id in state.collapsed,
                    onOpen = { onOpenNote(note) },
                    onToggleCollapsed = { onToggleCollapsed(note.id) },
                    actions = noteActions,
                )
            }
        }
    }
}

@Composable
private fun NoteRow(
    node: NoteTree.Node,
    notebooks: List<Notebook>,
    showNotebook: Boolean,
    date: String?,
    collapsed: Boolean,
    onOpen: () -> Unit,
    onToggleCollapsed: () -> Unit,
    actions: NoteActions,
) {
    var showActions by remember { mutableStateOf(false) }
    val note = node.note
    val tone = remember(notebooks, note.notebookId) { Color(NoteSerialization.notebookTone(notebooks, note.notebookId)) }
    val details = remember(notebooks, note, showNotebook) {
        noteDetails(note, if (showNotebook) NoteSerialization.notebookNameById(notebooks, note.notebookId) else null)
    }

    // The list's side padding is for the cards; a row reaches the edges of the screen.
    Column(modifier = Modifier.outset(start = Space.Lg, end = Space.Lg)) {
        Box {
            ListRow(
                title = note.title,
                subtitle = details,
                leading = {
                    Box(modifier = Modifier.padding(start = Space.Lg * node.depth).size(DOT), contentAlignment = Alignment.Center) {
                        if (node.children.isEmpty()) {
                            ToneDot(tone, DOT.value.toInt())
                        } else {
                            CollapseArrow(collapsed, tone, onToggleCollapsed)
                        }
                    }
                },
                trailing = date?.let { { Text(it, color = TextMuted, fontSize = FontSize.Caption) } },
                onLongClick = { showActions = true },
                onLongClickLabel = "Note actions",
                onClick = onOpen,
            )
            NoteActionsMenu(note, actions, expanded = showActions, onDismiss = { showActions = false }, start = Space.Lg)
        }
        HorizontalDivider(thickness = 1.dp, color = SealbookTheme.colors.dividerSoft, modifier = Modifier.padding(horizontal = Space.Lg))
    }
}

/** Stands where a row's dot would, for a note with others under it. */
@Composable
private fun CollapseArrow(collapsed: Boolean, tone: Color, onToggle: () -> Unit) {
    IconButton(onClick = onToggle, modifier = Modifier.requiredSize(Control.TouchTarget)) {
        Icon(
            Icons.Default.ExpandMore,
            contentDescription = if (collapsed) "Expand" else "Collapse",
            tint = toneOnSurface(tone, SealbookTheme.colors.isDark),
            modifier = Modifier.size(IconSize.Md).rotate(if (collapsed) -90f else 0f),
        )
    }
}

@Composable
private fun NoteCard(note: Note, date: String?, onOpen: () -> Unit, actions: NoteActions) {
    var showActions by remember { mutableStateOf(false) }
    val preview = remember(note.body) { NoteSerialization.notePreview(note.body, CARD_PREVIEW) }
    Box(modifier = Modifier.padding(bottom = Space.Sm)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(Radius.Md)
                .background(SealbookTheme.colors.panelTint)
                .border(1.dp, SealbookTheme.colors.divider, Radius.Md)
                .combinedClickable(
                    onClick = onOpen,
                    onLongClick = { showActions = true },
                    onLongClickLabel = "Note actions",
                )
                .padding(Space.Md),
        ) {
            Text(
                text = note.title,
                color = TextPrimary,
                fontSize = FontSize.Small,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = preview.ifEmpty { EMPTY_NOTE },
                color = TextMuted,
                fontSize = FontSize.Caption,
                // Always as tall, so that cards beside each other line up.
                minLines = 4,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(date.orEmpty(), color = TextMuted, fontSize = FontSize.Label, maxLines = 1)
                Text(
                    text = tagLine(note.tags),
                    color = TextMuted,
                    fontSize = FontSize.Label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = Space.Sm).weight(1f, fill = false),
                )
            }
        }
        NoteActionsMenu(note, actions, expanded = showActions, onDismiss = { showActions = false })
    }
}

private const val EMPTY_NOTE = "Empty note"

/** A row's second line. [notebook] is null in a list that already says which one it is. */
internal fun noteDetails(note: Note, notebook: String?): String =
    listOf(notebook.orEmpty(), tagLine(note.tags), NoteSerialization.notePreview(note.body).ifEmpty { EMPTY_NOTE })
        .filter { it.isNotEmpty() }
        .joinToString(" · ")

/** The date [sort] goes by, or the last edit, as the editor's header puts it. */
private fun noteDate(note: Note, sort: NoteSort): String? {
    val created = sort == NoteSort.CREATED_NEWEST || sort == NoteSort.CREATED_OLDEST
    return editedLabel(if (created) note.createdAt else note.updatedAt ?: note.createdAt)?.removePrefix("Edited ")
}
