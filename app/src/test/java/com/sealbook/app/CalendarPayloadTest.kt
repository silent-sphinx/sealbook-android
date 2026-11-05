package com.sealbook.app

import com.sealbook.app.data.calendar.CalendarSerialization
import com.sealbook.app.data.calendar.Reminders
import com.sealbook.app.data.model.EventAlert
import com.sealbook.app.ui.calendar.RepeatChoice
import com.sealbook.app.ui.calendar.toDraft
import com.sealbook.app.ui.calendar.toEvent
import com.sealbook.app.data.model.CALENDAR_CONTENT_TYPE
import com.sealbook.app.data.model.CALENDAR_EVENT_CONTENT_TYPE
import com.sealbook.app.data.model.DEFAULT_CALENDAR_COLOR
import com.sealbook.app.data.model.DEFAULT_CALENDAR_ID
import com.sealbook.app.data.model.DEFAULT_CALENDAR_NAME
import com.sealbook.app.data.model.RecurrenceFrequency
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
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.calendarEventKeys
import uniffi.sealbook_core.calendarKeys
import uniffi.sealbook_core.calendarParse
import uniffi.sealbook_core.defaultCalendarId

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

    /**
     * The fixture's draft, as the record core takes. Read field by field rather
     * than through a JSON mapper, because the point is that this app's idea of a
     * draft and the fixture's are the same one.
     */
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

    /** The repeat controls cannot show every rule, so an edit that leaves them alone keeps it. */
    @Test
    fun `an edit that leaves the repeat controls alone keeps the stored rule`() {
        val zone = ZoneId.of("Europe/London")
        val weekly = CalendarSerialization.parseEvent(
            "e1",
            """{"@type":"CalendarEvent","title":"Swim","start":"2026-11-02","recurrence":{"frequency":"weekly","weekdays":[1,3],"count":5,"futureRule":1}}""",
        )
        val kept = weekly.toDraft(zone, emptyList()).copy(title = "Swim, pool").toEvent("e1", zone)
        assertEquals(weekly.recurrence, kept.recurrence)
        val written = JSONObject(CalendarSerialization.serializeEvent(kept)).getJSONObject("recurrence")
        assertEquals("[1,3]", written.getJSONArray("weekdays").toString())
        assertEquals(5, written.getInt("count"))
        assertEquals(1, written.getInt("futureRule"))

        val monthly = CalendarSerialization.parseEvent(
            "e2",
            """{"@type":"CalendarEvent","title":"Book club","start":"2026-11-03","recurrence":{"frequency":"monthly","nthWeekday":{"ordinal":1,"weekday":2,"futureNth":"x"}}}""",
        )
        val nth = JSONObject(
            CalendarSerialization.serializeEvent(monthly.toDraft(zone, emptyList()).toEvent("e2", zone)),
        ).getJSONObject("recurrence").getJSONObject("nthWeekday")
        assertEquals("x", nth.getString("futureNth"))

        val daily = weekly.toDraft(zone, emptyList())
            .copy(repeat = RepeatChoice.DAILY, repeatTouched = true)
            .toEvent("e1", zone)
        assertEquals(RecurrenceFrequency.DAILY, daily.recurrence?.frequency)
        assertEquals(null, daily.recurrence?.count)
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

    @Test
    fun `reminder presets and labels are the ones every client shows`() {
        assertEquals(constants.getInt("max_event_alerts"), Reminders.MAX_EVENT_ALERTS)
        for ((allDay, key) in listOf(false to "timed_alert_presets", true to "all_day_alert_presets")) {
            val expected = constants.getJSONArray(key)
            val presets = Reminders.presets(allDay)
            assertEquals(expected.length(), presets.size)
            presets.forEachIndexed { index, minutes ->
                val entry = expected.getJSONObject(index)
                assertEquals(entry.getInt("minutes_before"), minutes)
                assertEquals(entry.getString("label"), Reminders.label(minutes, allDay))
            }
        }
    }

    @Test
    fun `an edit from the composer keeps the reminders, unreadable ones included`() {
        val stored = """{"@type":"CalendarEvent","version":"1.0","title":"Standup","start":"2026-10-01T09:00:00Z","alerts":[{"minutesBefore":15},{"at":"later"}]}"""
        val zone = ZoneId.of("Europe/London")
        val event = CalendarSerialization.parseEvent("e1", stored)
        assertEquals(listOf(EventAlert(15)), event.alerts)

        val draft = event.toDraft(zone, emptyList())
        val edited = draft.copy(alerts = Reminders.withAdded(draft.alerts, 60)).toEvent("e1", zone)
        val written = JSONObject(CalendarSerialization.serializeEvent(edited))
        assertEquals(
            """[{"minutesBefore":60},{"minutesBefore":15},{"at":"later"}]""",
            written.getJSONArray("alerts").toString(),
        )
    }

}
