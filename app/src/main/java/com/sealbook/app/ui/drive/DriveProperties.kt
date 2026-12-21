package com.sealbook.app.ui.drive

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.drive.DriveFileNames
import com.sealbook.app.data.drive.DriveTree
import com.sealbook.app.data.drive.counted
import com.sealbook.app.data.model.DRIVE_FOLDER_KIND
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.offline.HeldFiles
import com.sealbook.app.data.model.DriveFolder
import com.sealbook.app.data.model.momentOf
import com.sealbook.app.ui.components.COLLECTION_PALETTE
import com.sealbook.app.ui.theme.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Sizes in units of 1000, as the desktop app and the server's limits have them. */
internal fun formatSize(bytes: Long): String {
    if (bytes < 1000) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes / 1000.0
    var unit = 0
    while (value >= 1000 && unit < units.lastIndex) {
        value /= 1000
        unit++
    }
    return (if (value >= 100) "%.0f %s" else "%.1f %s").format(value, units[unit])
}

private fun exactSize(bytes: Long): String =
    if (bytes < 1000) formatSize(bytes) else "${formatSize(bytes)} (${"%,d".format(bytes)} bytes)"

internal fun itemCount(count: Int): String = when (count) {
    0 -> "Empty"
    1 -> "1 item"
    else -> "$count items"
}

/** An item's own name, or how many there are. */
internal fun nameOf(tree: DriveTree, ids: Set<String>): String =
    ids.singleOrNull()?.let { id -> tree.file(id)?.name ?: tree.folder(id)?.name }?.let(DriveFileNames::forDisplay)
        ?: counted(ids.size, "item")

private val MOMENT = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

/** What Properties says about an item: each fact's name and value. */
internal object DriveFacts {

    fun of(tree: DriveTree, file: DriveFile, zone: ZoneId = ZoneId.systemDefault(), held: HeldFiles = HeldFiles()): List<Pair<String, String>> = buildList {
        add("Kind" to file.kind)
        file.file?.let { stored ->
            add("Size" to exactSize(file.size))
            val width = stored.width
            val height = stored.height
            if (width != null && height != null) add("Dimensions" to "$width × $height")
        }
        add("Where" to tree.placeText(tree.folderOf(file)))
        dated("Added", momentOf(file.createdAt), zone)
        dated("Modified", file.changedAt, zone)
        if (held.whole(file.file)) add("Offline" to "Available")
    }

    fun of(tree: DriveTree, folder: DriveFolder, zone: ZoneId = ZoneId.systemDefault()): List<Pair<String, String>> = buildList {
        val held = tree.subtree(folder.id).flatMap(tree::filesIn)
        add("Kind" to DRIVE_FOLDER_KIND)
        add("Contains" to itemCount(tree.countIn(folder.id)))
        add("Total" to totalOf(held))
        add("Where" to tree.placeText(tree.parentOf(folder.id)))
        add("Colour" to colourOf(tree, folder))
        dated("Created", momentOf(folder.createdAt), zone)
        dated("Modified", folder.changedAt, zone)
    }

    /** One item's facts, or the totals of several. */
    fun of(tree: DriveTree, ids: Set<String>, zone: ZoneId = ZoneId.systemDefault(), held: HeldFiles = HeldFiles()): List<Pair<String, String>> {
        ids.singleOrNull()?.let { id ->
            return tree.file(id)?.let { of(tree, it, zone, held) } ?: tree.folder(id)?.let { of(tree, it, zone) }.orEmpty()
        }
        val folders = ids.count { tree.folder(it) != null }
        val files = ids.count { tree.file(it) != null }
        // A ticked file inside a ticked folder is counted once.
        val inside = tree.outermost(ids).flatMap { id -> tree.file(id)?.let(::listOf) ?: tree.subtree(id).flatMap(tree::filesIn) }
        return listOf("Selected" to "${counted(folders, "folder")}, ${counted(files, "file")}", "Total" to totalOf(inside))
    }

    private fun totalOf(files: List<DriveFile>) = "${counted(files.size, "file")}, ${formatSize(files.sumOf { it.size })}"

    private fun colourOf(tree: DriveTree, folder: DriveFolder): String {
        val tone = tree.toneOf(folder.id) ?: return "None"
        if (tree.parentOf(folder.id) != null) return "From ${DriveFileNames.forDisplay(tree.path(folder.id).first().name)}"
        return COLLECTION_PALETTE.flatten().firstOrNull { it.hex.equals(tone, ignoreCase = true) }?.name ?: tone
    }

    private fun MutableList<Pair<String, String>>.dated(label: String, at: Instant?, zone: ZoneId) {
        if (at != null) add(label to MOMENT.format(at.atZone(zone)))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DrivePropertiesSheet(tree: DriveTree, ids: Set<String>, held: HeldFiles, onDismiss: () -> Unit) {
    val facts = remember(tree, ids, held) { DriveFacts.of(tree, ids, held = held) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Panel,
        dragHandle = { BottomSheetDefaults.DragHandle(color = Faint) },
    ) {
        SelectionContainer {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                    .padding(start = Space.Gutter, end = Space.Gutter, bottom = Space.Lg),
            ) {
                Text(
                    nameOf(tree, ids), color = TextPrimary, fontSize = FontSize.Title,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = Space.Sm),
                )
                facts.forEach { (label, value) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text(label, color = TextMuted, fontSize = FontSize.Small, modifier = Modifier.width(104.dp))
                        Text(value, color = TextPrimary, fontSize = FontSize.Small, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
