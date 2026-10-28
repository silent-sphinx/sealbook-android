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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sealbook.app.data.calendar.CalendarTime
import com.sealbook.app.data.calendar.Recurrence
import com.sealbook.app.data.model.Calendar
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.NthWeekday
import com.sealbook.app.data.model.RecurrenceFrequency
import com.sealbook.app.data.model.RecurrenceRule
import com.sealbook.app.ui.contacts.formTextFieldColors
import com.sealbook.app.ui.theme.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * The repeat choices offered in the composer.
 *
 * The same shortcut set the web client offers, so a rule made on one client
 * reads back as the same choice on the other rather than falling through to
 * "Custom" because the two built it slightly differently.
 */
enum class RepeatChoice(val label: String) {
    NONE("Does not repeat"),
    DAILY("Every day"),
    WEEKDAY("Every weekday (Mon–Fri)"),
    WEEKLY("Every week on this weekday"),
    MONTHLY_DATE("Every month on this date"),
    MONTHLY_NTH("Every month on this weekday"),
    YEARLY("Every year"),
    CUSTOM("Custom…"),
}

/** What the composer is editing, before it becomes a [CalendarEvent]. */
data class EventDraft(
    val title: String = "",
    val allDay: Boolean = false,
    val startDate: LocalDate = LocalDate.now(),
    val startTime: LocalTime = LocalTime.of(9, 0),
    val endDate: LocalDate = LocalDate.now(),
    val endTime: LocalTime = LocalTime.of(10, 0),
    val location: String = "",
    val participants: String = "",
    val notes: String = "",
    val calendarId: String = "",
    val repeat: RepeatChoice = RepeatChoice.NONE,
    val customFrequency: RecurrenceFrequency = RecurrenceFrequency.WEEKLY,
    val customInterval: Int = 1,
    /**
     * The payload the composer opened, and the repeat rule core could not name
     * in it. Neither is shown or edited: the composer rebuilds the event from
     * its fields, so without carrying these a save dropped every key this build
     * does not own and any rule it could not expand.
     */
    val raw: String? = null,
    val unreadableRecurrence: String? = null,
)

/**
 * Reads a stored event back into the composer.
 *
 * A rule is matched against the shortcut that would have produced it, so
 * reopening an event shows the choice it was made with instead of dropping
 * everything into "Custom".
 */
fun CalendarEvent.toDraft(fallbackZone: ZoneId, calendars: List<Calendar>): EventDraft {
    val zone = CalendarTime.zoneOf(timezone, fallbackZone)
    val allDay = !CalendarTime.isTimed(start)
    val startDate = CalendarTime.localDateOf(start, zone) ?: LocalDate.now(fallbackZone)
    val startLocal = if (allDay) null else CalendarTime.storedToLocal(start, zone)
    val endLocal = end?.takeIf { CalendarTime.isTimed(it) }?.let { CalendarTime.storedToLocal(it, zone) }
    val endDate = end?.let { CalendarTime.localDateOf(it, zone) } ?: startDate

    val rule = recurrence
    val repeat = when {
        rule == null -> RepeatChoice.NONE
        rule.frequency == RecurrenceFrequency.DAILY && (rule.interval ?: 1) == 1 -> RepeatChoice.DAILY
        rule.frequency == RecurrenceFrequency.WEEKLY && rule.weekdays?.sorted() == listOf(1, 2, 3, 4, 5) ->
            RepeatChoice.WEEKDAY
        rule.frequency == RecurrenceFrequency.WEEKLY && (rule.interval ?: 1) == 1 -> RepeatChoice.WEEKLY
        rule.frequency == RecurrenceFrequency.MONTHLY && rule.nthWeekday != null -> RepeatChoice.MONTHLY_NTH
        rule.frequency == RecurrenceFrequency.MONTHLY && (rule.interval ?: 1) == 1 -> RepeatChoice.MONTHLY_DATE
        rule.frequency == RecurrenceFrequency.YEARLY && (rule.interval ?: 1) == 1 -> RepeatChoice.YEARLY
        else -> RepeatChoice.CUSTOM
    }

    return EventDraft(
        title = title,
        allDay = allDay,
        startDate = startDate,
        startTime = startLocal?.toLocalTime() ?: LocalTime.of(9, 0),
        endDate = if (endDate.isBefore(startDate)) startDate else endDate,
        endTime = endLocal?.toLocalTime() ?: LocalTime.of(10, 0),
        location = location ?: "",
        participants = participants.joinToString(", "),
        notes = notes ?: "",
        calendarId = calendarId ?: calendars.firstOrNull()?.id ?: "",
        repeat = repeat,
        customFrequency = rule?.frequency ?: RecurrenceFrequency.WEEKLY,
        customInterval = rule?.interval ?: 1,
        raw = raw,
        unreadableRecurrence = unreadableRecurrence,
    )
}

/**
 * The draft as the event to store.
 *
 * All-day events are written as plain dates with an inclusive end, and timed
 * events as UTC instants with the composing zone alongside — the two shapes the
 * protocol defines, and the only two the other clients read.
 */
fun EventDraft.toEvent(id: String, zone: ZoneId): CalendarEvent {
    val weekday = Recurrence.weekdayOf(startDate)
    val recurrence = when (repeat) {
        RepeatChoice.NONE -> null
        RepeatChoice.DAILY -> RecurrenceRule(RecurrenceFrequency.DAILY)
        RepeatChoice.WEEKDAY -> RecurrenceRule(RecurrenceFrequency.WEEKLY, weekdays = listOf(1, 2, 3, 4, 5))
        RepeatChoice.WEEKLY -> RecurrenceRule(RecurrenceFrequency.WEEKLY, weekdays = listOf(weekday))
        RepeatChoice.MONTHLY_DATE -> RecurrenceRule(RecurrenceFrequency.MONTHLY, dayOfMonth = startDate.dayOfMonth)
        RepeatChoice.MONTHLY_NTH -> RecurrenceRule(
            RecurrenceFrequency.MONTHLY,
            // Which occurrence of this weekday in the month the start falls on.
            nthWeekday = NthWeekday(((startDate.dayOfMonth - 1) / 7) + 1, weekday),
        )

        RepeatChoice.YEARLY -> RecurrenceRule(RecurrenceFrequency.YEARLY)
        RepeatChoice.CUSTOM -> RecurrenceRule(
            frequency = customFrequency,
            interval = customInterval.coerceAtLeast(1),
            weekdays = if (customFrequency == RecurrenceFrequency.WEEKLY) listOf(weekday) else null,
        )
    }

    return CalendarEvent(
        id = id,
        title = title.trim(),
        start = if (allDay) {
            CalendarTime.storedDate(startDate)
        } else {
            CalendarTime.localToStored(LocalDateTime.of(startDate, startTime), zone)
        },
        end = if (allDay) {
            CalendarTime.storedDate(if (endDate.isBefore(startDate)) startDate else endDate)
        } else {
            CalendarTime.localToStored(LocalDateTime.of(endDate, endTime), zone)
        },
        notes = notes.trim().ifEmpty { null },
        location = location.trim().ifEmpty { null },
        participants = participants.split(",").map { it.trim() }.filter { it.isNotEmpty() },
        timezone = zone.id,
        calendarId = calendarId.ifBlank { null },
        recurrence = recurrence,
        unreadableRecurrence = if (repeat == RepeatChoice.NONE) unreadableRecurrence else null,
        raw = raw,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventDialog(
    initialDraft: EventDraft,
    editing: Boolean,
    calendars: List<Calendar>,
    zone: ZoneId,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onSave: (EventDraft) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    // Keyed on what the dialog was opened with, so opening a second event
    // without the dialog leaving the composition cannot inherit the first
    // one's half-edited state.
    var draft by remember(initialDraft) { mutableStateOf(initialDraft) }
    var calendarMenu by remember { mutableStateOf(false) }
    var repeatMenu by remember { mutableStateOf(false) }
    var frequencyMenu by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf<PickerTarget?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    val selectedCalendar = calendars.firstOrNull { it.id == draft.calendarId }
    val canSave = draft.title.isNotBlank() && selectedCalendar != null && !isLoading

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 24.dp),
            shape = RoundedCornerShape(16.dp),
            color = Panel,
            border = androidx.compose.foundation.BorderStroke(1.dp, Line),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (editing) "Edit event" else "New event",
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextMuted, modifier = Modifier.size(18.dp))
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = Line)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = draft.title,
                        onValueChange = { draft = draft.copy(title = it) },
                        placeholder = { Text("Event title", color = TextMuted, fontSize = 13.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = formTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    // Calendar
                    ExposedDropdownMenuBox(
                        expanded = calendarMenu,
                        onExpandedChange = { calendarMenu = it },
                    ) {
                        OutlinedTextField(
                            value = selectedCalendar?.name ?: "Select a calendar",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Calendar", fontSize = 11.sp) },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(parseCalendarColor(selectedCalendar?.color))
                                )
                            },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = calendarMenu) },
                            singleLine = true,
                            textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                            shape = RoundedCornerShape(10.dp),
                            colors = formTextFieldColors(),
                            modifier = Modifier
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth(),
                        )
                        ExposedDropdownMenu(expanded = calendarMenu, onDismissRequest = { calendarMenu = false }) {
                            calendars.forEach { calendar ->
                                DropdownMenuItem(
                                    text = { Text(calendar.name) },
                                    leadingIcon = {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(parseCalendarColor(calendar.color))
                                        )
                                    },
                                    onClick = {
                                        draft = draft.copy(calendarId = calendar.id)
                                        calendarMenu = false
                                    },
                                )
                            }
                        }
                    }

                    // When
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, Line, RoundedCornerShape(10.dp))
                            .background(Background),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { draft = draft.withAllDay(!draft.allDay) }
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("All day", color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Switch(
                                checked = draft.allDay,
                                onCheckedChange = { draft = draft.withAllDay(it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Background,
                                    checkedTrackColor = Accent,
                                    uncheckedThumbColor = TextMuted,
                                    uncheckedTrackColor = Surface,
                                    uncheckedBorderColor = Line,
                                ),
                            )
                        }
                        HorizontalDivider(thickness = 1.dp, color = Line)
                        WhenRow(
                            label = "Starts",
                            dateLabel = formatFullDate(draft.startDate),
                            timeLabel = if (draft.allDay) null else formatTime(draft.startTime),
                            onPickDate = { picker = PickerTarget.START_DATE },
                            onPickTime = { picker = PickerTarget.START_TIME },
                        )
                        HorizontalDivider(thickness = 1.dp, color = Line)
                        WhenRow(
                            label = "Ends",
                            dateLabel = formatFullDate(draft.endDate),
                            timeLabel = if (draft.allDay) null else formatTime(draft.endTime),
                            onPickDate = { picker = PickerTarget.END_DATE },
                            onPickTime = { picker = PickerTarget.END_TIME },
                        )
                    }

                    // Repeat
                    ExposedDropdownMenuBox(expanded = repeatMenu, onExpandedChange = { repeatMenu = it }) {
                        OutlinedTextField(
                            value = draft.repeat.label,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Repeat", fontSize = 11.sp) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = repeatMenu) },
                            singleLine = true,
                            textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                            shape = RoundedCornerShape(10.dp),
                            colors = formTextFieldColors(),
                            modifier = Modifier
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth(),
                        )
                        ExposedDropdownMenu(expanded = repeatMenu, onDismissRequest = { repeatMenu = false }) {
                            RepeatChoice.entries.forEach { choice ->
                                DropdownMenuItem(
                                    text = { Text(choice.label, fontSize = 13.sp) },
                                    onClick = {
                                        draft = draft.copy(repeat = choice)
                                        repeatMenu = false
                                    },
                                )
                            }
                        }
                    }

                    if (draft.repeat == RepeatChoice.CUSTOM) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = draft.customInterval.toString(),
                                onValueChange = { value ->
                                    draft = draft.copy(
                                        customInterval = value.filter { it.isDigit() }.take(2).toIntOrNull() ?: 1,
                                    )
                                },
                                label = { Text("Every", fontSize = 11.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                colors = formTextFieldColors(),
                                textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                                modifier = Modifier.weight(1f),
                            )
                            ExposedDropdownMenuBox(
                                expanded = frequencyMenu,
                                onExpandedChange = { frequencyMenu = it },
                                modifier = Modifier.weight(1.4f),
                            ) {
                                OutlinedTextField(
                                    value = periodLabel(draft.customFrequency),
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Period", fontSize = 11.sp) },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = frequencyMenu) },
                                    singleLine = true,
                                    textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = formTextFieldColors(),
                                    modifier = Modifier
                                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                        .fillMaxWidth(),
                                )
                                ExposedDropdownMenu(
                                    expanded = frequencyMenu,
                                    onDismissRequest = { frequencyMenu = false },
                                ) {
                                    RecurrenceFrequency.entries.forEach { frequency ->
                                        DropdownMenuItem(
                                            text = { Text(periodLabel(frequency), fontSize = 13.sp) },
                                            onClick = {
                                                draft = draft.copy(customFrequency = frequency)
                                                frequencyMenu = false
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = draft.location,
                        onValueChange = { draft = draft.copy(location = it) },
                        label = { Text("Location", fontSize = 11.sp) },
                        placeholder = { Text("Optional", color = TextMuted, fontSize = 13.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = formTextFieldColors(),
                        textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = draft.participants,
                        onValueChange = { draft = draft.copy(participants = it) },
                        label = { Text("Participants", fontSize = 11.sp) },
                        placeholder = { Text("Names or emails, comma separated", color = TextMuted, fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = formTextFieldColors(),
                        textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = draft.notes,
                        onValueChange = { draft = draft.copy(notes = it) },
                        label = { Text("Notes", fontSize = 11.sp) },
                        placeholder = { Text("Optional", color = TextMuted, fontSize = 13.sp) },
                        minLines = 2,
                        maxLines = 5,
                        shape = RoundedCornerShape(10.dp),
                        colors = formTextFieldColors(),
                        textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (calendars.isEmpty()) {
                        Text(
                            text = "Create a calendar before adding events.",
                            color = Danger,
                            fontSize = 11.sp,
                        )
                    }

                    Text(
                        text = "Times are stored in ${zone.id}.",
                        color = TextMuted,
                        fontSize = 10.sp,
                    )
                }

                HorizontalDivider(thickness = 1.dp, color = Line)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onDelete != null) {
                        TextButton(onClick = { confirmDelete = true }, enabled = !isLoading) {
                            Text("Delete", color = Danger, fontSize = 13.sp)
                        }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = TextMuted, fontSize = 13.sp)
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Button(
                        onClick = { onSave(draft) },
                        enabled = canSave,
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(if (editing) "Save" else "Add event", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    picker?.let { target ->
        when (target) {
            PickerTarget.START_DATE, PickerTarget.END_DATE -> {
                val current = if (target == PickerTarget.START_DATE) draft.startDate else draft.endDate
                CalendarDatePicker(
                    initial = current,
                    onDismiss = { picker = null },
                    onPick = { date ->
                        draft = if (target == PickerTarget.START_DATE) draft.withStartDate(date) else draft.withEndDate(date)
                        picker = null
                    },
                )
            }

            PickerTarget.START_TIME, PickerTarget.END_TIME -> {
                val current = if (target == PickerTarget.START_TIME) draft.startTime else draft.endTime
                CalendarTimePicker(
                    initial = current,
                    onDismiss = { picker = null },
                    onPick = { time ->
                        draft = if (target == PickerTarget.START_TIME) draft.withStartTime(time) else draft.copy(endTime = time)
                        picker = null
                    },
                )
            }
        }
    }

    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = Panel,
            title = { Text("Delete event", color = TextPrimary) },
            text = {
                Text(
                    "This permanently removes the event from your encrypted vault across all paired devices. " +
                        "This cannot be undone.",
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
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text("Cancel", color = TextMuted)
                }
            },
        )
    }
}

private enum class PickerTarget { START_DATE, START_TIME, END_DATE, END_TIME }

private fun periodLabel(frequency: RecurrenceFrequency): String = when (frequency) {
    RecurrenceFrequency.DAILY -> "day(s)"
    RecurrenceFrequency.WEEKLY -> "week(s)"
    RecurrenceFrequency.MONTHLY -> "month(s)"
    RecurrenceFrequency.YEARLY -> "year(s)"
}

/**
 * Keeps the end from drifting behind the start.
 *
 * Moving the start carries the end with it by the length the event already had,
 * which is what a calendar is expected to do: dragging a meeting to another day
 * should not silently turn it into a week-long one.
 */
private fun EventDraft.withStartDate(date: LocalDate): EventDraft {
    val shift = daysBetween(startDate, date)
    return copy(startDate = date, endDate = endDate.plusDays(shift))
}

private fun EventDraft.withEndDate(date: LocalDate): EventDraft =
    copy(endDate = if (date.isBefore(startDate)) startDate else date)

private fun EventDraft.withStartTime(time: LocalTime): EventDraft {
    val length = java.time.Duration.between(
        LocalDateTime.of(startDate, startTime),
        LocalDateTime.of(endDate, endTime),
    )
    val shifted = LocalDateTime.of(startDate, time).plus(if (length.isNegative) java.time.Duration.ofHours(1) else length)
    return copy(startTime = time, endDate = shifted.toLocalDate(), endTime = shifted.toLocalTime())
}

/**
 * Switching to all-day drops the times but keeps the days, and switching back
 * restores a sensible working hour rather than midnight to midnight.
 */
private fun EventDraft.withAllDay(value: Boolean): EventDraft =
    if (value) {
        copy(allDay = true)
    } else {
        copy(
            allDay = false,
            startTime = if (startTime == LocalTime.MIDNIGHT) LocalTime.of(9, 0) else startTime,
            endTime = if (endTime == LocalTime.MIDNIGHT) LocalTime.of(10, 0) else endTime,
        )
    }

@Composable
private fun WhenRow(
    label: String,
    dateLabel: String,
    timeLabel: String?,
    onPickDate: () -> Unit,
    onPickTime: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = TextMuted, fontSize = 11.sp, modifier = Modifier.width(48.dp))
        Text(
            text = dateLabel,
            color = TextPrimary,
            fontSize = 12.sp,
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onPickDate)
                .padding(horizontal = 6.dp, vertical = 4.dp),
        )
        if (timeLabel != null) {
            Text(
                text = timeLabel,
                color = Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onPickTime)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalendarDatePicker(initial: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    // The picker works in UTC milliseconds, so the date is converted through
    // UTC rather than the device zone; going through local time would land on
    // the previous day for anywhere west of Greenwich.
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        colors = DatePickerDefaults.colors(containerColor = Panel),
        confirmButton = {
            TextButton(onClick = {
                val millis = state.selectedDateMillis
                if (millis != null) {
                    onPick(java.time.Instant.ofEpochMilli(millis).atZone(ZoneId.of("UTC")).toLocalDate())
                } else {
                    onDismiss()
                }
            }) { Text("OK", color = Accent) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) }
        },
    ) {
        DatePicker(state = state, colors = DatePickerDefaults.colors(containerColor = Panel))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalendarTimePicker(initial: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = { Text("Pick a time", color = TextPrimary, fontSize = 15.sp) },
        text = {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TimePicker(state = state)
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)) }) {
                Text("OK", color = Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) }
        },
    )
}
