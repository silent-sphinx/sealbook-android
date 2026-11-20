package com.sealbook.app.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import com.sealbook.app.data.calendar.EventSpan
import com.sealbook.app.data.calendar.EventSpans
import com.sealbook.app.data.calendar.buildDaySlots
import com.sealbook.app.data.model.Calendar
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.task.TaskMark
import com.sealbook.app.ui.theme.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Sunday-first weekday initials, matching the grid's week start. */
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

private fun colorFor(event: CalendarEvent, calendars: List<Calendar>): Color =
    parseCalendarColor(calendars.firstOrNull { it.id == event.calendarId }?.color)

/**
 * A day number, optionally ringed.
 *
 * The digits are centred on their glyph box rather than their line box. By
 * default a line box carries the font's full ascent and descent, which are not
 * symmetrical about the digits, so centring it leaves the number visibly high
 * in the ring; trimming to the glyph box and centring that puts it where the
 * eye expects. The three places that ring a date all come through here so they
 * cannot drift apart.
 */
@Composable
private fun DayNumberBadge(
    day: LocalDate,
    diameter: Dp,
    fontSize: TextUnit,
    fill: Color,
    textColor: Color,
    bold: Boolean,
) {
    Box(
        modifier = Modifier
            .size(diameter)
            .clip(CircleShape)
            .background(fill),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = day.dayOfMonth.toString(),
            color = textColor,
            fontSize = fontSize,
            lineHeight = fontSize,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 1,
            style = GRID_LABEL_STYLE,
        )
    }
}

/**
 * How tall one event chip is, and the gap under it.
 *
 * [MONTH_CHIP_HEIGHT] is shared with the blank that stands in for an empty slot,
 * because the two have to agree exactly: a chip and a blank of different heights
 * put the same event on different rows from one day to the next, and a run then
 * reads as a staircase instead of a line.
 */
private val MONTH_CHIP_HEIGHT = 13.dp
private const val MAX_MONTH_TASK_MARKS = 2
private val MONTH_CHIP_GAP = 2.dp
private val MONTH_CHIP_RADIUS = 2.dp

/** The ring around a day number, and the row it sits in. */
private val MONTH_DATE_CIRCLE = 18.dp

/** Derived, so the ring always has 2.dp of slack above and below to centre in. */
private val MONTH_DATE_HEIGHT = MONTH_DATE_CIRCLE + 4.dp

/**
 * Clear space between the date and the first chip.
 *
 * Counted in the chip capacity below, like every other fixed height in the
 * cell: a gap the capacity does not know about is room the last chip thinks it
 * has, and it would be clipped by the row boundary instead.
 */
private val MONTH_DATE_GAP = 6.dp

/**
 * How far a real end of a run sits inside its cell. A continuing edge gets none
 * of this, which is what makes consecutive days join into one line.
 */
private val MONTH_CHIP_INSET = 2.dp

/** One all-day band above a timeline, the gap under it, and the strip's own inset. */
private val ALL_DAY_CHIP_HEIGHT = 16.dp
private val ALL_DAY_CHIP_GAP = 2.dp
private val ALL_DAY_STRIP_PADDING = 2.dp

/** Clear space between the last band and the rule that closes the strip off. */
private val ALL_DAY_STRIP_FOOT = 4.dp

/** The line box every label in the hour gutter and the all-day strip is laid out in. */
private val GRID_LABEL_LINE = 11.sp

/**
 * Text metrics for a label that has to line up with something drawn, rather than
 * just flow.
 *
 * A `Text` that overrides only `fontSize` keeps the 24.sp line height it inherits
 * from the body style, so a 9.sp label is laid out in a box close to three times
 * the height of its own glyphs. Centring that box in a 16.dp chip, or hanging it
 * off an hour rule, then puts the glyphs nowhere near where the box says they are.
 * Trimming the line to its own height is what makes the two agree.
 */
private val GRID_LABEL_STYLE = TextStyle(
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.Both,
    ),
)

private fun segmentShape(ends: SegmentEnds, radius: androidx.compose.ui.unit.Dp) = RoundedCornerShape(
    topStart = if (ends.roundStart) radius else 0.dp,
    bottomStart = if (ends.roundStart) radius else 0.dp,
    topEnd = if (ends.roundEnd) radius else 0.dp,
    bottomEnd = if (ends.roundEnd) radius else 0.dp,
)

/**
 * The month grid.
 *
 * The grid is the whole screen: six week rows share the height evenly and a cell
 * carries its events as filled chips with their titles, rather than as unlabelled
 * marks explained by a list underneath. How many chips fit is measured once from
 * the real row height and applied to every cell, so the capacity follows the
 * device instead of being guessed at, and a day with more than fits says so with
 * an ellipsis rather than dropping them silently.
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
    modifier: Modifier = Modifier,
    taskMarks: Map<LocalDate, List<TaskMark>> = emptyMap(),
    onOpenTask: (String) -> Unit = {},
) {
    val slots = remember(days, occurrences, spans) { buildDaySlots(days, occurrences, spans) }
    val headings = remember { weekdayInitials() }

    Column(modifier = modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
            headings.forEachIndexed { index, label ->
                // The column today falls in is picked out, so the grid can be
                // read at a glance without hunting for the ringed date.
                val isToday = index == indexInWeek(today)
                Text(
                    text = label,
                    color = if (isToday) Accent else TextMuted,
                    fontSize = FontSize.Label,
                    fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Medium,
                    letterSpacing = 0.5.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = Line)

        BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val weeks = days.chunked(7)
            val rowHeight = maxHeight / weeks.size
            // Measured once here rather than per cell: every cell has to agree
            // about how many chips it shows, or a run would be truncated on one
            // day and not the next.
            val chipCapacity = remember(rowHeight) {
                val room = rowHeight - MONTH_DATE_HEIGHT - MONTH_DATE_GAP
                if (room <= 0.dp) 0 else (room / (MONTH_CHIP_HEIGHT + MONTH_CHIP_GAP)).toInt()
            }

            Column(modifier = Modifier.fillMaxSize()) {
                weeks.forEach { week ->
                    Row(modifier = Modifier.fillMaxWidth().height(rowHeight)) {
                        week.forEach { day ->
                            MonthCell(
                                day = day,
                                inMonth = day.month == month.month && day.year == month.year,
                                isToday = day == today,
                                isSelected = day == selected,
                                slots = slots[day] ?: emptyList(),
                                spans = spans,
                                calendars = calendars,
                                chipCapacity = chipCapacity,
                                marks = taskMarks[day].orEmpty(),
                                onClick = { onSelectDay(day) },
                                onEditEvent = onEditEvent,
                                onOpenTask = onOpenTask,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = Line.copy(alpha = 0.6f))
                }
            }
        }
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
    chipCapacity: Int,
    marks: List<TaskMark>,
    onClick: () -> Unit,
    onEditEvent: (CalendarEvent) -> Unit,
    onOpenTask: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val visible = slots.take(chipCapacity)
    // Tasks take what room the events leave, at most two as on web.
    val shownMarks = marks.take(minOf(MAX_MONTH_TASK_MARKS, chipCapacity - visible.size).coerceAtLeast(0))
    val hidden = slots.count { it != null } - visible.count { it != null } + marks.size - shownMarks.size

    // No horizontal padding: a multi-day chip has to reach both edges of the
    // cell so it meets its neighbours and the run draws as one unbroken line.
    // Anything that needs insetting does it itself.
    Column(
        modifier = modifier
            .background(if (isSelected) AccentFaint else Color.Transparent)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Full width and centred, with the row taller than the ring so there is
        // slack for it to sit in rather than being wedged against the top.
        Box(
            modifier = Modifier.fillMaxWidth().height(MONTH_DATE_HEIGHT),
            contentAlignment = Alignment.Center,
        ) {
            DayNumberBadge(
                day = day,
                diameter = MONTH_DATE_CIRCLE,
                fontSize = FontSize.Label,
                fill = when {
                    isToday -> Accent
                    isSelected -> AccentSoft
                    else -> Color.Transparent
                },
                textColor = when {
                    isToday -> Background
                    !inMonth -> TextMuted.copy(alpha = 0.45f)
                    else -> TextPrimary
                },
                bold = isToday || isSelected,
            )
        }

        Spacer(modifier = Modifier.height(MONTH_DATE_GAP))

        visible.forEach { event ->
            if (event == null) {
                // Exactly a chip's height, so the chips below it stay level with
                // the same event's segment on a neighbouring day.
                Spacer(modifier = Modifier.height(MONTH_CHIP_HEIGHT).fillMaxWidth())
            } else {
                MonthChip(
                    event = event,
                    span = spans[event.id],
                    day = day,
                    color = colorFor(event, calendars),
                    onClick = { onEditEvent(event) },
                )
            }
            Spacer(modifier = Modifier.height(MONTH_CHIP_GAP))
        }
        shownMarks.forEach { mark ->
            TaskMarkRow(mark, MONTH_CHIP_HEIGHT, 8.sp, compact = true) { onOpenTask(mark.id) }
            Spacer(modifier = Modifier.height(MONTH_CHIP_GAP))
        }

        if (hidden > 0) {
            Text(
                text = "•••",
                color = TextMuted,
                fontSize = FontSize.Label,
                lineHeight = 9.sp,
                maxLines = 1,
            )
        }
    }
}

/**
 * One day's slice of an event: a filled chip carrying the title.
 *
 * A run of days is one chip per day, so the title is written only where the run
 * starts — and again at the start of each week, since a run that crosses a row
 * boundary would otherwise continue for a whole week with nothing to say what it
 * is.
 */
@Composable
private fun MonthChip(
    event: CalendarEvent,
    span: EventSpan?,
    day: LocalDate,
    color: Color,
    onClick: () -> Unit,
) {
    val ends = segmentEnds(span, day)
    val labelled = ends.startsRun || isFirstDayOfWeek(day)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = if (ends.insetStart) MONTH_CHIP_INSET else 0.dp,
                end = if (ends.insetEnd) MONTH_CHIP_INSET else 0.dp,
            )
            .height(MONTH_CHIP_HEIGHT)
            .clip(segmentShape(ends, MONTH_CHIP_RADIUS))
            .background(color)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (labelled) {
            Text(
                text = event.title,
                // Calendar colours are user-chosen, so the label takes whichever
                // of the two theme extremes the fill can actually carry.
                color = if (isLegibleOnDark(color)) Background else TextPrimary,
                fontSize = FontSize.Label,
                lineHeight = 9.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = GRID_LABEL_STYLE,
                modifier = Modifier.padding(horizontal = 3.dp),
            )
        }
    }
}

/** One hour row's worth of label down the left of a timeline. */
@Composable
private fun HourGutter(modifier: Modifier = Modifier) {
    // Each label straddles the rule it names rather than hanging below it, so an
    // event at 10:00 — which is drawn flush with that rule — and the "10 AM" beside
    // it share an edge.
    val halfLabel = with(LocalDensity.current) { (GRID_LABEL_LINE / 2f).toDp() }
    Column(modifier = modifier.width(52.dp)) {
        (0 until 24).forEach { hour ->
            Box(modifier = Modifier.fillMaxWidth().height(HOUR_HEIGHT_DP.dp)) {
                // Midnight is left unlabelled: its rule is the top edge of the
                // scrolling area, so half the label would be cropped away.
                if (hour > 0) {
                    Text(
                        text = formatHour(hour),
                        color = TextMuted,
                        fontSize = FontSize.Label,
                        lineHeight = GRID_LABEL_LINE,
                        maxLines = 1,
                        style = GRID_LABEL_STYLE,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(y = -halfLabel)
                            .padding(end = 6.dp),
                    )
                }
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
    taskMarks: Map<LocalDate, List<TaskMark>>,
    onOpenTask: (String) -> Unit,
) {
    val slots = remember(days, occurrences, spans) { buildDaySlots(days, occurrences, spans) }
    val eventRows = days.maxOfOrNull { day -> slots[day]?.count { it != null } ?: 0 } ?: 0
    val markRows = days.maxOfOrNull { day -> taskMarks[day]?.size ?: 0 } ?: 0
    val rows = eventRows + markRows
    if (rows == 0) return

    val rowHeight = ALL_DAY_CHIP_HEIGHT + ALL_DAY_CHIP_GAP
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeight * rows + ALL_DAY_STRIP_PADDING * 2 + ALL_DAY_STRIP_FOOT),
    ) {
        Box(modifier = Modifier.width(52.dp).padding(top = ALL_DAY_STRIP_PADDING)) {
            // Boxed to the height of one band so it centres on the first chip
            // rather than on the whole strip, which grows with every extra row.
            Text(
                "All day",
                color = TextMuted,
                fontSize = FontSize.Label,
                lineHeight = GRID_LABEL_LINE,
                maxLines = 1,
                style = GRID_LABEL_STYLE,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .height(ALL_DAY_CHIP_HEIGHT)
                    .wrapContentHeight()
                    .padding(end = 6.dp),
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
                    .padding(vertical = ALL_DAY_STRIP_PADDING),
            ) {
                (0 until eventRows).forEach { index ->
                    val event = daySlots.getOrNull(index)
                    if (event == null) {
                        Spacer(modifier = Modifier.height(ALL_DAY_CHIP_HEIGHT).fillMaxWidth())
                    } else {
                        val span = spans[event.id]
                        val color = colorFor(event, calendars)
                        val ends = segmentEnds(span, day)
                        val startsHere = span?.startDate == day
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = if (ends.insetStart) MONTH_CHIP_INSET else 0.dp,
                                    end = if (ends.insetEnd) MONTH_CHIP_INSET else 0.dp,
                                )
                                .height(ALL_DAY_CHIP_HEIGHT)
                                .clip(segmentShape(ends, MONTH_CHIP_RADIUS))
                                .background(color.copy(alpha = 0.22f))
                                .clickable { onEditEvent(event) },
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (startsHere) {
                                Box(modifier = Modifier.width(2.dp).fillMaxHeight().background(color))
                            }
                            Text(
                                text = if (startsHere || isFirstDayOfWeek(day)) event.title else "",
                                color = if (isLegibleOnDark(color)) color else TextPrimary,
                                fontSize = FontSize.Label,
                                lineHeight = GRID_LABEL_LINE,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = GRID_LABEL_STYLE,
                                modifier = Modifier.padding(start = 4.dp, end = 2.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(ALL_DAY_CHIP_GAP))
                }
                taskMarks[day].orEmpty().forEach { mark ->
                    TaskMarkRow(mark, ALL_DAY_CHIP_HEIGHT, 9.sp, compact = false) { onOpenTask(mark.id) }
                    Spacer(modifier = Modifier.height(ALL_DAY_CHIP_GAP))
                }
            }
        }
    }
    HorizontalDivider(thickness = 1.dp, color = Line)
}

/** The web's `TaskChip`: a due task on the grid, red when overdue; tapping opens it. */
@Composable
private fun TaskMarkRow(mark: TaskMark, height: Dp, fontSize: TextUnit, compact: Boolean, onClick: () -> Unit) {
    val tint = if (mark.overdue) Danger else TextMuted
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .padding(horizontal = if (compact) 1.dp else 3.dp)
            .clip(RoundedCornerShape(3.dp))
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Default.CheckBoxOutlineBlank,
            contentDescription = "Task",
            tint = tint,
            modifier = Modifier.size(if (compact) 7.dp else 10.dp),
        )
        Spacer(modifier = Modifier.width(2.dp))
        Text(
            text = if (mark.timeLabel != null && !compact) "${mark.timeLabel} ${mark.title}" else mark.title,
            color = tint,
            fontSize = fontSize,
            lineHeight = GRID_LABEL_LINE,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = GRID_LABEL_STYLE,
        )
    }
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
                        fontSize = FontSize.Label,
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
                                fontSize = FontSize.Label,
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
private fun rememberTimelineScroll(scrollKey: Any, targetMinutes: () -> Int): androidx.compose.foundation.ScrollState {
    val state = rememberScrollState()
    val density = LocalDensity.current
    val target by rememberUpdatedState(targetMinutes)
    LaunchedEffect(scrollKey) {
        // One hour of lead-in above the target, so the first event is not flush
        // against the top edge.
        val offset = with(density) { ((target() / 60f) * HOUR_HEIGHT_DP - HOUR_HEIGHT_DP).dp.roundToPx() }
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
    taskMarks: Map<LocalDate, List<TaskMark>> = emptyMap(),
    onOpenTask: (String) -> Unit = {},
) {
    val scroll = rememberTimelineScroll(day) { firstEventMinutes(listOf(day), occurrences, spans) }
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
                fontSize = FontSize.Body,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = formatDayMonth(day), color = TextMuted, fontSize = FontSize.Label)
        }
        HorizontalDivider(thickness = 1.dp, color = Line)
        AllDayStrip(listOf(day), occurrences, spans, calendars, null, onEditEvent, taskMarks, onOpenTask)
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
    taskMarks: Map<LocalDate, List<TaskMark>> = emptyMap(),
    onOpenTask: (String) -> Unit = {},
) {
    val verticalScroll = rememberTimelineScroll(days.first()) { firstEventMinutes(days, occurrences, spans) }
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
                                fontSize = FontSize.Label,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.sp,
                            )
                            DayNumberBadge(
                                day = day,
                                diameter = 24.dp,
                                fontSize = FontSize.Caption,
                                fill = if (day == today) Accent else Color.Transparent,
                                textColor = if (day == today) Background else TextPrimary,
                                bold = day == today || day == selected,
                            )
                        }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = Line)
                AllDayStrip(days, occurrences, spans, calendars, columnWidth, onEditEvent, taskMarks, onOpenTask)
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
            fontSize = FontSize.Label,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(3.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            weekdayInitials().forEach { label ->
                Text(
                    text = label,
                    color = TextMuted.copy(alpha = 0.7f),
                    fontSize = FontSize.Label,
                    textAlign = TextAlign.Center,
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
                            DayNumberBadge(
                                day = day,
                                diameter = 13.dp,
                                fontSize = FontSize.Label,
                                fill = when {
                                    day == today -> Accent
                                    day == selected -> Surface
                                    else -> Color.Transparent
                                },
                                textColor = if (day == today) Background else TextPrimary,
                                bold = day == today,
                            )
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
