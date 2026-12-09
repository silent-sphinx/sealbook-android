package com.sealbook.app.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.calendar.EventSpan
import com.sealbook.app.data.model.Calendar
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.task.TaskMark
import com.sealbook.app.ui.theme.*
import java.time.LocalDate

/** How many days the agenda lists from the selected day. */
internal const val AGENDA_SPAN_DAYS = 14

internal data class AgendaRow(
    val event: CalendarEvent,
    val allDay: Boolean,
    val time: String,
    val detail: String?,
)

internal data class AgendaDay(
    val day: LocalDate,
    val heading: String,
    val rows: List<AgendaRow>,
    val tasks: List<TaskMark>,
)

/**
 * The agenda from [from] for [AGENDA_SPAN_DAYS] days: the first day always, later
 * days only with something on them.
 *
 * A run of days is listed once, on the day it starts, or on [from] when it
 * started earlier, and says when it ends, so a week away does not fill a week
 * of the list.
 */
internal fun agendaDays(
    from: LocalDate,
    today: LocalDate,
    occurrences: List<CalendarEvent>,
    spans: Map<String, EventSpan>,
    calendars: List<Calendar>,
    taskMarks: Map<LocalDate, List<TaskMark>>,
): List<AgendaDay> {
    val names = calendars.associate { it.id to it.name }
    return (0 until AGENDA_SPAN_DAYS).mapNotNull { offset ->
        val day = from.plusDays(offset.toLong())
        val rows = occurrences
            .mapNotNull { event ->
                val span = spans[event.id] ?: return@mapNotNull null
                if (!span.covers(day) || (span.startDate != day && day != from)) return@mapNotNull null
                val detail = event.location?.trim()?.ifEmpty { null }
                    ?: event.calendarId?.let(names::get)?.trim()?.ifEmpty { null }
                span to AgendaRow(event, span.startTime == null, agendaTime(span, day), detail)
            }
            .sortedWith(compareBy({ !it.second.allDay }, { it.first.startTime }, { it.second.event.title }))
            .map { it.second }
        val tasks = taskMarks[day].orEmpty()
        if (offset > 0 && rows.isEmpty() && tasks.isEmpty()) return@mapNotNull null
        AgendaDay(day, agendaHeading(day, today), rows, tasks)
    }
}

internal fun agendaHeading(day: LocalDate, today: LocalDate): String {
    val date = buildString {
        append(formatWeekdayLong(day)).append(' ').append(formatDayMonth(day))
        if (day.year != today.year) append(' ').append(day.year)
    }
    return when (day) {
        today -> "Today · $date"
        today.plusDays(1) -> "Tomorrow · $date"
        today.minusDays(1) -> "Yesterday · $date"
        else -> date
    }
}

/** "09:30 to 09:45", "All day", or where a run of days ends, read from [day]. */
internal fun agendaTime(span: EventSpan, day: LocalDate): String {
    val until = if (span.endDate.isAfter(day)) {
        if (daysBetween(day, span.endDate) < 7) formatWeekdayShort(span.endDate) else formatSearchDate(span.endDate, day)
    } else {
        null
    }
    val start = span.startTime
    return when {
        start == null -> if (until == null) "All day" else "All day · until $until"
        span.bar -> buildString {
            append(if (span.startDate == day) formatTime(start) else "Ongoing")
            when {
                until != null -> append(" · until ").append(until)
                span.endTime != null -> append(" to ").append(formatTime(span.endTime))
            }
        }
        span.endTime != null -> "${formatTime(start)} to ${formatTime(span.endTime)}"
        else -> formatTime(start)
    }
}

@Composable
fun AgendaView(
    from: LocalDate,
    today: LocalDate,
    occurrences: List<CalendarEvent>,
    spans: Map<String, EventSpan>,
    calendars: List<Calendar>,
    taskMarks: Map<LocalDate, List<TaskMark>>,
    onEditEvent: (CalendarEvent) -> Unit,
    onOpenTask: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val days = remember(from, today, occurrences, spans, calendars, taskMarks) {
        agendaDays(from, today, occurrences, spans, calendars, taskMarks)
    }
    val colors = remember(calendars) { calendars.associate { it.id to parseCalendarColor(it.color) } }
    val empty = days.all { it.rows.isEmpty() && it.tasks.isEmpty() }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
    ) {
        days.forEachIndexed { index, agendaDay ->
            item(key = "h-${agendaDay.day}") {
                Text(
                    text = agendaDay.heading,
                    color = TextMuted,
                    fontSize = FontSize.Caption,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = if (index == 0) 10.dp else 16.dp, bottom = 6.dp),
                )
            }
            if (agendaDay.rows.isEmpty() && agendaDay.tasks.isEmpty()) {
                item(key = "e-${agendaDay.day}") {
                    Text(
                        text = if (empty) "Nothing in the next two weeks" else "Nothing scheduled",
                        color = Faint,
                        fontSize = FontSize.Body,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                    )
                }
            }
            items(agendaDay.rows, key = { "r-${agendaDay.day}-${it.event.id}" }) { row ->
                val tone = toneOnSurface(
                    row.event.calendarId?.let(colors::get) ?: Accent,
                    SealbookTheme.colors.isDark,
                )
                AgendaCard(
                    title = row.event.title.ifBlank { "Untitled" },
                    detail = listOfNotNull(row.time, row.detail).joinToString(" · "),
                    tone = tone,
                    tinted = row.allDay,
                    onClick = { onEditEvent(row.event) },
                )
            }
            items(agendaDay.tasks, key = { "t-${agendaDay.day}-${it.id}" }) { mark ->
                AgendaCard(
                    title = mark.title,
                    detail = mark.timeLabel ?: if (mark.overdue) "Overdue task" else "Task",
                    tone = null,
                    tinted = false,
                    overdue = mark.overdue,
                    onClick = { onOpenTask(mark.id) },
                )
            }
        }
    }
}

/** An event, with its calendar's colour as a bar, or a task, with a box in place of the bar. */
@Composable
private fun AgendaCard(
    title: String,
    detail: String,
    tone: Color?,
    tinted: Boolean,
    onClick: () -> Unit,
    overdue: Boolean = false,
) {
    val colors = SealbookTheme.colors
    val fill = if (tinted && tone != null) tone.copy(alpha = 0.10f) else colors.panelTint
    val edge = if (tinted && tone != null) tone.copy(alpha = 0.25f) else colors.divider
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(Radius.Md)
            .background(fill)
            .border(1.dp, edge, Radius.Md)
            .clickable(onClick = onClick)
            .height(IntrinsicSize.Min)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tone != null) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(2.dp))
                    .background(tone),
            )
        } else {
            Icon(
                Icons.Default.CheckBoxOutlineBlank,
                contentDescription = "Task",
                tint = if (overdue) Danger else TextMuted,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = TextPrimary,
                fontSize = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = detail,
                color = if (overdue) Danger else TextMuted,
                fontSize = FontSize.Caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/**
 * The selected day's week, under the view switch. The selected day is filled
 * with the accent, today takes the accent in its label, and a dot marks a day
 * with something on it.
 */
@Composable
fun WeekStrip(
    days: List<LocalDate>,
    selected: LocalDate,
    today: LocalDate,
    marked: Set<LocalDate>,
    onSelect: (LocalDate) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 8.dp)
                .selectableGroup(),
        ) {
            days.forEach { day ->
                val isSelected = day == selected
                val isToday = day == today
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(Radius.Md)
                        .selectable(selected = isSelected, role = Role.Tab) { onSelect(day) }
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = formatWeekdayShort(day),
                        color = if (isToday) Accent else TextMuted,
                        fontSize = FontSize.Label,
                        fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(Radius.Md)
                            .background(if (isSelected) Accent else Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = day.dayOfMonth.toString(),
                            color = when {
                                isSelected -> SealbookTheme.colors.onAccent
                                isToday -> Accent
                                else -> TextPrimary
                            },
                            fontSize = 15.sp,
                            fontWeight = if (isSelected || isToday) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(if (day in marked) TextMuted else Color.Transparent),
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = SealbookTheme.colors.divider)
    }
}
