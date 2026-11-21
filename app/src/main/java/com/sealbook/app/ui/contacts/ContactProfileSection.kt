package com.sealbook.app.ui.contacts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.sealbook.app.ui.components.sealbookFieldColors
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.contact.ContactProfileSerialization
import com.sealbook.app.data.model.*
import com.sealbook.app.ui.components.SectionLabel
import com.sealbook.app.ui.theme.*

private const val MAX_PROFILE_ENTRIES = 50

/**
 * The relationship half of a contact: how you met, interests, pets, family and
 * the rest.
 *
 * Shown only when the account's contact mode is detailed, but edited into the
 * same `sealbook:profile` property the web client writes, and kept on save
 * whatever the mode is: switching back to basic hides these sections rather
 * than dropping what is in them.
 */
@Composable
fun ContactProfileEditor(
    profile: ContactProfile,
    onChange: (ContactProfile) -> Unit,
) {
    var shown by remember {
        mutableStateOf(ProfileSection.entries.filter { !ContactProfileSerialization.sectionIsEmpty(profile, it) })
    }
    var picking by remember { mutableStateOf(false) }

    val ordered = ProfileSection.entries.filter { it in shown }
    val available = ProfileSection.entries.filter { it !in shown }

    fun addSection(section: ProfileSection) {
        shown = shown + section
        picking = false
        when (section) {
            // Interests, music and food add themselves via their tag input's
            // own text field, so there's nothing to seed here.
            ProfileSection.HOW_WE_MET, ProfileSection.INTERESTS, ProfileSection.MUSIC, ProfileSection.FOOD -> Unit
            ProfileSection.PETS -> onChange(profile.copy(pets = profile.pets + ContactPet()))
            ProfileSection.RELATIONSHIPS -> onChange(profile.copy(relationships = profile.relationships + ContactRelationship()))
            ProfileSection.TIMELINE -> onChange(profile.copy(timeline = profile.timeline + ContactLifeEvent()))
            ProfileSection.FAMILY -> onChange(profile.copy(family = profile.family + ContactPerson()))
            ProfileSection.FRIENDS -> onChange(profile.copy(friends = profile.friends + ContactPerson()))
            ProfileSection.COLLEAGUES -> onChange(profile.copy(colleagues = profile.colleagues + ContactPerson()))
        }
    }

    fun removeSection(section: ProfileSection) {
        shown = shown.filter { it != section }
        when (section) {
            ProfileSection.HOW_WE_MET -> onChange(profile.copy(howWeMet = null))
            ProfileSection.INTERESTS -> onChange(profile.copy(interests = emptyList()))
            ProfileSection.MUSIC -> onChange(profile.copy(music = emptyList()))
            ProfileSection.FOOD -> onChange(profile.copy(food = emptyList()))
            ProfileSection.PETS -> onChange(profile.copy(pets = emptyList()))
            ProfileSection.RELATIONSHIPS -> onChange(profile.copy(relationships = emptyList()))
            ProfileSection.TIMELINE -> onChange(profile.copy(timeline = emptyList()))
            ProfileSection.FAMILY -> onChange(profile.copy(family = emptyList()))
            ProfileSection.FRIENDS -> onChange(profile.copy(friends = emptyList()))
            ProfileSection.COLLEAGUES -> onChange(profile.copy(colleagues = emptyList()))
        }
    }

    fun addEntry(section: ProfileSection) {
        when (section) {
            // Hidden from the header's add pill; see addSection above.
            ProfileSection.HOW_WE_MET, ProfileSection.INTERESTS, ProfileSection.MUSIC, ProfileSection.FOOD -> Unit
            ProfileSection.PETS -> onChange(profile.copy(pets = profile.pets + ContactPet()))
            ProfileSection.RELATIONSHIPS -> onChange(profile.copy(relationships = profile.relationships + ContactRelationship()))
            ProfileSection.TIMELINE -> onChange(profile.copy(timeline = profile.timeline + ContactLifeEvent()))
            ProfileSection.FAMILY -> onChange(profile.copy(family = profile.family + ContactPerson()))
            ProfileSection.FRIENDS -> onChange(profile.copy(friends = profile.friends + ContactPerson()))
            ProfileSection.COLLEAGUES -> onChange(profile.copy(colleagues = profile.colleagues + ContactPerson()))
        }
    }

    fun sectionCount(section: ProfileSection): Int = when (section) {
        ProfileSection.HOW_WE_MET -> 0
        ProfileSection.INTERESTS -> profile.interests.size
        ProfileSection.MUSIC -> profile.music.size
        ProfileSection.FOOD -> profile.food.size
        ProfileSection.PETS -> profile.pets.size
        ProfileSection.RELATIONSHIPS -> profile.relationships.size
        ProfileSection.TIMELINE -> profile.timeline.size
        ProfileSection.FAMILY -> profile.family.size
        ProfileSection.FRIENDS -> profile.friends.size
        ProfileSection.COLLEAGUES -> profile.colleagues.size
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        ordered.forEachIndexed { index, section ->
            if (index > 0) HorizontalDivider(color = Line.copy(alpha = 0.6f))
            ProfileSectionHeader(
                title = section.label,
                onAdd = if (section == ProfileSection.HOW_WE_MET ||
                    section == ProfileSection.INTERESTS ||
                    section == ProfileSection.MUSIC ||
                    section == ProfileSection.FOOD
                ) null else { -> addEntry(section) },
                addDisabled = sectionCount(section) >= MAX_PROFILE_ENTRIES,
                onRemove = { removeSection(section) },
            )
            SectionBody(section = section, profile = profile, onChange = onChange)
            Spacer(Modifier.height(12.dp))
        }

        profile.custom.forEach { cs ->
            HorizontalDivider(color = Line.copy(alpha = 0.6f))
            ProfileSectionHeader(
                title = "Custom section",
                onRemove = { onChange(profile.copy(custom = profile.custom.filter { it.id != cs.id })) },
            )
            CustomSectionBodyEditor(cs) { updated ->
                onChange(profile.copy(custom = profile.custom.map { if (it.id == cs.id) updated else it }))
            }
            Spacer(Modifier.height(12.dp))
        }

        HorizontalDivider(color = Line, modifier = Modifier.padding(top = 8.dp))
        Box(modifier = Modifier.padding(top = 4.dp)) {
            TextButton(onClick = { picking = !picking }) {
                Icon(Icons.Default.Add, contentDescription = null, tint = Accent, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add section", color = Accent, fontSize = FontSize.Caption)
            }
            DropdownMenu(
                expanded = picking,
                onDismissRequest = { picking = false },
                containerColor = Elevated,
            ) {
                available.forEach { section ->
                    DropdownMenuItem(
                        text = { Text(section.label, color = TextPrimary, fontSize = FontSize.Body) },
                        onClick = { addSection(section) },
                    )
                }
                if (available.isNotEmpty()) {
                    HorizontalDivider(color = Line.copy(alpha = 0.4f))
                }
                DropdownMenuItem(
                    text = { Text("Custom section…", color = TextPrimary, fontSize = FontSize.Body) },
                    onClick = {
                        picking = false
                        onChange(profile.copy(custom = profile.custom + ContactCustomSection()))
                    },
                )
            }
        }
    }
}

@Composable
private fun ProfileSectionHeader(
    title: String,
    onAdd: (() -> Unit)? = null,
    addDisabled: Boolean = false,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionLabel(title, Modifier.weight(1f))
        SectionActions(onAdd = onAdd, addDisabled = addDisabled, onRemove = onRemove)
    }
}

@Composable
private fun SectionActions(
    onAdd: (() -> Unit)?,
    addDisabled: Boolean,
    onRemove: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onAdd != null) {
            ActionPill(
                label = "Add",
                color = Accent,
                onClick = onAdd,
                enabled = !addDisabled,
                leadingIcon = {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = null,
                        tint = Accent.copy(alpha = if (addDisabled) 0.4f else 1f),
                        modifier = Modifier.size(11.dp),
                    )
                },
            )
        }
        ActionPill(label = "Remove", color = Danger, onClick = onRemove)
    }
}

@Composable
private fun ActionPill(
    label: String,
    color: Color,
    onClick: () -> Unit,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .clip(Radius.Full)
            .border(1.dp, color.copy(alpha = if (enabled) 0.3f else 0.12f), Radius.Full)
            .background(color.copy(alpha = if (enabled) 0.1f else 0.04f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        leadingIcon?.invoke()
        Text(
            text = label,
            color = color.copy(alpha = if (enabled) 1f else 0.4f),
            fontSize = FontSize.Caption,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
internal fun PillInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    Row(
        modifier = modifier
            .height(40.dp)
            .fillMaxWidth()
            .clip(Radius.Md)
            .border(1.dp, if (focused) AccentDim else Line, Radius.Md)
            .background(Background),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label.uppercase(),
            color = TextMuted.copy(alpha = 0.8f),
            fontSize = FontSize.Caption,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
            modifier = Modifier
                .padding(start = 6.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Surface)
                .padding(horizontal = 7.dp, vertical = 3.dp),
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            interactionSource = interactionSource,
            singleLine = true,
            textStyle = TextStyle(color = TextPrimary, fontSize = FontSize.Body),
            cursorBrush = SolidColor(Accent),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(placeholder, color = TextMuted.copy(alpha = 0.7f), fontSize = FontSize.Body)
                    }
                    inner()
                }
            },
        )
    }
}

private fun <T> List<T>.updateAt(index: Int, transform: T.() -> T): List<T> =
    mapIndexed { i, item -> if (i == index) item.transform() else item }

@Composable
private fun SectionBody(
    section: ProfileSection,
    profile: ContactProfile,
    onChange: (ContactProfile) -> Unit,
) {
    when (section) {
        ProfileSection.HOW_WE_MET -> ProfileField(
            value = profile.howWeMet ?: "",
            onValueChange = { onChange(profile.copy(howWeMet = it.ifBlank { null })) },
            placeholder = "Where you met, who introduced you, what you talked about…",
            singleLine = false,
        )
        ProfileSection.INTERESTS -> TagsInputEditor(
            rows = profile.interests,
            placeholder = "e.g. Rock climbing",
            onChange = { onChange(profile.copy(interests = it)) },
        )
        ProfileSection.MUSIC -> TagsInputEditor(
            rows = profile.music,
            placeholder = "e.g. Talking Heads",
            onChange = { onChange(profile.copy(music = it)) },
        )
        ProfileSection.FOOD -> FoodPillsEditor(
            rows = profile.food,
            onChange = { onChange(profile.copy(food = it)) },
        )
        ProfileSection.PETS -> PetRowsEditor(
            rows = profile.pets,
            onChange = { onChange(profile.copy(pets = it)) },
        )
        ProfileSection.RELATIONSHIPS -> RelationshipRowsEditor(
            rows = profile.relationships,
            onChange = { onChange(profile.copy(relationships = it)) },
        )
        ProfileSection.TIMELINE -> TimelineRowsEditor(
            rows = profile.timeline,
            onChange = { onChange(profile.copy(timeline = it)) },
        )
        ProfileSection.FAMILY -> PeopleRowsEditor(
            rows = profile.family,
            showRelation = true,
            onChange = { onChange(profile.copy(family = it)) },
        )
        ProfileSection.FRIENDS -> PeopleRowsEditor(
            rows = profile.friends,
            showRelation = false,
            onChange = { onChange(profile.copy(friends = it)) },
        )
        ProfileSection.COLLEAGUES -> PeopleRowsEditor(
            rows = profile.colleagues,
            showRelation = false,
            onChange = { onChange(profile.copy(colleagues = it)) },
        )
    }
}

@Composable
private fun ProfileField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    singleLine: Boolean = true,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder, color = TextMuted, fontSize = FontSize.Caption) },
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        textStyle = TextStyle(fontSize = FontSize.Body),
        colors = sealbookFieldColors(),
        shape = Radius.Md,
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun RowRemoveButton(label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.Default.Close, contentDescription = label, tint = Danger, modifier = Modifier.size(16.dp))
    }
}

/**
 * A type-and-Enter tag field: existing entries sit as removable chips in a
 * wrapping row, in front of a text input that commits on Enter/Done or on
 * losing focus. Replaces a stacked list of single-value rows, since each
 * entry here is just a word or two rather than something that needs its own
 * line.
 */
@Composable
private fun TagsInputEditor(
    rows: List<ContactTag>,
    placeholder: String,
    onChange: (List<ContactTag>) -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    val atCap = rows.size >= MAX_PROFILE_ENTRIES
    val focusRequester = remember { FocusRequester() }
    val tapInteractionSource = remember { MutableInteractionSource() }

    fun commit() {
        val value = draft.trim()
        draft = ""
        if (value.isEmpty() || atCap) return
        onChange(rows + ContactTag(value = value))
    }

    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Radius.Md)
            .border(1.dp, Line, Radius.Md)
            .background(Background)
            .clickable(
                interactionSource = tapInteractionSource,
                indication = null,
                enabled = !atCap,
            ) { focusRequester.requestFocus() }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        rows.forEach { tag ->
            TagChip(text = tag.value, modifier = Modifier.align(Alignment.CenterVertically)) {
                onChange(rows.filter { it.id != tag.id })
            }
        }
        BasicTextField(
            value = draft,
            onValueChange = { draft = it },
            enabled = !atCap,
            singleLine = true,
            textStyle = TextStyle(color = TextPrimary, fontSize = FontSize.Body),
            cursorBrush = SolidColor(Accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { commit() }),
            modifier = Modifier
                .align(Alignment.CenterVertically)
                .weight(1f)
                .widthIn(min = 96.dp)
                .focusRequester(focusRequester)
                .onFocusChanged { if (!it.isFocused) commit() }
                .onKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown &&
                        event.key == Key.Backspace &&
                        draft.isEmpty() &&
                        rows.isNotEmpty()
                    ) {
                        onChange(rows.dropLast(1))
                        true
                    } else {
                        false
                    }
                },
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (draft.isEmpty() && rows.isEmpty()) {
                        Text(
                            text = if (atCap) "Up to $MAX_PROFILE_ENTRIES entries" else placeholder,
                            color = TextMuted.copy(alpha = 0.7f),
                            fontSize = FontSize.Body,
                        )
                    }
                    inner()
                }
            },
        )
    }
}

@Composable
private fun TagChip(text: String, modifier: Modifier = Modifier, onRemove: () -> Unit) {
    Row(
        modifier = modifier
            .clip(Radius.Sm)
            .border(1.dp, Line, Radius.Sm)
            .background(Surface.copy(alpha = 0.5f))
            .padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(text = text, color = TextPrimary, fontSize = FontSize.Caption)
        IconButton(onClick = onRemove) {
            Icon(
                Icons.Default.Close,
                contentDescription = "Remove $text",
                tint = TextMuted,
                modifier = Modifier.size(12.dp),
            )
        }
    }
}

/**
 * Food likes and dislikes as two type-and-Enter pill inputs, one green, one
 * red, instead of a stacked list of polarity-dropdown rows. A per-entry note
 * no longer has anywhere to live here, so an existing note rides along
 * unedited until that entry is removed, and new entries carry none.
 */
@Composable
private fun FoodPillsEditor(
    rows: List<ContactFood>,
    onChange: (List<ContactFood>) -> Unit,
) {
    val atCap = rows.size >= MAX_PROFILE_ENTRIES

    fun commit(polarity: FoodPolarity, value: String) {
        val text = value.trim()
        if (text.isEmpty() || atCap) return
        onChange(rows + ContactFood(polarity = polarity, value = text))
    }

    fun remove(id: String) {
        onChange(rows.filter { it.id != id })
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FoodPolarityGroup(
            label = "Likes",
            color = Success,
            rows = rows.filter { it.polarity == FoodPolarity.LIKE },
            atCap = atCap,
            placeholder = "e.g. Coriander",
            onCommit = { commit(FoodPolarity.LIKE, it) },
            onRemove = ::remove,
        )
        FoodPolarityGroup(
            label = "Dislikes",
            color = Danger,
            rows = rows.filter { it.polarity == FoodPolarity.DISLIKE },
            atCap = atCap,
            placeholder = "e.g. Oysters",
            onCommit = { commit(FoodPolarity.DISLIKE, it) },
            onRemove = ::remove,
        )
    }
}

@Composable
private fun FoodPolarityGroup(
    label: String,
    color: Color,
    rows: List<ContactFood>,
    atCap: Boolean,
    placeholder: String,
    onCommit: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val tapInteractionSource = remember { MutableInteractionSource() }

    fun commit() {
        val value = draft
        draft = ""
        onCommit(value)
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label.uppercase(),
            color = TextMuted.copy(alpha = 0.8f),
            fontSize = FontSize.Caption,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp,
        )
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .clip(Radius.Md)
                .border(1.dp, Line, Radius.Md)
                .background(Background)
                .clickable(
                    interactionSource = tapInteractionSource,
                    indication = null,
                    enabled = !atCap,
                ) { focusRequester.requestFocus() }
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            rows.forEach { row ->
                FoodChip(text = row.value, color = color, modifier = Modifier.align(Alignment.CenterVertically)) {
                    onRemove(row.id)
                }
            }
            BasicTextField(
                value = draft,
                onValueChange = { draft = it },
                enabled = !atCap,
                singleLine = true,
                textStyle = TextStyle(color = TextPrimary, fontSize = FontSize.Body),
                cursorBrush = SolidColor(Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { commit() }),
                modifier = Modifier
                    .align(Alignment.CenterVertically)
                    .weight(1f)
                    .widthIn(min = 96.dp)
                    .focusRequester(focusRequester)
                    .onFocusChanged { if (!it.isFocused) commit() }
                    .onKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown &&
                            event.key == Key.Backspace &&
                            draft.isEmpty() &&
                            rows.isNotEmpty()
                        ) {
                            onRemove(rows.last().id)
                            true
                        } else {
                            false
                        }
                    },
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (draft.isEmpty() && rows.isEmpty()) {
                            Text(
                                text = if (atCap) "Up to $MAX_PROFILE_ENTRIES entries" else placeholder,
                                color = TextMuted.copy(alpha = 0.7f),
                                fontSize = FontSize.Body,
                            )
                        }
                        inner()
                    }
                },
            )
        }
    }
}

@Composable
private fun FoodChip(text: String, color: Color, modifier: Modifier = Modifier, onRemove: () -> Unit) {
    Row(
        modifier = modifier
            .clip(Radius.Sm)
            .border(1.dp, color.copy(alpha = 0.3f), Radius.Sm)
            .background(color.copy(alpha = 0.1f))
            .padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(text = text, color = color, fontSize = FontSize.Caption)
        IconButton(onClick = onRemove) {
            Icon(
                Icons.Default.Close,
                contentDescription = "Remove $text",
                tint = TextMuted,
                modifier = Modifier.size(12.dp),
            )
        }
    }
}

@Composable
private fun PetRowsEditor(
    rows: List<ContactPet>,
    onChange: (List<ContactPet>) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEachIndexed { index, row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProfileField(
                            value = row.name,
                            onValueChange = { onChange(rows.updateAt(index) { copy(name = it) }) },
                            placeholder = "Name",
                            modifier = Modifier.weight(1f),
                        )
                        ProfileField(
                            value = row.species ?: "",
                            onValueChange = { onChange(rows.updateAt(index) { copy(species = it.ifBlank { null }) }) },
                            placeholder = "Dog, cat…",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    ProfileField(
                        value = row.note ?: "",
                        onValueChange = { onChange(rows.updateAt(index) { copy(note = it.ifBlank { null }) }) },
                        placeholder = "Note (optional)",
                    )
                }
                RowRemoveButton("Remove pet") { onChange(rows.filterIndexed { i, _ -> i != index }) }
            }
        }
    }
}

@Composable
private fun RelationshipRowsEditor(
    rows: List<ContactRelationship>,
    onChange: (List<ContactRelationship>) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        rows.forEachIndexed { index, row ->
            Row(
                modifier = Modifier
                    .clip(Radius.Lg)
                    .border(1.dp, Line.copy(alpha = 0.6f), Radius.Lg)
                    .background(Surface.copy(alpha = 0.4f))
                    .height(IntrinsicSize.Min),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillInput(
                            label = "Name",
                            value = row.name,
                            onValueChange = { onChange(rows.updateAt(index) { copy(name = it) }) },
                            placeholder = "Full name",
                            modifier = Modifier.weight(1f),
                        )
                        PillInput(
                            label = "Status",
                            value = row.kind,
                            onValueChange = { onChange(rows.updateAt(index) { copy(kind = it) }) },
                            placeholder = "Partner, spouse…",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(Radius.Md)
                            .border(1.dp, Line, Radius.Md)
                            .background(Background)
                            .toggleable(
                                value = row.current == true,
                                role = Role.Checkbox,
                                onValueChange = { checked ->
                                    onChange(rows.updateAt(index) {
                                        copy(current = if (checked) true else null, end = if (checked) null else end)
                                    })
                                },
                            )
                            .height(40.dp)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Checkbox(
                            checked = row.current == true,
                            onCheckedChange = null,
                            colors = CheckboxDefaults.colors(checkedColor = Accent),
                            modifier = Modifier.size(20.dp),
                        )
                        Text("Current partner", color = TextMuted, fontSize = FontSize.Body)
                    }
                    PartialDateField(
                        label = "Started",
                        value = row.start ?: "",
                        onValueChange = { onChange(rows.updateAt(index) { copy(start = it.ifBlank { null }) }) },
                    )
                    if (row.current != true) {
                        PartialDateField(
                            label = "Ended",
                            value = row.end ?: "",
                            onValueChange = { onChange(rows.updateAt(index) { copy(end = it.ifBlank { null }) }) },
                        )
                    }
                    PillInput(
                        label = "Note",
                        value = row.note ?: "",
                        onValueChange = { onChange(rows.updateAt(index) { copy(note = it.ifBlank { null }) }) },
                        placeholder = "Optional",
                    )
                }
                Box(
                    modifier = Modifier
                        .width(44.dp)
                        .fillMaxHeight()
                        .background(Danger.copy(alpha = 0.1f))
                        .clickable { onChange(rows.filterIndexed { i, _ -> i != index }) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Remove relationship", tint = Danger, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun TimelineRowsEditor(
    rows: List<ContactLifeEvent>,
    onChange: (List<ContactLifeEvent>) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEachIndexed { index, row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ProfileField(
                        value = row.title,
                        onValueChange = { onChange(rows.updateAt(index) { copy(title = it) }) },
                        placeholder = "What happened",
                    )
                    PartialDateField(
                        label = "When",
                        value = row.date ?: "",
                        onValueChange = { onChange(rows.updateAt(index) { copy(date = it.ifBlank { null }) }) },
                    )
                    ProfileField(
                        value = row.description ?: "",
                        onValueChange = { onChange(rows.updateAt(index) { copy(description = it.ifBlank { null }) }) },
                        placeholder = "Description (optional)",
                        singleLine = false,
                    )
                }
                RowRemoveButton("Remove life event") { onChange(rows.filterIndexed { i, _ -> i != index }) }
            }
        }
    }
}

@Composable
private fun PeopleRowsEditor(
    rows: List<ContactPerson>,
    showRelation: Boolean,
    onChange: (List<ContactPerson>) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEachIndexed { index, row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (showRelation) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ProfileField(
                                value = row.name,
                                onValueChange = { onChange(rows.updateAt(index) { copy(name = it) }) },
                                placeholder = "Name",
                                modifier = Modifier.weight(1f),
                            )
                            ProfileField(
                                value = row.relation ?: "",
                                onValueChange = { onChange(rows.updateAt(index) { copy(relation = it.ifBlank { null }) }) },
                                placeholder = "Mother, brother…",
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else {
                        ProfileField(
                            value = row.name,
                            onValueChange = { onChange(rows.updateAt(index) { copy(name = it) }) },
                            placeholder = "Name",
                        )
                    }
                    ProfileField(
                        value = row.note ?: "",
                        onValueChange = { onChange(rows.updateAt(index) { copy(note = it.ifBlank { null }) }) },
                        placeholder = "Note (optional)",
                    )
                }
                RowRemoveButton("Remove") { onChange(rows.filterIndexed { i, _ -> i != index }) }
            }
        }
    }
}

@Composable
private fun CustomSectionBodyEditor(
    section: ContactCustomSection,
    onChange: (ContactCustomSection) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ProfileField(
            value = section.title,
            onValueChange = { onChange(section.copy(title = it)) },
            placeholder = "Section title",
        )
        ProfileField(
            value = section.text,
            onValueChange = { onChange(section.copy(text = it)) },
            placeholder = "Anything you want to keep under this heading…",
            singleLine = false,
        )
    }
}

/**
 * The profile, read only.
 *
 * Drawn whenever the contact has one, even in basic mode: hiding data the
 * account is holding reads as having lost it. Each section uses the same
 * header + divider treatment as the rest of the contact detail screen.
 */
@Composable
fun ContactProfileView(profile: ContactProfile) {
    val sections = ContactProfileSerialization.filledSections(profile)
    val customSections = profile.custom.filter { it.title.isNotBlank() || it.text.isNotBlank() }
    if (sections.isEmpty() && customSections.isEmpty()) return

    Column(modifier = Modifier.fillMaxWidth()) {
        sections.forEach { section ->
            val padded = section != ProfileSection.RELATIONSHIPS && section != ProfileSection.TIMELINE
            ProfileViewSection(title = section.label, padded = padded) {
                when (section) {
                    ProfileSection.HOW_WE_MET -> ProfileLine(profile.howWeMet ?: "")

                    ProfileSection.INTERESTS -> TagChipsLine(profile.interests.map { it.value })

                    ProfileSection.MUSIC -> TagChipsLine(profile.music.map { it.value })

                    ProfileSection.FOOD -> FoodChipsLine(profile.food.filter { it.value.isNotBlank() })

                    ProfileSection.PETS -> profile.pets
                        .filter { it.name.isNotBlank() }
                        .forEach { row ->
                            ProfileLine(text = row.name, lead = row.species, note = row.note)
                        }

                    ProfileSection.RELATIONSHIPS -> profile.relationships
                        .filter { it.name.isNotBlank() }
                        .forEachIndexed { index, row ->
                            if (index > 0) HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
                            EntryRow(
                                title = row.name,
                                inlineMeta = row.kind.ifBlank { null },
                                trailingMeta = relationshipPeriod(row),
                                note = row.note,
                            )
                        }

                    ProfileSection.TIMELINE -> LifeEventTimeline(profile.timeline.filter { it.title.isNotBlank() })

                    ProfileSection.FAMILY -> profile.family
                        .filter { it.name.isNotBlank() }
                        .forEach { row -> ProfileLine(row.name, row.relation, row.note) }

                    ProfileSection.FRIENDS -> profile.friends
                        .filter { it.name.isNotBlank() }
                        .forEach { row -> ProfileLine(row.name, note = row.note) }

                    ProfileSection.COLLEAGUES -> profile.colleagues
                        .filter { it.name.isNotBlank() }
                        .forEach { row -> ProfileLine(row.name, note = row.note) }
                }
            }
        }

        customSections.forEach { section ->
            ProfileViewSection(title = section.title.ifBlank { "Note" }) {
                if (section.text.isNotBlank()) {
                    Text(text = section.text, color = TextPrimary, fontSize = FontSize.Body, lineHeight = 20.sp)
                }
            }
        }
    }
}

@Composable
private fun ProfileViewSection(
    title: String,
    padded: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 6.dp),
    ) {
        SectionLabel(title)
    }
    HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
    Column(
        modifier = if (padded) {
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)
        } else {
            Modifier.fillMaxWidth()
        },
        verticalArrangement = if (padded) Arrangement.spacedBy(6.dp) else Arrangement.Top,
        content = content,
    )
    HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
}

/**
 * A current relationship reads as running to the present rather than carrying
 * a badge, and says "Current" on its own when it has no start date.
 */
private fun relationshipPeriod(row: ContactRelationship): String? {
    val current = row.current == true
    val period = ContactProfileSerialization.formatDateRange(row.start, if (current) null else row.end, short = true)
    return period.ifEmpty { if (current) "Current" else null }
}

/**
 * One record in the contact detail: a title with its kind beside it, the period
 * or kind on the right, then any detail lines. Relationship history, dates,
 * addresses and workplaces all use it so they read the same, as on web.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EntryRow(
    title: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    inlineMeta: String? = null,
    trailingMeta: String? = null,
    subtitle: String? = null,
    note: String? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = TextMuted.copy(alpha = 0.6f),
                modifier = Modifier.padding(top = 2.dp).size(IconSize.Sm),
            )
            Spacer(modifier = Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            // Title and kind share a line that wraps as a unit, as the web client's EntryRow does.
            Row(verticalAlignment = Alignment.Top) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = title,
                        color = TextPrimary,
                        fontSize = FontSize.Body,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.alignByBaseline(),
                    )
                    if (!inlineMeta.isNullOrBlank()) {
                        Text(
                            text = inlineMeta,
                            color = TextMuted,
                            fontSize = FontSize.Caption,
                            modifier = Modifier.alignByBaseline(),
                        )
                    }
                }
                if (!trailingMeta.isNullOrBlank()) {
                    Spacer(modifier = Modifier.width(12.dp))
                    // The no-break space keeps "- end" together if a long range has to wrap.
                    Text(
                        text = trailingMeta.uppercase().replace(" - ", " -\u00A0"),
                        color = TextMuted.copy(alpha = 0.8f),
                        fontSize = FontSize.Label,
                        letterSpacing = 1.sp,
                        textAlign = TextAlign.End,
                        modifier = Modifier.widthIn(max = 180.dp).padding(top = 2.dp),
                    )
                }
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = TextMuted,
                    fontSize = FontSize.Caption,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (!note.isNullOrBlank()) {
                Text(
                    text = note,
                    color = TextMuted,
                    fontSize = FontSize.Caption,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

private val TimelineGutter = 20.dp
private val TimelineDot = 8.dp

// Puts the dot's centre on the first line of a FontSize.Body title.
private val TimelineDotTop = 5.dp

/**
 * Life events down a rail, oldest first, as the web client draws them. Each
 * row draws its own stretch of the rail so it stays continuous however tall a
 * description wraps, starting at the first dot and stopping at the last.
 */
@Composable
private fun LifeEventTimeline(rows: List<ContactLifeEvent>) {
    val ordered = remember(rows) { ContactProfileSerialization.chronological(rows) }
    val railColor = Line.copy(alpha = 0.7f)
    val dotFill = Accent.copy(alpha = 0.4f)
    val dotBorder = AccentDim

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        ordered.forEachIndexed { index, row ->
            val first = index == 0
            val last = index == ordered.lastIndex
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Box(
                    modifier = Modifier
                        .width(TimelineGutter)
                        .fillMaxHeight()
                        .drawBehind {
                            // Stops short of the dot so its translucent fill shows no rail through it.
                            val x = TimelineDot.toPx() / 2
                            val stroke = 1.dp.toPx()
                            val dotTop = TimelineDotTop.toPx()
                            val dotBottom = dotTop + TimelineDot.toPx()
                            if (!first) drawLine(railColor, Offset(x, 0f), Offset(x, dotTop), stroke)
                            if (!last) drawLine(railColor, Offset(x, dotBottom), Offset(x, size.height), stroke)
                        },
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = TimelineDotTop)
                            .size(TimelineDot)
                            .clip(CircleShape)
                            .background(dotFill)
                            .border(1.dp, dotBorder, CircleShape),
                    )
                }
                LifeEventEntry(row, modifier = Modifier.weight(1f).padding(bottom = if (last) 0.dp else 14.dp))
            }
        }
    }
}

@Composable
private fun LifeEventEntry(row: ContactLifeEvent, modifier: Modifier = Modifier) {
    val date = ContactProfileSerialization.formatPartialDate(row.date)
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                text = row.title,
                color = TextPrimary,
                fontSize = FontSize.Body,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            if (date.isNotEmpty()) {
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = date.uppercase(),
                    color = TextMuted.copy(alpha = 0.8f),
                    fontSize = FontSize.Label,
                    letterSpacing = 1.sp,
                    textAlign = TextAlign.End,
                    modifier = Modifier.widthIn(max = 120.dp).padding(top = 2.dp),
                )
            }
        }
        if (!row.description.isNullOrBlank()) {
            Text(
                text = row.description,
                color = TextMuted,
                fontSize = FontSize.Caption,
                lineHeight = 18.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun TagChipsLine(values: List<String>) {
    val filled = values.filter { it.isNotBlank() }
    if (filled.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        filled.forEach { value ->
            Text(
                text = value,
                color = TextPrimary,
                fontSize = FontSize.Caption,
                modifier = Modifier
                    .clip(Radius.Sm)
                    .border(1.dp, Line, Radius.Sm)
                    .background(Surface.copy(alpha = 0.5f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

/** Likes and dislikes as green and red pills, in that order, polarity doing the labelling. */
@Composable
private fun FoodChipsLine(rows: List<ContactFood>) {
    if (rows.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        rows.sortedBy { if (it.polarity == FoodPolarity.DISLIKE) 1 else 0 }.forEach { row ->
            val color = if (row.polarity == FoodPolarity.DISLIKE) Danger else Success
            Text(
                text = row.value,
                color = color,
                fontSize = FontSize.Caption,
                modifier = Modifier
                    .clip(Radius.Sm)
                    .border(1.dp, color.copy(alpha = 0.3f), Radius.Sm)
                    .background(color.copy(alpha = 0.1f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun ProfileLine(text: String, lead: String? = null, note: String? = null) {
    if (text.isBlank() && lead.isNullOrBlank() && note.isNullOrBlank()) return
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!lead.isNullOrBlank()) {
                Text(
                    text = lead,
                    color = Accent,
                    fontSize = FontSize.Caption,
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(AccentGlow)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(text = text, color = TextPrimary, fontSize = FontSize.Body)
        }
        if (!note.isNullOrBlank()) {
            Text(text = note, color = TextMuted, fontSize = FontSize.Caption)
        }
    }
}
