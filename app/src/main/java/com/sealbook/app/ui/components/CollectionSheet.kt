package com.sealbook.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.ui.theme.*

/** One row of a [CollectionSheet]. */
data class CollectionRow(
    val id: String,
    val name: String,
    val tone: Color,
    val caption: String,
    val depth: Int = 0,
    val topLevel: Boolean = true,
    /** The default collection: every client falls back to it, so it neither moves nor goes. */
    val protected: Boolean = false,
    val hiddenFromAll: Boolean = false,
    val tag: String? = null,
    /** Shown at the row's end in place of [caption], as the web sidebar's count. */
    val count: Int? = null,
)

/** A scope above the collections, such as "All notes" or a task smart view. */
data class CollectionView(val id: String, val label: String, val count: Int, val tone: Color? = null)

/**
 * The shared collection manager for notebooks, address books, task lists and
 * bookmark collections, matching the web sidebar's context menu.
 *
 * [kind] names one collection ("notebook"); [subKind] turns on "Add ... inside".
 * Moving and deleting differ per feature, so those dialogs come in as slots,
 * each handed the row's id and a callback that closes it.
 *
 * With [onSelect] the sheet is also the scope picker: [views] and the rows are
 * tappable, [selectedId] is marked, and a pick closes the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionSheet(
    title: String,
    kind: String,
    rows: List<CollectionRow>,
    onDismiss: () -> Unit,
    onCreate: (name: String, parentId: String?) -> Unit,
    onRename: (id: String, name: String) -> Unit,
    deleteDialog: @Composable (id: String, close: () -> Unit) -> Unit,
    subKind: String? = null,
    onColor: ((id: String, color: String?) -> Unit)? = null,
    currentColor: (id: String) -> String? = { null },
    onHideFromAll: ((id: String, hide: Boolean) -> Unit)? = null,
    hideFromAllLabel: String = "All",
    moveDialog: (@Composable (id: String, close: () -> Unit) -> Unit)? = null,
    selectedId: String? = null,
    onSelect: ((String) -> Unit)? = null,
    views: List<CollectionView> = emptyList(),
) {
    var creatingUnder by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<CollectionRow?>(null) }
    var coloring by remember { mutableStateOf<CollectionRow?>(null) }
    var moving by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    val names = remember(rows) { rows.associate { it.id to it.name } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        dragHandle = { BottomSheetDefaults.DragHandle(color = Line) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = {
                    creatingUnder = null
                    creating = true
                }) {
                    Icon(Icons.Default.Add, contentDescription = "New $kind", tint = Accent)
                }
            }
            val pick = onSelect?.let { select -> { id: String -> select(id); onDismiss() } }
            views.forEach { view ->
                ViewRow(view, selected = view.id == selectedId) { pick?.invoke(view.id) }
            }
            if (views.isNotEmpty()) HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), thickness = 1.dp, color = Line)
            rows.forEach { row ->
                SheetRow(
                    row = row,
                    selected = row.id == selectedId,
                    onClick = pick?.let { { it(row.id) } },
                    kind = kind,
                    subKind = subKind,
                    canColor = onColor != null && row.topLevel,
                    canMove = moveDialog != null && !row.protected,
                    hideFromAllLabel = hideFromAllLabel.takeIf { onHideFromAll != null },
                    onAddInside = {
                        creatingUnder = row.id
                        creating = true
                    },
                    onRename = { renaming = row },
                    onColor = { coloring = row },
                    onMove = { moving = row.id },
                    onHideFromAll = { onHideFromAll?.invoke(row.id, !row.hiddenFromAll) },
                    onDelete = { deleting = row.id },
                )
                if (pick == null) HorizontalDivider(thickness = 1.dp, color = Line)
            }
        }
    }

    if (creating) {
        var name by remember { mutableStateOf("") }
        NameDialog(
            title = creatingUnder?.let { "New $subKind in ${names[it]}" } ?: "New $kind",
            value = name,
            onValueChange = { name = it },
            confirmLabel = "Create",
            onConfirm = {
                onCreate(name, creatingUnder)
                creating = false
            },
            onDismiss = { creating = false },
        )
    }

    renaming?.let { row ->
        var name by remember(row.id) { mutableStateOf(row.name) }
        NameDialog(
            title = "Rename $kind",
            value = name,
            onValueChange = { name = it },
            confirmLabel = "Rename",
            onConfirm = {
                onRename(row.id, name)
                renaming = null
            },
            onDismiss = { renaming = null },
        )
    }

    coloring?.let { row ->
        val stored = currentColor(row.id)
        ColourPaletteDialog(
            title = "Colour for ${row.name}",
            current = stored ?: "#%06x".format(row.tone.toArgb() and 0xFFFFFF),
            onPick = {
                onColor?.invoke(row.id, it)
                coloring = null
            },
            onDismiss = { coloring = null },
            onReset = stored?.let {
                {
                    onColor?.invoke(row.id, null)
                    coloring = null
                }
            },
        )
    }

    moving?.let { id -> moveDialog?.invoke(id) { moving = null } }
    deleting?.let { id -> deleteDialog(id) { deleting = null } }
}

@Composable
private fun ViewRow(view: CollectionView, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) AccentGlow else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(view.tone ?: TextMuted))
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = view.label,
            color = if (selected) TextPrimary else TextMuted,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
        Text("${view.count}", color = TextMuted, fontSize = 11.sp, modifier = Modifier.padding(end = 8.dp))
    }
}

@Composable
private fun SheetRow(
    row: CollectionRow,
    selected: Boolean,
    onClick: (() -> Unit)?,
    kind: String,
    subKind: String?,
    canColor: Boolean,
    canMove: Boolean,
    hideFromAllLabel: String?,
    onAddInside: () -> Unit,
    onRename: () -> Unit,
    onColor: () -> Unit,
    onMove: () -> Unit,
    onHideFromAll: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = (row.depth * 14).dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) AccentGlow else Color.Transparent)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = if (onClick != null) 6.dp else 0.dp)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(row.tone))
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = row.name,
                    color = if (onClick == null || selected) TextPrimary else TextMuted,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                row.tag?.let {
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(color = Surface, shape = RoundedCornerShape(4.dp)) {
                        Text(it, color = TextMuted, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
                    }
                }
            }
            val caption = when {
                row.count == null && row.hiddenFromAll -> "${row.caption} · hidden from $hideFromAllLabel"
                row.count == null -> row.caption
                row.hiddenFromAll -> "Hidden from $hideFromAllLabel"
                else -> null
            }
            caption?.let { Text(text = it, color = TextMuted, fontSize = 11.sp) }
        }
        row.count?.let { Text("$it", color = TextMuted, fontSize = 11.sp) }
        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Default.MoreVert, contentDescription = "Actions for ${row.name}", tint = TextMuted, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                containerColor = Panel,
            ) {
                val close = { menuOpen = false }
                if (subKind != null) MenuItem("Add $subKind") { close(); onAddInside() }
                MenuItem("Rename $kind") { close(); onRename() }
                if (canColor) MenuItem("Change colour") { close(); onColor() }
                if (canMove) MenuItem("Move $kind") { close(); onMove() }
                if (hideFromAllLabel != null) {
                    val label = if (row.hiddenFromAll) "Show in $hideFromAllLabel" else "Hide from $hideFromAllLabel"
                    MenuItem(label) { close(); onHideFromAll() }
                }
                if (!row.protected) MenuItem("Delete $kind", Danger) { close(); onDelete() }
            }
        }
    }
}

@Composable
private fun MenuItem(label: String, color: Color = TextPrimary, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(label, color = color, fontSize = 14.sp) }, onClick = onClick)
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
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedBorderColor = Accent,
                    unfocusedBorderColor = Line,
                    cursorColor = Accent,
                ),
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
