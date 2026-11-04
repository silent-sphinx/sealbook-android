package com.sealbook.app.ui.contacts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.PopupProperties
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

private fun channelKindLabel(kind: ChannelKind): String = when (kind) {
    ChannelKind.WORK -> "Work"
    ChannelKind.HOME -> "Home"
    ChannelKind.MOBILE -> "Mobile"
    ChannelKind.CUSTOM -> "Custom"
}

private fun dateKindLabel(kind: ContactDateKind): String = when (kind) {
    ContactDateKind.BIRTHDAY -> "Birthday"
    ContactDateKind.ANNIVERSARY -> "Anniversary"
    ContactDateKind.CUSTOM -> "Custom"
}

/** The form's fields, hoisted so the composer and the detail page's editor share them. */
class ContactFormState(private val initialDraft: ContactDraft) {
    var name by mutableStateOf(initialDraft.name)
    var nickname by mutableStateOf(initialDraft.nickname ?: "")
    var pronouns by mutableStateOf(initialDraft.pronouns ?: "")
    var addressBookId by mutableStateOf(initialDraft.addressBookId)

    var emails by mutableStateOf(initialDraft.emails.toList())
    var phones by mutableStateOf(initialDraft.phones.toList())
    var work by mutableStateOf(initialDraft.work.toList())

    var addresses by mutableStateOf(initialDraft.addresses.toList())

    var dates by mutableStateOf(initialDraft.dates.toList())
    var socials by mutableStateOf(initialDraft.socials.toList())
    var notes by mutableStateOf(initialDraft.notes ?: "")
    // Held whatever the contact mode is, and written back on save: switching to
    // basic hides these sections rather than dropping what is in them.
    var profile by mutableStateOf(initialDraft.profile ?: ContactProfile())

    var validationError by mutableStateOf<String?>(null)

    /**
     * [avatar] is passed in rather than held: the detail page edits the photo
     * from its header straight to the vault, so the form must save the live one.
     */
    fun toDraft(avatar: String? = initialDraft.avatar): ContactDraft {
        return ContactDraft(
            name = name.trim(),
            nickname = nickname.trim().ifBlank { null },
            pronouns = pronouns.trim().ifBlank { null },
            emails = emails.filter { it.value.isNotBlank() },
            phones = phones.filter { it.value.isNotBlank() },
            addresses = addresses.filter { it.lines.isNotEmpty() }.map { a ->
                fun clean(text: String?) = text?.trim()?.ifBlank { null }
                a.copy(
                    label = clean(a.label).takeIf { a.kind == ChannelKind.CUSTOM },
                    street1 = clean(a.street1),
                    street2 = clean(a.street2),
                    locality = clean(a.locality),
                    region = clean(a.region),
                    postcode = clean(a.postcode),
                    country = clean(a.country),
                )
            },
            work = work.filter { it.organization.isNotBlank() || !it.title.isNullOrBlank() }
                .map { it.copy(organization = it.organization.trim(), title = it.title?.trim()?.ifBlank { null }) },
            dates = dates.filter { it.date.isNotBlank() },
            socials = socials.filter { it.handle.isNotBlank() },
            notes = notes.trim().ifBlank { null },
            avatar = avatar?.trim()?.ifBlank { null },
            profile = profile.takeUnless { ContactProfileSerialization.isEmpty(it) },
            // `sealbook:attachments` is a key the save owns, so leaving these
            // out would delete them.
            attachments = initialDraft.attachments,
            addressBookId = addressBookId,
            // Carried rather than defaulted: the form has no archive control,
            // and dropping it would restore the contact.
            archived = initialDraft.archived,
            createdAt = initialDraft.createdAt,
            raw = initialDraft.raw,
        )
    }

    private val baseline = toDraft()

    val isDirty: Boolean
        get() = toDraft() != baseline

    /** Sets and returns the problem that stops a save, matching the web client's messages. */
    fun validate(): String? {
        val max = ContactSerialization.MAX_CONTACT_NOTES_CHARS
        val problem = when {
            name.isBlank() -> "Add a name to save this contact."
            notes.length > max ->
                "Notes hold %,d characters. Shorten by %,d, or move the rest to a note.".format(max, notes.length - max)
            else -> null
        }
        validationError = problem
        return problem
    }
}

@Composable
fun rememberContactFormState(key: Any, initialDraft: () -> ContactDraft): ContactFormState =
    remember(key) { ContactFormState(initialDraft()) }

/**
 * Adding a contact, as the web client's "New contact" modal: the same form the
 * detail page edits with, and Cancel and Add contact beneath it.
 */
@Composable
fun ContactFormDialog(
    initialDraft: ContactDraft,
    addressBooks: List<AddressBook>,
    isLoading: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onSave: (draft: ContactDraft) -> Unit,
) {
    val state = rememberContactFormState(Unit) { initialDraft }

    Dialog(
        onDismissRequest = { if (!isLoading) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Panel)
                .border(1.dp, Line, RoundedCornerShape(16.dp)),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "New contact",
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 18.sp,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss, enabled = !isLoading) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextMuted, modifier = Modifier.size(18.dp))
                }
            }
            HorizontalDivider(thickness = 1.dp, color = Line)

            ContactFormBody(state = state, addressBooks = addressBooks, modifier = Modifier.weight(1f))

            HorizontalDivider(thickness = 1.dp, color = Line)
            if (errorMessage != null) {
                Text(
                    errorMessage,
                    color = Danger,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !isLoading,
                    shape = RoundedCornerShape(8.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Line),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = Surface, contentColor = TextPrimary),
                    modifier = Modifier.weight(1f).height(42.dp),
                ) {
                    Text("Cancel", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
                Button(
                    onClick = { if (state.validate() == null) onSave(state.toDraft()) },
                    enabled = !isLoading,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                    modifier = Modifier.weight(1f).height(42.dp),
                ) {
                    Text(if (isLoading) "Please wait…" else "Add contact", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/**
 * The form itself, scrolling on its own with the validation strip pinned
 * beneath it, as the web client's `ContactForm`.
 */
@Composable
fun ContactFormBody(
    state: ContactFormState,
    addressBooks: List<AddressBook>,
    modifier: Modifier = Modifier,
) {
    val settings by AccountSettingsStore.settings.collectAsState()
    // Without detailed contacts, finished workplaces and departed addresses are
    // history: hidden here but kept on the draft.
    val detailed = settings.isDetailedContacts

    // A book deleted elsewhere while this form is open would leave the select
    // showing nothing and the save writing an id no book has.
    LaunchedEffect(addressBooks) {
        if (addressBooks.isNotEmpty() && addressBooks.none { it.id == state.addressBookId }) {
            state.addressBookId = (addressBooks.find { it.id == DEFAULT_ADDRESS_BOOK_ID } ?: addressBooks.first()).id
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp)
                .imePadding(),
        ) {
            FormSection("Identity", first = true) {
                if (addressBooks.isNotEmpty()) {
                    LabeledField("Address book") {
                        SelectField(
                            label = addressBooks.find { it.id == state.addressBookId }?.name ?: DEFAULT_ADDRESS_BOOK_NAME,
                            options = addressBooks.map { it.name to it.id },
                            onSelect = { state.addressBookId = it },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }
                LabeledField("Full name") {
                    FormField(value = state.name, onValueChange = { state.name = it; state.validationError = null })
                }
                Spacer(Modifier.height(12.dp))
                LabeledField("Nickname") {
                    FormField(value = state.nickname, onValueChange = { state.nickname = it })
                }
                Spacer(Modifier.height(12.dp))
                LabeledField("Pronouns") {
                    FormField(value = state.pronouns, onValueChange = { state.pronouns = it }, placeholder = "e.g. they/them")
                }
            }

            FormSection("Emails") {
                ChannelList(
                    channels = state.emails,
                    placeholder = "Email",
                    keyboardType = KeyboardType.Email,
                    addLabel = "Email",
                    newChannel = { ContactChannel(kind = ChannelKind.HOME) },
                    onChange = { state.emails = it },
                )
            }

            FormSection("Phones") {
                ChannelList(
                    channels = state.phones,
                    placeholder = "Phone",
                    keyboardType = KeyboardType.Phone,
                    addLabel = "Phone",
                    newChannel = { ContactChannel(kind = ChannelKind.MOBILE) },
                    onChange = { state.phones = it },
                )
            }

            FormSection("Dates") {
                RowList(
                    rows = state.dates,
                    addLabel = "Date",
                    onAdd = { state.dates = state.dates + ContactDate(kind = ContactDateKind.BIRTHDAY) },
                ) { row ->
                    DateRow(
                        row = row,
                        onChange = { updated -> state.dates = state.dates.map { if (it.id == row.id) updated else it } },
                        onRemove = { state.dates = state.dates.filter { it.id != row.id } },
                    )
                }
            }

            FormSection("Social Profiles") {
                RowList(
                    rows = state.socials,
                    addLabel = "Social Profile",
                    onAdd = { state.socials = state.socials + ContactSocial() },
                ) { row ->
                    SocialRow(
                        row = row,
                        onChange = { updated -> state.socials = state.socials.map { if (it.id == row.id) updated else it } },
                        onRemove = { state.socials = state.socials.filter { it.id != row.id } },
                    )
                }
            }

            FormSection("Addresses") {
                RowList(
                    rows = state.addresses.filter { detailed || it.isOngoing },
                    addLabel = "Address",
                    onAdd = {
                        val kind = if (state.addresses.isEmpty()) ChannelKind.HOME else ChannelKind.WORK
                        state.addresses = state.addresses + ContactAddress(kind = kind)
                    },
                ) { row ->
                    AddressRow(
                        row = row,
                        detailed = detailed,
                        onChange = { updated -> state.addresses = state.addresses.map { if (it.id == row.id) updated else it } },
                        onRemove = { state.addresses = state.addresses.filter { it.id != row.id } },
                    )
                }
            }

            FormSection("Workplace") {
                RowList(
                    rows = state.work.filter { detailed || it.isOngoing },
                    addLabel = "Workplace",
                    onAdd = { state.work = state.work + ContactWork() },
                ) { row ->
                    WorkRow(
                        row = row,
                        detailed = detailed,
                        onChange = { updated -> state.work = state.work.map { if (it.id == row.id) updated else it } },
                        onRemove = { state.work = state.work.filter { it.id != row.id } },
                    )
                }
            }

            FormSection("Notes") {
                FormField(
                    value = state.notes,
                    onValueChange = { state.notes = it; state.validationError = null },
                    placeholder = "Add notes, context, or meeting reminders…",
                    singleLine = false,
                    minHeight = 88.dp,
                )
                NotesCounter(length = state.notes.length, detailed = settings.isDetailedContacts)
            }

            if (settings.isDetailedContacts) {
                FormSection("Relationship") {
                    ContactProfileEditor(profile = state.profile, onChange = { state.profile = it })
                }
            }
        }

        state.validationError?.let { problem ->
            Text(
                problem,
                color = Danger,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Danger.copy(alpha = 0.1f))
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }
    }
}

/** Appears only as the field fills up: a counter on an empty box reads as a target. */
@Composable
private fun NotesCounter(length: Int, detailed: Boolean) {
    val max = ContactSerialization.MAX_CONTACT_NOTES_CHARS
    if (length <= max * 4 / 5) return
    val over = length > max
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            if (over && !detailed) "Keeping history on people? Turn on detailed contacts in Settings." else "",
            color = TextMuted,
            fontSize = 11.sp,
            modifier = Modifier.weight(1f),
        )
        Text("%,d / %,d".format(length, max), color = if (over) Danger else TextMuted, fontSize = 11.sp)
    }
}

@Composable
private fun FormSection(
    title: String,
    first: Boolean = false,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (!first) {
            Spacer(Modifier.height(24.dp))
            HorizontalDivider(thickness = 1.dp, color = Line)
            Spacer(Modifier.height(20.dp))
        }
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(14.dp)
                    .background(Accent.copy(alpha = 0.4f))
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = title.uppercase(),
                color = TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.5.sp,
                modifier = Modifier.weight(1f),
            )
            action?.invoke()
        }
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun LabeledField(label: String, field: @Composable () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, color = TextMuted, fontSize = 14.sp)
        Spacer(Modifier.height(6.dp))
        field()
    }
}

/** A 40dp text box in the web client's field style, which a Material text field cannot shrink to. */
@Composable
private fun FormField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    minHeight: Dp = 40.dp,
    trailing: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(8.dp)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = singleLine,
        textStyle = TextStyle(color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp),
        cursorBrush = SolidColor(Accent),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        interactionSource = interaction,
        modifier = modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = minHeight)
                    .clip(shape)
                    .background(Background)
                    .border(1.dp, if (focused) AccentDim else Line, shape)
                    .padding(start = 12.dp, end = if (trailing != null) 4.dp else 12.dp),
                verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = if (singleLine) 8.dp else 10.dp),
                ) {
                    if (value.isEmpty() && placeholder != null) {
                        Text(placeholder, color = TextMuted.copy(alpha = 0.7f), fontSize = 14.sp, lineHeight = 20.sp)
                    }
                    inner()
                }
                trailing?.invoke()
            }
        },
    )
}

/** A select in the field style, for the address book and the row types. */
@Composable
private fun <T> SelectField(
    label: String,
    options: List<Pair<String, T>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .clip(shape)
                .background(Background)
                .border(1.dp, if (expanded) AccentDim else Line, shape)
                .clickable { expanded = true }
                .padding(start = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = TextPrimary, fontSize = 14.sp, maxLines = 1, modifier = Modifier.weight(1f))
            Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = Elevated,
        ) {
            options.forEach { (optionLabel, value) ->
                DropdownMenuItem(
                    text = { Text(optionLabel, color = TextPrimary, fontSize = 14.sp) },
                    onClick = {
                        onSelect(value)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun RemoveButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.Close, contentDescription = label, tint = TextMuted, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun AddLink(label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Add, contentDescription = null, tint = TextMuted, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = TextMuted, fontSize = 14.sp)
    }
}

@Composable
private fun <T> RowList(
    rows: List<T>,
    addLabel: String,
    onAdd: () -> Unit,
    row: @Composable (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        rows.forEach { row(it) }
        AddLink(addLabel, onClick = onAdd)
    }
}

/** Emails or phones: each row's type, value, and a label when the type is custom. */
@Composable
private fun ChannelList(
    channels: List<ContactChannel>,
    placeholder: String,
    keyboardType: KeyboardType,
    addLabel: String,
    newChannel: () -> ContactChannel,
    onChange: (List<ContactChannel>) -> Unit,
) {
    fun update(id: String, transform: (ContactChannel) -> ContactChannel) =
        onChange(channels.map { if (it.id == id) transform(it) else it })

    RowList(rows = channels, addLabel = addLabel, onAdd = { onChange(channels + newChannel()) }) { channel ->
        Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
            SelectField(
                label = channelKindLabel(channel.kind),
                options = ChannelKind.entries.map { channelKindLabel(it) to it },
                onSelect = { kind ->
                    // Dropping a stale label keeps a hidden custom label from
                    // reappearing if the type is switched back.
                    update(channel.id) { it.copy(kind = kind, label = if (kind == ChannelKind.CUSTOM) it.label else null) }
                },
                modifier = Modifier.width(92.dp),
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FormField(
                    value = channel.value,
                    onValueChange = { v -> update(channel.id) { it.copy(value = v) } },
                    placeholder = placeholder,
                    keyboardType = keyboardType,
                )
                if (channel.kind == ChannelKind.CUSTOM) {
                    FormField(
                        value = channel.label ?: "",
                        onValueChange = { v -> update(channel.id) { it.copy(label = v) } },
                        placeholder = "Label",
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            RemoveButton("Remove ${placeholder.lowercase()}") { onChange(channels.filter { it.id != channel.id }) }
        }
    }
}

private val ADDRESS_KINDS = listOf(ChannelKind.HOME, ChannelKind.WORK, ChannelKind.CUSTOM)

/** One postal address: its type, a label when custom, and the six lines. */
@Composable
private fun AddressRow(
    row: ContactAddress,
    detailed: Boolean,
    onChange: (ContactAddress) -> Unit,
    onRemove: () -> Unit,
) {
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
                SelectField(
                    label = channelKindLabel(row.kind),
                    options = ADDRESS_KINDS.map { channelKindLabel(it) to it },
                    onSelect = { kind ->
                        onChange(row.copy(kind = kind, label = if (kind == ChannelKind.CUSTOM) row.label else null))
                    },
                    modifier = Modifier.width(92.dp),
                )
                if (row.kind == ChannelKind.CUSTOM) {
                    Spacer(Modifier.width(8.dp))
                    FormField(
                        value = row.label ?: "",
                        onValueChange = { onChange(row.copy(label = it)) },
                        placeholder = "Label",
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            FormField(row.street1 ?: "", { onChange(row.copy(street1 = it)) }, placeholder = "Street line 1")
            FormField(row.street2 ?: "", { onChange(row.copy(street2 = it)) }, placeholder = "Street line 2")
            FormField(row.locality ?: "", { onChange(row.copy(locality = it)) }, placeholder = "City / town")
            FormField(row.region ?: "", { onChange(row.copy(region = it)) }, placeholder = "Region / state / province")
            FormField(row.postcode ?: "", { onChange(row.copy(postcode = it)) }, placeholder = "Postal code")
            FormField(row.country ?: "", { onChange(row.copy(country = it)) }, placeholder = "Country")
            if (detailed) {
                PeriodFields(
                    period = row,
                    startLabel = "Moved in",
                    endLabel = "Departed",
                    currentLabel = "Current address",
                    onChange = { start, end, current -> onChange(row.copy(start = start, end = end, current = current)) },
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        RemoveButton("Remove address", onRemove)
    }
}

@Composable
private fun WorkRow(
    row: ContactWork,
    detailed: Boolean,
    onChange: (ContactWork) -> Unit,
    onRemove: () -> Unit,
) {
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FormField(row.organization, { onChange(row.copy(organization = it)) }, placeholder = "Workplace")
            FormField(row.title ?: "", { onChange(row.copy(title = it)) }, placeholder = "Occupation")
            if (detailed) {
                PeriodFields(
                    period = row,
                    startLabel = "Started",
                    endLabel = "Finished",
                    currentLabel = "Current workplace",
                    onChange = { start, end, current -> onChange(row.copy(start = start, end = end, current = current)) },
                )
                FormField(row.note ?: "", { onChange(row.copy(note = it.ifBlank { null })) }, placeholder = "Note (optional)")
            }
        }
        Spacer(Modifier.width(8.dp))
        RemoveButton("Remove workplace", onRemove)
    }
}

/**
 * Start and end as partial dates, with a toggle that marks the row current.
 * Turning it on clears the end, as core drops an end set alongside current.
 */
@Composable
private fun PeriodFields(
    period: Period,
    startLabel: String,
    endLabel: String,
    currentLabel: String,
    onChange: (start: String?, end: String?, current: Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillInput(
                label = startLabel,
                value = period.start ?: "",
                onValueChange = { onChange(it.trim().ifBlank { null }, period.end, period.current) },
                placeholder = "YYYY-MM",
                modifier = Modifier.weight(1f),
            )
            if (!period.current) {
                PillInput(
                    label = endLabel,
                    value = period.end ?: "",
                    onValueChange = { onChange(period.start, it.trim().ifBlank { null }, false) },
                    placeholder = "YYYY-MM",
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .border(1.dp, if (period.current) AccentDim else Line, RoundedCornerShape(8.dp))
                .background(if (period.current) Accent.copy(alpha = 0.1f) else Background)
                .clickable { onChange(period.start, null, !period.current) }
                .height(36.dp)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Checkbox(
                checked = period.current,
                onCheckedChange = null,
                colors = CheckboxDefaults.colors(checkedColor = Accent),
                modifier = Modifier.size(18.dp),
            )
            Text(currentLabel, color = if (period.current) TextPrimary else TextMuted, fontSize = 13.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateRow(row: ContactDate, onChange: (ContactDate) -> Unit, onRemove: () -> Unit) {
    var showPicker by remember { mutableStateOf(false) }

    Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
        SelectField(
            label = dateKindLabel(row.kind),
            options = ContactDateKind.entries.map { dateKindLabel(it) to it },
            onSelect = { kind -> onChange(row.copy(kind = kind, label = if (kind == ContactDateKind.CUSTOM) row.label else null)) },
            modifier = Modifier.width(118.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val shape = RoundedCornerShape(8.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(shape)
                    .background(Background)
                    .border(1.dp, if (showPicker) AccentDim else Line, shape)
                    .clickable { showPicker = true }
                    .padding(start = 12.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (row.date.isBlank()) "Pick a date" else ContactProfileSerialization.formatFieldDate(row.date),
                    color = if (row.date.isBlank()) TextMuted.copy(alpha = 0.7f) else TextPrimary,
                    fontSize = 14.sp,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.Default.Event, contentDescription = "Pick a date", tint = TextMuted, modifier = Modifier.size(16.dp))
            }
            if (row.kind == ContactDateKind.CUSTOM) {
                FormField(row.label ?: "", { onChange(row.copy(label = it)) }, placeholder = "Label (e.g. Graduation)")
            }
        }
        Spacer(Modifier.width(8.dp))
        RemoveButton("Remove date", onRemove)
    }

    if (showPicker) {
        val initialMillis = runCatching {
            LocalDate.parse(row.date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrNull()
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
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
            DatePicker(state = pickerState)
        }
    }
}

@Composable
private fun SocialRow(row: ContactSocial, onChange: (ContactSocial) -> Unit, onRemove: () -> Unit) {
    var showSuggestions by remember { mutableStateOf(false) }
    var filterSuggestions by remember { mutableStateOf(false) }
    val query = row.platform.trim()
    val suggestions = if (filterSuggestions && query.isNotEmpty()) {
        SOCIAL_PLATFORM_SUGGESTIONS.filter {
            it.contains(query, ignoreCase = true) && !it.equals(query, ignoreCase = true)
        }
    } else {
        SOCIAL_PLATFORM_SUGGESTIONS
    }

    Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box {
                FormField(
                    value = row.platform,
                    onValueChange = {
                        onChange(row.copy(platform = it))
                        filterSuggestions = true
                        showSuggestions = true
                    },
                    placeholder = "Platform",
                    trailing = {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    filterSuggestions = false
                                    showSuggestions = true
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Default.ArrowDropDown, contentDescription = "Platform suggestions", tint = TextMuted, modifier = Modifier.size(18.dp))
                        }
                    },
                )
                DropdownMenu(
                    expanded = showSuggestions && suggestions.isNotEmpty(),
                    onDismissRequest = { showSuggestions = false },
                    containerColor = Elevated,
                    properties = PopupProperties(focusable = false),
                ) {
                    suggestions.forEach { platform ->
                        DropdownMenuItem(
                            text = { Text(platform, color = TextPrimary, fontSize = 14.sp) },
                            onClick = {
                                onChange(row.copy(platform = platform))
                                showSuggestions = false
                            },
                        )
                    }
                }
            }
            FormField(row.handle, { onChange(row.copy(handle = it)) }, placeholder = "Username or handle")
        }
        Spacer(Modifier.width(8.dp))
        RemoveButton("Remove social profile", onRemove)
    }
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
