package com.sealbook.app

import com.sealbook.app.data.calendar.CalendarSerialization
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.RecurrenceFrequency
import com.sealbook.app.data.model.RecurrenceRule
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * The calendar plaintext is shared with every other Sealbook client, so these
 * are the bytes rather than this client's own round trip.
 *
 * The fixtures below are the literal output of `sealbook-web`'s
 * `putCalendarEvent` and `putCalendar`. A key this client writes that the web
 * client does not read, or one it reads that this does not write, shows up as
 * an event that silently loses a field when it crosses between them — which a
 * round-trip test of either client alone cannot catch.
 */
class CalendarWireParityTest {

    private val webEvent = """
        {"@type":"CalendarEvent","version":"1.0","title":"Standup",
        "start":"2026-10-01T09:00:00.000Z","end":"2026-10-01T09:15:00.000Z",
        "notes":"Daily sync","location":"Room 3",
        "participants":["alice@example.com","bob@example.com"],
        "timezone":"Europe/London","calendarId":"cal-1",
        "recurrence":{"frequency":"weekly","weekdays":[1,2,3,4,5]}}
    """.trimIndent().replace("\n", "")

    private val webCalendar =
        """{"@type":"Calendar","version":"1.0","name":"Work","color":"#f7768e","favorite":true}"""

    private val webArchivedCalendar =
        """{"@type":"Calendar","version":"1.0","name":"Old Team","color":"#9ece6a","favorite":false,"archived":true}"""

    @Test
    fun `an event written by the web client is read whole`() {
        val parsed = CalendarSerialization.parseEvent("obj-1", webEvent)

        assertEquals("Standup", parsed.title)
        assertEquals("2026-10-01T09:00:00.000Z", parsed.start)
        assertEquals("2026-10-01T09:15:00.000Z", parsed.end)
        assertEquals("Daily sync", parsed.notes)
        assertEquals("Room 3", parsed.location)
        assertEquals(listOf("alice@example.com", "bob@example.com"), parsed.participants)
        assertEquals("Europe/London", parsed.timezone)
        assertEquals("cal-1", parsed.calendarId)
        assertEquals(
            RecurrenceRule(RecurrenceFrequency.WEEKLY, weekdays = listOf(1, 2, 3, 4, 5)),
            parsed.recurrence,
        )
    }

    @Test
    fun `an event written here uses the same keys and values the web client does`() {
        val ours = JSONObject(
            CalendarSerialization.serializeEvent(CalendarSerialization.parseEvent("obj-1", webEvent))
        )
        val theirs = JSONObject(webEvent)

        assertEquals(theirs.keys().asSequence().toSortedSet(), ours.keys().asSequence().toSortedSet())
        for (key in theirs.keys()) {
            assertEquals("key $key", theirs.get(key).toString(), ours.get(key).toString())
        }
    }

    @Test
    fun `a calendar written by the web client is read whole`() {
        val parsed = CalendarSerialization.parseCalendar("cal-1", webCalendar)

        assertEquals("Work", parsed.name)
        assertEquals("#f7768e", parsed.color)
        assertTrue(parsed.favorite)
    }

    @Test
    fun `a calendar written here matches the web client's payload exactly`() {
        val ours = JSONObject(CalendarSerialization.serializeCalendar("Work", "#f7768e", favorite = true))
        val theirs = JSONObject(webCalendar)

        assertEquals(theirs.keys().asSequence().toSortedSet(), ours.keys().asSequence().toSortedSet())
        for (key in theirs.keys()) {
            assertEquals("key $key", theirs.get(key).toString(), ours.get(key).toString())
        }
    }

    @Test
    fun `an archived calendar written by the web client is read whole`() {
        val parsed = CalendarSerialization.parseCalendar("cal-2", webArchivedCalendar)

        assertEquals("Old Team", parsed.name)
        assertTrue(parsed.archived)
        assertFalse(parsed.favorite)
    }

    @Test
    fun `an archived calendar written here matches the web client's payload exactly`() {
        val ours = JSONObject(
            CalendarSerialization.serializeCalendar("Old Team", "#9ece6a", favorite = false, archived = true)
        )
        val theirs = JSONObject(webArchivedCalendar)

        assertEquals(theirs.keys().asSequence().toSortedSet(), ours.keys().asSequence().toSortedSet())
        for (key in theirs.keys()) {
            assertEquals("key $key", theirs.get(key).toString(), ours.get(key).toString())
        }
    }

    @Test
    fun `the web client's millisecond instants and this client's whole seconds both open`() {
        // `Date.toISOString()` writes milliseconds; this client writes whole
        // seconds. Each has to read the other's.
        val withMillis = CalendarSerialization.parseEvent(
            "obj-1",
            """{"@type":"CalendarEvent","title":"A","start":"2026-10-01T09:00:00.000Z"}""",
        )
        val withoutMillis = CalendarSerialization.parseEvent(
            "obj-2",
            """{"@type":"CalendarEvent","title":"B","start":"2026-10-01T09:00:00Z"}""",
        )

        assertEquals(
            com.sealbook.app.data.calendar.CalendarTime.parseInstant(withMillis.start),
            com.sealbook.app.data.calendar.CalendarTime.parseInstant(withoutMillis.start),
        )
    }

    @Test
    fun `an all-day event keeps the plain-date shape the other clients expect`() {
        val raw = CalendarSerialization.serializeEvent(
            CalendarEvent(id = "e1", title = "Conference", start = "2026-10-05", end = "2026-10-07")
        )
        val root = JSONObject(raw)

        assertEquals("2026-10-05", root.getString("start"))
        assertEquals("2026-10-07", root.getString("end"))
        assertFalse("an all-day value must not carry a time", root.getString("start").contains("T"))
    }

    @Test
    fun `the content types match the ones the protocol crate declares`() {
        // `sealbook-protocol`: CALENDAR_CONTENT_TYPE and CALENDAR_EVENT_CONTENT_TYPE.
        assertEquals("application/sealbook.calendar+json", com.sealbook.app.data.model.CALENDAR_CONTENT_TYPE)
        assertEquals(
            "application/sealbook.calendar-event+json",
            com.sealbook.app.data.model.CALENDAR_EVENT_CONTENT_TYPE,
        )
    }

    @Test
    fun `the default calendar matches the one the protocol crate reserves`() {
        // `sealbook-protocol`: DEFAULT_CALENDAR_ID, _NAME and _COLOR. Two clients
        // that disagree here would each create a default the other does not
        // recognise, leaving the account with two.
        assertEquals(
            "00000000-0000-0000-0000-000000000003",
            com.sealbook.app.data.model.DEFAULT_CALENDAR_ID,
        )
        assertEquals("Default Calendar", com.sealbook.app.data.model.DEFAULT_CALENDAR_NAME)
        assertEquals("#7aa2f7", com.sealbook.app.data.model.DEFAULT_CALENDAR_COLOR)
    }
}
