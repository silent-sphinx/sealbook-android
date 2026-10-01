package com.sealbook.app

import com.sealbook.app.data.calendar.CalendarSerialization
import com.sealbook.app.data.calendar.IcsEngine
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.NthWeekday
import com.sealbook.app.data.model.RecurrenceFrequency
import com.sealbook.app.data.model.RecurrenceRule
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class IcsEngineTest {

    private val utc = ZoneId.of("UTC")
    private val london = ZoneId.of("Europe/London")

    private fun ics(body: String) = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\n$body\r\nEND:VCALENDAR\r\n"

    @Test
    fun `a timed event in UTC is read as the instant it names`() {
        val events = IcsEngine.parseIcs(
            ics(
                """
                BEGIN:VEVENT
                SUMMARY:Standup
                DTSTART:20261001T090000Z
                DTEND:20261001T091500Z
                LOCATION:Room 3
                END:VEVENT
                """.trimIndent().replace("\n", "\r\n")
            ),
            utc,
        )

        assertEquals(1, events.size)
        assertEquals("Standup", events[0].title)
        assertEquals("2026-10-01T09:00:00Z", events[0].start)
        assertEquals("2026-10-01T09:15:00Z", events[0].end)
        assertEquals("Room 3", events[0].location)
    }

    @Test
    fun `a floating event is read in the zone its TZID names`() {
        // 09:00 on 1 October is BST, one hour ahead of UTC.
        val events = IcsEngine.parseIcs(
            ics(
                "BEGIN:VEVENT\r\nSUMMARY:Call\r\n" +
                    "DTSTART;TZID=Europe/London:20261001T090000\r\nEND:VEVENT"
            ),
            utc,
        )

        assertEquals("2026-10-01T08:00:00Z", events[0].start)
        assertEquals("Europe/London", events[0].timezone)
    }

    @Test
    fun `an all-day event's exclusive DTEND becomes an inclusive end`() {
        val events = IcsEngine.parseIcs(
            ics(
                "BEGIN:VEVENT\r\nSUMMARY:Conference\r\n" +
                    "DTSTART;VALUE=DATE:20261005\r\nDTEND;VALUE=DATE:20261008\r\nEND:VEVENT"
            ),
            utc,
        )

        assertEquals("2026-10-05", events[0].start)
        assertEquals("2026-10-07", events[0].end)
    }

    @Test
    fun `a single-day all-day event survives the exclusive-to-inclusive shift`() {
        val events = IcsEngine.parseIcs(
            ics(
                "BEGIN:VEVENT\r\nSUMMARY:Holiday\r\n" +
                    "DTSTART;VALUE=DATE:20261005\r\nDTEND;VALUE=DATE:20261006\r\nEND:VEVENT"
            ),
            utc,
        )

        assertEquals("2026-10-05", events[0].start)
        assertEquals("2026-10-05", events[0].end)
    }

    @Test
    fun `folded lines are rejoined before being read`() {
        // Unfolding removes the CRLF and the one whitespace character that
        // follows it, so a fold is placed mid-word here: a fold sitting on a
        // content space would consume that space, which is why the writer puts
        // its own space in.
        val events = IcsEngine.parseIcs(
            ics(
                "BEGIN:VEVENT\r\nSUMMARY:A rather long event title that has been fol\r\n" +
                    " ded across two lines\r\nDTSTART:20261001T090000Z\r\nEND:VEVENT"
            ),
            utc,
        )

        assertEquals("A rather long event title that has been folded across two lines", events[0].title)
    }

    @Test
    fun `a folded line survives a round trip through the writer`() {
        val title = "A rather long event title that has to be folded to fit inside the spec's limit"
        val event = CalendarEvent(id = "e1", title = title, start = "2026-10-01T09:00:00Z")

        val parsed = IcsEngine.parseIcs(IcsEngine.formatIcs(listOf(event)), utc).single()

        assertEquals(title, parsed.title)
    }

    @Test
    fun `escaped text is unescaped`() {
        val events = IcsEngine.parseIcs(
            ics(
                "BEGIN:VEVENT\r\nSUMMARY:Lunch\\, then talks\r\n" +
                    "DESCRIPTION:Line one\\nLine two\r\nDTSTART:20261001T090000Z\r\nEND:VEVENT"
            ),
            utc,
        )

        assertEquals("Lunch, then talks", events[0].title)
        assertEquals("Line one\nLine two", events[0].notes)
    }

    @Test
    fun `an HTML description is reduced to text`() {
        val events = IcsEngine.parseIcs(
            ics(
                "BEGIN:VEVENT\r\nSUMMARY:Invite\r\n" +
                    "DESCRIPTION:<p>Join us</p><br>Bring &amp; share\r\n" +
                    "DTSTART:20261001T090000Z\r\nEND:VEVENT"
            ),
            utc,
        )

        assertEquals("Join us\n\nBring & share", events[0].notes)
    }

    @Test
    fun `mailto attendees become plain participants`() {
        val events = IcsEngine.parseIcs(
            ics(
                "BEGIN:VEVENT\r\nSUMMARY:Review\r\nDTSTART:20261001T090000Z\r\n" +
                    "ATTENDEE;CN=Alice:mailto:alice@example.com\r\n" +
                    "ATTENDEE;CN=Bob:mailto:bob@example.com\r\nEND:VEVENT"
            ),
            utc,
        )

        assertEquals(listOf("alice@example.com", "bob@example.com"), events[0].participants)
    }

    @Test
    fun `an event with no DTSTART is skipped rather than dated arbitrarily`() {
        val events = IcsEngine.parseIcs(
            ics("BEGIN:VEVENT\r\nSUMMARY:Undated\r\nEND:VEVENT"),
            utc,
        )

        assertTrue(events.isEmpty())
    }

    @Test
    fun `several events in one calendar are all read`() {
        val events = IcsEngine.parseIcs(
            ics(
                "BEGIN:VEVENT\r\nSUMMARY:One\r\nDTSTART:20261001T090000Z\r\nEND:VEVENT\r\n" +
                    "BEGIN:VEVENT\r\nSUMMARY:Two\r\nDTSTART:20261002T090000Z\r\nEND:VEVENT"
            ),
            utc,
        )

        assertEquals(listOf("One", "Two"), events.map { it.title })
    }

    // --- RRULE --------------------------------------------------------------

    @Test
    fun `a weekly RRULE keeps its BYDAY list`() {
        val rule = IcsEngine.parseRrule("FREQ=WEEKLY;BYDAY=MO,WE,FR", LocalDate.of(2026, 10, 5))

        assertEquals(RecurrenceFrequency.WEEKLY, rule?.frequency)
        assertEquals(listOf(1, 3, 5), rule?.weekdays)
    }

    @Test
    fun `a weekly RRULE with no BYDAY uses the start's own weekday`() {
        val rule = IcsEngine.parseRrule("FREQ=WEEKLY", LocalDate.of(2026, 10, 7))

        assertEquals(listOf(3), rule?.weekdays)
    }

    @Test
    fun `a monthly RRULE reads an ordinal BYDAY`() {
        val rule = IcsEngine.parseRrule("FREQ=MONTHLY;BYDAY=3TU", LocalDate.of(2026, 10, 20))

        assertEquals(NthWeekday(3, 2), rule?.nthWeekday)
        assertNull(rule?.dayOfMonth)
    }

    @Test
    fun `a monthly RRULE with neither BYDAY nor BYMONTHDAY uses the start's date`() {
        val rule = IcsEngine.parseRrule("FREQ=MONTHLY", LocalDate.of(2026, 10, 20))

        assertEquals(20, rule?.dayOfMonth)
    }

    @Test
    fun `UNTIL and COUNT are carried across`() {
        val until = IcsEngine.parseRrule("FREQ=DAILY;UNTIL=20261031T235959Z", LocalDate.of(2026, 10, 1))
        val count = IcsEngine.parseRrule("FREQ=DAILY;COUNT=5", LocalDate.of(2026, 10, 1))

        assertEquals("2026-10-31", until?.until)
        assertEquals(5, count?.count)
    }

    @Test
    fun `an interval of one is not stored, since it is the default`() {
        assertNull(IcsEngine.parseRrule("FREQ=DAILY;INTERVAL=1", LocalDate.of(2026, 10, 1))?.interval)
        assertEquals(2, IcsEngine.parseRrule("FREQ=DAILY;INTERVAL=2", LocalDate.of(2026, 10, 1))?.interval)
    }

    @Test
    fun `a frequency the protocol cannot express drops the rule`() {
        assertNull(IcsEngine.parseRrule("FREQ=HOURLY;INTERVAL=6", LocalDate.of(2026, 10, 1)))
        assertNull(IcsEngine.parseRrule("", LocalDate.of(2026, 10, 1)))
    }

    // --- Export -------------------------------------------------------------

    @Test
    fun `an exported timed event round trips back through the parser`() {
        val event = CalendarEvent(
            id = "e1",
            title = "Standup, daily",
            start = "2026-10-01T09:00:00Z",
            end = "2026-10-01T09:15:00Z",
            notes = "Line one\nLine two",
            location = "Room 3",
            participants = listOf("alice@example.com"),
            timezone = "UTC",
            recurrence = RecurrenceRule(RecurrenceFrequency.WEEKLY, weekdays = listOf(1, 3, 5)),
        )

        val parsed = IcsEngine.parseIcs(IcsEngine.formatIcs(listOf(event)), utc).single()

        assertEquals(event.title, parsed.title)
        assertEquals(event.start, parsed.start)
        assertEquals(event.end, parsed.end)
        assertEquals(event.notes, parsed.notes)
        assertEquals(event.location, parsed.location)
        assertEquals(event.participants, parsed.participants)
        assertEquals(event.recurrence, parsed.recurrence)
    }

    @Test
    fun `an exported all-day event round trips with its inclusive end intact`() {
        val event = CalendarEvent(id = "e1", title = "Conference", start = "2026-10-05", end = "2026-10-07")

        val parsed = IcsEngine.parseIcs(IcsEngine.formatIcs(listOf(event)), utc).single()

        assertEquals("2026-10-05", parsed.start)
        assertEquals("2026-10-07", parsed.end)
    }

    @Test
    fun `an exported all-day event uses the exclusive DTEND the spec requires`() {
        val output = IcsEngine.formatIcs(
            listOf(CalendarEvent(id = "e1", title = "Conference", start = "2026-10-05", end = "2026-10-07"))
        )

        assertTrue(output.contains("DTSTART;VALUE=DATE:20261005"))
        assertTrue(output.contains("DTEND;VALUE=DATE:20261008"))
    }

    @Test
    fun `exported lines are folded to the length the spec allows`() {
        val output = IcsEngine.formatIcs(
            listOf(CalendarEvent(id = "e1", title = "x".repeat(200), start = "2026-10-01T09:00:00Z"))
        )

        output.split("\r\n").forEach { line ->
            assertTrue("over-long line: ${line.length} octets", line.toByteArray(Charsets.UTF_8).size <= 75)
        }
    }

    @Test
    fun `folding measures bytes, not characters`() {
        // Each of these is two octets in UTF-8, so 40 of them exceed 75 bytes
        // while being only 40 characters long.
        val folded = IcsEngine.foldLine("SUMMARY:" + "é".repeat(40))

        assertTrue(folded.contains("\r\n "))
        folded.split("\r\n").forEach { line ->
            assertTrue(line.toByteArray(Charsets.UTF_8).size <= 75)
        }
    }

    @Test
    fun `the export carries a calendar name`() {
        val output = IcsEngine.formatIcs(emptyList(), "Work")

        assertTrue(output.contains("X-WR-CALNAME:Work"))
        assertTrue(output.startsWith("BEGIN:VCALENDAR"))
        assertTrue(output.endsWith("END:VCALENDAR\r\n"))
    }

    // --- JSON ---------------------------------------------------------------

    @Test
    fun `a JSON export round trips`() {
        val event = CalendarEvent(
            id = "e1",
            title = "Review",
            start = "2026-10-01T09:00:00Z",
            end = "2026-10-01T10:00:00Z",
            location = "Room 3",
            participants = listOf("alice@example.com"),
            timezone = "Europe/London",
            recurrence = RecurrenceRule(RecurrenceFrequency.MONTHLY, nthWeekday = NthWeekday(2, 4)),
        )

        val parsed = IcsEngine.parseJson(IcsEngine.formatJson(listOf(event)), utc).single()

        assertEquals(event.title, parsed.title)
        assertEquals(event.start, parsed.start)
        assertEquals(event.timezone, parsed.timezone)
        assertEquals(event.recurrence, parsed.recurrence)
    }

    @Test
    fun `an import picks the format from the content, not the file name`() {
        val fromIcs = IcsEngine.parseImport(
            ics("BEGIN:VEVENT\r\nSUMMARY:One\r\nDTSTART:20261001T090000Z\r\nEND:VEVENT"),
            utc,
        )
        val fromJson = IcsEngine.parseImport(
            """[{"title":"Two","start":"2026-10-02T09:00:00Z"}]""",
            utc,
        )

        assertEquals("One", fromIcs.single().title)
        assertEquals("Two", fromJson.single().title)
    }

    @Test
    fun `a sealed-row export whose payload is a string is read`() {
        val payload = CalendarSerialization.serializeEvent(
            CalendarEvent(id = "e1", title = "Wrapped", start = "2026-10-01T09:00:00Z")
        )
        val wrapped = """[{"id":"e1","payload":${org.json.JSONObject.quote(payload)}}]"""

        val parsed = IcsEngine.parseJson(wrapped, utc).single()

        assertEquals("Wrapped", parsed.title)
        assertEquals("2026-10-01T09:00:00Z", parsed.start)
    }

    @Test
    fun `JSON entries with no title or start are skipped`() {
        val parsed = IcsEngine.parseJson(
            """[{"title":"No start"},{"start":"2026-10-01"},{"title":"Good","start":"2026-10-01"}]""",
            utc,
        )

        assertEquals(listOf("Good"), parsed.map { it.title })
    }

    @Test
    fun `an imported draft becomes an event on the chosen calendar`() {
        val draft = IcsEngine.parseIcs(
            ics("BEGIN:VEVENT\r\nSUMMARY:One\r\nDTSTART;TZID=Europe/London:20261001T090000\r\nEND:VEVENT"),
            london,
        ).single()

        val event = draft.toEvent("obj-1", "cal-1")

        assertEquals("obj-1", event.id)
        assertEquals("cal-1", event.calendarId)
        assertEquals("2026-10-01T08:00:00Z", event.start)
    }
}
