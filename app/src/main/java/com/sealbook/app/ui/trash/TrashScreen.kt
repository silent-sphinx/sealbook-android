package com.sealbook.app.ui.trash

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.sealbook.app.ui.components.ButtonTone
import com.sealbook.app.ui.components.ConfirmDialog
import com.sealbook.app.ui.components.EmptyState
import com.sealbook.app.ui.components.MessageBanners
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.ui.components.SegmentedControl
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.sealbook.app.ui.theme.FontSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.TrashEntry
import com.sealbook.app.data.TrashRules
import com.sealbook.app.data.TrashTab
import com.sealbook.app.data.drive.DriveNames
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.purge
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.data.restore
import com.sealbook.app.ui.theme.Background
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.Faint
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.ui.theme.Space
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.sealbook_core.CorePayloadKind

private val KIND_LABEL = mapOf(
    CorePayloadKind.CONTACT to "Contact",
    CorePayloadKind.ADDRESS_BOOK to "Address book",
    CorePayloadKind.CALENDAR_EVENT to "Event",
    CorePayloadKind.CALENDAR to "Calendar",
    CorePayloadKind.NOTE to "Note",
    CorePayloadKind.NOTEBOOK to "Notebook",
    CorePayloadKind.BOOKMARK to "Bookmark",
    CorePayloadKind.BOOKMARK_COLLECTION to "Collection",
    CorePayloadKind.TASK to "Task",
    CorePayloadKind.TASK_LIST to "List",
    CorePayloadKind.DRIVE_FILE to "File",
    CorePayloadKind.DRIVE_FOLDER to "Folder",
)

/** The second line under an item: what it is, what it took, and when it goes for good. */
internal fun trashCaption(entry: TrashEntry): String {
    val root = entry.root
    val kind = KIND_LABEL[root.kind] ?: "Item"
    val inside = root.contained.toInt().let { if (it > 0) " with $it item${if (it == 1) "" else "s"}" else "" }
    val left = when (val days = root.daysLeft) {
        null -> "kept until you empty the trash"
        0L -> "deletes today"
        else -> "deletes in $days day${if (days == 1L) "" else "s"}"
    }
    return "$kind$inside · $left"
}

private val TAB_LABEL = mapOf(
    TrashTab.CONTACTS to "Contacts",
    TrashTab.CALENDAR to "Calendar",
    TrashTab.NOTES to "Notes",
    TrashTab.BOOKMARKS to "Bookmarks",
    TrashTab.TASKS to "Tasks",
    TrashTab.DRIVE to "Drive",
)

private sealed interface Pending {
    data class One(val entry: TrashEntry) : Pending
    data object All : Pending
}

/**
 * The trash, one section at a time: what was deleted from it, with restore and
 * delete forever. Opens on [initial]; [tabs] are the sections that can be switched to.
 */
@Composable
fun TrashScreen(session: Session, initial: TrashTab, tabs: List<TrashTab>, onBack: () -> Unit) {
    val repository = remember(session) { VaultStore.of(session) }
    val state by repository.state.collectAsState()
    var tab by rememberSaveable { mutableStateOf(initial) }
    val entries = remember(state.trash, tab) { TrashRules.entries(state.trash, tab) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Pending?>(null) }

    fun run(action: suspend () -> Unit) {
        busy = true
        error = null
        notice = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
            } catch (t: Throwable) {
                error = t.message ?: "Something went wrong. Try again."
            } finally {
                busy = false
            }
        }
    }

    Scaffold(
        containerColor = Background,
        topBar = {
            SealbookTopBar(
                title = "Trash",
                busy = busy,
                onBack = onBack,
                actions = {
                    TextButton(onClick = { pending = Pending.All }, enabled = !busy && entries.isNotEmpty()) {
                        Text("Empty", color = if (entries.isEmpty()) Faint else Danger, fontSize = FontSize.Small)
                    }
                },
            ) {
                if (tabs.size > 1) {
                    SegmentedControl(
                        options = tabs,
                        selected = tab,
                        label = { TAB_LABEL.getValue(it) },
                        onSelect = { tab = it },
                        modifier = Modifier.padding(start = Space.Lg, end = Space.Lg, top = Space.Xs, bottom = 10.dp),
                    )
                }
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).navigationBarsPadding()) {
            MessageBanners(errorMessage = error, successMessage = notice, onDismiss = { error = null; notice = null })
            if (entries.isEmpty()) {
                EmptyState(
                    icon = Icons.Default.Delete,
                    title = "Nothing from ${TAB_LABEL.getValue(tab)} in the trash",
                    body = "Deleted items wait here for 30 days, then are deleted for good.",
                )
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(entries, key = { it.root.id }) { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 60.dp)
                                .padding(start = Space.Lg + 4.dp, end = Space.Sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
                                Text(
                                    entry.title,
                                    color = TextPrimary,
                                    fontSize = FontSize.Body,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    trashCaption(entry),
                                    color = TextMuted,
                                    fontSize = FontSize.Caption,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            TextButton(
                                onClick = {
                                    run {
                                        val renames = repository.restore(entry.root.id)
                                        if (renames.isNotEmpty()) notice = "Restored." + DriveNames.renamedText(renames)
                                    }
                                },
                                enabled = !busy,
                            ) {
                                Text("Restore", color = Accent, fontSize = FontSize.Small, fontWeight = FontWeight.Medium)
                            }
                            TextButton(onClick = { pending = Pending.One(entry) }, enabled = !busy) {
                                Text("Delete", color = Danger, fontSize = FontSize.Small)
                            }
                        }
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = SealbookTheme.colors.dividerSoft,
                            modifier = Modifier.padding(horizontal = Space.Lg),
                        )
                    }
                }
            }
        }
    }

    when (val asked = pending) {
        is Pending.One -> ConfirmDialog(
            heading = "Delete “${asked.entry.title}” forever?",
            body = if (asked.entry.root.contained > 0u) {
                "It and the ${asked.entry.root.contained} item${if (asked.entry.root.contained == 1u) "" else "s"} " +
                    "inside it will be deleted from every device. This cannot be undone."
            } else {
                "It will be deleted from every device. This cannot be undone."
            },
            confirmLabel = "Delete forever",
            tone = ButtonTone.Danger,
            onConfirm = {
                pending = null
                run { repository.purge(listOf(asked.entry.root.id)) }
            },
            onDismiss = { pending = null },
        )
        Pending.All -> ConfirmDialog(
            heading = "Empty the ${TAB_LABEL.getValue(tab)} trash?",
            body = "${entries.size} item${if (entries.size == 1) "" else "s"}, and everything inside them, " +
                "will be deleted from every device. This cannot be undone.",
            confirmLabel = "Empty trash",
            tone = ButtonTone.Danger,
            onConfirm = {
                pending = null
                val ids = entries.map { it.root.id }
                run { repository.purge(ids) }
            },
            onDismiss = { pending = null },
        )
        null -> Unit
    }
}
