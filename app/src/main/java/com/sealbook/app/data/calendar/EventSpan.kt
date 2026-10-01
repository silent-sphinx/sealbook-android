package com.sealbook.app.data.calendar

import com.sealbook.app.data.model.CalendarEvent
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Where an event sits on the grid, in local calendar days.
 *
 * [bar] marks the events that render as a continuous band rather than as
 * "time + title": all-day events, and timed events that run past midnight.
 * Resolving this once, from the stored shape, is what keeps the month grid, the
 * all-day strip and the agenda list agreeing about which days an event covers.
 */
data class EventSpan(
    val startDate: LocalDate,
    val endDate: LocalDate,
    val bar: Boolean,
    /** Local start time, for a timed single-day event; null for a bar. */
    val startTime: LocalTime?,
    val endTime: LocalTime?,
) {
    fun covers(day: LocalDate): Boolean = !day.isBefore(startDate) && !day.isAfter(endDate)

    val days: Long get() = ChronoUnit.DAYS.between(startDate, endDate) + 1
}

object EventSpans {

    /**
     * The days [event] occupies, read in the zone it was composed in.
     *
     * An event that ends exactly at midnight does not occupy the day it ends
     * on: a 23:00-to-00:00 event belongs to one day, not two, and treating it
     * otherwise left a stray empty band on the following morning.
     */
    fun of(event: CalendarEvent, fallbackZone: ZoneId): EventSpan? {
        if (!CalendarTime.isTimed(event.start)) {
            val start = CalendarTime.parseDate(event.start) ?: return null
            val rawEnd = event.end?.let { CalendarTime.parseDate(it) } ?: start
            val end = if (rawEnd.isBefore(start)) start else rawEnd
            return EventSpan(start, end, bar = true, startTime = null, endTime = null)
        }

        val zone = CalendarTime.zoneOf(event.timezone, fallbackZone)
        val startLocal = CalendarTime.storedToLocal(event.start, zone) ?: return null
        val startDate = startLocal.toLocalDate()
        var endDate = startDate
        var endTime: LocalTime? = null
        val endLocal = event.end
            ?.takeIf { CalendarTime.isTimed(it) }
            ?.let { CalendarTime.storedToLocal(it, zone) }
        if (endLocal != null) {
            endDate = endLocal.toLocalDate()
            endTime = endLocal.toLocalTime()
            if (endDate.isAfter(startDate) && endLocal.toLocalTime() == LocalTime.MIDNIGHT) {
                endDate = endDate.minusDays(1)
            }
        }
        if (endDate.isBefore(startDate)) endDate = startDate

        return EventSpan(
            startDate = startDate,
            endDate = endDate,
            bar = endDate.isAfter(startDate),
            startTime = startLocal.toLocalTime(),
            endTime = endTime,
        )
    }

    /**
     * Occurrences overlapping `[from, to]`, each with its span.
     *
     * [Recurrence.expand] only yields occurrences that *start* inside the
     * window, so an event already under way when the window opens would be
     * dropped. Asking for a window padded backwards by the longest event in the
     * set, then keeping whatever overlaps, covers that without widening the
     * search further than it has to go.
     */
    fun inWindow(
        events: List<CalendarEvent>,
        from: LocalDate,
        to: LocalDate,
        fallbackZone: ZoneId,
    ): WindowOccurrences {
        val padding = events.maxOfOrNull { event -> spanDays(event, fallbackZone) } ?: 0L
        val occurrences = Recurrence.expand(events, from.minusDays(padding), to, fallbackZone)
        val spans = mutableMapOf<String, EventSpan>()
        val visible = mutableListOf<CalendarEvent>()
        for (occurrence in occurrences) {
            val span = of(occurrence.event, fallbackZone) ?: continue
            if (span.endDate.isBefore(from) || span.startDate.isAfter(to)) continue
            spans[occurrence.event.id] = span
            visible.add(occurrence.event)
        }
        return WindowOccurrences(visible, spans)
    }

    /** How many days the stored event covers, used only to size the search window. */
    private fun spanDays(event: CalendarEvent, fallbackZone: ZoneId): Long {
        val zone = CalendarTime.zoneOf(event.timezone, fallbackZone)
        val start = CalendarTime.localDateOf(event.start, zone) ?: return 0L
        val end = event.end?.let { CalendarTime.localDateOf(it, zone) } ?: return 0L
        val days = ChronoUnit.DAYS.between(start, end)
        return if (days > 0) days else 0L
    }
}

data class WindowOccurrences(
    val events: List<CalendarEvent>,
    val spans: Map<String, EventSpan>,
) {
    fun on(day: LocalDate): List<CalendarEvent> =
        events.filter { spans[it.id]?.covers(day) == true }
}

/**
 * Packs bars into stable rows across a run of days, so a band keeps the same
 * row for its whole length instead of hopping as neighbouring days fill up.
 * Shared by the month grid and the all-day strip above the timelines.
 */
fun buildDaySlots(
    days: List<LocalDate>,
    events: List<CalendarEvent>,
    spans: Map<String, EventSpan>,
): Map<LocalDate, List<CalendarEvent?>> {
    val slotsByDay = linkedMapOf<LocalDate, List<CalendarEvent?>>()
    val active = mutableListOf<CalendarEvent?>()

    for (day in days) {
        // Bars claim the top rows; single-day events fill in underneath. The
        // sort is stable, so events otherwise keep the order they arrived in.
        val dayEvents = events
            .filter { spans[it.id]?.covers(day) == true }
            .sortedByDescending { spans[it.id]?.bar == true }

        for (index in active.indices) {
            val occupant = active[index]
            if (occupant != null && dayEvents.none { it.id == occupant.id }) {
                active[index] = null
            }
        }

        for (event in dayEvents) {
            if (active.any { it?.id == event.id }) continue
            val free = active.indexOfFirst { it == null }
            if (free >= 0) active[free] = event else active.add(event)
        }

        while (active.isNotEmpty() && active.last() == null) {
            active.removeAt(active.size - 1)
        }

        slotsByDay[day] = active.toList()
    }
    return slotsByDay
}
