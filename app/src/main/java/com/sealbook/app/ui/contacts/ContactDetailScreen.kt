package com.sealbook.app.ui.contacts

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.sealbook.app.data.contact.ContactProfileSerialization
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.ui.components.TonePill
import com.sealbook.app.data.model.*
import com.sealbook.app.data.settings.AccountSettingsStore
import com.sealbook.app.ui.theme.*

/**
 * One contact, open as its own screen, and edited in place on it.
 *
 * Follows the web client's detail pane: the identity header stays put, the
 * photo is changed from it straight to the vault, and Edit swaps the body for
 * the form under an "Editing contact" bar with Cancel and Save. It swaps in over
 * the list rather than navigating a route, so the list's scroll and filter
 * survive the trip.
 */
@Composable
fun ContactDetailScreen(
    contact: Contact,
    addressBooks: List<AddressBook>,
    editing: Boolean,
    isLoading: Boolean,
    errorMessage: String?,
    onBack: () -> Unit,
    onEditingChange: (Boolean) -> Unit,
    onSave: (ContactDraft) -> Unit,
    onSaveAvatar: (String?) -> Unit,
    onDelete: () -> Unit,
    onArchive: (() -> Unit)? = null,
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    val context = LocalContext.current

    // Keyed on the id, not the revision, so a photo saved mid-edit does not
    // reset what has been typed.
    val form = if (editing) rememberContactFormState(contact.id) { contact.toDraft() } else null

    BackHandler {
        when {
            form == null -> onBack()
            form.isDirty -> showDiscardConfirm = true
            else -> onEditingChange(false)
        }
    }

    val settings by AccountSettingsStore.settings.collectAsState()
    val detailed = settings.isDetailedContacts

    val book = remember(contact.addressBookId, addressBooks) {
        addressBooks.find { it.id == contact.addressBookId }
    }
    val bookName = book?.name ?: DEFAULT_ADDRESS_BOOK_NAME

    fun socialUrl(platform: String, handle: String): String? {
        val value = handle.trim()
        if (value.startsWith("http://") || value.startsWith("https://")) return value
        val clean = value.removePrefix("@").trim()
        return when {
            platform.contains("github", ignoreCase = true) -> "https://github.com/$clean"
            platform.contains("twitter", ignoreCase = true) || platform.equals("x", ignoreCase = true) -> "https://x.com/$clean"
            platform.contains("linkedin", ignoreCase = true) -> "https://linkedin.com/in/$clean"
            platform.contains("instagram", ignoreCase = true) -> "https://instagram.com/$clean"
            platform.contains("bluesky", ignoreCase = true) || platform.contains("bsky", ignoreCase = true) -> "https://bsky.app/profile/$clean"
            platform.contains("telegram", ignoreCase = true) || platform.equals("tg", ignoreCase = true) -> "https://t.me/$clean"
            else -> null
        }
    }

    fun openExternal(uri: Uri) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
    }

    Scaffold(
        containerColor = Background,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(Background).statusBarsPadding()) {
                if (!editing) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back to contacts",
                                tint = TextPrimary,
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        HeaderAction(
                            icon = Icons.Default.Edit,
                            label = "Edit contact",
                            tint = Accent,
                            container = Accent.copy(alpha = 0.1f),
                            border = AccentDim.copy(alpha = 0.4f),
                            onClick = { onEditingChange(true) },
                        )
                        if (onArchive != null) {
                            HeaderAction(
                                icon = if (contact.archived) Icons.Default.Unarchive else Icons.Default.Archive,
                                label = if (contact.archived) "Restore contact" else "Archive contact",
                                tint = TextMuted,
                                container = Surface.copy(alpha = 0.4f),
                                border = Line,
                                enabled = !isLoading,
                                onClick = onArchive,
                            )
                        }
                        HeaderAction(
                            icon = Icons.Default.Delete,
                            label = "Delete contact",
                            tint = Danger.copy(alpha = 0.7f),
                            container = Danger.copy(alpha = 0.05f),
                            border = Danger.copy(alpha = 0.2f),
                            enabled = !isLoading,
                            onClick = { showDeleteConfirm = true },
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                }

                ContactIdentityHeader(
                    contact = contact,
                    bookName = bookName,
                    bookTone = book?.let { Color(ContactSerialization.addressBookTone(it)) },
                    isLoading = isLoading,
                    onSaveAvatar = onSaveAvatar,
                )
                HorizontalDivider(thickness = 1.dp, color = Line)

                if (form != null) {
                    EditingBar(
                        isLoading = isLoading,
                        onCancel = { onEditingChange(false) },
                        onSave = { if (form.validate() == null) onSave(form.toDraft(avatar = contact.avatar)) },
                    )
                }
                if (errorMessage != null) {
                    Text(
                        errorMessage,
                        color = Danger,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Danger.copy(alpha = 0.1f))
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                }
            }
        },
    ) { innerPadding ->
        if (form != null) {
            ContactFormBody(
                state = form,
                addressBooks = addressBooks,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .navigationBarsPadding(),
            )
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState()),
        ) {
            // Emails
            if (contact.emails.isNotEmpty()) {
                DetailSection("Emails") {
                    contact.emails.forEach { e ->
                        val label = e.label?.ifBlank { null } ?: when (e.kind) {
                            ChannelKind.WORK -> "Work"
                            ChannelKind.HOME -> "Home"
                            ChannelKind.MOBILE -> "Mobile"
                            ChannelKind.CUSTOM -> "Custom"
                        }
                        DetailRow(
                            label = label,
                            value = e.value,
                            trailingIcon = {
                                Icon(Icons.Default.Email, contentDescription = null, tint = TextMuted.copy(alpha = 0.4f), modifier = Modifier.size(16.dp))
                            },
                            onClick = {
                                context.startActivity(
                                    Intent(Intent.ACTION_SENDTO).apply {
                                        data = Uri.parse("mailto:${Uri.encode(e.value)}")
                                    }
                                )
                            },
                        )
                    }
                }
            }

            // Phones
            if (contact.phones.isNotEmpty()) {
                DetailSection("Phones") {
                    contact.phones.forEach { p ->
                        val label = p.label?.ifBlank { null } ?: when (p.kind) {
                            ChannelKind.WORK -> "Work"
                            ChannelKind.HOME -> "Home"
                            ChannelKind.MOBILE -> "Mobile"
                            ChannelKind.CUSTOM -> "Custom"
                        }
                        DetailRow(
                            label = label,
                            value = p.value,
                            trailingIcon = {
                                Icon(Icons.Default.Phone, contentDescription = null, tint = TextMuted.copy(alpha = 0.4f), modifier = Modifier.size(16.dp))
                            },
                            onClick = {
                                context.startActivity(
                                    Intent(Intent.ACTION_DIAL).apply {
                                        data = Uri.parse("tel:${Uri.encode(p.value)}")
                                    }
                                )
                            },
                        )
                    }
                }
            }

            // Dates
            if (contact.dates.isNotEmpty()) {
                DetailSection("Dates") {
                    contact.dates.forEach { d ->
                        val label = d.label?.ifBlank { null } ?: when (d.kind) {
                            ContactDateKind.BIRTHDAY -> "Birthday"
                            ContactDateKind.ANNIVERSARY -> "Anniversary"
                            ContactDateKind.CUSTOM -> "Event"
                        }
                        DetailRow(
                            label = label,
                            value = ContactProfileSerialization.formatPartialDate(d.date),
                            trailingIcon = {
                                Icon(Icons.Default.Event, contentDescription = null, tint = TextMuted.copy(alpha = 0.3f), modifier = Modifier.size(16.dp))
                            },
                        )
                    }
                }
            }

            // Social profiles
            if (contact.socials.isNotEmpty()) {
                DetailSection("Social Profiles") {
                    contact.socials.forEach { s ->
                        val url = socialUrl(s.platform, s.handle)
                        DetailRow(
                            label = s.platform,
                            value = s.handle,
                            trailingIcon = if (url != null) {
                                {
                                    Icon(Icons.Default.OpenInNew, contentDescription = null, tint = TextMuted.copy(alpha = 0.4f), modifier = Modifier.size(14.dp))
                                }
                            } else null,
                            onClick = url?.let { { openExternal(Uri.parse(it)) } },
                        )
                    }
                }
            }

            val work = ongoingFirst(
                contact.work.filter { it.organization.isNotBlank() || !it.title.isNullOrBlank() },
                detailed,
            )
            if (work.isNotEmpty()) {
                DetailSection("Workplace") {
                    work.forEach { w ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    w.organization.ifBlank { w.title.orEmpty() },
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (detailed && w.current) CurrentBadge()
                                Spacer(Modifier.weight(1f))
                                if (detailed) periodOf(w)?.let { PeriodText(it) }
                            }
                            if (w.organization.isNotBlank() && !w.title.isNullOrBlank()) {
                                Text(w.title, color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                            }
                            if (detailed && !w.note.isNullOrBlank()) {
                                Text(w.note, color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
                    }
                }
            }

            val addresses = ongoingFirst(contact.addresses.filter { it.lines.isNotEmpty() }, detailed)
            if (addresses.isNotEmpty()) {
                DetailSection(if (addresses.size > 1) "Addresses" else "Address") {
                    addresses.forEach { addr ->
                        val lines = addr.lines
                        val kindLabel = addr.label?.takeIf { addr.kind == ChannelKind.CUSTOM }?.ifBlank { null }
                            ?: when (addr.kind) {
                                ChannelKind.WORK -> "Work"
                                ChannelKind.CUSTOM -> "Custom"
                                else -> "Home"
                            }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val query = lines.joinToString(", ")
                                    openExternal(Uri.parse("geo:0,0?q=${Uri.encode(query)}"))
                                }
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(bottom = 2.dp),
                                ) {
                                    Text(
                                        kindLabel.uppercase(),
                                        color = TextMuted.copy(alpha = 0.7f),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    if (detailed && addr.current) CurrentBadge()
                                    Spacer(Modifier.weight(1f))
                                    if (detailed) periodOf(addr)?.let { PeriodText(it) }
                                }
                                lines.forEach { line ->
                                    Text(line, color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp)
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(Icons.Default.Place, contentDescription = null, tint = TextMuted.copy(alpha = 0.4f), modifier = Modifier.size(16.dp).padding(top = 2.dp))
                        }
                        HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
                    }
                }
            }

            // Notes
            if (!contact.notes.isNullOrBlank()) {
                DetailSection("Notes") {
                    Text(
                        text = contact.notes,
                        color = TextPrimary,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                    HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
                }
            }

            contact.profile?.let { profile ->
                ContactProfileView(profile)
            }

            if (contact.attachments.isNotEmpty()) {
                ContactAttachmentsSection(contact.attachments)
            }

            // Timestamps
            val createdAt = contact.createdAt
            val updatedAt = contact.updatedAt?.takeIf { it != createdAt }
            if (createdAt != null || updatedAt != null) {
                HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.5f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    if (createdAt != null) {
                        Column {
                            Text("Created", color = TextMuted.copy(alpha = 0.7f), fontSize = 10.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.5.sp)
                            Text(formatTimestamp(createdAt), color = TextMuted, fontSize = 11.sp)
                        }
                    }
                    if (updatedAt != null) {
                        Column {
                            Text("Modified", color = TextMuted.copy(alpha = 0.7f), fontSize = 10.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.5.sp)
                            Text(formatTimestamp(updatedAt), color = TextMuted, fontSize = 11.sp)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.navigationBarsPadding())
        }
    }

    if (showDeleteConfirm) {
        ConfirmDialog(
            heading = "Delete \u201c${contact.name}\u201d?",
            body = "This contact will be permanently deleted from your encrypted vault across all paired devices. This action cannot be undone.",
            confirmLabel = "Delete contact",
            onConfirm = {
                showDeleteConfirm = false
                onDelete()
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }

    if (showDiscardConfirm) {
        ConfirmDialog(
            heading = "Discard your changes to this contact?",
            body = "The contact is still open for editing. Anything you have typed since you started is lost, and the saved contact is left as it was.",
            confirmLabel = "Discard changes",
            dismissLabel = "Keep editing",
            onConfirm = {
                showDiscardConfirm = false
                onEditingChange(false)
            },
            onDismiss = { showDiscardConfirm = false },
        )
    }
}

/**
 * Avatar, name and the lines under it. Stays in place while the form is open,
 * and is where the photo is changed: that writes straight to the vault, as on
 * the web, rather than waiting for the form's Save.
 */
@Composable
private fun ContactIdentityHeader(
    contact: Contact,
    bookName: String,
    bookTone: Color?,
    isLoading: Boolean,
    onSaveAvatar: (String?) -> Unit,
) {
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    var avatarError by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        menuOpen = false
        if (uri == null) return@rememberLauncherForActivityResult
        val avatar = uriToOptimizedBase64(context, uri)
        if (avatar == null) {
            avatarError = "Couldn't process that image. Try a different file."
        } else {
            avatarError = null
            onSaveAvatar(avatar)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            ContactAvatar(
                name = contact.name,
                avatar = contact.avatar,
                size = 56.dp,
                showCameraBadge = true,
                onClick = { menuOpen = true },
            )
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                containerColor = Elevated,
            ) {
                DropdownMenuItem(
                    text = { Text(if (contact.avatar != null) "Replace photo" else "Upload photo", color = TextPrimary, fontSize = 13.sp) },
                    onClick = { picker.launch("image/*") },
                )
                DropdownMenuItem(
                    text = { Text("Remove photo", color = Danger, fontSize = 13.sp) },
                    enabled = contact.avatar != null && !isLoading,
                    onClick = {
                        menuOpen = false
                        confirmRemove = true
                    },
                )
            }
        }

        Spacer(modifier = Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = contact.displayName(),
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 20.sp,
                    letterSpacing = (-0.3).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!contact.pronouns.isNullOrBlank()) {
                    Text(
                        text = contact.pronouns,
                        color = TextMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Panel)
                            .border(1.dp, Line, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(top = 4.dp),
            ) {
                if (!contact.nickname.isNullOrBlank()) {
                    Text(text = "\"${contact.nickname}\"", color = TextMuted, fontSize = 12.sp)
                }
                TonePill(text = bookName, tone = bookTone, maxWidth = 160.dp)
                if (contact.archived) {
                    Text(
                        text = "Archived",
                        color = TextMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Panel)
                            .border(1.dp, Line, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }

    avatarError?.let {
        Text(
            it,
            color = Danger,
            fontSize = 12.sp,
            modifier = Modifier
                .fillMaxWidth()
                .background(Danger.copy(alpha = 0.1f))
                .padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }

    if (confirmRemove) {
        ConfirmDialog(
            heading = "Remove this profile photo?",
            body = "The photo is deleted from your encrypted vault on every paired device. You can upload a new one at any time.",
            confirmLabel = "Remove photo",
            onConfirm = {
                confirmRemove = false
                onSaveAvatar(null)
            },
            onDismiss = { confirmRemove = false },
        )
    }
}

@Composable
private fun HeaderAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    container: Color,
    border: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = Modifier
            .padding(start = 6.dp)
            .size(36.dp)
            .clip(shape)
            .background(container)
            .border(1.dp, border, shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (enabled) tint else tint.copy(alpha = 0.5f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun EditingBar(isLoading: Boolean, onCancel: () -> Unit, onSave: () -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Accent.copy(alpha = 0.1f))
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Editing contact",
                color = Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            val shape = RoundedCornerShape(6.dp)
            Box(
                modifier = Modifier
                    .height(32.dp)
                    .clip(shape)
                    .background(Surface)
                    .border(1.dp, Line, shape)
                    .clickable(enabled = !isLoading, onClick = onCancel)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("Cancel", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .height(32.dp)
                    .clip(shape)
                    .background(if (isLoading) Accent.copy(alpha = 0.5f) else Accent)
                    .clickable(enabled = !isLoading, onClick = onSave)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (isLoading) "Saving" else "Save", color = Background, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        HorizontalDivider(thickness = 1.dp, color = AccentDim.copy(alpha = 0.5f))
    }
}

@Composable
private fun ConfirmDialog(
    heading: String,
    body: String,
    confirmLabel: String,
    dismissLabel: String = "Cancel",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = { Text(heading, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 17.sp) },
        text = { Text(body, color = TextMuted, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = Background),
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(confirmLabel, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(dismissLabel, color = TextMuted)
            }
        },
    )
}

/**
 * Ongoing entries first in the order entered, then finished ones most recent
 * first. Finished ones show only with detailed contacts.
 */
private fun <T : Period> ongoingFirst(rows: List<T>, detailed: Boolean): List<T> {
    val (ongoing, finished) = rows.partition { it.isOngoing }
    return if (detailed) ongoing + finished.sortedByDescending { it.end } else ongoing
}

private fun periodOf(row: Period): String? =
    ContactProfileSerialization.formatDateRange(row.start, if (row.current) null else row.end).ifEmpty { null }

@Composable
private fun PeriodText(text: String) {
    Text(text, color = TextMuted, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
}

@Composable
private fun CurrentBadge() {
    Text(
        "Current",
        color = Accent,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .padding(start = 6.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(Accent.copy(alpha = 0.12f))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

@Composable
private fun DetailSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Surface.copy(alpha = 0.8f))
                .padding(horizontal = 20.dp, vertical = 6.dp),
        ) {
            Text(
                text = title.uppercase(),
                color = TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.5.sp,
            )
        }
        HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
        content()
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    trailingIcon: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val modifier = if (onClick != null) {
        Modifier.fillMaxWidth().clickable(onClick = onClick)
    } else {
        Modifier.fillMaxWidth()
    }
    Row(
        modifier = modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label.uppercase(),
            color = TextMuted.copy(alpha = 0.7f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.8.sp,
            modifier = Modifier.width(72.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            color = TextPrimary,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            modifier = Modifier.weight(1f),
        )
        if (trailingIcon != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailingIcon()
        }
    }
    HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
}

private fun formatTimestamp(iso: String): String {
    return try {
        val instant = java.time.Instant.parse(iso)
        val zdt = instant.atZone(java.time.ZoneId.systemDefault())
        val formatter = java.time.format.DateTimeFormatter.ofLocalizedDateTime(
            java.time.format.FormatStyle.MEDIUM,
            java.time.format.FormatStyle.SHORT,
        )
        zdt.format(formatter)
    } catch (_: Exception) {
        iso
    }
}

@Composable
private fun ContactAttachmentsSection(attachments: List<ContactAttachment>) {
    var lightboxIndex by remember { mutableStateOf<Int?>(null) }

    DetailSection("Photos & Attachments") {
        // Fixed-height grid: 4 columns, each cell square
        val cellSize = 72.dp
        val columns = 4
        val rows = (attachments.size + columns - 1) / columns
        val gridHeight = cellSize * rows + 4.dp * (rows - 1).coerceAtLeast(0)
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .height(gridHeight),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            userScrollEnabled = false,
        ) {
            itemsIndexed(attachments) { index, attachment ->
                val bitmap = rememberAvatarBitmap(attachment.thumbnail)
                Box(
                    modifier = Modifier
                        .size(cellSize)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Surface)
                        .clickable { lightboxIndex = index },
                    contentAlignment = Alignment.Center,
                ) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = attachment.filename,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        Icon(
                            Icons.Default.Image,
                            contentDescription = null,
                            tint = TextMuted.copy(alpha = 0.4f),
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
    }

    val idx = lightboxIndex
    if (idx != null) {
        var current by remember(idx) { mutableStateOf(idx) }
        Dialog(onDismissRequest = { lightboxIndex = null }) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.95f), RoundedCornerShape(12.dp))
                    .padding(8.dp),
            ) {
                val bmp = rememberAvatarBitmap(attachments[current].thumbnail)
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = attachments[current].filename,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.FillWidth,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(attachments[current].filename, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
                    }
                }
                if (attachments.size > 1) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        IconButton(
                            onClick = { current = (current - 1 + attachments.size) % attachments.size },
                            enabled = true,
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Previous", tint = Color.White)
                        }
                        IconButton(
                            onClick = { current = (current + 1) % attachments.size },
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Next", tint = Color.White)
                        }
                    }
                }
            }
        }
    }
}
