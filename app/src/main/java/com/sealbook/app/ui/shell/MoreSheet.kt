package com.sealbook.app.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.data.settings.AccountSettingsStore
import com.sealbook.app.ui.components.SealbookTab
import com.sealbook.app.ui.components.SectionLabel
import com.sealbook.app.ui.contacts.ContactAvatar
import com.sealbook.app.data.storage.PinnedTabs
import com.sealbook.app.ui.theme.Accent
import com.sealbook.app.ui.theme.AccentLine
import com.sealbook.app.ui.theme.AccentSoft
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.Elevated
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.IconSize
import com.sealbook.app.ui.theme.Faint
import com.sealbook.app.ui.theme.Radius
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.ui.theme.Space
import com.sealbook.app.ui.theme.Success
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary
import com.sealbook.app.ui.theme.Warning
import kotlinx.coroutines.launch

/**
 * Everything the bottom bar has no room for: the account and its sync state, the
 * sections that are not pinned, and the app's own pages.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreSheet(
    session: Session,
    sections: List<SealbookTab>,
    pinned: List<SealbookTab>,
    onDismiss: () -> Unit,
    onSection: (SealbookTab) -> Unit,
    onSavePinned: (List<SealbookTab>) -> Unit,
    onSyncNow: () -> Unit,
    onLock: () -> Unit,
    onAddDevice: () -> Unit,
    onTrash: () -> Unit,
    onSettings: () -> Unit,
    onSignOut: () -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    var draft by remember(pinned) { mutableStateOf(pinned) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Elevated,
        dragHandle = { BottomSheetDefaults.DragHandle(color = Faint) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.Lg)
                .navigationBarsPadding()
                .padding(bottom = Space.Lg),
        ) {
            AccountHeader(session, onSyncNow = onSyncNow, onLock = onLock)
            HorizontalDivider(thickness = 1.dp, color = SealbookTheme.colors.divider)

            Row(
                modifier = Modifier.fillMaxWidth().padding(start = Space.Xs, top = Space.Sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionLabel("Apps", modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    if (editing) onSavePinned(draft) else draft = pinned
                    editing = !editing
                }) {
                    Text(if (editing) "Done" else "Edit tabs", color = Accent, fontSize = FontSize.Caption, fontWeight = FontWeight.Medium)
                }
            }
            if (editing) {
                Text(
                    "Pick up to ${PinnedTabs.MAX} for the bar.",
                    color = TextMuted,
                    fontSize = FontSize.Caption,
                    modifier = Modifier.padding(start = Space.Xs, bottom = Space.Sm),
                )
                SectionGrid(sections, selected = draft) { tab ->
                    draft = when {
                        tab in draft -> draft - tab
                        draft.size < PinnedTabs.MAX -> sections.filter { it in draft || it == tab }
                        else -> draft
                    }
                }
            } else {
                val unpinned = sections.filter { it !in pinned }
                if (unpinned.isEmpty()) {
                    Text(
                        "Every app is in the bar.",
                        color = TextMuted,
                        fontSize = FontSize.Caption,
                        modifier = Modifier.padding(start = Space.Xs, bottom = Space.Sm),
                    )
                } else {
                    SectionGrid(unpinned, selected = null, onClick = onSection)
                }
            }

            HorizontalDivider(
                thickness = 1.dp,
                color = SealbookTheme.colors.divider,
                modifier = Modifier.padding(top = Space.Md, bottom = Space.Xs),
            )
            SheetRow("Add device", Icons.Default.Devices, onAddDevice)
            SheetRow("Trash", Icons.Default.Delete, onTrash)
            SheetRow("Settings", Icons.Default.Settings, onSettings)
            SheetRow("Sign out...", Icons.AutoMirrored.Filled.Logout, onSignOut)
        }
    }
}

@Composable
private fun AccountHeader(session: Session, onSyncNow: () -> Unit, onLock: () -> Unit) {
    val repository = remember(session) { VaultStore.of(session) }
    val state by repository.state.collectAsState()
    val settings by AccountSettingsStore.settings.collectAsState()
    val summary = syncSummary(state)
    val scope = rememberCoroutineScope()
    var reviewing by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth().padding(start = Space.Xs, top = Space.Xs, bottom = Space.Md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.Md),
    ) {
        ContactAvatar(name = settings.displayName ?: session.state.username, avatar = null, size = 40.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                session.state.username,
                color = TextPrimary,
                fontSize = FontSize.Title,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val canReview = state.failed.isNotEmpty()
            Text(
                summary.label,
                color = when (summary.tone) {
                    SyncTone.Synced -> Success
                    SyncTone.Busy -> TextMuted
                    SyncTone.Waiting -> Warning
                    SyncTone.Problem -> Danger
                },
                fontSize = FontSize.Caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (canReview) Modifier.clickable(role = Role.Button) { reviewing = true } else Modifier,
            )
        }
        IconButton(onClick = onSyncNow, enabled = !state.isLoading) {
            Icon(Icons.Default.Sync, contentDescription = "Sync now", tint = TextMuted, modifier = Modifier.size(IconSize.Md))
        }
        IconButton(onClick = onLock) {
            Icon(Icons.Default.Lock, contentDescription = "Lock", tint = TextMuted, modifier = Modifier.size(IconSize.Md))
        }
    }

    if (reviewing && state.failed.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { reviewing = false },
            title = { Text("Changes that couldn't sync") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "The server refused these, so they are kept on this device only.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    state.failed.forEach { entry ->
                        Text(
                            "${if (entry.write.tombstone) "Delete" else "Edit"}: ${entry.reason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    reviewing = false
                    scope.launch { repository.retryFailed() }
                }) { Text("Try again") }
            },
            dismissButton = {
                TextButton(onClick = {
                    reviewing = false
                    scope.launch { repository.discardFailed(state.failed.map { it.write.id }) }
                }) { Text("Discard") }
            },
        )
    }
}

/** Four tiles a row. With [selected] the tiles toggle, for picking the pinned sections. */
@Composable
private fun SectionGrid(
    sections: List<SealbookTab>,
    selected: List<SealbookTab>?,
    onClick: (SealbookTab) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.Sm)) {
        sections.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Space.Sm)) {
                row.forEach { tab ->
                    SectionTile(tab, selected = selected?.contains(tab), modifier = Modifier.weight(1f)) { onClick(tab) }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun SectionTile(tab: SealbookTab, selected: Boolean?, modifier: Modifier, onClick: () -> Unit) {
    val colors = SealbookTheme.colors
    val on = selected == true
    val interaction = if (selected == null) {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier.toggleable(value = on, role = Role.Checkbox, onValueChange = { onClick() })
    }
    Column(
        modifier = modifier
            .clip(Radius.Md)
            .background(if (on) AccentSoft else colors.panelTint)
            .border(1.dp, if (on) AccentLine else colors.divider, Radius.Md)
            .then(interaction)
            .padding(top = Space.Md, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(tab.icon, contentDescription = null, tint = Accent, modifier = Modifier.size(22.dp))
        Text(tab.label, color = TextPrimary, fontSize = FontSize.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SheetRow(label: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(Radius.Md)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.Xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = TextMuted, modifier = Modifier.size(19.dp))
        Text(label, color = TextPrimary, fontSize = FontSize.Body)
    }
}
