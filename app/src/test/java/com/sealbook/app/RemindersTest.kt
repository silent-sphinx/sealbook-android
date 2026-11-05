package com.sealbook.app

import com.sealbook.app.data.calendar.Reminders
import com.sealbook.app.data.model.Calendar
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.EventAlert
import com.sealbook.app.data.model.RecurrenceFrequency
import com.sealbook.app.data.model.RecurrenceRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class RemindersTest {

    private val zone = ZoneId.of("Europe/London")
    private val now = Instant.parse("2026-10-01T07:00:00Z")

    private fun fires(events: List<CalendarEvent>, calendars: List<Calendar> = emptyList()) =
        Reminders.plan(events, calendars, now, zone).map { Instant.ofEpochMilli(it.fireAt).toString() }

    @Test
    fun `a timed reminder fires its minutes before the start, and a past one not at all`() {
        val event = CalendarEvent(
            id = "e1",
            title = "Dentist",
            start = "2026-10-01T09:00:00Z",
            alerts = listOf(EventAlert(1_440), EventAlert(15)),
        )
        assertEquals(listOf("2026-10-01T08:45:00Z"), fires(listOf(event)))
    }

    @Test
    fun `an all-day reminder counts from local midnight`() {
        val event = CalendarEvent(
            id = "e1",
            title = "Birthday",
            start = "2026-10-02",
            alerts = listOf(EventAlert(900), EventAlert(-540)),
        )
        assertEquals(listOf("2026-10-01T08:00:00Z", "2026-10-02T08:00:00Z"), fires(listOf(event)))
    }

    @Test
    fun `a repeating event reminds before each occurrence, keeping its wall-clock time`() {
        val event = CalendarEvent(
            id = "e1",
            title = "Standup",
            start = "2026-10-01T08:00:00Z",
            timezone = "Europe/London",
            recurrence = RecurrenceRule(RecurrenceFrequency.WEEKLY),
            alerts = listOf(EventAlert(10)),
        )
        val planned = Reminders.plan(listOf(event), emptyList(), now, zone)
        assertEquals("2026-10-01T07:50:00Z", Instant.ofEpochMilli(planned[0].fireAt).toString())
        // The clocks go back on 25 October, so 09:00 local is 09:00Z from then on.
        assertTrue(planned.any { Instant.ofEpochMilli(it.fireAt).toString() == "2026-10-29T08:50:00Z" })
        assertTrue(planned.all { it.eventId == "e1" })
        assertEquals(planned.size, planned.map { it.key }.toSet().size)
    }

    @Test
    fun `an event in an archived calendar stays quiet`() {
        val event = CalendarEvent(
            id = "e1",
            title = "Old",
            start = "2026-10-01T09:00:00Z",
            calendarId = "c1",
            alerts = listOf(EventAlert(15)),
        )
        val archived = Calendar(id = "c1", name = "Old", archived = true)
        assertEquals(emptyList<String>(), fires(listOf(event), listOf(archived)))
    }

    @Test
    fun `switching to all-day and back keeps the days before`() {
        val allDay = Reminders.retimed(listOf(EventAlert(1_440), EventAlert(15), EventAlert(30)), true)
        assertEquals(listOf(900, -540), allDay.map { it.minutesBefore })
        assertEquals(listOf(1_440, 0), Reminders.retimed(allDay, false).map { it.minutesBefore })
    }
}
