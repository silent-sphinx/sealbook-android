package com.sealbook.app.ui.bookmarks

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.sealbook.app.ui.components.sealbookFieldColors
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.ArchiveRules
import com.sealbook.app.data.ArchiveState
import com.sealbook.app.data.bookmark.BookmarkSerialization
import com.sealbook.app.data.bookmark.CollectionTree
import com.sealbook.app.data.model.*
import com.sealbook.app.ui.components.CollectionRow
import com.sealbook.app.ui.components.CollectionSheet
import com.sealbook.app.ui.components.CollectionView
import com.sealbook.app.ui.components.FormSheet
import com.sealbook.app.ui.theme.*

/**
 * The form a bookmark is written in.
 *
 * A sheet rather than a screen: the whole record is five short fields, and the
 * list it was opened from is the context for them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarkFormSheet(
    draft: BookmarkDraft,
    collections: List<BookmarkCollection>,
    saving: Boolean,
    onEdit: ((BookmarkDraft) -> BookmarkDraft) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    // The comma separated text is the field's own state: round-tripping it
    // through the normalised list on every keystroke would eat the comma the
    // user has just typed before the next tag.
    var tagText by remember { mutableStateOf(BookmarkSerialization.formatTagInput(draft.tags)) }
    var showCollections by remember { mutableStateOf(false) }

    val urlValid = draft.url.isBlank() || BookmarkSerialization.isValidUrl(draft.url)

    FormSheet(
        title = if (draft.raw == null) "New bookmark" else "Edit bookmark",
        confirmLabel = "Save",
        onConfirm = onSave,
        onDismiss = onDismiss,
        confirmEnabled = BookmarkSerialization.isValidUrl(draft.url),
        busy = saving,
    ) {
        OutlinedTextField(
            value = draft.url,
            onValueChange = { value -> onEdit { it.copy(url = value) } },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Address", color = TextMuted, fontSize = FontSize.Caption) },
            placeholder = { Text("example.com/page", color = TextMuted, fontSize = FontSize.Body) },
            singleLine = true,
            isError = !urlValid,
            supportingText = if (!urlValid) {
                { Text("That does not look like a web address.", color = Danger, fontSize = FontSize.Caption) }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Next,
            ),
            colors = sealbookFieldColors(),
            shape = Radius.Md,
        )

        OutlinedTextField(
            value = draft.title,
            onValueChange = { value -> onEdit { it.copy(title = value) } },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Title", color = TextMuted, fontSize = FontSize.Caption) },
            placeholder = {
                Text("Optional, defaults to the address", color = TextMuted, fontSize = FontSize.Body)
            },
            singleLine = true,
            colors = sealbookFieldColors(),
            shape = Radius.Md,
        )

        Text("Collection", color = TextMuted, fontSize = FontSize.Caption)
        Spacer(modifier = Modifier.height(4.dp))
        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(Radius.Md)
                    .background(Background)
                    .border(1.dp, Line, Radius.Md)
                    .clickable { showCollections = true }
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val id = BookmarkSerialization.resolveCollectionId(draft.collectionId)
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(Color(BookmarkSerialization.collectionTone(collections, id))),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = BookmarkSerialization.collectionNameById(collections, id),
                    color = TextPrimary,
                    fontSize = FontSize.Body,
                )
            }
            DropdownMenu(
                expanded = showCollections,
                onDismissRequest = { showCollections = false },
                containerColor = Elevated,
            ) {
                CollectionTree.flatten(CollectionTree.build(collections)).forEach { node ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "${"  ".repeat(node.depth)}${node.collection.name}",
                                color = TextPrimary,
                                fontSize = FontSize.Body,
                            )
                        },
                        onClick = {
                            showCollections = false
                            onEdit { it.copy(collectionId = node.collection.id) }
                        },
                    )
                }
            }
        }

        OutlinedTextField(
            value = tagText,
            onValueChange = { value ->
                tagText = value
                onEdit { it.copy(tags = BookmarkSerialization.parseTagInput(value)) }
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Tags", color = TextMuted, fontSize = FontSize.Caption) },
            placeholder = { Text("Comma separated", color = TextMuted, fontSize = FontSize.Body) },
            singleLine = true,
            colors = sealbookFieldColors(),
            shape = Radius.Md,
        )

        OutlinedTextField(
            value = draft.notes,
            onValueChange = { value -> onEdit { it.copy(notes = value) } },
            modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp),
            label = { Text("Notes", color = TextMuted, fontSize = FontSize.Caption) },
            placeholder = { Text("Why you saved it", color = TextMuted, fontSize = FontSize.Body) },
            colors = sealbookFieldColors(),
            shape = Radius.Md,
        )
    }
}

/** The collection tree, on the shared [CollectionSheet]. */
@Composable
fun BookmarkCollectionSheet(
    collections: List<BookmarkCollection>,
    bookmarks: List<Bookmark>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    onCreate: (String, String?) -> Unit,
    onRename: (String, String) -> Unit,
    onColor: (String, String?) -> Unit,
    onHideFromAll: (String, Boolean) -> Unit,
    onArchive: (String, Boolean) -> Unit,
    onMove: (String, String?) -> Unit,
    onDelete: (String) -> Unit,
) {
    val states = remember(collections) {
        ArchiveRules.states(collections, { it.id }, { it.parentId }, { it.archived })
    }
    val counts = remember(bookmarks) {
        bookmarks.groupingBy { BookmarkSerialization.resolveCollectionId(it.collectionId) }.eachCount()
    }
    val rows = remember(collections, counts) {
        CollectionTree.flatten(CollectionTree.build(collections)).map { node ->
            val collection = node.collection
            val count = counts[collection.id] ?: 0
            CollectionRow(
                id = collection.id,
                name = collection.name,
                tone = Color(BookmarkSerialization.collectionTone(collections, collection.id)),
                caption = "$count bookmark${if (count == 1) "" else "s"}",
                depth = node.depth,
                topLevel = collection.parentId == null,
                protected = collection.id == DEFAULT_BOOKMARK_COLLECTION_ID,
                hiddenFromAll = collection.hideFromAll,
                count = count,
                archive = states[collection.id] ?: ArchiveState.LIVE,
            )
        }
    }
    val byId = collections.associateBy { it.id }
    val away = remember(states) { states.filterValues { it != ArchiveState.LIVE }.keys }
    CollectionSheet(
        title = "Collections",
        kind = "collection",
        subKind = "collection",
        rows = rows,
        onDismiss = onDismiss,
        onCreate = onCreate,
        onRename = onRename,
        onColor = onColor,
        currentColor = { byId[it]?.color },
        onHideFromAll = onHideFromAll,
        onArchive = onArchive,
        hideFromAllLabel = "overview",
        selectedId = selectedId,
        onSelect = onSelect,
        views = listOf(
            CollectionView(
                ALL_COLLECTIONS,
                "All bookmarks",
                bookmarks.count { BookmarkSerialization.resolveCollectionId(it.collectionId) !in away },
            ),
        ),
        moveDialog = { id, close ->
            byId[id]?.let { collection ->
                MoveCollectionDialog(
                    collection = collection,
                    collections = collections,
                    onConfirm = { parentId ->
                        onMove(collection.id, parentId)
                        close()
                    },
                    onDismiss = close,
                )
            }
        },
        deleteDialog = { id, close ->
            byId[id]?.let { collection ->
                DeleteCollectionDialog(
                    collection = collection,
                    bookmarkCount = counts[collection.id] ?: 0,
                    childCount = collections.count { it.parentId == collection.id },
                    onConfirm = {
                        onDelete(collection.id)
                        close()
                    },
                    onDismiss = close,
                )
            }
        },
    )
}

@Composable
fun MoveBookmarkDialog(
    bookmark: Bookmark,
    collections: List<BookmarkCollection>,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val current = BookmarkSerialization.resolveCollectionId(bookmark.collectionId)
    var destination by remember(bookmark.id) { mutableStateOf(current) }
    val nodes = remember(collections) { CollectionTree.flatten(CollectionTree.build(collections)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        shape = Radius.Lg,
        title = { Text("Move bookmark", color = TextPrimary, fontSize = FontSize.Title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                nodes.forEach { node ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = destination == node.collection.id, role = Role.RadioButton) { destination = node.collection.id }
                            .padding(start = (node.depth * 14).dp)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = destination == node.collection.id,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(
                                selectedColor = Accent,
                                unselectedColor = TextMuted,
                            ),
                        )
                        Text(node.collection.name, color = TextPrimary, fontSize = FontSize.Body)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(destination) }, enabled = destination != current) {
                Text("Move", color = if (destination != current) Accent else TextMuted)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) } },
    )
}

@Composable
private fun MoveCollectionDialog(
    collection: BookmarkCollection,
    collections: List<BookmarkCollection>,
    onConfirm: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var destination by remember(collection.id) { mutableStateOf(collection.parentId) }
    // Only the collections it may legally sit under: the ones inside it would
    // take the tree with them.
    val options = remember(collections, collection.id) {
        CollectionTree.flatten(CollectionTree.build(collections))
            .filter { CollectionTree.canMove(collections, collection.id, it.collection.id) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        shape = Radius.Lg,
        title = { Text("Move collection", color = TextPrimary, fontSize = FontSize.Title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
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
                        colors = RadioButtonDefaults.colors(
                            selectedColor = Accent,
                            unselectedColor = TextMuted,
                        ),
                    )
                    Text("Top level", color = TextPrimary, fontSize = FontSize.Body)
                }
                options.forEach { node ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = destination == node.collection.id, role = Role.RadioButton) { destination = node.collection.id }
                            .padding(start = (node.depth * 14).dp)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = destination == node.collection.id,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(
                                selectedColor = Accent,
                                unselectedColor = TextMuted,
                            ),
                        )
                        Text(node.collection.name, color = TextPrimary, fontSize = FontSize.Body)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(destination) },
                enabled = destination != collection.parentId,
            ) {
                Text("Move", color = if (destination != collection.parentId) Accent else TextMuted)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) } },
    )
}

@Composable
private fun DeleteCollectionDialog(
    collection: BookmarkCollection,
    bookmarkCount: Int,
    childCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        shape = Radius.Lg,
        title = { Text("Delete collection", color = TextPrimary, fontSize = FontSize.Title) },
        text = {
            Text(
                text = if (bookmarkCount == 0 && childCount == 0) {
                    "\"${collection.name}\" moves to the trash, where it can be restored for 30 days."
                } else {
                    buildString {
                        append("\"${collection.name}\" and its ")
                        if (bookmarkCount > 0) {
                            append("$bookmarkCount bookmark${if (bookmarkCount == 1) "" else "s"}")
                        }
                        if (bookmarkCount > 0 && childCount > 0) append(" and ")
                        if (childCount > 0) {
                            append("$childCount collection${if (childCount == 1) "" else "s"}")
                        }
                        append(" move to the trash, where they can be restored for 30 days.")
                    }
                },
                color = TextMuted,
                fontSize = FontSize.Body,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Delete", color = Danger) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) } },
    )
}

@Composable
fun DeleteBookmarkDialog(
    bookmark: Bookmark,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        shape = Radius.Lg,
        title = { Text("Delete bookmark", color = TextPrimary, fontSize = FontSize.Title) },
        text = {
            Text(
                text = "\"${bookmark.title}\" will be removed from every device.",
                color = TextMuted,
                fontSize = FontSize.Body,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Delete", color = Danger) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) } },
    )
}
