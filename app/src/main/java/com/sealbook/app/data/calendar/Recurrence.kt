package com.sealbook.app.data.calendar

import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.RecurrenceFrequency
import com.sealbook.app.data.model.RecurrenceRule
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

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
 * Only the window is expanded, so a month costs a month rather than everything
 * an open-ended rule would ever produce. Occurrences are matched against the
 * anchor rather than against the previous occurrence, which means a window can
 * be expanded on its own without walking the whole series up to it.
 */
object Recurrence {

    /**
     * Ceiling on the day-by-day walk, for a rule with a `count` whose anchor is
     * far in the past. Without it a malformed rule could spin for the lifetime
     * of the process.
     */
    private const val MAX_ITERATIONS = 10_000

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

            val until = rule.until?.let { CalendarTime.parseDate(it) }
            // A rule with no `count` can be matched from the window's own start,
            // because a match depends only on the day and the anchor. One with a
            // `count` has to be walked from the anchor, since the limit counts
            // occurrences rather than days.
            var cursor = if (rule.count == null) maxOf(anchor, from) else anchor
            var matched = 0
            var iterations = 0
            while (!cursor.isAfter(to) && iterations < MAX_ITERATIONS) {
                iterations += 1
                if (until != null && cursor.isAfter(until)) break
                if (matches(cursor, anchor, rule)) {
                    matched += 1
                    val withinCount = rule.count == null || matched <= rule.count
                    if (!cursor.isBefore(from) && withinCount) {
                        output.add(occurrenceAt(event, cursor, anchor, zone))
                    }
                    if (rule.count != null && matched >= rule.count) break
                }
                cursor = cursor.plusDays(1)
            }
        }
        return output
    }

    /** Whether a repeating event falls on [date], given where the series is anchored. */
    internal fun matches(date: LocalDate, anchor: LocalDate, rule: RecurrenceRule): Boolean {
        val interval = maxOf(1, rule.interval ?: 1)
        return when (rule.frequency) {
            RecurrenceFrequency.DAILY -> {
                val days = ChronoUnit.DAYS.between(anchor, date)
                days >= 0 && days % interval == 0L
            }

            RecurrenceFrequency.WEEKLY -> {
                val days = ChronoUnit.DAYS.between(anchor, date)
                if (days < 0) return false
                val weeks = Math.floorDiv(days, 7L)
                val weekdays = rule.weekdays?.takeIf { it.isNotEmpty() } ?: listOf(weekdayOf(anchor))
                weeks % interval == 0L && weekdays.contains(weekdayOf(date))
            }

            RecurrenceFrequency.MONTHLY -> {
                val months = (date.year - anchor.year) * 12L + (date.monthValue - anchor.monthValue)
                if (months < 0 || months % interval != 0L) return false
                val nth = rule.nthWeekday
                if (nth != null) {
                    nthWeekdayDate(date.year, date.monthValue, nth.ordinal, nth.weekday) == date
                } else {
                    date.dayOfMonth == (rule.dayOfMonth ?: anchor.dayOfMonth)
                }
            }

            RecurrenceFrequency.YEARLY -> {
                val years = (date.year - anchor.year).toLong()
                years >= 0 && years % interval == 0L &&
                    date.monthValue == anchor.monthValue && date.dayOfMonth == anchor.dayOfMonth
            }
        }
    }

    /** 0 for Sunday through 6 for Saturday, the numbering the protocol stores. */
    fun weekdayOf(date: LocalDate): Int = date.dayOfWeek.value % 7

    /**
     * The nth given weekday of a month, or null when that month has no such day
     * — asking for a fifth Monday of a month that has four.
     */
    internal fun nthWeekdayDate(year: Int, month: Int, ordinal: Int, weekday: Int): LocalDate? {
        val first = LocalDate.of(year, month, 1)
        val shift = (weekday - weekdayOf(first) + 7) % 7
        val day = 1 + shift + (ordinal - 1) * 7
        return if (day <= first.lengthOfMonth()) LocalDate.of(year, month, day) else null
    }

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
