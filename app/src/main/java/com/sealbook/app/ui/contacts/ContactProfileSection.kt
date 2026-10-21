package com.sealbook.app.ui.contacts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.contact.ContactProfileSerialization
import com.sealbook.app.data.model.*
import com.sealbook.app.ui.theme.*

private const val MAX_PROFILE_ENTRIES = 50

/**
 * The relationship half of a contact: how you met, interests, pets, career and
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
            ProfileSection.CAREER -> onChange(profile.copy(career = profile.career + ContactCareer()))
            ProfileSection.RELATIONSHIPS -> onChange(profile.copy(relationships = profile.relationships + ContactRelationship()))
            ProfileSection.TIMELINE -> onChange(profile.copy(timeline = profile.timeline + ContactLifeEvent()))
            ProfileSection.FAMILY -> onChange(profile.copy(family = profile.family + ContactPerson()))
            ProfileSection.FRIENDS -> onChange(profile.copy(friends = profile.friends + ContactPerson()))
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
            ProfileSection.CAREER -> onChange(profile.copy(career = emptyList()))
            ProfileSection.RELATIONSHIPS -> onChange(profile.copy(relationships = emptyList()))
            ProfileSection.TIMELINE -> onChange(profile.copy(timeline = emptyList()))
            ProfileSection.FAMILY -> onChange(profile.copy(family = emptyList()))
            ProfileSection.FRIENDS -> onChange(profile.copy(friends = emptyList()))
        }
    }

    fun addEntry(section: ProfileSection) {
        when (section) {
            // Hidden from the header's add pill; see addSection above.
            ProfileSection.HOW_WE_MET, ProfileSection.INTERESTS, ProfileSection.MUSIC, ProfileSection.FOOD -> Unit
            ProfileSection.PETS -> onChange(profile.copy(pets = profile.pets + ContactPet()))
            ProfileSection.CAREER -> onChange(profile.copy(career = profile.career + ContactCareer()))
            ProfileSection.RELATIONSHIPS -> onChange(profile.copy(relationships = profile.relationships + ContactRelationship()))
            ProfileSection.TIMELINE -> onChange(profile.copy(timeline = profile.timeline + ContactLifeEvent()))
            ProfileSection.FAMILY -> onChange(profile.copy(family = profile.family + ContactPerson()))
            ProfileSection.FRIENDS -> onChange(profile.copy(friends = profile.friends + ContactPerson()))
        }
    }

    fun sectionCount(section: ProfileSection): Int = when (section) {
        ProfileSection.HOW_WE_MET -> 0
        ProfileSection.INTERESTS -> profile.interests.size
        ProfileSection.MUSIC -> profile.music.size
        ProfileSection.FOOD -> profile.food.size
        ProfileSection.PETS -> profile.pets.size
        ProfileSection.CAREER -> profile.career.size
        ProfileSection.RELATIONSHIPS -> profile.relationships.size
        ProfileSection.TIMELINE -> profile.timeline.size
        ProfileSection.FAMILY -> profile.family.size
        ProfileSection.FRIENDS -> profile.friends.size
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
                Text("Add section", color = Accent, fontSize = 12.sp)
            }
            DropdownMenu(
                expanded = picking,
                onDismissRequest = { picking = false },
                containerColor = Elevated,
            ) {
                available.forEach { section ->
                    DropdownMenuItem(
                        text = { Text(section.label, color = TextPrimary, fontSize = 13.sp) },
                        onClick = { addSection(section) },
                    )
                }
                if (available.isNotEmpty()) {
                    HorizontalDivider(color = Line.copy(alpha = 0.4f))
                }
                DropdownMenuItem(
                    text = { Text("Custom section…", color = TextPrimary, fontSize = 13.sp) },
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
        Text(
            text = title.uppercase(),
            color = TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp,
            modifier = Modifier.weight(1f),
        )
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
            .clip(RoundedCornerShape(50.dp))
            .border(1.dp, color.copy(alpha = if (enabled) 0.3f else 0.12f), RoundedCornerShape(50.dp))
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
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun PillInput(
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
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, if (focused) AccentDim else Line, RoundedCornerShape(8.dp))
            .background(Background),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label.uppercase(),
            color = TextMuted.copy(alpha = 0.8f),
            fontSize = 9.sp,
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
            textStyle = TextStyle(color = TextPrimary, fontSize = 13.sp),
            cursorBrush = SolidColor(Accent),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(placeholder, color = TextMuted.copy(alpha = 0.7f), fontSize = 13.sp)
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
        ProfileSection.CAREER -> CareerRowsEditor(
            rows = profile.career,
            onChange = { onChange(profile.copy(career = it)) },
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
        placeholder = { Text(placeholder, color = TextMuted, fontSize = 12.sp) },
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        textStyle = TextStyle(fontSize = 13.sp),
        colors = formTextFieldColors(),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun RowRemoveButton(label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(36.dp)) {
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
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, Line, RoundedCornerShape(8.dp))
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
            textStyle = TextStyle(color = TextPrimary, fontSize = 13.sp),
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
                            fontSize = 13.sp,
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
            .clip(RoundedCornerShape(6.dp))
            .border(1.dp, Line, RoundedCornerShape(6.dp))
            .background(Surface.copy(alpha = 0.5f))
            .padding(start = 8.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(text = text, color = TextPrimary, fontSize = 12.sp)
        IconButton(onClick = onRemove, modifier = Modifier.size(22.dp)) {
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
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp,
        )
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .border(1.dp, Line, RoundedCornerShape(8.dp))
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
                textStyle = TextStyle(color = TextPrimary, fontSize = 13.sp),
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
                                fontSize = 13.sp,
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
            .clip(RoundedCornerShape(6.dp))
            .border(1.dp, color.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.1f))
            .padding(start = 8.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(text = text, color = color, fontSize = 12.sp)
        IconButton(onClick = onRemove, modifier = Modifier.size(22.dp)) {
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
private fun CareerRowsEditor(
    rows: List<ContactCareer>,
    onChange: (List<ContactCareer>) -> Unit,
) {
    Column {
        rows.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(color = Line.copy(alpha = 0.6f), modifier = Modifier.padding(vertical = 8.dp))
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
                            value = row.organization,
                            onValueChange = { onChange(rows.updateAt(index) { copy(organization = it) }) },
                            placeholder = "Workplace",
                            modifier = Modifier.weight(1f),
                        )
                        ProfileField(
                            value = row.title ?: "",
                            onValueChange = { onChange(rows.updateAt(index) { copy(title = it.ifBlank { null }) }) },
                            placeholder = "Role",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillInput(
                            label = "Started",
                            value = row.start ?: "",
                            onValueChange = { onChange(rows.updateAt(index) { copy(start = it.ifBlank { null }) }) },
                            placeholder = "YYYY",
                            modifier = Modifier.weight(1f),
                        )
                        PillInput(
                            label = "Ended",
                            value = row.end ?: "",
                            onValueChange = { onChange(rows.updateAt(index) { copy(end = it.ifBlank { null }) }) },
                            placeholder = "blank if current",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    ProfileField(
                        value = row.note ?: "",
                        onValueChange = { onChange(rows.updateAt(index) { copy(note = it.ifBlank { null }) }) },
                        placeholder = "Note (optional)",
                    )
                }
                RowRemoveButton("Remove role") { onChange(rows.filterIndexed { i, _ -> i != index }) }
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
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, Line.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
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
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.dp, Line, RoundedCornerShape(8.dp))
                            .background(Background)
                            .clickable {
                                val nowCurrent = row.current != true
                                onChange(rows.updateAt(index) {
                                    copy(current = if (nowCurrent) true else null, end = if (nowCurrent) null else end)
                                })
                            }
                            .height(40.dp)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Checkbox(
                            checked = row.current == true,
                            onCheckedChange = { checked ->
                                onChange(rows.updateAt(index) {
                                    copy(current = if (checked) true else null, end = if (checked) null else end)
                                })
                            },
                            colors = CheckboxDefaults.colors(checkedColor = Accent),
                            modifier = Modifier.size(20.dp),
                        )
                        Text("Current partner", color = TextMuted, fontSize = 13.sp)
                    }
                    if (row.current == true) {
                        PillInput(
                            label = "Started",
                            value = row.start ?: "",
                            onValueChange = { onChange(rows.updateAt(index) { copy(start = it.ifBlank { null }) }) },
                            placeholder = "YYYY",
                        )
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillInput(
                                label = "Started",
                                value = row.start ?: "",
                                onValueChange = { onChange(rows.updateAt(index) { copy(start = it.ifBlank { null }) }) },
                                placeholder = "YYYY",
                                modifier = Modifier.weight(1f),
                            )
                            PillInput(
                                label = "Ended",
                                value = row.end ?: "",
                                onValueChange = { onChange(rows.updateAt(index) { copy(end = it.ifBlank { null }) }) },
                                placeholder = "YYYY",
                                modifier = Modifier.weight(1f),
                            )
                        }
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
                    PillInput(
                        label = "When",
                        value = row.date ?: "",
                        onValueChange = { onChange(rows.updateAt(index) { copy(date = it.ifBlank { null }) }) },
                        placeholder = "YYYY, YYYY-MM or YYYY-MM-DD",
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
            ProfileViewSection(title = section.label) {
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

                    ProfileSection.CAREER -> profile.career
                        .filter { it.organization.isNotBlank() || !it.title.isNullOrBlank() }
                        .forEach { row ->
                            ProfileLine(
                                text = listOfNotNull(row.title, row.organization.ifBlank { null })
                                    .joinToString(" at "),
                                lead = ContactProfileSerialization.formatDateRange(row.start, row.end)
                                    .ifEmpty { null },
                                note = row.note,
                            )
                        }

                    ProfileSection.RELATIONSHIPS -> profile.relationships
                        .filter { it.name.isNotBlank() }
                        .forEach { row ->
                            ProfileLine(
                                text = row.name,
                                badge = if (row.current == true) "Current" else null,
                                lead = listOfNotNull(
                                    row.kind.ifBlank { null },
                                    if (row.current != true)
                                        ContactProfileSerialization.formatDateRange(row.start, row.end)
                                            .ifEmpty { null }
                                    else
                                        ContactProfileSerialization.formatPartialDate(row.start).ifEmpty { null },
                                ).joinToString(", ").ifEmpty { null },
                                note = row.note,
                            )
                        }

                    ProfileSection.TIMELINE -> profile.timeline
                        .filter { it.title.isNotBlank() }
                        .forEach { row ->
                            ProfileLine(
                                text = row.title,
                                lead = ContactProfileSerialization.formatPartialDate(row.date).ifEmpty { null },
                                note = row.description,
                            )
                        }

                    ProfileSection.FAMILY -> profile.family
                        .filter { it.name.isNotBlank() }
                        .forEach { row -> ProfileLine(row.name, row.relation, row.note) }

                    ProfileSection.FRIENDS -> profile.friends
                        .filter { it.name.isNotBlank() }
                        .forEach { row -> ProfileLine(row.name, note = row.note) }
                }
            }
        }

        customSections.forEach { section ->
            ProfileViewSection(title = section.title.ifBlank { "Note" }) {
                if (section.text.isNotBlank()) {
                    Text(text = section.text, color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp)
                }
            }
        }
    }
}

@Composable
private fun ProfileViewSection(title: String, content: @Composable ColumnScope.() -> Unit) {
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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
    HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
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
                fontSize = 12.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .border(1.dp, Line, RoundedCornerShape(6.dp))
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
                fontSize = 12.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .border(1.dp, color.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
                    .background(color.copy(alpha = 0.1f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun ProfileLine(text: String, lead: String? = null, note: String? = null, badge: String? = null) {
    if (text.isBlank() && lead.isNullOrBlank() && note.isNullOrBlank()) return
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!lead.isNullOrBlank()) {
                Text(
                    text = lead,
                    color = Accent,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(AccentGlow)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(text = text, color = TextPrimary, fontSize = 13.sp)
            if (!badge.isNullOrBlank()) {
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = badge.uppercase(),
                    color = Accent,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(AccentGlow)
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
        }
        if (!note.isNullOrBlank()) {
            Text(text = note, color = TextMuted, fontSize = 12.sp)
        }
    }
}
