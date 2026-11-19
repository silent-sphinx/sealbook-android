package com.sealbook.app.ui.settings

import android.Manifest
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PhonelinkSetup
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SyncDisabled
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.model.Session
import com.sealbook.app.sync.ContactSyncField
import com.sealbook.app.sync.ContactSyncPhase
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.BookSyncRow
import com.sealbook.app.viewmodel.ContactSyncUiState
import com.sealbook.app.viewmodel.ContactSyncViewModel
import com.sealbook.app.viewmodel.ContactSyncViewModelFactory
import com.sealbook.app.viewmodel.ContactsViewModel
import com.sealbook.app.viewmodel.ContactsViewModelFactory
import kotlinx.coroutines.delay

/**
 * Status and controls for exposing address books in the phone's Contacts app:
 * an overall status card, one row per address book with its own progress, and
 * the switches that decide which books the phone carries.
 */
@Composable
fun ContactSyncScreen(
    session: Session,
    onBack: () -> Unit,
    contactsViewModel: ContactsViewModel = viewModel(factory = ContactsViewModelFactory(session)),
) {
    val context = LocalContext.current
    val syncViewModel: ContactSyncViewModel = viewModel(
        factory = ContactSyncViewModelFactory(context.applicationContext as Application, session)
    )
    val contacts by contactsViewModel.uiState.collectAsState()
    val state by syncViewModel.uiState.collectAsState()

    LaunchedEffect(contacts.addressBooks, contacts.contacts) {
        syncViewModel.setVault(contacts.addressBooks, contacts.contacts, contacts.addressBooks.isNotEmpty())
    }

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions[Manifest.permission.WRITE_CONTACTS] == true) {
            syncViewModel.enable()
        } else {
            syncViewModel.permissionDenied()
        }
    }
    val requestPermissionThenEnable = {
        if (state.hasPermission) {
            syncViewModel.enable()
        } else {
            permissionLauncher.launch(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS))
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
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                }
                Text("Phone Contacts sync", color = TextPrimary, style = MaterialTheme.typography.titleLarge)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StatusCard(
                state = state,
                now = now,
                onEnable = requestPermissionThenEnable,
                onSyncNow = { syncViewModel.syncNow() },
                onCancel = { syncViewModel.cancel() },
            )

            if (state.enabled && !state.hasPermission) {
                NoticeCard(
                    icon = Icons.Default.ErrorOutline,
                    tint = Danger,
                    title = "Contacts permission was removed",
                    body = "Android won't let Sealbook update your phone's Contacts until it's granted again.",
                    action = "Open app settings",
                    onAction = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        )
                    }
                )
            }
            if (state.enabled && !state.autoSyncOn) {
                NoticeCard(
                    icon = Icons.Default.CloudOff,
                    tint = TextMuted,
                    title = "Auto-sync is off on this phone",
                    body = "Sealbook only updates your phone's Contacts when you tap Sync now. Turn on auto-sync in Android settings to keep them current.",
                    action = "Open sync settings",
                    onAction = { context.startActivity(Intent(Settings.ACTION_SYNC_SETTINGS)) }
                )
            }

            if (state.enabled) {
                Text(
                    "Address books on this phone",
                    color = TextMuted,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 4.dp, start = 4.dp)
                )
                SettingsSection {
                    if (!state.booksLoaded) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Accent, trackColor = Surface)
                    }
                    state.books.forEachIndexed { index, row ->
                        if (index > 0) HorizontalDivider(color = Line, modifier = Modifier.padding(vertical = 12.dp))
                        BookRow(
                            row = row,
                            now = now,
                            onToggle = { syncViewModel.toggleBook(row.book.id) },
                            onSync = { syncViewModel.syncNow(row.book.id) },
                        )
                    }
                }
            }

            if (state.enabled) {
                Text(
                    "Details on this phone",
                    color = TextMuted,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 4.dp, start = 4.dp)
                )
                SettingsSection {
                    Text("Names are always included.", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                    ContactSyncField.entries.forEach { field ->
                        HorizontalDivider(color = Line, modifier = Modifier.padding(vertical = 12.dp))
                        FieldRow(
                            field = field,
                            checked = field in state.fields,
                            onToggle = { syncViewModel.toggleField(field) },
                        )
                    }
                }
            }

            state.message?.let {
                Text(it, color = Accent, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 4.dp))
            }

            Text(
                "Sealbook contacts appear read-only in your phone's Contacts app. Changes you make in Sealbook " +
                    "reach the phone on the next sync, which Android runs at least every 6 hours. Turning sync " +
                    "off removes them from the phone; nothing in your vault changes.",
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 4.dp)
            )

            if (state.enabled) {
                OutlinedButton(
                    onClick = { syncViewModel.disable() },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Line),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger),
                ) {
                    Icon(Icons.Default.SyncDisabled, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Turn off and remove from phone")
                }
            }
        }
    }
}

private data class Headline(val icon: ImageVector, val tint: Color, val title: String, val detail: String)

@Composable
private fun headline(state: ContactSyncUiState, now: Long): Headline {
    val onPhone = state.selected.mapNotNull { it.phoneCount }.sum()
    val books = state.selected.size
    val bookLabel = if (books == 1) "1 address book" else "$books address books"
    return when {
        !state.enabled -> Headline(
            Icons.Default.PhonelinkSetup, TextMuted, "Not syncing",
            "Show your Sealbook contacts in the phone's Contacts app, so calls and messages show who's who."
        )
        !state.hasPermission -> Headline(Icons.Default.ErrorOutline, Danger, "Paused", "Contacts permission is needed.")
        state.syncingCount > 0 -> Headline(
            Icons.Default.Sync, Accent, "Syncing",
            "Updating ${state.syncingCount} of $books ${if (books == 1) "address book" else "address books"}."
        )
        state.queuedCount > 0 -> Headline(Icons.Default.Schedule, Accent, "Waiting to sync", "Android will start the sync shortly.")
        state.failed.isNotEmpty() -> Headline(
            Icons.Default.ErrorOutline, Danger, "Needs attention",
            state.failed.first().status.error.orEmpty()
        )
        else -> Headline(
            Icons.Default.CheckCircle, Success, "Up to date",
            listOfNotNull(
                "$onPhone contacts from $bookLabel",
                state.lastSyncedAt?.let { "synced ${relative(it, now)}" },
            ).joinToString(", ")
        )
    }
}

@Composable
private fun StatusCard(
    state: ContactSyncUiState,
    now: Long,
    onEnable: () -> Unit,
    onSyncNow: () -> Unit,
    onCancel: () -> Unit,
) {
    val headline = headline(state, now)
    SettingsSection {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(headline.tint.copy(alpha = 0.15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(headline.icon, contentDescription = null, tint = headline.tint)
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(headline.title, color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                Text(headline.detail, color = TextMuted, style = MaterialTheme.typography.bodySmall)
            }
        }

        if (state.enabled && state.busy) {
            Spacer(modifier = Modifier.height(14.dp))
            val progress = state.overallProgress
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                    color = Accent,
                    trackColor = Surface
                )
                Spacer(modifier = Modifier.height(6.dp))
                val writing = state.selected.filter { it.syncing && it.status.total > 0 }
                Text(
                    "${writing.sumOf { it.status.done }} of ${writing.sumOf { it.status.total }} changes written",
                    color = TextMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Accent, trackColor = Surface)
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        when {
            !state.enabled -> Button(
                onClick = onEnable,
                enabled = state.booksLoaded,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background)
            ) {
                Text("Turn on phone sync")
            }
            state.busy -> OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth(),
                border = androidx.compose.foundation.BorderStroke(1.dp, Line),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary)
            ) {
                Text("Cancel sync")
            }
            else -> Button(
                onClick = onSyncNow,
                enabled = state.hasPermission,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background)
            ) {
                Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Sync now")
            }
        }
    }
}

@Composable
private fun BookRow(
    row: BookSyncRow,
    now: Long,
    onToggle: () -> Unit,
    onSync: () -> Unit,
) {
    val status = row.status
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(row.book.name, color = TextPrimary, style = MaterialTheme.typography.titleSmall)
                Text(
                    bookSummary(row, now),
                    color = if (status.error != null && !row.syncing && row.selected) Danger else TextMuted,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (row.selected && !row.syncing && !row.pending) {
                IconButton(onClick = onSync) {
                    Icon(Icons.Default.Sync, contentDescription = "Sync ${row.book.name}", tint = TextMuted)
                }
            }
            Switch(checked = row.selected, onCheckedChange = { onToggle() }, modifier = Modifier.semantics { contentDescription = "Sync ${row.book.name}" })
        }
        if (row.selected && (row.syncing || row.pending)) {
            Spacer(modifier = Modifier.height(8.dp))
            if (status.phase == ContactSyncPhase.WRITING && status.total > 0) {
                LinearProgressIndicator(
                    progress = { status.done.toFloat() / status.total },
                    modifier = Modifier.fillMaxWidth(),
                    color = Accent,
                    trackColor = Surface
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = if (row.syncing) Accent else AccentDim,
                    trackColor = Surface
                )
            }
        }
    }
}

@Composable
private fun FieldRow(field: ContactSyncField, checked: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = { onToggle() }),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(field.label, color = TextPrimary, style = MaterialTheme.typography.titleSmall)
            field.hint?.let { Text(it, color = TextMuted, style = MaterialTheme.typography.bodySmall) }
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

private fun bookSummary(row: BookSyncRow, now: Long): String {
    val status = row.status
    if (!row.selected) return "Not on this phone, ${countLabel(row.vaultCount)} in Sealbook"
    return when {
        status.phase == ContactSyncPhase.FETCHING -> "Reading from your vault..."
        status.phase == ContactSyncPhase.WRITING && status.total == 0 -> "Checking for changes..."
        status.phase == ContactSyncPhase.WRITING -> "Writing ${status.done} of ${status.total} changes"
        status.phase == ContactSyncPhase.QUEUED -> "Queued"
        row.pending -> "Waiting for Android to start the sync"
        status.error != null -> status.error
        status.lastSyncedAt == null -> "Not synced yet"
        else -> buildString {
            append("${countLabel(row.phoneCount ?: status.contactCount ?: 0)} on phone, synced ${relative(status.lastSyncedAt, now)}")
            changeLabel(status.added, status.updated, status.removed)?.let { append(" ($it)") }
            if (status.unreadable > 0) {
                append(". ${status.unreadable} vault ${if (status.unreadable == 1) "item" else "items"} couldn't be read, so nothing was removed")
            }
            if (row.phoneCount != null && row.phoneCount != row.vaultCount) {
                append(". ${countLabel(row.vaultCount)} in Sealbook")
            }
        }
    }
}

private fun countLabel(count: Int) = if (count == 1) "1 contact" else "$count contacts"

private fun changeLabel(added: Int, updated: Int, removed: Int): String? = listOfNotNull(
    added.takeIf { it > 0 }?.let { "$it added" },
    updated.takeIf { it > 0 }?.let { "$it updated" },
    removed.takeIf { it > 0 }?.let { "$it removed" },
).joinToString(", ").ifEmpty { null }

private fun relative(time: Long, now: Long): String =
    if (now - time < DateUtils.MINUTE_IN_MILLIS) "just now"
    else DateUtils.getRelativeTimeSpanString(time, now, DateUtils.MINUTE_IN_MILLIS).toString()

@Composable
private fun NoticeCard(
    icon: ImageVector,
    tint: Color,
    title: String,
    body: String,
    action: String,
    onAction: () -> Unit,
) {
    SettingsSection {
        Row(verticalAlignment = Alignment.Top) {
            Icon(icon, contentDescription = null, tint = tint)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = TextPrimary, style = MaterialTheme.typography.titleSmall)
                Spacer(modifier = Modifier.height(2.dp))
                Text(body, color = TextMuted, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = onAction, contentPadding = PaddingValues(0.dp)) {
                    Text(action, color = Accent)
                }
            }
        }
    }
}
