package com.sealbook.app.ui.trash

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.TrashEntry
import com.sealbook.app.data.TrashRules
import com.sealbook.app.data.TrashTab
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.purge
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.data.restore
import com.sealbook.app.ui.contacts.ConfirmDialog
import com.sealbook.app.ui.theme.Background
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.Line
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

private sealed interface Pending {
    data class One(val entry: TrashEntry) : Pending
    data object All : Pending
}

/** One tab's trash: what was deleted from it, with restore and delete forever. */
@Composable
fun TrashScreen(session: Session, tab: TrashTab, onBack: () -> Unit) {
    val repository = remember(session) { VaultStore.of(session) }
    val state by repository.state.collectAsState()
    val entries = remember(state.trash, tab) { TrashRules.entries(state.trash, tab) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Pending?>(null) }

    fun run(action: suspend () -> Unit) {
        busy = true
        error = null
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .background(Background)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                }
                Text(
                    "Trash",
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { pending = Pending.All }, enabled = !busy && entries.isNotEmpty()) {
                    Text("Empty trash", color = if (entries.isEmpty()) TextMuted else Danger)
                }
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).navigationBarsPadding()) {
            error?.let { Text(it, color = Danger, fontSize = 12.sp, modifier = Modifier.padding(16.dp)) }
            if (entries.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("The trash is empty", color = TextPrimary, fontSize = 15.sp)
                    Text(
                        "Deleted items wait here for 30 days, then are deleted for good.",
                        color = TextMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            } else {
                LazyColumn {
                    items(entries, key = { it.root.id }) { entry ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.title, color = TextPrimary, fontSize = 14.sp, maxLines = 1)
                                Text(trashCaption(entry), color = TextMuted, fontSize = 12.sp)
                            }
                            TextButton(onClick = { run { repository.restore(entry.root.id) } }, enabled = !busy) {
                                Text("Restore", color = TextPrimary)
                            }
                            TextButton(onClick = { pending = Pending.One(entry) }, enabled = !busy) {
                                Text("Delete", color = Danger)
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = Line)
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
            onConfirm = {
                pending = null
                run { repository.purge(listOf(asked.entry.root.id)) }
            },
            onDismiss = { pending = null },
        )
        Pending.All -> ConfirmDialog(
            heading = "Empty the trash?",
            body = "${entries.size} item${if (entries.size == 1) "" else "s"}, and everything inside them, " +
                "will be deleted from every device. This cannot be undone.",
            confirmLabel = "Empty trash",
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
