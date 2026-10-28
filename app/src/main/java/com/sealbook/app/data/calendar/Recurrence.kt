package com.sealbook.app.data.calendar

import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.RecurrenceFrequency
import com.sealbook.app.data.model.RecurrenceRule
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import uniffi.sealbook_core.recurrenceDays

/**
 * One dated instance of an event.
 *
 * A repeating event is stored once, so the grid is drawn from generated
 * occurrences. The id of an occurrence is its source's id plus the day it falls
 * on, which keeps every occurrence distinct in a list while [sourceId] still
 * leads back to the one object a write has to touch.
 */
data class CalendarOccurrence(
    val event: CalendarEvent,
    val sourceId: String,
    val occurrenceDate: LocalDate,
) {
    val id: String get() = event.id
}

/**
 * Expanding repeat rules over the window a view draws.
 *
 * Which days a rule lands on is core's; this attaches the time of day, the zone
 * and the length to each of them.
 */
object Recurrence {

    /**
     * Occurrences of [events] that *start* on a day within `[from, to]`.
     *
     * An event already under way when the window opens does not start inside it
     * and so is not returned; a caller that draws spans asks for a window
     * padded backwards by the longest event it holds and keeps what overlaps.
     */
    fun expand(
        events: List<CalendarEvent>,
        from: LocalDate,
        to: LocalDate,
        fallbackZone: ZoneId,
    ): List<CalendarOccurrence> {
        if (to.isBefore(from)) return emptyList()
        val output = mutableListOf<CalendarOccurrence>()
        for (event in events) {
            val zone = CalendarTime.zoneOf(event.timezone, fallbackZone)
            val anchor = CalendarTime.localDateOf(event.start, zone) ?: continue
            val rule = event.recurrence
            if (rule == null) {
                if (!anchor.isBefore(from) && !anchor.isAfter(to)) {
                    output.add(CalendarOccurrence(event, event.id, anchor))
                }
                continue
            }

            val days = recurrenceDays(
                anchor.toString(),
                CalendarSerialization.coreRule(rule),
                from.toString(),
                to.toString(),
            )
            for (day in days) {
                output.add(occurrenceAt(event, LocalDate.parse(day), anchor, zone))
            }
        }
        return output
    }

    /** 0 for Sunday through 6 for Saturday, the numbering the protocol stores. */
    fun weekdayOf(date: LocalDate): Int = date.dayOfWeek.value % 7

    /**
     * One occurrence of an event on [date], keeping the stored event's time of
     * day and its length.
     *
     * A timed occurrence keeps its wall-clock start rather than a fixed offset
     * from the anchor, so a weekly 09:00 meeting stays at 09:00 across a
     * daylight-saving change. An all-day occurrence keeps its length in days.
     */
    private fun occurrenceAt(
        source: CalendarEvent,
        date: LocalDate,
        anchor: LocalDate,
        zone: ZoneId,
    ): CalendarOccurrence {
        val suffixedId = "${source.id}:$date"
        if (!CalendarTime.isTimed(source.start)) {
            val spanDays = source.end
                ?.let { CalendarTime.parseDate(it) }
                ?.let { maxOf(0L, ChronoUnit.DAYS.between(anchor, it)) }
            return CalendarOccurrence(
                event = source.copy(
                    id = suffixedId,
                    start = CalendarTime.storedDate(date),
                    end = spanDays?.let { CalendarTime.storedDate(date.plusDays(it)) },
                ),
                sourceId = source.id,
                occurrenceDate = date,
            )
        }

        val startLocal = CalendarTime.storedToLocal(source.start, zone)
            ?: return CalendarOccurrence(source.copy(id = suffixedId), source.id, date)
        val shiftedStart = CalendarTime.atTime(date, startLocal.toLocalTime())
        val stored = CalendarTime.localToStored(shiftedStart, zone)
        val end = source.end
            ?.takeIf { CalendarTime.isTimed(it) }
            ?.let { rawEnd ->
                val from = CalendarTime.parseInstant(source.start)
                val to = CalendarTime.parseInstant(rawEnd)
                val shifted = CalendarTime.parseInstant(stored)
                if (from != null && to != null && shifted != null) {
                    val duration = Duration.between(from, to)
                    CalendarTime.localToStored(shifted.plus(duration).atZone(zone).toLocalDateTime(), zone)
                } else {
                    null
                }
            }
        return CalendarOccurrence(
            event = source.copy(id = suffixedId, start = stored, end = end),
            sourceId = source.id,
            occurrenceDate = date,
        )
    }
}
