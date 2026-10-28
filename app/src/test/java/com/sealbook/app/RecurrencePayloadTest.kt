package com.sealbook.app

import com.sealbook.app.data.calendar.Recurrence
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.NthWeekday
import com.sealbook.app.data.model.RecurrenceFrequency
import com.sealbook.app.data.model.RecurrenceRule
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import uniffi.sealbook_core.CoreNthWeekday
import uniffi.sealbook_core.CoreRecurrence
import uniffi.sealbook_core.CoreRecurrenceFrequency
import uniffi.sealbook_core.isCalendarDay
import uniffi.sealbook_core.recurrenceDays
import uniffi.sealbook_core.recurrenceNext
import java.time.LocalDate
import java.time.ZoneId

/**
 * The shared recurrence fixture, through the same core the CLI and the web
 * client run. Held to the same document as `sealbook-core/tests/recurrence.rs`
 * and `sealbook-web/src/lib/recurrenceParity.test.ts`.
 */
class RecurrencePayloadTest {

    private val fixture = JSONObject(SharedFixtures.read("payloads/recurrence.json"))

    private fun strings(array: JSONArray): List<String> =
        (0 until array.length()).map { array.getString(it) }

    private fun frequencyOf(name: String) = CoreRecurrenceFrequency.valueOf(name.uppercase())

    private fun coreRule(json: JSONObject) = CoreRecurrence(
        frequency = frequencyOf(json.getString("frequency")),
        interval = json.optInt("interval", -1).takeIf { it >= 0 }?.toUInt(),
        until = json.optString("until").ifEmpty { null },
        count = json.optInt("count", -1).takeIf { it >= 0 }?.toUInt(),
        weekdays = json.optJSONArray("weekdays")?.let { array ->
            (0 until array.length()).map { array.getInt(it).toUInt() }
        }.orEmpty(),
        dayOfMonth = json.optInt("day_of_month", -1).takeIf { it >= 0 }?.toUInt(),
        nthWeekday = json.optJSONObject("nth_weekday")?.let {
            CoreNthWeekday(it.getInt("ordinal").toUInt(), it.getInt("weekday").toUInt())
        },
    )

    private fun modelRule(json: JSONObject) = RecurrenceRule(
        frequency = RecurrenceFrequency.valueOf(json.getString("frequency").uppercase()),
        interval = json.optInt("interval", -1).takeIf { it >= 0 },
        until = json.optString("until").ifEmpty { null },
        count = json.optInt("count", -1).takeIf { it >= 0 },
        weekdays = json.optJSONArray("weekdays")?.let { array ->
            (0 until array.length()).map { array.getInt(it) }
        },
        dayOfMonth = json.optInt("day_of_month", -1).takeIf { it >= 0 },
        nthWeekday = json.optJSONObject("nth_weekday")?.let {
            NthWeekday(it.getInt("ordinal"), it.getInt("weekday"))
        },
    )

    @Test
    fun `core expands every fixture case to the pinned days`() {
        val cases = fixture.getJSONArray("cases")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val rule = coreRule(case.getJSONObject("rule"))
            val name = case.getString("name")
            assertEquals(
                name,
                strings(case.getJSONArray("days")),
                recurrenceDays(case.getString("anchor"), rule, case.getString("from"), case.getString("to")),
            )
            assertEquals(
                name,
                case.optString("next").ifEmpty { null },
                recurrenceNext(case.getString("anchor"), rule, case.getString("after")),
            )
        }
    }

    @Test
    fun `the expander lands an all-day event on the pinned days`() {
        val cases = fixture.getJSONArray("cases")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val event = CalendarEvent(
                id = "e",
                title = "t",
                start = case.getString("anchor"),
                recurrence = modelRule(case.getJSONObject("rule")),
            )
            val days = Recurrence.expand(
                listOf(event),
                LocalDate.parse(case.getString("from")),
                LocalDate.parse(case.getString("to")),
                ZoneId.of("UTC"),
            ).map { it.occurrenceDate.toString() }
            assertEquals(case.getString("name"), strings(case.getJSONArray("days")), days)
        }
    }

    @Test
    fun `core and the fixture agree on which texts are days`() {
        val days = fixture.getJSONArray("calendar_days")
        for (index in 0 until days.length()) {
            val item = days.getJSONObject(index)
            assertEquals(item.getString("text"), item.getBoolean("valid"), isCalendarDay(item.getString("text")))
        }
    }
}
