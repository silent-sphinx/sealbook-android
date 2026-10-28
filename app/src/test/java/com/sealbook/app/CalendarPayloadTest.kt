package com.sealbook.app

import com.sealbook.app.data.calendar.CalendarSerialization
import com.sealbook.app.ui.calendar.toDraft
import com.sealbook.app.ui.calendar.toEvent
import com.sealbook.app.data.model.CALENDAR_CONTENT_TYPE
import com.sealbook.app.data.model.CALENDAR_EVENT_CONTENT_TYPE
import com.sealbook.app.data.model.DEFAULT_CALENDAR_COLOR
import com.sealbook.app.data.model.DEFAULT_CALENDAR_ID
import com.sealbook.app.data.model.DEFAULT_CALENDAR_NAME
import com.sealbook.app.data.model.UNTITLED_CALENDAR_NAME
import com.sealbook.app.data.model.UNTITLED_EVENT_TITLE
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import uniffi.sealbook_core.CoreCalendarDraft
import uniffi.sealbook_core.CoreCalendarEventDraft
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CoreNthWeekday
import uniffi.sealbook_core.CoreRecurrence
import uniffi.sealbook_core.CoreRecurrenceFrequency
import uniffi.sealbook_core.calendarEventKeys
import uniffi.sealbook_core.calendarKeys
import uniffi.sealbook_core.calendarParse
import uniffi.sealbook_core.calendarWrite
import uniffi.sealbook_core.defaultCalendarId
import uniffi.sealbook_core.eventParse
import uniffi.sealbook_core.eventWrite

/**
 * The shared calendar fixture, through the same core the CLI and the web client
 * run.
 *
 * Held to the same document as `sealbook-core/tests/calendars.rs` and
 * `sealbook-web/src/lib/calendarParity.test.ts`. The payloads are pinned byte
 * for byte, which they can be because core writes them for all three hosts:
 * this is the only layer with no server check behind it, so a key or a value
 * that differs here differs in the plaintext and nothing but this test would
 * say so.
 */
class CalendarPayloadTest {

    private val fixture = JSONObject(SharedFixtures.read("payloads/calendars.json"))
    private val constants = fixture.getJSONObject("constants")

    private fun strings(array: JSONArray): List<String> =
        (0 until array.length()).map { array.getString(it) }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (has(key) && !isNull(key)) getString(key) else null

    private fun JSONObject.optUIntOrNull(key: String): UInt? =
        if (has(key) && !isNull(key)) getInt(key).toUInt() else null

    /**
     * The fixture's draft, as the record core takes. Read field by field rather
     * than through a JSON mapper, because the point is that this app's idea of a
     * draft and the fixture's are the same one.
     */
    private fun calendarDraftOf(json: JSONObject): CoreCalendarDraft = CoreCalendarDraft(
        name = json.getString("name"),
        color = json.getString("color"),
        favorite = json.getBoolean("favorite"),
        archived = json.optBoolean("archived", false),
        raw = json.optStringOrNull("raw"),
    )

    private fun eventDraftOf(json: JSONObject): CoreCalendarEventDraft = CoreCalendarEventDraft(
        title = json.getString("title"),
        start = json.getString("start"),
        end = json.optStringOrNull("end"),
        notes = json.optStringOrNull("notes"),
        location = json.optStringOrNull("location"),
        participants = strings(json.optJSONArray("participants") ?: JSONArray()),
        timezone = json.optStringOrNull("timezone"),
        calendarId = json.optStringOrNull("calendar_id"),
        recurrence = json.optJSONObject("recurrence")?.let { ruleOf(it) },
        unreadableRecurrence = json.optStringOrNull("unreadable_recurrence"),
        raw = json.optStringOrNull("raw"),
    )

    private fun ruleOf(json: JSONObject): CoreRecurrence = CoreRecurrence(
        frequency = when (json.getString("frequency")) {
            "daily" -> CoreRecurrenceFrequency.DAILY
            "weekly" -> CoreRecurrenceFrequency.WEEKLY
            "monthly" -> CoreRecurrenceFrequency.MONTHLY
            "yearly" -> CoreRecurrenceFrequency.YEARLY
            else -> error("the fixture names a frequency core does not: ${json.getString("frequency")}")
        },
        interval = json.optUIntOrNull("interval"),
        until = json.optStringOrNull("until"),
        count = json.optUIntOrNull("count"),
        weekdays = (json.optJSONArray("weekdays") ?: JSONArray()).let { array ->
            (0 until array.length()).map { array.getInt(it).toUInt() }
        },
        dayOfMonth = json.optUIntOrNull("day_of_month"),
        nthWeekday = json.optJSONObject("nth_weekday")?.let {
            CoreNthWeekday(it.getInt("ordinal").toUInt(), it.getInt("weekday").toUInt())
        },
    )

    @Test
    fun `the constants this app mirrors are core's`() {
        assertEquals(constants.getString("calendar_content_type"), CALENDAR_CONTENT_TYPE)
        assertEquals(constants.getString("calendar_event_content_type"), CALENDAR_EVENT_CONTENT_TYPE)
        assertEquals(constants.getString("default_calendar_id"), DEFAULT_CALENDAR_ID)
        assertEquals(defaultCalendarId(), DEFAULT_CALENDAR_ID)
        assertEquals(constants.getString("default_calendar_name"), DEFAULT_CALENDAR_NAME)
        assertEquals(constants.getString("default_calendar_color"), DEFAULT_CALENDAR_COLOR)
        assertEquals(constants.getString("untitled_calendar_name"), UNTITLED_CALENDAR_NAME)
        assertEquals(constants.getString("untitled_event_title"), UNTITLED_EVENT_TITLE)
    }

    @Test
    fun `the owned key sets are the union across every client`() {
        assertEquals(strings(constants.getJSONArray("calendar_keys")), calendarKeys())
        assertEquals(strings(constants.getJSONArray("calendar_event_keys")), calendarEventKeys())
    }

    @Test
    fun `every calendar payload has the one spelling the fixture holds`() {
        val writes = fixture.getJSONArray("calendar_writes")
        for (index in 0 until writes.length()) {
            val write = writes.getJSONObject(index)
            assertEquals(
                write.getString("case"),
                write.getString("payload"),
                calendarWrite(calendarDraftOf(write.getJSONObject("draft"))),
            )
        }
    }

    @Test
    fun `every calendar reads back as the record the fixture holds`() {
        val parses = fixture.getJSONArray("calendar_parses")
        for (index in 0 until parses.length()) {
            val parse = parses.getJSONObject(index)
            val case = parse.getString("case")
            val expected = parse.getJSONObject("calendar")
            val calendar = calendarParse(parse.getString("id"), parse.getString("raw"))

            assertEquals(case, expected.getString("name"), calendar.name)
            assertEquals(case, expected.getString("color"), calendar.color)
            assertEquals(case, expected.getBoolean("favorite"), calendar.favorite)
            assertEquals(case, expected.getBoolean("archived"), calendar.archived)
            assertEquals(case, expected.getBoolean("readable"), calendar.readable)
        }
    }

    @Test
    fun `every event payload has the one spelling the fixture holds`() {
        val writes = fixture.getJSONArray("event_writes")
        for (index in 0 until writes.length()) {
            val write = writes.getJSONObject(index)
            assertEquals(
                write.getString("case"),
                write.getString("payload"),
                eventWrite(eventDraftOf(write.getJSONObject("draft"))),
            )
        }
    }

    @Test
    fun `every event reads back as the record the fixture holds`() {
        val parses = fixture.getJSONArray("event_parses")
        for (index in 0 until parses.length()) {
            val parse = parses.getJSONObject(index)
            val case = parse.getString("case")
            val expected = parse.getJSONObject("event")
            val event = eventParse(parse.getString("id"), parse.getString("raw"))

            assertEquals(case, expected.getString("title"), event.title)
            assertEquals(case, expected.getString("start"), event.start)
            assertEquals(case, expected.optStringOrNull("end"), event.end)
            assertEquals(case, expected.optStringOrNull("notes"), event.notes)
            assertEquals(case, expected.optStringOrNull("location"), event.location)
            assertEquals(
                case,
                strings(expected.optJSONArray("participants") ?: JSONArray()),
                event.participants,
            )
            assertEquals(case, expected.optStringOrNull("timezone"), event.timezone)
            assertEquals(case, expected.optStringOrNull("calendar_id"), event.calendarId)
            assertEquals(
                case,
                expected.optJSONObject("recurrence")?.let { ruleOf(it) },
                event.recurrence,
            )
            assertEquals(
                case,
                expected.optStringOrNull("unreadable_recurrence"),
                event.unreadableRecurrence,
            )
            assertEquals(case, expected.getBoolean("readable"), event.readable)
        }
    }

    /**
     * The one refusal this layer has. Before core owned the version check all
     * three clients carried a copy of it and none of them called it.
     */
    @Test
    fun `a payload from a newer schema major is read but never written over`() {
        val refusals = fixture.getJSONArray("refusals")

        val calendar = calendarParse("c1", """{"@type":"Calendar","version":"2.0","name":"future"}""")
        assertEquals("future", calendar.name)
        assertFalse(calendar.readable)
        assertEquals(
            refusals.getJSONObject(0).getString("error"),
            refusalOf {
                CalendarSerialization.serializeCalendar(
                    "edited",
                    DEFAULT_CALENDAR_COLOR,
                    favorite = false,
                    previousRaw = calendar.raw,
                )
            },
        )

        val future = """{"@type":"CalendarEvent","version":"2.0","title":"future"}"""
        val event = CalendarSerialization.parseEvent("e1", future)
        assertEquals("future", event.title)
        assertFalse(event.readable)
        assertEquals(
            refusals.getJSONObject(1).getString("error"),
            refusalOf { CalendarSerialization.serializeEvent(event.copy(title = "edited")) },
        )
    }

    private fun refusalOf(run: () -> Unit): String =
        try {
            run()
            "no refusal"
        } catch (_: CoreException.PayloadSchema) {
            "PayloadSchema"
        }

    /**
     * This app's own half of the agreement. It reads the event into its view
     * model and writes that back, which is what has to carry the repeat rule
     * core cannot name: this client parsed such a rule to null and `recurrence`
     * is an owned key, so one edit from the phone turned a series written by a
     * newer build into a single event on every device.
     */
    @Test
    fun `this app carries a repeat rule it cannot name through a save`() {
        val stored =
            """{"@type":"CalendarEvent","version":"1.0","title":"Pay day","start":"2026-10-01","recurrence":{"frequency":"hourly","interval":3}}"""
        val event = CalendarSerialization.parseEvent("e1", stored)
        assertNull(event.recurrence)

        val written = JSONObject(
            CalendarSerialization.serializeEvent(event.copy(title = "Pay day, moved")),
        )
        assertEquals("Pay day, moved", written.getString("title"))
        val rule = written.getJSONObject("recurrence")
        assertEquals("hourly", rule.getString("frequency"))
        assertEquals(3, rule.getInt("interval"))
    }

    @Test
    fun `a rename keeps the colour and the flags this app did not change`() {
        val stored =
            """{"@type":"Calendar","version":"1.0","name":"Old Team","color":"#9ece6a","favorite":true,"archived":true,"sharedWith":["someone@example.com"]}"""
        val calendar = CalendarSerialization.parseCalendar("c1", stored)
        assertTrue(calendar.archived)

        val written = JSONObject(
            CalendarSerialization.serializeCalendar(
                "Renamed",
                calendar.color,
                calendar.favorite,
                calendar.archived,
                calendar.raw,
            ),
        )
        assertEquals("Renamed", written.getString("name"))
        assertEquals("#9ece6a", written.getString("color"))
        assertTrue(written.getBoolean("favorite"))
        assertTrue(written.getBoolean("archived"))
        assertEquals(
            "someone@example.com",
            written.getJSONArray("sharedWith").getString(0),
        )
    }

    @Test
    fun `an unnamed default calendar is the one name every account sees`() {
        assertEquals(
            DEFAULT_CALENDAR_NAME,
            CalendarSerialization.parseCalendar(DEFAULT_CALENDAR_ID, "{}").name,
        )
        assertEquals(
            UNTITLED_CALENDAR_NAME,
            CalendarSerialization.parseCalendar("c1", "{}").name,
        )
    }

    /**
     * The composer rebuilds the event from its own fields, so the draft is
     * where the carry has to live too: without it a save from the dialog wrote
     * back only what the form can express, which dropped every key this build
     * does not own along with any rule it cannot expand.
     */
    @Test
    fun `an edit from the composer keeps what the form cannot show`() {
        val stored =
            """{"@type":"CalendarEvent","version":"1.0","title":"Pay day","start":"2026-10-01","attendeeStatus":{"ada":"accepted"},"recurrence":{"frequency":"hourly","interval":3}}"""
        val event = CalendarSerialization.parseEvent("e1", stored)
        val draft = event.toDraft(ZoneId.of("Europe/London"), emptyList())

        val written = JSONObject(
            CalendarSerialization.serializeEvent(
                draft.copy(title = "Pay day, moved").toEvent("e1", ZoneId.of("Europe/London")),
            ),
        )
        assertEquals("Pay day, moved", written.getString("title"))
        assertEquals("accepted", written.getJSONObject("attendeeStatus").getString("ada"))
        assertEquals("hourly", written.getJSONObject("recurrence").getString("frequency"))
    }

    @Test
    fun `an event in no calendar has no calendar name to show`() {
        val calendars = listOf(CalendarSerialization.parseCalendar(DEFAULT_CALENDAR_ID, """{"name":"Mine"}"""))
        assertEquals("Mine", CalendarSerialization.calendarNameById(calendars, DEFAULT_CALENDAR_ID))
        assertEquals(
            DEFAULT_CALENDAR_NAME,
            CalendarSerialization.calendarNameById(calendars, "gone"),
        )
        assertNull(CalendarSerialization.calendarNameById(calendars, null))
    }
}
