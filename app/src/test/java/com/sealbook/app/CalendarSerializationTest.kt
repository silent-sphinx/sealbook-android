package com.sealbook.app

import com.sealbook.app.data.calendar.CalendarSerialization
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.NthWeekday
import com.sealbook.app.data.model.RecurrenceFrequency
import com.sealbook.app.data.model.RecurrenceRule
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CalendarSerializationTest {

    @Test
    fun `event round trips through the stored form`() {
        val event = CalendarEvent(
            id = "ignored-on-the-wire",
            title = "Standup",
            start = "2026-10-01T09:00:00Z",
            end = "2026-10-01T09:15:00Z",
            notes = "Daily sync",
            location = "Room 3",
            participants = listOf("alice@example.com", "bob@example.com"),
            timezone = "Europe/London",
            calendarId = "cal-1",
            recurrence = RecurrenceRule(
                frequency = RecurrenceFrequency.WEEKLY,
                weekdays = listOf(1, 2, 3, 4, 5),
            ),
        )

        val parsed = CalendarSerialization.parseEvent("obj-1", CalendarSerialization.serializeEvent(event))

        assertEquals("obj-1", parsed.id)
        // `raw` is the payload the parse came from, which a save merges onto
        // rather than a field of the event, so it is not part of the comparison.
        assertEquals(event.copy(id = "obj-1"), parsed.copy(raw = null))
        assertNotNull("the stored payload is kept for the merge", parsed.raw)
    }

    @Test
    fun `event payload carries the type and version the other clients read`() {
        val raw = CalendarSerialization.serializeEvent(
            CalendarEvent(id = "x", title = "Lunch", start = "2026-10-01")
        )
        val root = JSONObject(raw)

        assertEquals("CalendarEvent", root.getString("@type"))
        assertEquals("1.1", root.getString("version"))
        assertEquals("Lunch", root.getString("title"))
        assertEquals("2026-10-01", root.getString("start"))
    }

    @Test
    fun `absent optional fields are omitted rather than written as null`() {
        val raw = CalendarSerialization.serializeEvent(
            CalendarEvent(id = "x", title = "Minimal", start = "2026-10-01T09:00:00Z")
        )
        val root = JSONObject(raw)

        assertFalse(root.has("notes"))
        assertFalse(root.has("location"))
        assertFalse(root.has("participants"))
        assertFalse(root.has("recurrence"))
    }

    @Test
    fun `an untitled event still parses rather than disappearing`() {
        val parsed = CalendarSerialization.parseEvent("obj-1", """{"@type":"CalendarEvent","start":"2026-10-01"}""")

        assertEquals("Untitled event", parsed.title)
        assertEquals("2026-10-01", parsed.start)
    }

    @Test
    fun `malformed payload parses to a placeholder rather than throwing`() {
        val parsed = CalendarSerialization.parseEvent("obj-1", "not json at all")

        assertEquals("obj-1", parsed.id)
        assertEquals("Untitled event", parsed.title)
    }

    /**
     * The rule's own spelling is core's as of phase 8 of the client
     * unification, so these go through an event payload rather than through the
     * `JSONObject` helpers this object used to expose.
     */
    @Test
    fun `nth weekday rule round trips`() {
        val rule = RecurrenceRule(
            frequency = RecurrenceFrequency.MONTHLY,
            nthWeekday = NthWeekday(ordinal = 3, weekday = 2),
        )

        assertEquals(rule, ruleThrough(rule))
    }

    @Test
    fun `an interval of one is left out, since it is the default`() {
        val raw = CalendarSerialization.serializeEvent(
            event(RecurrenceRule(frequency = RecurrenceFrequency.DAILY, interval = 1))
        )

        assertFalse(JSONObject(raw).getJSONObject("recurrence").has("interval"))
        assertEquals(
            RecurrenceRule(frequency = RecurrenceFrequency.DAILY),
            CalendarSerialization.parseEvent("obj-1", raw).recurrence,
        )
    }

    @Test
    fun `an unknown frequency drops the rule instead of inventing a series`() {
        val parsed = CalendarSerialization.parseEvent(
            "obj-1",
            """{"@type":"CalendarEvent","start":"2026-10-01","recurrence":{"frequency":"fortnightly"}}""",
        )

        assertNull(parsed.recurrence)
        // Dropped for display, kept for the next write: see CalendarPayloadTest.
        assertNotNull(parsed.unreadableRecurrence)
    }

    @Test
    fun `out of range weekdays and ordinals are discarded`() {
        val parsed = CalendarSerialization.parseEvent(
            "obj-1",
            """{"@type":"CalendarEvent","start":"2026-10-01","recurrence":{"frequency":"weekly","weekdays":[1,9,-2],"nthWeekday":{"ordinal":7,"weekday":1}}}""",
        )

        assertEquals(listOf(1), parsed.recurrence?.weekdays)
        assertNull(parsed.recurrence?.nthWeekday)
    }

    private fun event(rule: RecurrenceRule) =
        CalendarEvent(id = "x", title = "Repeat", start = "2026-10-01", recurrence = rule)

    private fun ruleThrough(rule: RecurrenceRule): RecurrenceRule? =
        CalendarSerialization.parseEvent(
            "obj-1",
            CalendarSerialization.serializeEvent(event(rule)),
        ).recurrence

    @Test
    fun `calendar round trips`() {
        val raw = CalendarSerialization.serializeCalendar("Work", "#f7768e", favorite = true)
        val parsed = CalendarSerialization.parseCalendar("cal-1", raw)

        assertEquals("cal-1", parsed.id)
        assertEquals("Work", parsed.name)
        assertEquals("#f7768e", parsed.color)
        assertTrue(parsed.favorite)
        assertEquals("Calendar", JSONObject(raw).getString("@type"))
    }

    @Test
    fun `a calendar stored without a colour falls back to the default`() {
        val parsed = CalendarSerialization.parseCalendar("cal-1", """{"@type":"Calendar","name":"Personal"}""")

        assertEquals("#7aa2f7", parsed.color)
        assertFalse(parsed.favorite)
        assertFalse(parsed.archived)
    }

    @Test
    fun `an archived calendar round trips`() {
        val raw = CalendarSerialization.serializeCalendar("Old Team", "#f7768e", favorite = false, archived = true)

        assertTrue(JSONObject(raw).getBoolean("archived"))
        assertTrue(CalendarSerialization.parseCalendar("cal-1", raw).archived)
    }

    @Test
    fun `a calendar that is not archived says nothing about it`() {
        val raw = CalendarSerialization.serializeCalendar("Work", "#f7768e", favorite = true, archived = false)

        assertFalse(JSONObject(raw).has("archived"))
    }

    @Test
    fun `restoring a calendar clears the stored flag rather than carrying it`() {
        val archived = CalendarSerialization.serializeCalendar("Old Team", "#f7768e", favorite = false, archived = true)
        val restored = CalendarSerialization.serializeCalendar(
            "Old Team", "#f7768e", favorite = false, archived = false, previousRaw = archived,
        )

        assertFalse(JSONObject(restored).has("archived"))
        assertFalse(CalendarSerialization.parseCalendar("cal-1", restored).archived)
    }

    @Test
    fun `a field this build does not own survives an archive`() {
        val previous = """{"@type":"Calendar","version":"1.0","name":"Work","color":"#f7768e","futureField":7}"""
        val raw = CalendarSerialization.serializeCalendar(
            "Work", "#f7768e", favorite = false, archived = true, previousRaw = previous,
        )

        assertEquals(7, JSONObject(raw).getInt("futureField"))
        assertTrue(JSONObject(raw).getBoolean("archived"))
    }
}
