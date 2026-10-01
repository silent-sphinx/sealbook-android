package com.sealbook.app

import com.sealbook.app.data.calendar.CalendarTime
import com.sealbook.app.data.calendar.EventSpans
import com.sealbook.app.data.calendar.Recurrence
import com.sealbook.app.data.calendar.buildDaySlots
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.NthWeekday
import com.sealbook.app.data.model.RecurrenceFrequency
import com.sealbook.app.data.model.RecurrenceRule
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class RecurrenceTest {

    private val london = ZoneId.of("Europe/London")
    private val utc = ZoneId.of("UTC")

    private fun timed(
        id: String = "e1",
        start: String,
        end: String? = null,
        rule: RecurrenceRule? = null,
        zone: ZoneId = utc,
    ) = CalendarEvent(id = id, title = "Event", start = start, end = end, timezone = zone.id, recurrence = rule)

    private fun dates(events: List<CalendarEvent>, from: LocalDate, to: LocalDate, zone: ZoneId = utc) =
        Recurrence.expand(events, from, to, zone).map { it.occurrenceDate }

    @Test
    fun `a one-off event appears only on its own day`() {
        val event = timed(start = "2026-10-07T09:00:00Z")

        assertEquals(
            listOf(LocalDate.of(2026, 10, 7)),
            dates(listOf(event), LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)),
        )
        assertTrue(dates(listOf(event), LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)).isEmpty())
    }

    @Test
    fun `an event at the last moment of the window is not dropped`() {
        // The window is a range of days, so a 23:00 event on the closing day
        // belongs to it; comparing instants against the day's midnight would
        // have excluded it.
        val event = timed(start = "2026-10-31T23:00:00Z")

        assertEquals(
            listOf(LocalDate.of(2026, 10, 31)),
            dates(listOf(event), LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)),
        )
    }

    @Test
    fun `a daily rule includes the day it is anchored on`() {
        val event = timed(start = "2026-10-05T10:00:00Z", rule = RecurrenceRule(RecurrenceFrequency.DAILY))

        assertEquals(
            (5..9).map { LocalDate.of(2026, 10, it) },
            dates(listOf(event), LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 9)),
        )
    }

    @Test
    fun `a daily interval counts from the anchor, not from the window`() {
        val event = timed(start = "2026-10-01T10:00:00Z", rule = RecurrenceRule(RecurrenceFrequency.DAILY, interval = 3))

        // Anchored on the 1st, so the 4th, 7th, 10th — asking about a later
        // window must not restart the count at its own first day.
        assertEquals(
            listOf(LocalDate.of(2026, 10, 7), LocalDate.of(2026, 10, 10)),
            dates(listOf(event), LocalDate.of(2026, 10, 6), LocalDate.of(2026, 10, 11)),
        )
    }

    @Test
    fun `a weekly rule repeats on the named weekdays`() {
        val event = timed(
            start = "2026-10-05T10:00:00Z",
            rule = RecurrenceRule(RecurrenceFrequency.WEEKLY, weekdays = listOf(1, 3)),
        )

        // 5 Oct 2026 is a Monday.
        assertEquals(
            listOf(5, 7, 12, 14).map { LocalDate.of(2026, 10, it) },
            dates(listOf(event), LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 18)),
        )
    }

    @Test
    fun `a weekly rule with no weekdays falls back to the anchor's own day`() {
        val event = timed(start = "2026-10-07T10:00:00Z", rule = RecurrenceRule(RecurrenceFrequency.WEEKLY))

        assertEquals(
            listOf(7, 14, 21, 28).map { LocalDate.of(2026, 10, it) },
            dates(listOf(event), LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)),
        )
    }

    @Test
    fun `a monthly day-of-month rule skips months that are too short`() {
        val event = timed(
            start = "2026-01-31T10:00:00Z",
            rule = RecurrenceRule(RecurrenceFrequency.MONTHLY, dayOfMonth = 31),
        )

        assertEquals(
            listOf(
                LocalDate.of(2026, 1, 31),
                LocalDate.of(2026, 3, 31),
                LocalDate.of(2026, 5, 31),
            ),
            dates(listOf(event), LocalDate.of(2026, 1, 1), LocalDate.of(2026, 6, 15)),
        )
    }

    @Test
    fun `a monthly nth-weekday rule lands on the right week`() {
        val event = timed(
            start = "2026-10-20T10:00:00Z",
            rule = RecurrenceRule(
                RecurrenceFrequency.MONTHLY,
                nthWeekday = NthWeekday(ordinal = 3, weekday = 2),
            ),
        )

        // The third Tuesday of each month.
        assertEquals(
            listOf(
                LocalDate.of(2026, 10, 20),
                LocalDate.of(2026, 11, 17),
                LocalDate.of(2026, 12, 15),
            ),
            dates(listOf(event), LocalDate.of(2026, 10, 1), LocalDate.of(2026, 12, 31)),
        )
    }

    @Test
    fun `a fifth-weekday rule produces nothing in a month that has only four`() {
        assertNull(Recurrence.nthWeekdayDate(2026, 2, 5, 1))
        assertEquals(LocalDate.of(2026, 3, 30), Recurrence.nthWeekdayDate(2026, 3, 5, 1))
    }

    @Test
    fun `a yearly rule repeats on the same date`() {
        val event = timed(start = "2026-10-07T10:00:00Z", rule = RecurrenceRule(RecurrenceFrequency.YEARLY))

        assertEquals(
            listOf(LocalDate.of(2027, 10, 7)),
            dates(listOf(event), LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31)),
        )
    }

    @Test
    fun `until stops the series after the named day`() {
        val event = timed(
            start = "2026-10-01T10:00:00Z",
            rule = RecurrenceRule(RecurrenceFrequency.DAILY, until = "2026-10-03"),
        )

        assertEquals(
            listOf(1, 2, 3).map { LocalDate.of(2026, 10, it) },
            dates(listOf(event), LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)),
        )
    }

    @Test
    fun `count limits the series from the anchor, not from the window`() {
        val event = timed(
            start = "2026-10-01T10:00:00Z",
            rule = RecurrenceRule(RecurrenceFrequency.DAILY, count = 3),
        )

        // Three occurrences in all: the 1st, 2nd and 3rd. A window opening on
        // the 2nd sees two of them, not three.
        assertEquals(
            listOf(LocalDate.of(2026, 10, 2), LocalDate.of(2026, 10, 3)),
            dates(listOf(event), LocalDate.of(2026, 10, 2), LocalDate.of(2026, 10, 31)),
        )
    }

    @Test
    fun `a repeating event keeps its wall-clock time across a daylight saving change`() {
        // Clocks go back in the UK on 25 October 2026. A 09:00 weekly meeting
        // anchored before it must still read 09:00 after it, which means the
        // stored instant shifts by an hour rather than staying put.
        val event = timed(
            start = "2026-10-19T08:00:00Z", // 09:00 BST
            rule = RecurrenceRule(RecurrenceFrequency.WEEKLY, weekdays = listOf(1)),
            zone = london,
        )

        val occurrences = Recurrence.expand(
            listOf(event),
            LocalDate.of(2026, 10, 19),
            LocalDate.of(2026, 11, 2),
            london,
        )

        val localTimes = occurrences.map {
            CalendarTime.storedToLocal(it.event.start, london)?.toLocalTime()
        }
        assertEquals(listOf(LocalTime.of(9, 0), LocalTime.of(9, 0), LocalTime.of(9, 0)), localTimes)
        // The instant does move, which is what keeps the wall clock still.
        assertEquals("2026-10-26T09:00:00Z", occurrences[1].event.start)
    }

    @Test
    fun `a repeating event keeps its length`() {
        val event = timed(
            start = "2026-10-05T09:00:00Z",
            end = "2026-10-05T10:30:00Z",
            rule = RecurrenceRule(RecurrenceFrequency.DAILY),
        )

        val second = Recurrence.expand(
            listOf(event),
            LocalDate.of(2026, 10, 6),
            LocalDate.of(2026, 10, 6),
            utc,
        ).single()

        assertEquals("2026-10-06T09:00:00Z", second.event.start)
        assertEquals("2026-10-06T10:30:00Z", second.event.end)
    }

    @Test
    fun `an all-day repeating event keeps its length in days`() {
        val event = CalendarEvent(
            id = "e1",
            title = "Trip",
            start = "2026-10-05",
            end = "2026-10-07",
            recurrence = RecurrenceRule(RecurrenceFrequency.MONTHLY, dayOfMonth = 5),
        )

        val next = Recurrence.expand(
            listOf(event),
            LocalDate.of(2026, 11, 1),
            LocalDate.of(2026, 11, 30),
            utc,
        ).single()

        assertEquals("2026-11-05", next.event.start)
        assertEquals("2026-11-07", next.event.end)
    }

    @Test
    fun `an occurrence id leads back to the stored object`() {
        val event = timed(id = "stored-id", start = "2026-10-05T09:00:00Z", rule = RecurrenceRule(RecurrenceFrequency.DAILY))

        val occurrence = Recurrence.expand(
            listOf(event),
            LocalDate.of(2026, 10, 6),
            LocalDate.of(2026, 10, 6),
            utc,
        ).single()

        assertEquals("stored-id", occurrence.sourceId)
        assertEquals("stored-id:2026-10-06", occurrence.event.id)
        assertTrue(occurrence.event.id.startsWith("stored-id:"))
    }

    // --- Spans --------------------------------------------------------------

    @Test
    fun `an event ending at midnight does not occupy the following day`() {
        val span = EventSpans.of(timed(start = "2026-10-05T22:00:00Z", end = "2026-10-06T00:00:00Z"), utc)!!

        assertEquals(LocalDate.of(2026, 10, 5), span.startDate)
        assertEquals(LocalDate.of(2026, 10, 5), span.endDate)
        assertFalse(span.bar)
    }

    @Test
    fun `an event running past midnight renders as a bar across both days`() {
        val span = EventSpans.of(timed(start = "2026-10-05T22:00:00Z", end = "2026-10-06T02:00:00Z"), utc)!!

        assertEquals(LocalDate.of(2026, 10, 5), span.startDate)
        assertEquals(LocalDate.of(2026, 10, 6), span.endDate)
        assertTrue(span.bar)
        assertEquals(2L, span.days)
    }

    @Test
    fun `an all-day event has an inclusive end`() {
        val span = EventSpans.of(
            CalendarEvent(id = "e1", title = "Trip", start = "2026-10-05", end = "2026-10-07"),
            utc,
        )!!

        assertTrue(span.bar)
        assertEquals(3L, span.days)
        assertTrue(span.covers(LocalDate.of(2026, 10, 7)))
        assertFalse(span.covers(LocalDate.of(2026, 10, 8)))
    }

    @Test
    fun `an end before its start is clamped rather than drawn backwards`() {
        val span = EventSpans.of(
            CalendarEvent(id = "e1", title = "Broken", start = "2026-10-05", end = "2026-10-01"),
            utc,
        )!!

        assertEquals(span.startDate, span.endDate)
    }

    @Test
    fun `a span is read in the zone the event was composed in`() {
        // 23:30 UTC is 00:30 the next day in Paris, so the same stored instant
        // falls on a different calendar day depending on the event's zone.
        val paris = EventSpans.of(timed(start = "2026-10-05T23:30:00Z", zone = ZoneId.of("Europe/Paris")), utc)!!
        val asUtc = EventSpans.of(timed(start = "2026-10-05T23:30:00Z", zone = utc), utc)!!

        assertEquals(LocalDate.of(2026, 10, 6), paris.startDate)
        assertEquals(LocalDate.of(2026, 10, 5), asUtc.startDate)
    }

    @Test
    fun `an event already under way when the window opens still shows`() {
        val event = CalendarEvent(id = "e1", title = "Conference", start = "2026-09-28", end = "2026-10-03")

        val window = EventSpans.inWindow(
            listOf(event),
            LocalDate.of(2026, 10, 1),
            LocalDate.of(2026, 10, 31),
            utc,
        )

        assertEquals(1, window.events.size)
        assertTrue(window.on(LocalDate.of(2026, 10, 2)).isNotEmpty())
    }

    @Test
    fun `an unknown time zone falls back rather than hiding the event`() {
        val span = EventSpans.of(
            CalendarEvent(id = "e1", title = "Event", start = "2026-10-05T09:00:00Z", timezone = "Mars/Olympus"),
            utc,
        )

        assertNotNull(span)
        assertEquals(LocalDate.of(2026, 10, 5), span!!.startDate)
    }

    @Test
    fun `a bar keeps the same row for its whole length`() {
        val days = (1..5).map { LocalDate.of(2026, 10, it) }
        val long = CalendarEvent(id = "long", title = "Conference", start = "2026-10-01", end = "2026-10-05")
        val short = CalendarEvent(id = "short", title = "Lunch", start = "2026-10-03", end = "2026-10-03")
        val events = listOf(long, short)
        val spans = events.associate { it.id to EventSpans.of(it, utc)!! }

        val slots = buildDaySlots(days, events, spans)

        // The long bar holds row 0 on every day it covers, so it draws as one
        // continuous band rather than stepping down when the short one appears.
        days.forEach { day ->
            assertEquals("row 0 on $day", "long", slots[day]?.get(0)?.id)
        }
        assertEquals("short", slots[LocalDate.of(2026, 10, 3)]?.get(1)?.id)
    }
}
