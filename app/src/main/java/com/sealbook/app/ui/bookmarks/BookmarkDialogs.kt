package com.sealbook.app.ui.bookmarks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.bookmark.BookmarkSerialization
import com.sealbook.app.data.bookmark.CollectionTree
import com.sealbook.app.data.model.*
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

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Panel) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = if (draft.raw == null) "New bookmark" else "Edit bookmark",
                color = TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = draft.url,
                onValueChange = { value -> onEdit { it.copy(url = value) } },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Address", color = TextMuted, fontSize = 12.sp) },
                placeholder = { Text("example.com/page", color = TextMuted, fontSize = 13.sp) },
                singleLine = true,
                isError = !urlValid,
                supportingText = if (!urlValid) {
                    { Text("That does not look like a web address.", color = Danger, fontSize = 11.sp) }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                ),
                colors = bookmarkFieldColors(),
                shape = RoundedCornerShape(10.dp),
            )
            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = draft.title,
                onValueChange = { value -> onEdit { it.copy(title = value) } },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Title", color = TextMuted, fontSize = 12.sp) },
                placeholder = {
                    Text("Optional, defaults to the address", color = TextMuted, fontSize = 13.sp)
                },
                singleLine = true,
                colors = bookmarkFieldColors(),
                shape = RoundedCornerShape(10.dp),
            )
            Spacer(modifier = Modifier.height(10.dp))

            Text("Collection", color = TextMuted, fontSize = 12.sp)
            Spacer(modifier = Modifier.height(4.dp))
            Box {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Surface)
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
                        fontSize = 13.sp,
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
                                    fontSize = 13.sp,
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
            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = tagText,
                onValueChange = { value ->
                    tagText = value
                    onEdit { it.copy(tags = BookmarkSerialization.parseTagInput(value)) }
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Tags", color = TextMuted, fontSize = 12.sp) },
                placeholder = { Text("Comma separated", color = TextMuted, fontSize = 13.sp) },
                singleLine = true,
                colors = bookmarkFieldColors(),
                shape = RoundedCornerShape(10.dp),
            )
            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = draft.notes,
                onValueChange = { value -> onEdit { it.copy(notes = value) } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp),
                label = { Text("Notes", color = TextMuted, fontSize = 12.sp) },
                placeholder = { Text("Why you saved it", color = TextMuted, fontSize = 13.sp) },
                colors = bookmarkFieldColors(),
                shape = RoundedCornerShape(10.dp),
            )
            Spacer(modifier = Modifier.height(16.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text("Cancel", color = TextMuted)
                }
                Button(
                    onClick = onSave,
                    enabled = !saving && BookmarkSerialization.isValidUrl(draft.url),
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Accent,
                        contentColor = Background,
                        disabledContainerColor = Surface,
                        disabledContentColor = TextMuted,
                    ),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = Background,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text("Save", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/** The collection tree, with the controls that create, rename, move and delete one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionSheet(
    collections: List<BookmarkCollection>,
    bookmarks: List<Bookmark>,
    onDismiss: () -> Unit,
    onCreate: (String, String?) -> Unit,
    onRename: (String, String) -> Unit,
    onMove: (String, String?) -> Unit,
    onDelete: (String) -> Unit,
) {
    var creating by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var createUnder by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<BookmarkCollection?>(null) }
    var moving by remember { mutableStateOf<BookmarkCollection?>(null) }
    var deleting by remember { mutableStateOf<BookmarkCollection?>(null) }

    val nodes = remember(collections) { CollectionTree.flatten(CollectionTree.build(collections)) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Panel) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Collections",
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        createUnder = null
                        creating = true
                    },
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add collection", tint = Accent)
                }
            }
            Spacer(modifier = Modifier.height(4.dp))

            nodes.forEach { node ->
                val collection = node.collection
                val count = bookmarks.count {
                    BookmarkSerialization.resolveCollectionId(it.collectionId) == collection.id
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = (node.depth * 14).dp)
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(Color(BookmarkSerialization.collectionTone(collections, collection.id))),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = collection.name,
                            color = TextPrimary,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "$count bookmark${if (count == 1) "" else "s"}",
                            color = TextMuted,
                            fontSize = 11.sp,
                        )
                    }
                    IconButton(
                        onClick = {
                            createUnder = collection.id
                            creating = true
                        },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add collection inside", tint = TextMuted, modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = { renaming = collection }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = "Rename", tint = TextMuted, modifier = Modifier.size(16.dp))
                    }
                    // The default collection is the id every client falls back
                    // to, so it neither moves nor has a delete control.
                    if (collection.id != DEFAULT_BOOKMARK_COLLECTION_ID) {
                        IconButton(onClick = { moving = collection }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Default.DriveFileMove, contentDescription = "Move", tint = TextMuted, modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = { deleting = collection }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Danger, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = Line)
            }
        }
    }

    if (creating) {
        NameDialog(
            title = if (createUnder == null) {
                "New collection"
            } else {
                "New collection in ${BookmarkSerialization.collectionNameById(collections, createUnder)}"
            },
            value = newName,
            onValueChange = { newName = it },
            confirmLabel = "Create",
            onConfirm = {
                onCreate(newName, createUnder)
                newName = ""
                creating = false
            },
            onDismiss = {
                newName = ""
                creating = false
            },
        )
    }

    renaming?.let { collection ->
        var name by remember(collection.id) { mutableStateOf(collection.name) }
        NameDialog(
            title = "Rename collection",
            value = name,
            onValueChange = { name = it },
            confirmLabel = "Rename",
            onConfirm = {
                onRename(collection.id, name)
                renaming = null
            },
            onDismiss = { renaming = null },
        )
    }

    moving?.let { collection ->
        MoveCollectionDialog(
            collection = collection,
            collections = collections,
            onConfirm = { parentId ->
                onMove(collection.id, parentId)
                moving = null
            },
            onDismiss = { moving = null },
        )
    }

    deleting?.let { collection ->
        DeleteCollectionDialog(
            collection = collection,
            bookmarkCount = bookmarks.count {
                BookmarkSerialization.resolveCollectionId(it.collectionId) == collection.id
            },
            childCount = collections.count { it.parentId == collection.id },
            parentName = CollectionTree.parentOf(collections, collection.id)?.let {
                BookmarkSerialization.collectionNameById(collections, it)
            } ?: DEFAULT_BOOKMARK_COLLECTION_NAME,
            onConfirm = {
                onDelete(collection.id)
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun NameDialog(
    title: String,
    value: String,
    onValueChange: (String) -> Unit,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        shape = RoundedCornerShape(14.dp),
        title = { Text(title, color = TextPrimary, fontSize = 16.sp) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                placeholder = { Text("Name", color = TextMuted) },
                colors = bookmarkFieldColors(),
                shape = RoundedCornerShape(10.dp),
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = value.isNotBlank()) {
                Text(confirmLabel, color = if (value.isNotBlank()) Accent else TextMuted)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) } },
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
        shape = RoundedCornerShape(14.dp),
        title = { Text("Move bookmark", color = TextPrimary, fontSize = 16.sp) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                nodes.forEach { node ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { destination = node.collection.id }
                            .padding(start = (node.depth * 14).dp)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = destination == node.collection.id,
                            onClick = { destination = node.collection.id },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = Accent,
                                unselectedColor = TextMuted,
                            ),
                        )
                        Text(node.collection.name, color = TextPrimary, fontSize = 13.sp)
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
        shape = RoundedCornerShape(14.dp),
        title = { Text("Move collection", color = TextPrimary, fontSize = 16.sp) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { destination = null }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = destination == null,
                        onClick = { destination = null },
                        colors = RadioButtonDefaults.colors(
                            selectedColor = Accent,
                            unselectedColor = TextMuted,
                        ),
                    )
                    Text("Top level", color = TextPrimary, fontSize = 13.sp)
                }
                options.forEach { node ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { destination = node.collection.id }
                            .padding(start = (node.depth * 14).dp)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = destination == node.collection.id,
                            onClick = { destination = node.collection.id },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = Accent,
                                unselectedColor = TextMuted,
                            ),
                        )
                        Text(node.collection.name, color = TextPrimary, fontSize = 13.sp)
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
    parentName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        shape = RoundedCornerShape(14.dp),
        title = { Text("Delete collection", color = TextPrimary, fontSize = 16.sp) },
        text = {
            Text(
                text = if (bookmarkCount == 0 && childCount == 0) {
                    "\"${collection.name}\" is empty."
                } else {
                    // What it holds is kept rather than deleted with it, so the
                    // dialog says where it all goes.
                    buildString {
                        append("\"${collection.name}\" holds ")
                        if (bookmarkCount > 0) {
                            append("$bookmarkCount bookmark${if (bookmarkCount == 1) "" else "s"}")
                        }
                        if (bookmarkCount > 0 && childCount > 0) append(" and ")
                        if (childCount > 0) {
                            append("$childCount collection${if (childCount == 1) "" else "s"}")
                        }
                        append(". They move to $parentName.")
                    }
                },
                color = TextMuted,
                fontSize = 13.sp,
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
        shape = RoundedCornerShape(14.dp),
        title = { Text("Delete bookmark", color = TextPrimary, fontSize = 16.sp) },
        text = {
            Text(
                text = "\"${bookmark.title}\" will be removed from every device.",
                color = TextMuted,
                fontSize = 13.sp,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Delete", color = Danger) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) } },
    )
}
