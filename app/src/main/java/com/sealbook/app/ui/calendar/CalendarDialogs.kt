package com.sealbook.app.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.sealbook.app.data.model.Calendar
import com.sealbook.app.data.model.DEFAULT_CALENDAR_COLOR
import com.sealbook.app.ui.contacts.formTextFieldColors
import com.sealbook.app.ui.theme.*

/**
 * The calendar list, as a bottom sheet.
 *
 * The web client keeps this in a sidebar column; a phone has no room for one,
 * so the same controls — visibility, favourite, edit, create — live in a sheet
 * reached from the header. [calendars] is the calendars in play;
 * [archivedCalendars] sit in a collapsed group under them, where they can still
 * be switched on for a look without being restored.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarListSheet(
    calendars: List<Calendar>,
    archivedCalendars: List<Calendar>,
    visibleCalendarIds: Set<String>,
    eventCounts: Map<String, Int>,
    onDismiss: () -> Unit,
    onToggleVisibility: (String) -> Unit,
    onShowAll: () -> Unit,
    onToggleFavorite: (Calendar) -> Unit,
    onRestore: (Calendar) -> Unit,
    onEdit: (Calendar) -> Unit,
    onCreate: () -> Unit,
) {
    var archivedOpen by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        dragHandle = { BottomSheetDefaults.DragHandle(color = Line) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Calendars",
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "Tap a colour to show or hide a calendar on the grid.",
                        color = TextMuted,
                        fontSize = 11.sp,
                    )
                }
                IconButton(onClick = onCreate) {
                    Icon(Icons.Default.Add, contentDescription = "Add calendar", tint = Accent, modifier = Modifier.size(20.dp))
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Column(modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                when {
                    calendars.isEmpty() && archivedCalendars.isEmpty() -> OutlinedButton(
                        onClick = onCreate,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Line),
                    ) {
                        Text("Create your first calendar", color = TextMuted, fontSize = 13.sp)
                    }

                    calendars.isEmpty() -> Text(
                        text = "Every calendar is archived. Restore one below to use it again.",
                        color = TextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )

                    else -> calendars.forEach { calendar ->
                        CalendarRow(
                            calendar = calendar,
                            hidden = !visibleCalendarIds.contains(calendar.id),
                            eventCount = eventCounts[calendar.id] ?: 0,
                            onToggleVisibility = { onToggleVisibility(calendar.id) },
                            onToggleFavorite = { onToggleFavorite(calendar) },
                            onEdit = { onEdit(calendar) },
                        )
                    }
                }

                if (archivedCalendars.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { archivedOpen = !archivedOpen }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Archived (${archivedCalendars.size})",
                            color = TextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = if (archivedOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (archivedOpen) "Hide archived calendars" else "Show archived calendars",
                            tint = TextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    if (archivedOpen) {
                        archivedCalendars.forEach { calendar ->
                            ArchivedCalendarRow(
                                calendar = calendar,
                                shown = visibleCalendarIds.contains(calendar.id),
                                eventCount = eventCounts[calendar.id] ?: 0,
                                onToggleVisibility = { onToggleVisibility(calendar.id) },
                                onRestore = { onRestore(calendar) },
                                onEdit = { onEdit(calendar) },
                            )
                        }
                    }
                }
            }

            if (calendars.any { !visibleCalendarIds.contains(it.id) }) {
                TextButton(onClick = onShowAll, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text("Show all calendars", color = Accent, fontSize = 12.sp)
                }
            }
        }
    }
}

/**
 * One archived calendar. Its events are still in the vault, so the row carries
 * the count, and the swatch is the same visibility toggle an active row has:
 * being archived only means it starts switched off.
 */
@Composable
private fun ArchivedCalendarRow(
    calendar: Calendar,
    shown: Boolean,
    eventCount: Int,
    onToggleVisibility: () -> Unit,
    onRestore: () -> Unit,
    onEdit: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onToggleVisibility)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CalendarSwatch(color = calendar.color, hidden = !shown)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = calendar.name,
                color = if (shown) TextPrimary else TextMuted,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    append(if (eventCount == 1) "1 event" else "$eventCount events")
                    append(if (shown) ", showing" else ", archived")
                },
                color = TextMuted,
                fontSize = 11.sp,
            )
        }
        IconButton(onClick = onRestore, modifier = Modifier.size(34.dp)) {
            Icon(
                Icons.Default.Unarchive,
                contentDescription = "Restore ${calendar.name}",
                tint = Accent,
                modifier = Modifier.size(17.dp),
            )
        }
        IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
            Icon(
                Icons.Default.Edit,
                contentDescription = "Edit ${calendar.name}",
                tint = TextMuted,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun CalendarRow(
    calendar: Calendar,
    hidden: Boolean,
    eventCount: Int,
    onToggleVisibility: () -> Unit,
    onToggleFavorite: () -> Unit,
    onEdit: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onToggleVisibility)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CalendarSwatch(color = calendar.color, hidden = hidden)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = calendar.name,
                color = if (hidden) TextMuted else TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (eventCount == 1) "1 event" else "$eventCount events",
                color = TextMuted,
                fontSize = 11.sp,
            )
        }
        IconButton(onClick = onToggleFavorite, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = if (calendar.favorite) Icons.Default.Star else Icons.Default.StarBorder,
                contentDescription = if (calendar.favorite) "Remove from favourites" else "Add to favourites",
                tint = if (calendar.favorite) Accent else TextMuted,
                modifier = Modifier.size(17.dp),
            )
        }
        IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
            Icon(
                Icons.Default.Edit,
                contentDescription = "Edit ${calendar.name}",
                tint = TextMuted,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * Colour swatch doubling as the visibility control: filled with a tick when the
 * calendar is showing, a hollow ring in its colour when hidden. Merging the two
 * means the row needs no separate eye button, and the colour — the thing that
 * identifies a calendar on the grid — carries the state.
 */
@Composable
fun CalendarSwatch(color: String, hidden: Boolean, size: Int = 20) {
    val parsed = parseCalendarColor(color)
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(RoundedCornerShape((size / 3).dp))
            .background(if (hidden) androidx.compose.ui.graphics.Color.Transparent else parsed)
            .border(2.dp, parsed, RoundedCornerShape((size / 3).dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (!hidden) {
            Icon(
                Icons.Default.Check,
                contentDescription = null,
                tint = if (isLegibleOnDark(parsed)) Background else TextPrimary,
                modifier = Modifier.size((size * 0.65).dp),
            )
        }
    }
}

/**
 * Create or edit one calendar: a name, a colour, whether it is a favourite and
 * whether it is archived.
 *
 * [canArchive] is false when this is the last calendar in play, which is the one
 * calendar that cannot be put away; an already archived one can always be
 * restored.
 */
@Composable
fun CalendarEditDialog(
    editing: Calendar?,
    isLoading: Boolean,
    eventCount: Int,
    canArchive: Boolean,
    onDismiss: () -> Unit,
    onSave: (name: String, color: String, favorite: Boolean, archived: Boolean) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    // Keyed on the calendar being edited, for the same reason the event
    // composer is: a second calendar must not open onto the first one's fields.
    var name by remember(editing?.id) { mutableStateOf(editing?.name ?: "") }
    var color by remember(editing?.id) { mutableStateOf(editing?.color ?: DEFAULT_CALENDAR_COLOR) }
    var favorite by remember(editing?.id) { mutableStateOf(editing?.favorite ?: false) }
    var archived by remember(editing?.id) { mutableStateOf(editing?.archived ?: false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val archiveAllowed = archived || canArchive

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp),
        containerColor = Panel,
        title = {
            Text(
                text = if (editing != null) "Edit calendar" else "New calendar",
                color = TextPrimary,
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text("Personal", color = TextMuted, fontSize = 13.sp) },
                    label = { Text("Name", fontSize = 11.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = formTextFieldColors(),
                    textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                    modifier = Modifier.fillMaxWidth(),
                )

                Column {
                    Text("Colour", color = TextMuted, fontSize = 11.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CALENDAR_PALETTE.forEach { swatch ->
                            val parsed = parseCalendarColor(swatch)
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(parsed)
                                    .border(
                                        width = if (swatch.equals(color, ignoreCase = true)) 2.dp else 0.dp,
                                        color = TextPrimary,
                                        shape = CircleShape,
                                    )
                                    .clickable { color = swatch },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (swatch.equals(color, ignoreCase = true)) {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = null,
                                        tint = if (isLegibleOnDark(parsed)) Background else TextPrimary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { favorite = !favorite }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Favourite", color = TextPrimary, fontSize = 13.sp)
                        Text("Sorted to the top of the list.", color = TextMuted, fontSize = 11.sp)
                    }
                    Switch(
                        checked = favorite,
                        onCheckedChange = { favorite = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Background,
                            checkedTrackColor = Accent,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = Surface,
                            uncheckedBorderColor = Line,
                        ),
                    )
                }

                // Only on an existing calendar: creating one straight into the
                // archive has no use, and there is nothing to restore yet.
                if (editing != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = archiveAllowed) { archived = !archived }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Archived",
                                color = if (archiveAllowed) TextPrimary else TextMuted,
                                fontSize = 13.sp,
                            )
                            Text(
                                text = when {
                                    !archiveAllowed ->
                                        "This is your only calendar in use, so it cannot be archived."

                                    eventCount == 0 ->
                                        "Moved out of the calendar list and the event pickers, and off the " +
                                            "grid until you switch it on again."

                                    else ->
                                        "Moved out of the calendar list and the event pickers, and off the " +
                                            "grid until you switch it on again. Its $eventCount " +
                                            "event${if (eventCount == 1) "" else "s"} stay in your vault."
                                },
                                color = TextMuted,
                                fontSize = 11.sp,
                            )
                        }
                        Switch(
                            checked = archived,
                            onCheckedChange = { archived = it },
                            enabled = archiveAllowed,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Background,
                                checkedTrackColor = Accent,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = Surface,
                                uncheckedBorderColor = Line,
                            ),
                        )
                    }
                }

                if (onDelete != null) {
                    TextButton(
                        onClick = { confirmDelete = true },
                        enabled = !isLoading,
                        contentPadding = PaddingValues(horizontal = 4.dp),
                    ) {
                        Text("Delete calendar", color = Danger, fontSize = 13.sp)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim(), color, favorite, archived) },
                enabled = name.isNotBlank() && !isLoading,
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(if (editing != null) "Save" else "Create", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) }
        },
    )

    if (confirmDelete && onDelete != null && editing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = Panel,
            title = { Text("Delete calendar", color = TextPrimary) },
            text = {
                Text(
                    text = if (eventCount == 0) {
                        "“${editing.name}” will be permanently removed from your encrypted vault across all " +
                            "paired devices. This cannot be undone."
                    } else {
                        "This permanently deletes “${editing.name}” and its $eventCount " +
                            "event${if (eventCount == 1) "" else "s"} from your encrypted vault across all " +
                            "paired devices. This cannot be undone."
                    },
                    color = TextMuted,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = Background),
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text("Delete calendar")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel", color = TextMuted) }
            },
        )
    }
}

/**
 * Progress while a calendar and its events are tombstoned one write at a time.
 * Each write carries its own signed manifest, so this cannot be a single
 * request and the user has to be told not to walk away from it.
 */
@Composable
fun CalendarProgressDialog(title: String, description: String, current: Int, total: Int) {
    AlertDialog(
        onDismissRequest = {},
        containerColor = Panel,
        title = { Text(title, color = TextPrimary, style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                Text(description, color = TextMuted, fontSize = 12.sp)
                Spacer(modifier = Modifier.height(14.dp))
                LinearProgressIndicator(
                    progress = { if (total > 0) current.toFloat() / total else 0f },
                    color = Accent,
                    trackColor = Surface,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (total > 0) "$current of $total" else "Preparing…",
                    color = TextMuted,
                    fontSize = 11.sp,
                )
            }
        },
        confirmButton = {},
    )
}
