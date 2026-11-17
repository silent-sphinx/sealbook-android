package com.sealbook.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.bookmark.BookmarkExport
import com.sealbook.app.data.model.BookmarkCollection
import com.sealbook.app.ui.contacts.formTextFieldColors
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.PendingBookmarkImport
import uniffi.sealbook_core.CoreBookmarkImportOptions
import uniffi.sealbook_core.CoreFolderAction
import uniffi.sealbook_core.CoreImportFolder
import uniffi.sealbook_core.bookmarkImportWithFolder

private val PRESETS = listOf(
    "One collection" to 0u,
    "Top-level folders" to 1u,
    "All folders" to UInt.MAX_VALUE,
)

private enum class ActionKind(val label: String) {
    Collection("Own collection"),
    Merge("Merge into parent"),
    Skip("Skip"),
    Existing("Existing collection"),
}

private fun CoreFolderAction.kind(): ActionKind = when (this) {
    is CoreFolderAction.Collection -> ActionKind.Collection
    is CoreFolderAction.Merge -> ActionKind.Merge
    is CoreFolderAction.Skip -> ActionKind.Skip
    is CoreFolderAction.Existing -> ActionKind.Existing
}

/**
 * Chooses what an import does with each folder of a browser's bookmarks file: a preset for how
 * deep folders become collections, then a choice per folder to rename it, merge it into the folder
 * above, skip it, or file it in a collection that already exists. What the choices come to is
 * core's: this only shows it and passes the choices back.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BookmarkImportReview(
    pending: PendingBookmarkImport,
    collections: List<BookmarkCollection>,
    onOptions: (CoreBookmarkImportOptions) -> Unit,
    onCancel: () -> Unit,
    onImport: () -> Unit,
) {
    val options = pending.options
    val folders = remember(pending.read, options) { BookmarkExport.folders(pending.read, options) }
    val plan = remember(pending.read, options, collections) {
        BookmarkExport.plan(pending.read, collections, pending.collectionId, options)
    }
    val preset = if (options.rules.isEmpty()) PRESETS.firstOrNull { it.second == options.depth } else null

    VaultSettingsCard(
        title = "Review import",
        subtitle = "Choose what becomes of each folder in the file.",
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PRESETS.forEach { (label, depth) ->
                FilterChip(
                    selected = preset?.second == depth,
                    onClick = { onOptions(CoreBookmarkImportOptions(depth = depth, rules = emptyList())) },
                    label = { Text(label, fontSize = 12.sp) },
                )
            }
            if (preset == null) {
                TextButton(onClick = { onOptions(options.copy(rules = emptyList())) }) {
                    Text("Custom · Reset", fontSize = 12.sp, color = Accent)
                }
            }
        }

        folders.forEach { folder ->
            FolderRow(
                folder = folder,
                collections = collections,
                onAction = { onOptions(bookmarkImportWithFolder(options, folder.path, it)) },
            )
        }

        val made = plan.collections.size
        Text(
            "${plan.bookmarks.size} bookmark${if (plan.bookmarks.size == 1) "" else "s"} will be imported" +
                (if (made > 0) ", with $made new collection${if (made == 1) "" else "s"} made" else "") +
                (if (plan.excluded > 0) ". ${plan.excluded} in skipped folders will be left out" else "") + ".",
            color = TextMuted,
            fontSize = 12.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                Text("Cancel", color = TextPrimary, fontSize = 13.sp)
            }
            Button(
                onClick = onImport,
                enabled = plan.bookmarks.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text("Import ${plan.bookmarks.size}", fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun FolderRow(
    folder: CoreImportFolder,
    collections: List<BookmarkCollection>,
    onAction: (CoreFolderAction) -> Unit,
) {
    val name = folder.path.last()
    val action = folder.action
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = (12 * (folder.path.size - 1)).dp)
            .alpha(if (folder.excluded) 0.5f else 1f),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text(name, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${folder.total} bookmark${if (folder.total == 1u) "" else "s"}", color = TextMuted, fontSize = 11.sp)
            }
            ChoiceMenu(
                current = action.kind().label,
                enabled = !folder.excluded || action is CoreFolderAction.Skip,
                choices = ActionKind.entries.filter { it != ActionKind.Existing || collections.isNotEmpty() }.map { kind ->
                    kind.label to {
                        onAction(
                            when (kind) {
                                ActionKind.Collection -> CoreFolderAction.Collection(name = null)
                                ActionKind.Merge -> CoreFolderAction.Merge
                                ActionKind.Skip -> CoreFolderAction.Skip
                                ActionKind.Existing -> CoreFolderAction.Existing(collections.first().id)
                            },
                        )
                    }
                },
            )
        }
        if (!folder.excluded) {
            when (action) {
                is CoreFolderAction.Collection -> OutlinedTextField(
                    value = action.name.orEmpty(),
                    onValueChange = { onAction(CoreFolderAction.Collection(name = it)) },
                    placeholder = { Text(name, fontSize = 12.sp) },
                    label = { Text("Collection name", fontSize = 10.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = formTextFieldColors(),
                    textStyle = LocalTextStyle.current.copy(fontSize = 12.sp),
                    modifier = Modifier.fillMaxWidth(),
                )
                is CoreFolderAction.Existing -> ChoiceMenu(
                    current = collections.firstOrNull { it.id == action.collectionId }?.name ?: "Select a collection",
                    enabled = true,
                    choices = collections.map { collection ->
                        collection.name to { onAction(CoreFolderAction.Existing(collection.id)) }
                    },
                )
                else -> Unit
            }
        }
    }
}

@Composable
private fun ChoiceMenu(current: String, enabled: Boolean, choices: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { open = true },
            enabled = enabled,
            shape = RoundedCornerShape(8.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            modifier = Modifier.height(36.dp),
        ) {
            Text(current, color = TextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { (label, pick) ->
                DropdownMenuItem(
                    text = { Text(label, color = TextPrimary) },
                    onClick = {
                        open = false
                        pick()
                    },
                )
            }
        }
    }
}
