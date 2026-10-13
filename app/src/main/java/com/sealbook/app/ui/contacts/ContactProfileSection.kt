package com.sealbook.app.ui.contacts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.contact.ContactProfileSerialization
import com.sealbook.app.data.model.*
import com.sealbook.app.ui.theme.*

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
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ProfileSectionBox(
            section = ProfileSection.HOW_WE_MET,
            filled = profile.howWeMet?.isNotBlank() == true,
        ) {
            ProfileField(
                value = profile.howWeMet ?: "",
                onValueChange = { onChange(profile.copy(howWeMet = it.ifBlank { null })) },
                placeholder = "Where you met, and when",
                singleLine = false,
            )
        }

        ProfileSectionBox(
            section = ProfileSection.INTERESTS,
            filled = profile.interests.any { it.value.isNotBlank() },
        ) {
            TagRows(
                rows = profile.interests,
                placeholder = "An interest",
                addLabel = "Add interest",
                onChange = { onChange(profile.copy(interests = it)) },
            )
        }

        ProfileSectionBox(
            section = ProfileSection.FOOD,
            filled = profile.food.any { it.value.isNotBlank() },
        ) {
            RepeatingRows(
                rows = profile.food,
                addLabel = "Add food",
                blank = { ContactFood() },
                onChange = { onChange(profile.copy(food = it)) },
            ) { row, update ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FoodPolarity.entries.forEach { polarity ->
                            PolarityChip(
                                label = if (polarity == FoodPolarity.LIKE) "Likes" else "Dislikes",
                                selected = row.polarity == polarity,
                                onClick = { update(row.copy(polarity = polarity)) },
                            )
                        }
                    }
                    ProfileField(
                        value = row.value,
                        onValueChange = { update(row.copy(value = it)) },
                        placeholder = "A dish or ingredient",
                    )
                    ProfileField(
                        value = row.note ?: "",
                        onValueChange = { update(row.copy(note = it.ifBlank { null })) },
                        placeholder = "Note (optional)",
                    )
                }
            }
        }

        ProfileSectionBox(
            section = ProfileSection.MUSIC,
            filled = profile.music.any { it.value.isNotBlank() },
        ) {
            TagRows(
                rows = profile.music,
                placeholder = "An artist or genre",
                addLabel = "Add music",
                onChange = { onChange(profile.copy(music = it)) },
            )
        }

        ProfileSectionBox(
            section = ProfileSection.PETS,
            filled = profile.pets.any { it.name.isNotBlank() },
        ) {
            RepeatingRows(
                rows = profile.pets,
                addLabel = "Add pet",
                blank = { ContactPet() },
                onChange = { onChange(profile.copy(pets = it)) },
            ) { row, update ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ProfileField(row.name, { update(row.copy(name = it)) }, "Name")
                    ProfileField(row.species ?: "", { update(row.copy(species = it.ifBlank { null })) }, "Species")
                    ProfileField(row.note ?: "", { update(row.copy(note = it.ifBlank { null })) }, "Note")
                }
            }
        }

        ProfileSectionBox(
            section = ProfileSection.CAREER,
            filled = profile.career.any { it.organization.isNotBlank() || !it.title.isNullOrBlank() },
        ) {
            RepeatingRows(
                rows = profile.career,
                addLabel = "Add role",
                blank = { ContactCareer() },
                onChange = { onChange(profile.copy(career = it)) },
            ) { row, update ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ProfileField(row.organization, { update(row.copy(organization = it)) }, "Organisation")
                    ProfileField(row.title ?: "", { update(row.copy(title = it.ifBlank { null })) }, "Title")
                    PartialDateRow(
                        start = row.start,
                        end = row.end,
                        onStart = { update(row.copy(start = it)) },
                        onEnd = { update(row.copy(end = it)) },
                    )
                    ProfileField(row.note ?: "", { update(row.copy(note = it.ifBlank { null })) }, "Note")
                }
            }
        }

        ProfileSectionBox(
            section = ProfileSection.RELATIONSHIPS,
            filled = profile.relationships.any { it.name.isNotBlank() },
        ) {
            RepeatingRows(
                rows = profile.relationships,
                addLabel = "Add relationship",
                blank = { ContactRelationship() },
                onChange = { onChange(profile.copy(relationships = it)) },
            ) { row, update ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ProfileField(row.name, { update(row.copy(name = it)) }, "Name")
                    RelationshipKindField(row.kind) { update(row.copy(kind = it)) }
                    PartialDateRow(
                        start = row.start,
                        end = row.end,
                        onStart = { update(row.copy(start = it)) },
                        onEnd = { update(row.copy(end = it)) },
                    )
                    ProfileField(row.note ?: "", { update(row.copy(note = it.ifBlank { null })) }, "Note")
                }
            }
        }

        ProfileSectionBox(
            section = ProfileSection.TIMELINE,
            filled = profile.timeline.any { it.title.isNotBlank() },
        ) {
            RepeatingRows(
                rows = profile.timeline,
                addLabel = "Add life event",
                blank = { ContactLifeEvent() },
                onChange = { onChange(profile.copy(timeline = it)) },
            ) { row, update ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ProfileField(row.title, { update(row.copy(title = it)) }, "What happened")
                    ProfileField(
                        row.date ?: "",
                        { update(row.copy(date = it.ifBlank { null })) },
                        "Date (YYYY, YYYY-MM or YYYY-MM-DD)",
                    )
                    ProfileField(
                        row.description ?: "",
                        { update(row.copy(description = it.ifBlank { null })) },
                        "Description",
                        singleLine = false,
                    )
                }
            }
        }

        ProfileSectionBox(
            section = ProfileSection.FAMILY,
            filled = profile.family.any { it.name.isNotBlank() },
        ) {
            PeopleRows(
                rows = profile.family,
                addLabel = "Add family member",
                showRelation = true,
                onChange = { onChange(profile.copy(family = it)) },
            )
        }

        ProfileSectionBox(
            section = ProfileSection.FRIENDS,
            filled = profile.friends.any { it.name.isNotBlank() },
        ) {
            PeopleRows(
                rows = profile.friends,
                addLabel = "Add friend",
                showRelation = false,
                onChange = { onChange(profile.copy(friends = it)) },
            )
        }
    }
}

/**
 * One collapsible section.
 *
 * Collapsed unless it already holds something: ten open sections is a form
 * nobody scrolls to the bottom of, and the point of the mode is that these are
 * occasional fields.
 */
@Composable
private fun ProfileSectionBox(
    section: ProfileSection,
    filled: Boolean,
    content: @Composable () -> Unit,
) {
    var open by remember(section) { mutableStateOf(filled) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Surface)
            .border(1.dp, if (filled) AccentDim else Line, RoundedCornerShape(10.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { open = !open }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = section.label,
                color = if (filled) TextPrimary else TextMuted,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.Default.ExpandMore,
                contentDescription = if (open) "Collapse" else "Expand",
                tint = TextMuted,
                modifier = Modifier.size(18.dp).rotate(if (open) 0f else -90f),
            )
        }
        if (open) {
            Column(modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                content()
            }
        }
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
        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
        colors = formTextFieldColors(),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier.fillMaxWidth(),
    )
}

/** Start and end of a partial date range, which may be a bare year. */
@Composable
private fun PartialDateRow(
    start: String?,
    end: String?,
    onStart: (String?) -> Unit,
    onEnd: (String?) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ProfileField(
            value = start ?: "",
            onValueChange = { onStart(it.ifBlank { null }) },
            placeholder = "From (YYYY)",
            modifier = Modifier.weight(1f),
        )
        ProfileField(
            value = end ?: "",
            onValueChange = { onEnd(it.ifBlank { null }) },
            placeholder = "To (blank for present)",
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun RelationshipKindField(kind: String, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(Elevated)
                .border(1.dp, Line, RoundedCornerShape(8.dp))
                .clickable { open = true }
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = kind.ifBlank { RELATIONSHIP_KINDS.first() },
                color = TextPrimary,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.Default.ExpandMore, contentDescription = null, tint = TextMuted, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Elevated) {
            RELATIONSHIP_KINDS.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option, color = TextPrimary, fontSize = 13.sp) },
                    onClick = {
                        onChange(option)
                        open = false
                    },
                )
            }
        }
    }
}

@Composable
private fun PolarityChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = label,
        color = if (selected) Background else TextMuted,
        fontSize = 11.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) Accent else Elevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

@Composable
private fun TagRows(
    rows: List<ContactTag>,
    placeholder: String,
    addLabel: String,
    onChange: (List<ContactTag>) -> Unit,
) {
    RepeatingRows(
        rows = rows,
        addLabel = addLabel,
        blank = { ContactTag() },
        onChange = onChange,
    ) { row, update ->
        ProfileField(row.value, { update(row.copy(value = it)) }, placeholder)
    }
}

@Composable
private fun PeopleRows(
    rows: List<ContactPerson>,
    addLabel: String,
    showRelation: Boolean,
    onChange: (List<ContactPerson>) -> Unit,
) {
    RepeatingRows(
        rows = rows,
        addLabel = addLabel,
        blank = { ContactPerson() },
        onChange = onChange,
    ) { row, update ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ProfileField(row.name, { update(row.copy(name = it)) }, "Name")
            if (showRelation) {
                ProfileField(
                    row.relation ?: "",
                    { update(row.copy(relation = it.ifBlank { null })) },
                    "Relation, such as mother",
                )
            }
            ProfileField(row.note ?: "", { update(row.copy(note = it.ifBlank { null })) }, "Note")
        }
    }
}

/**
 * A list of editable rows with add and remove.
 *
 * [blank] rather than a copy of the last row, so adding never duplicates what
 * is already there. Rows are replaced by identity through their generated id,
 * which is why the model carries one for a section that is only strings on the
 * wire.
 */
@Composable
private fun <T : Any> RepeatingRows(
    rows: List<T>,
    addLabel: String,
    blank: () -> T,
    onChange: (List<T>) -> Unit,
    row: @Composable (T, (T) -> Unit) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEachIndexed { index, item ->
            Row(verticalAlignment = Alignment.Top) {
                Box(modifier = Modifier.weight(1f)) {
                    row(item) { next ->
                        onChange(rows.toMutableList().also { it[index] = next })
                    }
                }
                IconButton(
                    onClick = { onChange(rows.toMutableList().also { it.removeAt(index) }) },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Remove",
                        tint = Danger,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        TextButton(onClick = { onChange(rows + blank()) }) {
            Icon(Icons.Default.Add, contentDescription = null, tint = Accent, modifier = Modifier.size(15.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(addLabel, color = Accent, fontSize = 12.sp)
        }
    }
}

/**
 * The profile, read only.
 *
 * Drawn whenever the contact has one, even in basic mode: hiding data the
 * account is holding reads as having lost it.
 */
@Composable
fun ContactProfileView(profile: ContactProfile) {
    val sections = ContactProfileSerialization.filledSections(profile)
    if (sections.isEmpty()) return

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        sections.forEach { section ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = section.label.uppercase(),
                    color = TextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp,
                )
                when (section) {
                    ProfileSection.HOW_WE_MET -> ProfileLine(profile.howWeMet ?: "")

                    ProfileSection.INTERESTS -> ProfileLine(
                        profile.interests.filter { it.value.isNotBlank() }.joinToString(", ") { it.value }
                    )

                    ProfileSection.MUSIC -> ProfileLine(
                        profile.music.filter { it.value.isNotBlank() }.joinToString(", ") { it.value }
                    )

                    ProfileSection.FOOD -> profile.food
                        .filter { it.value.isNotBlank() }
                        .forEach { row ->
                            ProfileLine(
                                text = row.value,
                                lead = if (row.polarity == FoodPolarity.DISLIKE) "Dislikes" else "Likes",
                                note = row.note,
                            )
                        }

                    ProfileSection.PETS -> profile.pets
                        .filter { it.name.isNotBlank() }
                        .forEach { row ->
                            ProfileLine(
                                text = row.name,
                                lead = row.species,
                                note = row.note,
                            )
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
                                lead = listOfNotNull(
                                    row.kind.ifBlank { null },
                                    ContactProfileSerialization.formatDateRange(row.start, row.end)
                                        .ifEmpty { null },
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
                        .forEach { row -> ProfileLine(row.name, row.relation, row.note) }
                }
            }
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
                    fontSize = 11.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(AccentGlow)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(text = text, color = TextPrimary, fontSize = 13.sp)
        }
        if (!note.isNullOrBlank()) {
            Text(text = note, color = TextMuted, fontSize = 12.sp)
        }
    }
}
