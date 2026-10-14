package com.sealbook.app.ui.contacts

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.sealbook.app.data.contact.ContactProfileSerialization
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.model.*
import com.sealbook.app.data.settings.AccountSettingsStore
import com.sealbook.app.ui.theme.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Platforms offered as suggestions, mirroring the web client's datalist. */
private val SOCIAL_PLATFORM_SUGGESTIONS = listOf(
    "GitHub",
    "Twitter / X",
    "LinkedIn",
    "Instagram",
    "Bluesky",
    "Discord",
    "Telegram",
    "Mastodon",
)

private fun channelKindLabel(kind: ChannelKind, label: String?): String = when (kind) {
    ChannelKind.WORK -> "Work"
    ChannelKind.HOME -> "Home"
    ChannelKind.MOBILE -> "Mobile"
    ChannelKind.CUSTOM -> label?.trim()?.ifEmpty { null } ?: "Custom"
}

private fun dateKindLabel(kind: ContactDateKind): String = when (kind) {
    ContactDateKind.BIRTHDAY -> "Birthday"
    ContactDateKind.ANNIVERSARY -> "Anniversary"
    ContactDateKind.CUSTOM -> "Custom"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactFormDialog(
    initialDraft: ContactDraft = ContactDraft(),
    existingId: String? = null,
    addressBooks: List<AddressBook>,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onSave: (draft: ContactDraft, existingId: String?) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val context = LocalContext.current

    var name by remember { mutableStateOf(initialDraft.name) }
    var nickname by remember { mutableStateOf(initialDraft.nickname ?: "") }
    var pronouns by remember { mutableStateOf(initialDraft.pronouns ?: "") }
    var avatar by remember { mutableStateOf(initialDraft.avatar) }
    var addressBookId by remember { mutableStateOf(initialDraft.addressBookId) }

    var emails by remember { mutableStateOf(initialDraft.emails.toList()) }
    var phones by remember { mutableStateOf(initialDraft.phones.toList()) }
    // A contact may hold several workplaces. Editing used to collapse them to the
    // first one, which silently dropped the rest on save.
    var work by remember { mutableStateOf(initialDraft.work.toList()) }

    var street1 by remember { mutableStateOf(initialDraft.address?.street1 ?: "") }
    var street2 by remember { mutableStateOf(initialDraft.address?.street2 ?: "") }
    var locality by remember { mutableStateOf(initialDraft.address?.locality ?: "") }
    var region by remember { mutableStateOf(initialDraft.address?.region ?: "") }
    var postcode by remember { mutableStateOf(initialDraft.address?.postcode ?: "") }
    var country by remember { mutableStateOf(initialDraft.address?.country ?: "") }

    var dates by remember { mutableStateOf(initialDraft.dates.toList()) }
    var socials by remember { mutableStateOf(initialDraft.socials.toList()) }
    var notes by remember { mutableStateOf(initialDraft.notes ?: "") }
    // Held whatever the contact mode is, and written back on save: switching to
    // basic hides these sections rather than dropping what is in them.
    var profile by remember { mutableStateOf(initialDraft.profile ?: ContactProfile()) }
    val settings by AccountSettingsStore.settings.collectAsState()

    var showBookDropdown by remember { mutableStateOf(false) }
    var showAddress by remember {
        mutableStateOf(
            initialDraft.address?.let {
                listOf(it.street1, it.street2, it.locality, it.region, it.postcode, it.country)
                    .any { value -> !value.isNullOrBlank() }
            } == true
        )
    }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val b64 = uriToOptimizedBase64(context, uri)
            if (b64 != null) {
                avatar = b64
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        containerColor = Panel,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (existingId != null) "Edit contact" else "New contact",
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.titleLarge
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                // Avatar Picker Section matching web
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
                ) {
                    ContactAvatar(
                        name = name.ifBlank { "New Contact" },
                        avatar = avatar,
                        size = 72.dp,
                        showCameraBadge = true,
                        onClick = { photoPickerLauncher.launch("image/*") }
                    )

                    Spacer(modifier = Modifier.width(16.dp))

                    Column {
                        Button(
                            onClick = { photoPickerLauncher.launch("image/*") },
                            colors = ButtonDefaults.buttonColors(containerColor = Surface, contentColor = TextPrimary),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (avatar != null) "Change photo" else "Add photo", fontSize = 13.sp)
                        }
                        if (avatar != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            TextButton(
                                onClick = { avatar = null },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Text("Remove", color = Danger, fontSize = 12.sp)
                            }
                        }
                    }
                }

                // Name, Nickname, Pronouns
                FormSectionTitle("BASIC INFO")
                InputField(label = "Full Name *", value = name, onValueChange = { name = it })
                InputField(label = "Nickname", value = nickname, onValueChange = { nickname = it })
                InputField(label = "Pronouns", value = pronouns, onValueChange = { pronouns = it }, placeholder = "e.g. they/them")

                // Address Book Selector
                Spacer(modifier = Modifier.height(10.dp))
                Text("Address Book", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                Spacer(modifier = Modifier.height(4.dp))
                Box {
                    val currentBookName = addressBooks.find { it.id == addressBookId }?.name ?: DEFAULT_ADDRESS_BOOK_NAME
                    OutlinedCard(
                        onClick = { showBookDropdown = true },
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.outlinedCardColors(containerColor = Background),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Line)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(currentBookName, color = TextPrimary, fontSize = 14.sp)
                            Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = TextMuted)
                        }
                    }
                    DropdownMenu(
                        expanded = showBookDropdown,
                        onDismissRequest = { showBookDropdown = false },
                        modifier = Modifier.background(Panel).border(1.dp, Line, RoundedCornerShape(8.dp))
                    ) {
                        addressBooks.forEach { b ->
                            DropdownMenuItem(
                                text = { Text(b.name, color = TextPrimary) },
                                onClick = {
                                    addressBookId = b.id
                                    showBookDropdown = false
                                }
                            )
                        }
                    }
                }

                // Emails Section
                Spacer(modifier = Modifier.height(16.dp))
                SectionHeader(
                    title = "EMAIL ADDRESSES",
                    addLabel = "Add new email",
                    onAdd = { emails = emails + ContactChannel(kind = ChannelKind.HOME) }
                )
                emails.forEachIndexed { index, channel ->
                    ChannelRow(
                        channel = channel,
                        placeholder = "email@example.com",
                        keyboardType = KeyboardType.Email,
                        onChange = { updated ->
                            emails = emails.toMutableList().also { it[index] = updated }
                        },
                        onRemove = {
                            emails = emails.toMutableList().also { it.removeAt(index) }
                        }
                    )
                }

                // Phones Section
                Spacer(modifier = Modifier.height(16.dp))
                SectionHeader(
                    title = "PHONE NUMBERS",
                    addLabel = "Add new phone",
                    onAdd = { phones = phones + ContactChannel(kind = ChannelKind.MOBILE) }
                )
                phones.forEachIndexed { index, channel ->
                    ChannelRow(
                        channel = channel,
                        placeholder = "+1 555 123 4567",
                        keyboardType = KeyboardType.Phone,
                        onChange = { updated ->
                            phones = phones.toMutableList().also { it[index] = updated }
                        },
                        onRemove = {
                            phones = phones.toMutableList().also { it.removeAt(index) }
                        }
                    )
                }

                // Work Section
                Spacer(modifier = Modifier.height(16.dp))
                SectionHeader(
                    title = "WORK",
                    addLabel = "Add new workplace",
                    onAdd = { work = work + ContactWork() }
                )
                work.forEachIndexed { index, row ->
                    WorkRow(
                        row = row,
                        onChange = { updated ->
                            work = work.toMutableList().also { it[index] = updated }
                        },
                        onRemove = {
                            work = work.toMutableList().also { it.removeAt(index) }
                        }
                    )
                }

                // Physical Address
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FormSectionTitle("POSTAL ADDRESS")
                    TextButton(
                        onClick = {
                            if (showAddress) {
                                street1 = ""
                                street2 = ""
                                locality = ""
                                region = ""
                                postcode = ""
                                country = ""
                                showAddress = false
                            } else {
                                showAddress = true
                            }
                        }
                    ) {
                        if (!showAddress) {
                            Icon(Icons.Default.Add, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add new address", color = Accent, fontSize = 13.sp)
                        } else {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = TextMuted, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Clear address", color = TextMuted, fontSize = 13.sp)
                        }
                    }
                }
                if (showAddress) {
                    InputField(label = "Street 1", value = street1, onValueChange = { street1 = it })
                    InputField(label = "Street 2", value = street2, onValueChange = { street2 = it })
                    InputField(label = "City / Locality", value = locality, onValueChange = { locality = it })
                    InputField(label = "State / Region", value = region, onValueChange = { region = it })
                    InputField(label = "Postal Code", value = postcode, onValueChange = { postcode = it })
                    InputField(label = "Country", value = country, onValueChange = { country = it })
                }

                // Dates Section
                Spacer(modifier = Modifier.height(16.dp))
                SectionHeader(
                    title = "DATES",
                    addLabel = "Add new date",
                    onAdd = { dates = dates + ContactDate(kind = ContactDateKind.BIRTHDAY) }
                )
                dates.forEachIndexed { index, row ->
                    DateRow(
                        row = row,
                        onChange = { updated ->
                            dates = dates.toMutableList().also { it[index] = updated }
                        },
                        onRemove = {
                            dates = dates.toMutableList().also { it.removeAt(index) }
                        }
                    )
                }

                // Socials Section
                Spacer(modifier = Modifier.height(16.dp))
                SectionHeader(
                    title = "SOCIAL PROFILES",
                    addLabel = "Add new social",
                    onAdd = { socials = socials + ContactSocial(platform = "x", handle = "") }
                )
                socials.forEachIndexed { index, row ->
                    SocialRow(
                        row = row,
                        onChange = { updated ->
                            socials = socials.toMutableList().also { it[index] = updated }
                        },
                        onRemove = {
                            socials = socials.toMutableList().also { it.removeAt(index) }
                        }
                    )
                }

                // Notes Section
                Spacer(modifier = Modifier.height(16.dp))
                FormSectionTitle("NOTES")
                val notesOverLimit = notes.length > ContactSerialization.MAX_CONTACT_NOTES_CHARS
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    minLines = 3,
                    maxLines = 6,
                    placeholder = { Text("Add notes…", color = TextMuted, fontSize = 13.sp) },
                    shape = RoundedCornerShape(8.dp),
                    isError = notesOverLimit,
                    supportingText = if (notes.length > ContactSerialization.MAX_CONTACT_NOTES_CHARS * 4 / 5) {
                        {
                            Text(
                                "${notes.length} / ${ContactSerialization.MAX_CONTACT_NOTES_CHARS}",
                                color = if (notesOverLimit) Danger else TextMuted,
                                fontSize = 11.sp,
                            )
                        }
                    } else null,
                    modifier = Modifier.fillMaxWidth(),
                    colors = formTextFieldColors()
                )

                // The relationship sections, which are the detailed mode's
                // reason for existing.
                if (settings.isDetailedContacts) {
                    Spacer(modifier = Modifier.height(16.dp))
                    FormSectionTitle("RELATIONSHIP")
                    Spacer(modifier = Modifier.height(6.dp))
                    ContactProfileEditor(profile = profile, onChange = { profile = it })
                }

                // Deleting from the edit form, as the web client allows.
                if (onDelete != null && existingId != null) {
                    Spacer(modifier = Modifier.height(20.dp))
                    TextButton(
                        onClick = { showDeleteConfirm = true },
                        enabled = !isLoading,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, tint = Danger, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Delete contact", color = Danger, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val addressObj = if (street1.isNotBlank() || street2.isNotBlank() || locality.isNotBlank() ||
                        region.isNotBlank() || postcode.isNotBlank() || country.isNotBlank()
                    ) {
                        ContactAddress(
                            street1 = street1.trim().ifBlank { null },
                            street2 = street2.trim().ifBlank { null },
                            locality = locality.trim().ifBlank { null },
                            region = region.trim().ifBlank { null },
                            postcode = postcode.trim().ifBlank { null },
                            country = country.trim().ifBlank { null }
                        )
                    } else null

                    val draft = ContactDraft(
                        name = name.trim(),
                        nickname = nickname.trim().ifBlank { null },
                        pronouns = pronouns.trim().ifBlank { null },
                        emails = emails.filter { it.value.isNotBlank() },
                        phones = phones.filter { it.value.isNotBlank() },
                        address = addressObj,
                        work = work.filter { it.organization.isNotBlank() || !it.title.isNullOrBlank() }
                            .map { it.copy(organization = it.organization.trim(), title = it.title?.trim()?.ifBlank { null }) },
                        dates = dates.filter { it.date.isNotBlank() },
                        socials = socials.filter { it.handle.isNotBlank() },
                        notes = notes.trim().ifBlank { null },
                        avatar = avatar?.trim()?.ifBlank { null },
                        profile = profile.takeUnless { ContactProfileSerialization.isEmpty(it) },
                        addressBookId = addressBookId,
                        // Carried rather than defaulted: the form has no
                        // archive control, and this draft is what the save
                        // writes, so dropping it would restore the contact.
                        archived = initialDraft.archived,
                        createdAt = initialDraft.createdAt,
                        // The payload this card was parsed from, which the save
                        // merges onto so a property this build does not own
                        // survives the edit.
                        raw = initialDraft.raw,
                    )
                    onSave(draft, existingId)
                },
                enabled = name.isNotBlank() && notes.length <= ContactSerialization.MAX_CONTACT_NOTES_CHARS && !isLoading,
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                shape = RoundedCornerShape(8.dp)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Background, strokeWidth = 2.dp)
                } else {
                    Text(if (existingId != null) "Update contact" else "Save contact", fontWeight = FontWeight.SemiBold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextMuted)
            }
        }
    )

    if (showDeleteConfirm && onDelete != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = Panel,
            title = { Text("Delete contact?", color = TextPrimary, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "Are you sure you want to delete \"${name.trim().ifBlank { "this contact" }}\"? " +
                        "This action cannot be undone and will remove the contact from your encrypted vault.",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = androidx.compose.ui.graphics.Color.White),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Delete", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel", color = TextMuted)
                }
            }
        )
    }
}

/** Section heading with an "add row" action, as every repeating section has one. */
@Composable
private fun SectionHeader(title: String, addLabel: String, onAdd: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        FormSectionTitle(title)
        TextButton(onClick = onAdd) {
            Icon(Icons.Default.Add, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(addLabel, color = Accent, fontSize = 13.sp)
        }
    }
}

/**
 * One email or phone: its type, its value, and a label when the type is custom.
 *
 * The type is what JSContact stores as contexts and features, so leaving it
 * uneditable meant a contact's work address could never be marked as one, and a
 * custom label could not be set at all.
 */
@Composable
private fun ChannelRow(
    channel: ContactChannel,
    placeholder: String,
    keyboardType: KeyboardType,
    onChange: (ContactChannel) -> Unit,
    onRemove: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            KindDropdown(
                label = channelKindLabel(channel.kind, null),
                options = ChannelKind.entries.map { channelKindLabel(it, null) to it },
                onSelect = { kind ->
                    // Dropping a stale label keeps a hidden custom label from
                    // reappearing if the type is switched back.
                    onChange(channel.copy(kind = kind, label = if (kind == ChannelKind.CUSTOM) channel.label else null))
                },
                modifier = Modifier.width(104.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            OutlinedTextField(
                value = channel.value,
                onValueChange = { onChange(channel.copy(value = it)) },
                placeholder = { Text(placeholder, color = TextMuted, fontSize = 13.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.weight(1f),
                colors = formTextFieldColors()
            )
            IconButton(onClick = onRemove) {
                Icon(Icons.Default.Close, contentDescription = "Remove", tint = TextMuted, modifier = Modifier.size(18.dp))
            }
        }
        if (channel.kind == ChannelKind.CUSTOM) {
            OutlinedTextField(
                value = channel.label ?: "",
                onValueChange = { onChange(channel.copy(label = it)) },
                placeholder = { Text("Label", color = TextMuted, fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, end = 48.dp),
                colors = formTextFieldColors()
            )
        }
    }
}

@Composable
private fun WorkRow(
    row: ContactWork,
    onChange: (ContactWork) -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            OutlinedTextField(
                value = row.organization,
                onValueChange = { onChange(row.copy(organization = it)) },
                placeholder = { Text("Workplace", color = TextMuted, fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = formTextFieldColors()
            )
            OutlinedTextField(
                value = row.title ?: "",
                onValueChange = { onChange(row.copy(title = it)) },
                placeholder = { Text("Occupation", color = TextMuted, fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                colors = formTextFieldColors()
            )
        }
        IconButton(onClick = onRemove) {
            Icon(Icons.Default.Close, contentDescription = "Remove workplace", tint = TextMuted, modifier = Modifier.size(18.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateRow(
    row: ContactDate,
    onChange: (ContactDate) -> Unit,
    onRemove: () -> Unit,
) {
    var showPicker by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            KindDropdown(
                label = dateKindLabel(row.kind),
                options = ContactDateKind.entries.map { dateKindLabel(it) to it },
                onSelect = { kind ->
                    onChange(row.copy(kind = kind, label = if (kind == ContactDateKind.CUSTOM) row.label else null))
                },
                modifier = Modifier.width(126.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            OutlinedTextField(
                value = row.date,
                onValueChange = { onChange(row.copy(date = it)) },
                placeholder = { Text("YYYY-MM-DD", color = TextMuted, fontSize = 13.sp) },
                singleLine = true,
                trailingIcon = {
                    IconButton(onClick = { showPicker = true }) {
                        Icon(Icons.Default.Event, contentDescription = "Pick a date", tint = TextMuted, modifier = Modifier.size(18.dp))
                    }
                },
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.weight(1f),
                colors = formTextFieldColors()
            )
            IconButton(onClick = onRemove) {
                Icon(Icons.Default.Close, contentDescription = "Remove date", tint = TextMuted, modifier = Modifier.size(18.dp))
            }
        }
        if (row.kind == ContactDateKind.CUSTOM) {
            OutlinedTextField(
                value = row.label ?: "",
                onValueChange = { onChange(row.copy(label = it)) },
                placeholder = { Text("Label (e.g. Graduation)", color = TextMuted, fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, end = 48.dp),
                colors = formTextFieldColors()
            )
        }
    }

    if (showPicker) {
        val initialMillis = runCatching {
            LocalDate.parse(row.date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrNull()
        val state = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { millis ->
                        // The picker works in UTC, so read the date back in UTC or a
                        // negative local offset shifts it a day earlier.
                        val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        onChange(row.copy(date = picked.toString()))
                    }
                    showPicker = false
                }) {
                    Text("Select", color = Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) {
                    Text("Cancel", color = TextMuted)
                }
            },
            colors = DatePickerDefaults.colors(containerColor = Panel)
        ) {
            DatePicker(state = state)
        }
    }
}

@Composable
private fun SocialRow(
    row: ContactSocial,
    onChange: (ContactSocial) -> Unit,
    onRemove: () -> Unit,
) {
    var showSuggestions by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.weight(0.42f)) {
            OutlinedTextField(
                value = row.platform,
                onValueChange = { onChange(row.copy(platform = it)) },
                placeholder = { Text("Platform", color = TextMuted, fontSize = 12.sp) },
                singleLine = true,
                trailingIcon = {
                    IconButton(onClick = { showSuggestions = true }) {
                        Icon(Icons.Default.ArrowDropDown, contentDescription = "Platform suggestions", tint = TextMuted)
                    }
                },
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = formTextFieldColors()
            )
            DropdownMenu(
                expanded = showSuggestions,
                onDismissRequest = { showSuggestions = false },
                modifier = Modifier.background(Panel).border(1.dp, Line, RoundedCornerShape(8.dp))
            ) {
                SOCIAL_PLATFORM_SUGGESTIONS.forEach { platform ->
                    DropdownMenuItem(
                        text = { Text(platform, color = TextPrimary) },
                        onClick = {
                            onChange(row.copy(platform = platform))
                            showSuggestions = false
                        }
                    )
                }
            }
        }
        Spacer(modifier = Modifier.width(6.dp))
        OutlinedTextField(
            value = row.handle,
            onValueChange = { onChange(row.copy(handle = it)) },
            placeholder = { Text("@username", color = TextMuted, fontSize = 12.sp) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.weight(0.58f),
            colors = formTextFieldColors()
        )
        IconButton(onClick = onRemove) {
            Icon(Icons.Default.Close, contentDescription = "Remove social profile", tint = TextMuted, modifier = Modifier.size(18.dp))
        }
    }
}

/** Compact dropdown used for the channel and date type selectors. */
@Composable
private fun <T> KindDropdown(
    label: String,
    options: List<Pair<String, T>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        OutlinedCard(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.outlinedCardColors(containerColor = Background),
            border = androidx.compose.foundation.BorderStroke(1.dp, Line),
            shape = RoundedCornerShape(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 14.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(label, color = TextPrimary, fontSize = 13.sp, maxLines = 1)
                Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp))
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(Panel).border(1.dp, Line, RoundedCornerShape(8.dp))
        ) {
            options.forEach { (optionLabel, value) ->
                DropdownMenuItem(
                    text = { Text(optionLabel, color = TextPrimary) },
                    onClick = {
                        onSelect(value)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun FormSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        color = TextMuted,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.sp,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
    )
}

@Composable
private fun InputField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String? = null
) {
    Text(text = label, style = MaterialTheme.typography.bodySmall, color = TextMuted)
    Spacer(modifier = Modifier.height(4.dp))
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder?.let { { Text(it, color = TextMuted, fontSize = 13.sp) } },
        singleLine = true,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        colors = formTextFieldColors()
    )
}

@Composable
fun formTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = AccentDim,
    unfocusedBorderColor = Line,
    focusedContainerColor = Background,
    unfocusedContainerColor = Background,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary
)
