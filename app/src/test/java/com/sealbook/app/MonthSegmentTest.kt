package com.sealbook.app

import com.sealbook.app.data.calendar.EventSpans
import com.sealbook.app.data.calendar.buildDaySlots
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.ui.calendar.segmentEnds
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * A multi-day event is drawn once per day it covers, so "one unbroken line" is
 * a property of how the segments are shaped rather than of any one view.
 *
 * The rule, which is the web client's: an edge that is a real end of the run is
 * rounded and inset from its cell, and an edge that continues into the next day
 * is square and flush to the cell so the two meet with nothing between them. An
 * inset on a continuing edge is what left the gaps.
 */
class MonthSegmentTest {

    private val utc = ZoneId.of("UTC")

    private fun spanOf(event: CalendarEvent) = EventSpans.of(event, utc)!!

    private val fiveDayEvent =
        CalendarEvent(id = "trip", title = "Conference", start = "2026-10-05", end = "2026-10-09")

    @Test
    fun `the first day of a run is rounded only on its leading edge`() {
        val ends = segmentEnds(spanOf(fiveDayEvent), LocalDate.of(2026, 10, 5))

        assertTrue(ends.startsRun)
        assertFalse("the leading day must not close off", ends.endsRun)
        assertTrue("a real start is inset", ends.insetStart)
        assertFalse("a continuing edge must be flush", ends.insetEnd)
    }

    @Test
    fun `the last day of a run is rounded only on its trailing edge`() {
        val ends = segmentEnds(spanOf(fiveDayEvent), LocalDate.of(2026, 10, 9))

        assertFalse("the trailing day must not re-open", ends.startsRun)
        assertTrue(ends.endsRun)
        assertFalse("a continuing edge must be flush", ends.insetStart)
        assertTrue("a real end is inset", ends.insetEnd)
    }

    @Test
    fun `every day in the middle of a run is square on both sides`() {
        val span = spanOf(fiveDayEvent)

        for (dayOfMonth in 6..8) {
            val ends = segmentEnds(span, LocalDate.of(2026, 10, dayOfMonth))
            assertFalse("day $dayOfMonth leading edge", ends.roundStart)
            assertFalse("day $dayOfMonth trailing edge", ends.roundEnd)
        }
    }

    @Test
    fun `every boundary inside a run is flush on both sides, so there is no gap`() {
        val span = spanOf(fiveDayEvent)
        val days = (5..9).map { LocalDate.of(2026, 10, it) }

        // Each adjacent pair shares a boundary: the earlier day's trailing edge
        // and the later day's leading edge. Both must be flush, or a gap opens
        // between them however the cells themselves are laid out.
        days.zipWithNext().forEach { (earlier, later) ->
            assertFalse("$earlier trailing edge", segmentEnds(span, earlier).insetEnd)
            assertFalse("$later leading edge", segmentEnds(span, later).insetStart)
        }
    }

    @Test
    fun `a single-day all-day event is a rounded, inset pill`() {
        val event = CalendarEvent(id = "e1", title = "Holiday", start = "2026-10-05", end = "2026-10-05")

        val ends = segmentEnds(spanOf(event), LocalDate.of(2026, 10, 5))

        assertTrue(ends.roundStart)
        assertTrue(ends.roundEnd)
        assertTrue(ends.insetStart)
        assertTrue(ends.insetEnd)
    }

    @Test
    fun `a single-day timed event is a rounded, inset pill`() {
        val event = CalendarEvent(
            id = "e1",
            title = "Standup",
            start = "2026-10-05T09:00:00Z",
            end = "2026-10-05T09:15:00Z",
            timezone = "UTC",
        )

        val ends = segmentEnds(spanOf(event), LocalDate.of(2026, 10, 5))

        assertTrue(ends.roundStart)
        assertTrue(ends.roundEnd)
        assertTrue(ends.insetStart)
        assertTrue(ends.insetEnd)
    }

    @Test
    fun `an event running past midnight joins across the two days`() {
        val event = CalendarEvent(
            id = "e1",
            title = "Night shift",
            start = "2026-10-05T22:00:00Z",
            end = "2026-10-06T02:00:00Z",
            timezone = "UTC",
        )
        val span = spanOf(event)

        val first = segmentEnds(span, LocalDate.of(2026, 10, 5))
        val second = segmentEnds(span, LocalDate.of(2026, 10, 6))

        assertTrue(first.roundStart)
        assertFalse("the first day must not close off", first.roundEnd)
        assertFalse("the second day must not re-open", second.roundStart)
        assertTrue(second.roundEnd)
        // The boundary they share has to be flush from both sides.
        assertFalse(first.insetEnd)
        assertFalse(second.insetStart)
    }

    @Test
    fun `an unresolvable span is drawn as a pill rather than a fragment of a line`() {
        val ends = segmentEnds(null, LocalDate.of(2026, 10, 5))

        assertTrue(ends.roundStart)
        assertTrue(ends.roundEnd)
        assertTrue(ends.insetStart)
        assertTrue(ends.insetEnd)
    }

    @Test
    fun `a run holds one row for its whole length, so the line does not step`() {
        // The staircase this guards against came from the row packing and the
        // blank that stands in for an empty slot disagreeing: a band must be at
        // the same slot index on every day of its run.
        val days = (5..9).map { LocalDate.of(2026, 10, it) }
        val short = CalendarEvent(id = "lunch", title = "Lunch", start = "2026-10-07", end = "2026-10-07")
        val events = listOf(fiveDayEvent, short)
        val spans = events.associate { it.id to spanOf(it) }

        val slots = buildDaySlots(days, events, spans)

        val rows = days.map { day -> slots[day]!!.indexOfFirst { it?.id == "trip" } }
        assertEquals("the run must hold one row throughout", listOf(0, 0, 0, 0, 0), rows)
    }
}
