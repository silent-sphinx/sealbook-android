package com.sealbook.app.ui.contacts

import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.sealbook.app.data.contact.socialUrl
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.contact.ContactProfileSerialization
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.model.*
import com.sealbook.app.data.settings.AccountSettingsStore
import com.sealbook.app.ui.components.ConfirmDialog
import com.sealbook.app.ui.components.Tone
import com.sealbook.app.ui.components.ButtonTone
import com.sealbook.app.ui.components.SbButton
import com.sealbook.app.ui.components.SealbookMenuItem
import com.sealbook.app.ui.components.SealbookMoreAction
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.ui.components.SealbookTopBarAction
import com.sealbook.app.ui.components.SectionLabel
import com.sealbook.app.ui.components.Tag
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.PickedAttachment
import com.sealbook.app.ui.components.LocalFilePicks
import com.sealbook.app.ui.components.OnFilesPicked
import com.sealbook.app.ui.components.PickSlot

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
    attachmentsReadOnly: Boolean = false,
    uploadingAttachments: Boolean = false,
    deletingAttachmentId: String? = null,
    onAddAttachments: (List<PickedAttachment>) -> Unit = {},
    onDeleteAttachment: (String) -> Unit = {},
    loadAttachment: suspend (ContactAttachment) -> ByteArray = { error("No attachment loader") },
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
    val bookTone = book?.let { Color(ContactSerialization.addressBookTone(it)) }

    fun openExternal(uri: Uri) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (form == null) {
                    SealbookTopBar(
                        title = "",
                        onBack = onBack,
                        actions = {
                            SealbookTopBarAction(Icons.Default.Edit, "Edit contact") { onEditingChange(true) }
                            SealbookMoreAction { dismiss ->
                                if (onArchive != null) {
                                    SealbookMenuItem(
                                        if (contact.archived) "Restore from archive" else "Archive",
                                        icon = if (contact.archived) Icons.Default.Unarchive else Icons.Default.Archive,
                                    ) {
                                        dismiss()
                                        if (!isLoading) onArchive()
                                    }
                                }
                                SealbookMenuItem("Move to trash", icon = Icons.Default.Delete) {
                                    dismiss()
                                    if (!isLoading) showDeleteConfirm = true
                                }
                            }
                        },
                    )
                } else {
                    Spacer(Modifier.statusBarsPadding())
                }

                if (form != null) {
                    ContactIdentityHeader(
                        contact = contact,
                        bookName = bookName,
                        bookTone = bookTone,
                        isLoading = isLoading,
                        onSaveAvatar = onSaveAvatar,
                        compact = true,
                    )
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
                        fontSize = FontSize.Caption,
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
            ContactIdentityHeader(
                contact = contact,
                bookName = bookName,
                bookTone = bookTone,
                isLoading = isLoading,
                onSaveAvatar = onSaveAvatar,
            )
            QuickActions(contact, context)

            fun channelLabel(label: String?, kind: ChannelKind, noun: String): String =
                label?.ifBlank { null } ?: when (kind) {
                    ChannelKind.WORK -> "Work $noun"
                    ChannelKind.HOME -> "Home $noun"
                    ChannelKind.MOBILE -> "Mobile"
                    ChannelKind.CUSTOM -> noun.replaceFirstChar { it.uppercase() }
                }

            val phones = contact.phones.filter { it.value.isNotBlank() }
            val emails = contact.emails.filter { it.value.isNotBlank() }
            if (phones.isNotEmpty() || emails.isNotEmpty() || contact.socials.isNotEmpty()) {
                DetailSection("Contact") {
                    var first = true
                    fun divider(): Boolean = (!first).also { first = false }
                    phones.forEach { p ->
                        if (divider()) CardDivider()
                        DetailRow(
                            label = channelLabel(p.label, p.kind, "phone"),
                            value = p.value,
                            onClick = {
                                context.startActivity(Intent(Intent.ACTION_DIAL).apply { data = Uri.parse("tel:${Uri.encode(p.value)}") })
                            },
                        )
                    }
                    emails.forEach { e ->
                        if (divider()) CardDivider()
                        DetailRow(
                            label = channelLabel(e.label, e.kind, "email"),
                            value = e.value,
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_SENDTO).apply { data = Uri.parse("mailto:${Uri.encode(e.value)}") })
                                }
                            },
                        )
                    }
                    contact.socials.forEach { s ->
                        if (divider()) CardDivider()
                        val url = socialUrl(s.platform, s.handle)
                        DetailRow(
                            label = s.platform,
                            value = s.handle,
                            link = url != null,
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
                DetailSection("Work") {
                    work.forEachIndexed { index, w ->
                        if (index > 0) CardDivider()
                        EntryRow(
                            title = w.organization.ifBlank { w.title.orEmpty() },
                            subtitle = listOfNotNull(
                                w.title?.takeIf { w.organization.isNotBlank() && it.isNotBlank() },
                                if (detailed) periodOf(w) else null,
                            ).joinToString(" · ").ifEmpty { null },
                            note = if (detailed) w.note else null,
                        )
                    }
                }
            }

            if (contact.dates.isNotEmpty()) {
                DetailSection("Dates") {
                    contact.dates.forEachIndexed { index, d ->
                        if (index > 0) CardDivider()
                        DetailRow(
                            label = d.label?.ifBlank { null } ?: when (d.kind) {
                                ContactDateKind.BIRTHDAY -> "Birthday"
                                ContactDateKind.ANNIVERSARY -> "Anniversary"
                                ContactDateKind.CUSTOM -> "Event"
                            },
                            value = ContactProfileSerialization.formatPartialDate(d.date),
                        )
                    }
                }
            }

            val addresses = ongoingFirst(contact.addresses.filter { it.lines.isNotEmpty() }, detailed)
            if (addresses.isNotEmpty()) {
                DetailSection("Addresses") {
                    addresses.forEachIndexed { index, addr ->
                        if (index > 0) CardDivider()
                        val lines = addr.lines
                        val kindLabel = addr.label?.takeIf { addr.kind == ChannelKind.CUSTOM }?.ifBlank { null }
                            ?: when (addr.kind) {
                                ChannelKind.WORK -> "Work"
                                ChannelKind.CUSTOM -> "Custom"
                                else -> "Home"
                            }
                        DetailRow(
                            label = listOfNotNull(kindLabel, if (detailed) periodOf(addr) else null).joinToString(" · "),
                            value = lines.joinToString("\n"),
                            onClick = { openExternal(Uri.parse("geo:0,0?q=${Uri.encode(lines.joinToString(", "))}")) },
                        )
                    }
                }
            }

            if (!contact.notes.isNullOrBlank()) {
                DetailSection("Notes") {
                    Text(
                        text = contact.notes,
                        color = TextPrimary,
                        fontSize = FontSize.Body,
                        lineHeight = 22.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = CARD_PADDING, vertical = 10.dp),
                    )
                }
            }

            contact.profile?.let { profile ->
                ContactProfileView(profile)
            }

            ContactAttachmentsSection(
                contactId = contact.id,
                attachments = contact.attachments,
                readOnly = attachmentsReadOnly,
                uploading = uploadingAttachments,
                deletingId = deletingAttachmentId,
                onAdd = onAddAttachments,
                onDelete = onDeleteAttachment,
                load = loadAttachment,
            )

            val createdAt = contact.createdAt
            val updatedAt = contact.updatedAt?.takeIf { it != createdAt }
            if (createdAt != null || updatedAt != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    if (createdAt != null) {
                        Column {
                            Text("Created", color = Faint, fontSize = FontSize.Caption)
                            Text(formatTimestamp(createdAt), color = TextMuted, fontSize = FontSize.Caption)
                        }
                    }
                    if (updatedAt != null) {
                        Column {
                            Text("Modified", color = Faint, fontSize = FontSize.Caption)
                            Text(formatTimestamp(updatedAt), color = TextMuted, fontSize = FontSize.Caption)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.navigationBarsPadding())
        }
    }

    if (showDeleteConfirm) {
        ConfirmDialog(
            heading = "Move \u201c${contact.name}\u201d to the trash?",
            body = "It can be restored from the trash for 30 days, then it is deleted for good on every device.",
            confirmLabel = "Move to trash",
            tone = Tone.Danger,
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
            tone = Tone.Danger,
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
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContactIdentityHeader(
    contact: Contact,
    bookName: String,
    bookTone: Color?,
    isLoading: Boolean,
    onSaveAvatar: (String?) -> Unit,
    /** While the form is open: a smaller header, so the fields get the room. */
    compact: Boolean = false,
) {
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    var avatarError by remember { mutableStateOf<String?>(null) }

    val picks = LocalFilePicks.current
    OnFilesPicked(PickSlot.CONTACT_PHOTO, ready = picks.waiting(PickSlot.CONTACT_PHOTO)?.first() == contact.id) { uris, _ ->
        val avatar = uriToOptimizedBase64(context, uris.first())
        if (avatar == null) {
            avatarError = "Couldn't process that image. Try a different file."
        } else {
            avatarError = null
            onSaveAvatar(avatar)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = if (compact) 8.dp else 4.dp, bottom = if (compact) 12.dp else 0.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            ContactAvatar(
                name = contact.name,
                avatar = contact.avatar,
                size = if (compact) 56.dp else 88.dp,
                showCameraBadge = contact.avatar == null,
                onClick = { menuOpen = true },
            )
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(if (contact.avatar != null) "Replace photo" else "Upload photo", color = TextPrimary, fontSize = FontSize.Body) },
                    onClick = {
                        menuOpen = false
                        picks.pick(PickSlot.CONTACT_PHOTO, listOf(contact.id)) { content.launch("image/*") }
                    },
                )
                DropdownMenuItem(
                    text = { Text("Remove photo", color = Danger, fontSize = FontSize.Body) },
                    enabled = contact.avatar != null && !isLoading,
                    onClick = {
                        menuOpen = false
                        confirmRemove = true
                    },
                )
            }
        }

        Text(
            text = contact.displayName(),
            color = TextPrimary,
            fontWeight = FontWeight.SemiBold,
            fontSize = if (compact) 18.sp else 22.sp,
            letterSpacing = (-0.2).sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = if (compact) 8.dp else 14.dp),
        )
        val aside = listOfNotNull(
            contact.nickname?.takeIf { it.isNotBlank() }?.let { "\u201c$it\u201d" },
            contact.pronouns?.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
        FlowRow(
            modifier = Modifier.padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (aside.isNotEmpty()) Text(aside, color = TextMuted, fontSize = FontSize.Small)
            Tag(bookName, tone = bookTone ?: TextMuted)
            if (contact.archived) Tag("Archived", tone = TextMuted)
        }
    }

    avatarError?.let {
        Text(
            it,
            color = Danger,
            fontSize = FontSize.Caption,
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
            tone = Tone.Danger,
            onConfirm = {
                confirmRemove = false
                onSaveAvatar(null)
            },
            onDismiss = { confirmRemove = false },
        )
    }
}

@Composable
private fun EditingBar(isLoading: Boolean, onCancel: () -> Unit, onSave: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(AccentSoft)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "Editing contact",
            color = Accent,
            fontSize = FontSize.Small,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        SbButton("Cancel", onClick = onCancel, enabled = !isLoading, tone = ButtonTone.Secondary, compact = true)
        SbButton(if (isLoading) "Saving" else "Save", onClick = onSave, enabled = !isLoading, busy = isLoading, compact = true)
    }
}

/** Call, Text and Email, for whichever the contact has. */
@Composable
private fun QuickActions(contact: Contact, context: android.content.Context) {
    val phone = contact.phones.firstOrNull { it.value.isNotBlank() }?.value
    val email = contact.emails.firstOrNull { it.value.isNotBlank() }?.value ?: contact.email?.takeIf { it.isNotBlank() }
    if (phone == null && email == null) {
        Spacer(Modifier.height(8.dp))
        return
    }
    fun launch(intent: Intent) {
        runCatching { context.startActivity(intent) }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
    ) {
        if (phone != null) {
            QuickAction("Call", Icons.Default.Call) { launch(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(phone)}"))) }
            QuickAction("Text", Icons.AutoMirrored.Filled.Message) { launch(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(phone)}"))) }
        }
        if (email != null) {
            QuickAction("Email", Icons.Default.Email) { launch(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(email)}"))) }
        }
    }
}

@Composable
private fun QuickAction(label: String, icon: ImageVector, onClick: () -> Unit) {
    val colors = SealbookTheme.colors
    Column(
        modifier = Modifier
            .size(width = 76.dp, height = 56.dp)
            .clip(Radius.Md)
            .background(colors.panelTint)
            .border(1.dp, colors.divider, Radius.Md)
            .clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
        Text(label, color = Accent, fontSize = FontSize.Label, fontWeight = FontWeight.Medium)
    }
}

/**
 * Ongoing entries first in the order entered, then finished ones most recent
 * first. Finished ones show only with detailed contacts.
 */
private fun <T : Period> ongoingFirst(rows: List<T>, detailed: Boolean): List<T> {
    val (ongoing, finished) = rows.partition { it.isOngoing }
    return if (detailed) ongoing + finished.sortedByDescending { it.end } else ongoing
}

/** A current entry with no start date has no range to show, so it says so on its own. */
private fun periodOf(row: Period): String? {
    val period = ContactProfileSerialization.formatDateRange(row.start, if (row.current) null else row.end, short = true)
    return period.ifEmpty { if (row.current) "Current" else null }
}

/** The inside padding of a detail card, after desktop's 14px. */
internal val CARD_PADDING = 14.dp

/** A sentence-case label over a card, after desktop's overview card. */
@Composable
internal fun DetailSection(
    title: String,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = SealbookTheme.colors
    Column(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, bottom = 6.dp)
                .heightIn(min = if (action != null) 32.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionLabel(title, Modifier.weight(1f))
            action?.invoke()
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(Radius.Md)
                .background(colors.panelTint)
                .border(1.dp, colors.divider, Radius.Md),
            content = content,
        )
    }
}

/** The hairline between two rows in a detail card. */
@Composable
internal fun CardDivider() {
    HorizontalDivider(thickness = 1.dp, color = SealbookTheme.colors.dividerSoft)
}

/** A label over its value; [link] tints a value that opens elsewhere. */
@Composable
private fun DetailRow(
    label: String,
    value: String,
    link: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = CARD_PADDING, vertical = 10.dp),
    ) {
        Text(label, color = TextMuted, fontSize = FontSize.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            text = value,
            color = if (link) Accent else TextPrimary,
            fontSize = FontSize.Body,
            lineHeight = 21.sp,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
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
