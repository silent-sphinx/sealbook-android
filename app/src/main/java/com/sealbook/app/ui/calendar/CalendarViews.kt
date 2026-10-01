package com.sealbook.app.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Event
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.calendar.EventSpan
import com.sealbook.app.data.calendar.EventSpans
import com.sealbook.app.data.calendar.buildDaySlots
import com.sealbook.app.data.model.Calendar
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.ui.theme.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Sunday-first weekday initials, matching the grid's week start. */
private val WEEKDAY_INITIALS = listOf("S", "M", "T", "W", "T", "F", "S")

/**
 * How one day's segment of an event joins its neighbours.
 *
 * A multi-day event is drawn once per day it covers, so the run only reads as a
 * single unbroken line if the days in the middle are square-ended and reach
 * both edges of their cell. Only the first and last day of the run are rounded,
 * and only a single-day event is inset from the cell edges.
 */
internal data class SegmentEnds(
    /** This day is where the run begins, so its leading edge is a real end. */
    val startsRun: Boolean,
    /** This day is where the run finishes, so its trailing edge is a real end. */
    val endsRun: Boolean,
) {
    /**
     * An edge is treated one of two ways, and never a third: a real end is
     * rounded and inset from the cell, and a continuing edge is square and
     * flush to it so the next day's segment meets it with nothing in between.
     */
    val roundStart: Boolean get() = startsRun
    val roundEnd: Boolean get() = endsRun
    val insetStart: Boolean get() = startsRun
    val insetEnd: Boolean get() = endsRun
}

internal fun segmentEnds(span: EventSpan?, day: LocalDate): SegmentEnds {
    // A single-day event, and a span this client could not resolve, are both
    // ends of their own run — a self-contained pill rather than a fragment of a
    // line going nowhere.
    if (span == null || !span.bar) return SegmentEnds(startsRun = true, endsRun = true)
    return SegmentEnds(startsRun = span.startDate == day, endsRun = span.endDate == day)
}

/**
 * One event band in a month cell.
 *
 * [MONTH_BAR_HEIGHT] is shared with the spacer that stands in for an empty
 * slot, because the two have to agree exactly: a band and a blank of different
 * heights put the same event on different rows from one day to the next.
 */
private val MONTH_BAR_HEIGHT = 4.dp
private val MONTH_BAR_GAP = 1.dp
private val MONTH_BAR_RADIUS = 2.dp

/**
 * How far a real end of a run sits inside its cell. A continuing edge gets none
 * of this, which is what makes consecutive days join into one line.
 */
private val MONTH_PILL_INSET = 2.dp

private fun segmentShape(ends: SegmentEnds, radius: androidx.compose.ui.unit.Dp) = RoundedCornerShape(
    topStart = if (ends.roundStart) radius else 0.dp,
    bottomStart = if (ends.roundStart) radius else 0.dp,
    topEnd = if (ends.roundEnd) radius else 0.dp,
    bottomEnd = if (ends.roundEnd) radius else 0.dp,
)

private fun colorFor(event: CalendarEvent, calendars: List<Calendar>): Color =
    parseCalendarColor(calendars.firstOrNull { it.id == event.calendarId }?.color)

/**
 * The month grid, with the selected day's events listed underneath.
 *
 * The web client fits four labelled events into a month cell; a phone cell is a
 * fraction of that width, so a cell here carries the date and up to three
 * coloured bands and the detail moves to an agenda list below the grid. Tapping
 * a day fills the list rather than opening anything, which keeps the month
 * readable at a glance and still one tap from the event itself.
 */
@Composable
fun MonthView(
    month: LocalDate,
    days: List<LocalDate>,
    selected: LocalDate,
    today: LocalDate,
    occurrences: List<CalendarEvent>,
    spans: Map<String, EventSpan>,
    calendars: List<Calendar>,
    onSelectDay: (LocalDate) -> Unit,
    onEditEvent: (CalendarEvent) -> Unit,
    onAddEvent: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val slots = remember(days, occurrences, spans) { buildDaySlots(days, occurrences, spans) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxWidth().background(Panel)) {
            WEEKDAY_INITIALS.forEachIndexed { index, label ->
                Text(
                    text = label,
                    color = if (index == 0 || index == 6) TextMuted.copy(alpha = 0.6f) else TextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.weight(1f).padding(vertical = 6.dp),
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = Line)

        // Six fixed-height weeks, so the grid does not reflow between months.
        Column(modifier = Modifier.fillMaxWidth()) {
            days.chunked(7).forEach { week ->
                Row(modifier = Modifier.fillMaxWidth().height(58.dp)) {
                    week.forEach { day ->
                        MonthCell(
                            day = day,
                            inMonth = day.month == month.month && day.year == month.year,
                            isToday = day == today,
                            isSelected = day == selected,
                            slots = slots[day] ?: emptyList(),
                            spans = spans,
                            calendars = calendars,
                            onClick = { onSelectDay(day) },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
            }
        }

        DayAgenda(
            day = selected,
            today = today,
            occurrences = occurrences,
            spans = spans,
            calendars = calendars,
            onEditEvent = onEditEvent,
            onAddEvent = onAddEvent,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun MonthCell(
    day: LocalDate,
    inMonth: Boolean,
    isToday: Boolean,
    isSelected: Boolean,
    slots: List<CalendarEvent?>,
    spans: Map<String, EventSpan>,
    calendars: List<Calendar>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cellBackground = when {
        !inMonth -> Panel.copy(alpha = 0.4f)
        isWeekend(day) -> Panel.copy(alpha = 0.6f)
        else -> Background
    }
    // No horizontal padding: a multi-day band has to reach both edges of the
    // cell so it meets its neighbours and the run draws as one unbroken line.
    // The web client gets there from the other direction, bleeding each segment
    // back over the cell's padding with negative margins. Anything that needs
    // insetting does it itself — the date is centred, and a single-day pill
    // carries [MONTH_PILL_INSET].
    Column(
        modifier = modifier
            .background(if (isSelected) Surface else cellBackground)
            .clickable(onClick = onClick)
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(if (isToday) Accent else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = day.dayOfMonth.toString(),
                color = when {
                    isToday -> Background
                    !inMonth -> TextMuted.copy(alpha = 0.4f)
                    else -> TextPrimary
                },
                fontSize = 11.sp,
                fontWeight = if (isToday || isSelected) FontWeight.SemiBold else FontWeight.Normal,
            )
        }

        Spacer(modifier = Modifier.height(2.dp))

        // Three rows is what the cell height allows; a day with more shows the
        // overflow as a count so the cell never silently drops events.
        val visibleSlots = slots.take(3)
        val hiddenCount = slots.count { it != null } - visibleSlots.count { it != null }
        visibleSlots.forEach { event ->
            if (event == null) {
                // Exactly a band's height. A taller spacer would push the bands
                // below it out of line with the same event's segment on a
                // neighbouring day, and the run would read as a staircase.
                Spacer(modifier = Modifier.height(MONTH_BAR_HEIGHT).fillMaxWidth())
            } else {
                val span = spans[event.id]
                val bar = span?.bar == true
                val color = colorFor(event, calendars)
                val ends = segmentEnds(span, day)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = if (ends.insetStart) MONTH_PILL_INSET else 0.dp,
                            end = if (ends.insetEnd) MONTH_PILL_INSET else 0.dp,
                        )
                        .height(MONTH_BAR_HEIGHT)
                        .clip(segmentShape(ends, MONTH_BAR_RADIUS))
                        .background(if (bar) color.copy(alpha = 0.75f) else color),
                )
            }
            Spacer(modifier = Modifier.height(MONTH_BAR_GAP))
        }
        if (hiddenCount > 0) {
            Text(
                text = "+$hiddenCount",
                color = TextMuted,
                fontSize = 8.sp,
                lineHeight = 9.sp,
            )
        }
    }
}

/** The selected day's events, in start order, with the all-day ones first. */
@Composable
fun DayAgenda(
    day: LocalDate,
    today: LocalDate,
    occurrences: List<CalendarEvent>,
    spans: Map<String, EventSpan>,
    calendars: List<Calendar>,
    onEditEvent: (CalendarEvent) -> Unit,
    onAddEvent: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val onDay = remember(day, occurrences, spans) {
        occurrences
            .filter { spans[it.id]?.covers(day) == true }
            .sortedWith(
                compareByDescending<CalendarEvent> { spans[it.id]?.bar == true }
                    .thenBy { spans[it.id]?.startTime ?: LocalTime.MIDNIGHT }
                    .thenBy { it.title }
            )
    }

    Column(modifier = modifier.fillMaxWidth()) {
        HorizontalDivider(thickness = 1.dp, color = Line)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Panel.copy(alpha = 0.5f))
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (day == today) "Today · ${formatDayMonth(day)}" else formatFullDate(day),
                color = if (day == today) Accent else TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (onDay.isEmpty()) "No events" else "${onDay.size} event${if (onDay.size == 1) "" else "s"}",
                color = TextMuted,
                fontSize = 11.sp,
            )
        }
        HorizontalDivider(thickness = 1.dp, color = Line)

        if (onDay.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(min = 90.dp)
                    .clickable { onAddEvent(day) },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.Event,
                        contentDescription = null,
                        tint = TextMuted.copy(alpha = 0.4f),
                        modifier = Modifier.size(26.dp),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("Nothing on this day", color = TextMuted, fontSize = 12.sp)
                    Text("Tap to add an event", color = TextMuted.copy(alpha = 0.7f), fontSize = 11.sp)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 4.dp, horizontal = 12.dp),
            ) {
                items(onDay, key = { it.id }) { event ->
                    AgendaRow(
                        event = event,
                        span = spans[event.id],
                        day = day,
                        color = colorFor(event, calendars),
                        calendarName = calendars.firstOrNull { it.id == event.calendarId }?.name,
                        onClick = { onEditEvent(event) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AgendaRow(
    event: CalendarEvent,
    span: EventSpan?,
    day: LocalDate,
    color: Color,
    calendarName: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(start = 0.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.width(3.dp).height(46.dp).background(color))
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(
                text = event.title,
                color = TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val detail = buildList {
                add(spanLabel(span, day))
                event.location?.takeIf { it.isNotBlank() }?.let { add(it) }
                calendarName?.let { add(it) }
            }.joinToString(" · ")
            Text(
                text = detail,
                color = TextMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * How an event's timing reads on a given day: its times when it starts and ends
 * there, "All day", or which part of a longer run this day is.
 */
private fun spanLabel(span: EventSpan?, day: LocalDate): String {
    if (span == null) return ""
    if (span.bar) {
        if (span.days <= 1L) return "All day"
        val index = daysBetween(span.startDate, day) + 1
        return "All day · day $index of ${span.days}"
    }
    val start = span.startTime?.let { formatTime(it) } ?: "All day"
    val end = span.endTime?.let { formatTime(it) }
    return if (end != null) "$start – $end" else start
}

/** One hour row's worth of label down the left of a timeline. */
@Composable
private fun HourGutter(modifier: Modifier = Modifier) {
    Column(modifier = modifier.width(52.dp)) {
        (0 until 24).forEach { hour ->
            Box(modifier = Modifier.fillMaxWidth().height(HOUR_HEIGHT_DP.dp)) {
                Text(
                    text = formatHour(hour),
                    color = TextMuted,
                    fontSize = 9.sp,
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = 6.dp, top = 2.dp),
                )
            }
        }
    }
}

/**
 * Where overlapping events sit in a timeline column.
 *
 * Each run of mutually overlapping events is packed into the fewest lanes that
 * keep them apart, and every event in that run is drawn at the same width, so a
 * pair of clashing meetings reads as a clash rather than as one hiding the other.
 */
private data class TimedBlock(
    val event: CalendarEvent,
    val startMinutes: Int,
    val endMinutes: Int,
    val lane: Int,
    val lanes: Int,
)

private fun timedBlocksFor(
    events: List<CalendarEvent>,
    spans: Map<String, EventSpan>,
    day: LocalDate,
): List<TimedBlock> {
    val blocks = events
        .mapNotNull { event ->
            val span = spans[event.id] ?: return@mapNotNull null
            if (span.bar || span.startDate != day) return@mapNotNull null
            val start = minutesOf(span.startTime ?: LocalTime.MIDNIGHT)
            var end = span.endTime?.let { minutesOf(it) } ?: (start + 60)
            // A zero-length or inverted event still needs a tappable height.
            if (end <= start) end = start + 30
            TimedBlock(event, start, minOf(end, DAY_MINUTES), 0, 1)
        }
        .sortedWith(compareBy({ it.startMinutes }, { -it.endMinutes }))

    val laid = mutableListOf<TimedBlock>()
    var cluster = mutableListOf<TimedBlock>()
    var clusterEnd = -1

    fun flush() {
        if (cluster.isEmpty()) return
        val laneEnds = mutableListOf<Int>()
        val placed = cluster.map { block ->
            val lane = laneEnds.indexOfFirst { it <= block.startMinutes }
            if (lane == -1) {
                laneEnds.add(block.endMinutes)
                block.copy(lane = laneEnds.size - 1)
            } else {
                laneEnds[lane] = block.endMinutes
                block.copy(lane = lane)
            }
        }
        placed.forEach { laid.add(it.copy(lanes = laneEnds.size)) }
        cluster = mutableListOf()
        clusterEnd = -1
    }

    for (block in blocks) {
        if (cluster.isNotEmpty() && block.startMinutes >= clusterEnd) flush()
        cluster.add(block)
        clusterEnd = maxOf(clusterEnd, block.endMinutes)
    }
    flush()
    return laid
}

/**
 * All-day and multi-day events above a timeline. Reuses the month grid's row
 * packing so a band stays continuous across the days it covers.
 */
@Composable
private fun AllDayStrip(
    days: List<LocalDate>,
    occurrences: List<CalendarEvent>,
    spans: Map<String, EventSpan>,
    calendars: List<Calendar>,
    columnWidth: androidx.compose.ui.unit.Dp?,
    onEditEvent: (CalendarEvent) -> Unit,
) {
    val slots = remember(days, occurrences, spans) { buildDaySlots(days, occurrences, spans) }
    val rows = days.maxOfOrNull { day -> slots[day]?.count { it != null } ?: 0 } ?: 0
    if (rows == 0) return

    Row(modifier = Modifier.fillMaxWidth().height((rows * 18 + 8).dp)) {
        Box(modifier = Modifier.width(52.dp), contentAlignment = Alignment.TopEnd) {
            Text(
                "All day",
                color = TextMuted,
                fontSize = 9.sp,
                modifier = Modifier.padding(end = 6.dp, top = 4.dp),
            )
        }
        days.forEach { day ->
            val daySlots = slots[day] ?: emptyList()
            // No horizontal padding, for the same reason the month cell has
            // none: a band has to reach both edges to meet the next day's and
            // draw the run as one line.
            Column(
                modifier = (if (columnWidth != null) Modifier.width(columnWidth) else Modifier.weight(1f))
                    .fillMaxHeight()
                    .padding(vertical = 2.dp),
            ) {
                (0 until rows).forEach { index ->
                    val event = daySlots.getOrNull(index)
                    if (event == null) {
                        Spacer(modifier = Modifier.height(16.dp).fillMaxWidth())
                    } else {
                        val span = spans[event.id]
                        val color = colorFor(event, calendars)
                        val ends = segmentEnds(span, day)
                        val startsHere = span?.startDate == day
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = if (ends.insetStart) MONTH_PILL_INSET else 0.dp,
                                    end = if (ends.insetEnd) MONTH_PILL_INSET else 0.dp,
                                )
                                .height(16.dp)
                                .clip(segmentShape(ends, MONTH_BAR_RADIUS))
                                .background(color.copy(alpha = 0.22f))
                                .clickable { onEditEvent(event) },
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (startsHere) {
                                Box(modifier = Modifier.width(2.dp).fillMaxHeight().background(color))
                            }
                            Text(
                                text = if (startsHere || day.dayOfWeek.value % 7 == 0) event.title else "",
                                color = if (isLegibleOnDark(color)) color else TextPrimary,
                                fontSize = 9.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 4.dp, end = 2.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                }
            }
        }
    }
    HorizontalDivider(thickness = 1.dp, color = Line)
}

/**
 * One day of a timeline: an hour grid you can tap to create an event, with
 * timed events positioned over it.
 */
@Composable
private fun DayColumn(
    day: LocalDate,
    occurrences: List<CalendarEvent>,
    spans: Map<String, EventSpan>,
    calendars: List<Calendar>,
    isToday: Boolean,
    nowMinutes: Int,
    onAddEvent: (LocalDate, Int) -> Unit,
    onEditEvent: (CalendarEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val blocks = remember(day, occurrences, spans) { timedBlocksFor(occurrences, spans, day) }

    BoxWithConstraints(
        modifier = modifier
            .height((HOUR_HEIGHT_DP * 24).dp)
            .background(if (isToday) AccentGlow else Color.Transparent),
    ) {
        val columnWidth = maxWidth
        Column(modifier = Modifier.fillMaxSize()) {
            (0 until 24).forEach { hour ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(HOUR_HEIGHT_DP.dp)
                        .clickable { onAddEvent(day, hour) },
                ) {
                    HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.5f))
                }
            }
        }

        blocks.forEach { block ->
            val color = colorFor(block.event, calendars)
            val duration = block.endMinutes - block.startMinutes
            val laneWidth = columnWidth / block.lanes
            val compact = duration < 45
            Box(
                modifier = Modifier
                    .offset(
                        x = laneWidth * block.lane + 1.dp,
                        y = (block.startMinutes / 60f * HOUR_HEIGHT_DP).dp,
                    )
                    .width(laneWidth - 2.dp)
                    .height(maxOf((duration / 60f * HOUR_HEIGHT_DP).dp - 2.dp, 18.dp))
                    .clip(RoundedCornerShape(4.dp))
                    .background(color.copy(alpha = 0.26f))
                    .clickable { onEditEvent(block.event) },
            ) {
                Box(modifier = Modifier.width(2.dp).fillMaxHeight().background(color))
                Column(modifier = Modifier.padding(start = 5.dp, end = 3.dp, top = 1.dp)) {
                    Text(
                        text = block.event.title,
                        color = if (isLegibleOnDark(color)) color else TextPrimary,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = if (compact) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!compact) {
                        spans[block.event.id]?.startTime?.let {
                            Text(
                                text = formatTime(it),
                                color = TextMuted,
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        if (isToday) {
            // Accent rule across today's column at the current local time.
            Box(
                modifier = Modifier
                    .offset(y = (nowMinutes / 60f * HOUR_HEIGHT_DP).dp)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Danger),
            )
        }
    }
}

/**
 * Scrolls a timeline to the part of the day people actually use rather than to
 * midnight, re-anchoring when the visible day changes but not as the clock
 * ticks, so it never yanks the view out from under a scroll.
 */
@Composable
private fun rememberTimelineScroll(scrollKey: Any, targetMinutes: Int): androidx.compose.foundation.ScrollState {
    val state = rememberScrollState()
    val density = LocalDensity.current
    // One hour of lead-in above the target, so the first event is not flush
    // against the top edge.
    val offset = with(density) { ((targetMinutes / 60f) * HOUR_HEIGHT_DP - HOUR_HEIGHT_DP).dp.roundToPx() }
    LaunchedEffect(scrollKey) {
        state.scrollTo(maxOf(0, offset))
    }
    return state
}

/** Earliest timed event across [days], or 8am when there is nothing to show. */
private fun firstEventMinutes(
    days: List<LocalDate>,
    occurrences: List<CalendarEvent>,
    spans: Map<String, EventSpan>,
): Int {
    val earliest = days.flatMap { timedBlocksFor(occurrences, spans, it) }.minOfOrNull { it.startMinutes }
    return earliest ?: (8 * 60)
}

@Composable
fun DayTimelineView(
    day: LocalDate,
    today: LocalDate,
    occurrences: List<CalendarEvent>,
    spans: Map<String, EventSpan>,
    calendars: List<Calendar>,
    nowMinutes: Int,
    onAddEvent: (LocalDate, Int) -> Unit,
    onEditEvent: (CalendarEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberTimelineScroll(day, firstEventMinutes(listOf(day), occurrences, spans))
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Panel.copy(alpha = 0.5f))
                .padding(horizontal = 16.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatWeekdayLong(day),
                color = if (day == today) Accent else TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = formatDayMonth(day), color = TextMuted, fontSize = 11.sp)
        }
        HorizontalDivider(thickness = 1.dp, color = Line)
        AllDayStrip(listOf(day), occurrences, spans, calendars, null, onEditEvent)
        Row(modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll)) {
            HourGutter()
            VerticalDivider(thickness = 1.dp, color = Line)
            DayColumn(
                day = day,
                occurrences = occurrences,
                spans = spans,
                calendars = calendars,
                isToday = day == today,
                nowMinutes = nowMinutes,
                onAddEvent = onAddEvent,
                onEditEvent = onEditEvent,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * Seven timeline columns side by side.
 *
 * A week of columns does not fit a phone at a usable width, so the whole
 * timeline scrolls sideways at a fixed column width rather than squeezing seven
 * columns into the screen.
 */
@Composable
fun WeekTimelineView(
    days: List<LocalDate>,
    selected: LocalDate,
    today: LocalDate,
    occurrences: List<CalendarEvent>,
    spans: Map<String, EventSpan>,
    calendars: List<Calendar>,
    nowMinutes: Int,
    onSelectDay: (LocalDate) -> Unit,
    onAddEvent: (LocalDate, Int) -> Unit,
    onEditEvent: (CalendarEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val verticalScroll = rememberTimelineScroll(days.first(), firstEventMinutes(days, occurrences, spans))
    val horizontalScroll = rememberScrollState()
    val columnWidth = 96.dp

    Column(modifier = modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(horizontalScroll)) {
            Column {
                Row(modifier = Modifier.background(Panel.copy(alpha = 0.5f))) {
                    Spacer(modifier = Modifier.width(52.dp))
                    days.forEach { day ->
                        Column(
                            modifier = Modifier
                                .width(columnWidth)
                                .clickable { onSelectDay(day) }
                                .padding(vertical = 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = formatWeekdayShort(day).uppercase(),
                                color = TextMuted,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.sp,
                            )
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(if (day == today) Accent else Color.Transparent),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = day.dayOfMonth.toString(),
                                    color = if (day == today) Background else TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = if (day == today || day == selected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = Line)
                AllDayStrip(days, occurrences, spans, calendars, columnWidth, onEditEvent)
                Row(modifier = Modifier.verticalScroll(verticalScroll)) {
                    HourGutter()
                    VerticalDivider(thickness = 1.dp, color = Line)
                    days.forEach { day ->
                        DayColumn(
                            day = day,
                            occurrences = occurrences,
                            spans = spans,
                            calendars = calendars,
                            isToday = day == today,
                            nowMinutes = nowMinutes,
                            onAddEvent = onAddEvent,
                            onEditEvent = onEditEvent,
                            modifier = Modifier.width(columnWidth),
                        )
                        VerticalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
                    }
                }
            }
        }
    }
}

/**
 * Twelve months at once, with a dot under every day that has something on it.
 * Tapping a day drops into that day's timeline.
 */
@Composable
fun YearView(
    year: Int,
    today: LocalDate,
    selected: LocalDate,
    occurrences: List<CalendarEvent>,
    spans: Map<String, EventSpan>,
    onOpenDay: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    // One pass over the year's occurrences, rather than re-scanning every event
    // for each of the ~370 day cells the twelve months add up to.
    val marked = remember(occurrences, spans) {
        val days = mutableSetOf<LocalDate>()
        for (event in occurrences) {
            val span = spans[event.id] ?: continue
            var cursor = span.startDate
            // Bounded at a year so a malformed span cannot spin forever.
            var steps = 0
            while (!cursor.isAfter(span.endDate) && steps < 366) {
                days.add(cursor)
                cursor = cursor.plusDays(1)
                steps += 1
            }
        }
        days
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        (1..12).chunked(3).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth()) {
                row.forEach { monthValue ->
                    YearMonth(
                        month = LocalDate.of(year, monthValue, 1),
                        today = today,
                        selected = selected,
                        marked = marked,
                        onOpenDay = onOpenDay,
                        modifier = Modifier.weight(1f).padding(4.dp),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun YearMonth(
    month: LocalDate,
    today: LocalDate,
    selected: LocalDate,
    marked: Set<LocalDate>,
    onOpenDay: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cells = remember(month) { monthGridDays(month) }
    val isCurrentMonth = month.month == today.month && month.year == today.year

    Column(modifier = modifier) {
        Text(
            text = formatMonth(month),
            color = if (isCurrentMonth) Accent else TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(3.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            WEEKDAY_INITIALS.forEach { label ->
                Text(
                    text = label,
                    color = TextMuted.copy(alpha = 0.7f),
                    fontSize = 7.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        cells.chunked(7).forEach { week ->
            Row(modifier = Modifier.fillMaxWidth()) {
                week.forEach { day ->
                    // Neighbouring months are left blank: at this size they add
                    // noise without helping anyone read the year.
                    if (day.month != month.month) {
                        Spacer(modifier = Modifier.weight(1f).height(14.dp))
                    } else {
                        Box(
                            modifier = Modifier.weight(1f).height(14.dp).clickable { onOpenDay(day) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(13.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            day == today -> Accent
                                            day == selected -> Surface
                                            else -> Color.Transparent
                                        }
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = day.dayOfMonth.toString(),
                                    color = if (day == today) Background else TextPrimary,
                                    fontSize = 7.sp,
                                    fontWeight = if (day == today) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                            if (marked.contains(day) && day != today) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .size(2.5.dp)
                                        .clip(CircleShape)
                                        .background(Accent),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Events anywhere in the vault that match a query, nearest upcoming first. */
data class EventSearchResult(
    val event: CalendarEvent,
    val date: LocalDate,
    val dateLabel: String,
    val timeLabel: String?,
    val color: Color,
    val calendarName: String?,
)

/** How many matches to resolve dates for, and how many of those to show. */
private const val SEARCH_SCAN_LIMIT = 80
private const val SEARCH_RESULT_LIMIT = 25

/**
 * Searches every stored event rather than the visible window, so a result can
 * be in a month you are not looking at — that is the point of searching. A
 * repeating event is reported at its next occurrence from today, since its
 * stored start may be years in the past.
 */
fun searchEvents(
    events: List<CalendarEvent>,
    calendars: List<Calendar>,
    rawQuery: String,
    today: LocalDate,
    zone: ZoneId,
): List<EventSearchResult> {
    val query = rawQuery.trim().lowercase()
    if (query.isEmpty()) return emptyList()

    val horizon = today.plusYears(2)
    val matches = events.filter { event ->
        event.title.lowercase().contains(query) ||
            event.location?.lowercase()?.contains(query) == true ||
            event.notes?.lowercase()?.contains(query) == true ||
            event.participants.any { it.lowercase().contains(query) }
    }.take(SEARCH_SCAN_LIMIT)

    val resolved = matches.mapNotNull { event ->
        val shown = if (event.recurrence != null) {
            com.sealbook.app.data.calendar.Recurrence
                .expand(listOf(event), today, horizon, zone)
                .firstOrNull()
                ?.event
                ?: event
        } else {
            event
        }
        val span = EventSpans.of(shown, zone) ?: return@mapNotNull null
        val calendar = calendars.firstOrNull { it.id == event.calendarId }
        EventSearchResult(
            event = event,
            date = span.startDate,
            dateLabel = formatSearchDate(span.startDate, today),
            timeLabel = if (span.bar) "All day" else span.startTime?.let { formatTime(it) },
            color = parseCalendarColor(calendar?.color),
            calendarName = calendar?.name,
        )
    }

    // Upcoming first, nearest ahead; then past, most recent first. Plain date
    // order would bury what you are most likely looking for under old events.
    return resolved
        .sortedWith(
            compareBy<EventSearchResult> { it.date.isBefore(today) }
                .thenBy { if (it.date.isBefore(today)) -it.date.toEpochDay() else it.date.toEpochDay() }
        )
        .take(SEARCH_RESULT_LIMIT)
}
