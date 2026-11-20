package com.sealbook.app

import com.sealbook.app.data.calendar.CalendarSerialization
import com.sealbook.app.data.calendar.IcsEngine
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId

/** The calendar sample, with zones resolved by the host, reads into the shared expected payloads. */
class IcsParityTest {

    private val expected = JSONObject(SharedFixtures.read("imports/expected.json"))

    /**
     * The fixture records what an import parsed, which predates the fields every
     * write now carries: the schema version, the stamps and the calendar. They are
     * set by the writer, not read from the file, so they are not part of the parse.
     */
    private fun stored(raw: String) = JSONObject(raw).apply {
        listOf("created", "updated", "createdAt", "updatedAt", "calendarId").forEach { remove(it) }
        put("version", "1.0")
    }

    private fun canon(value: Any?): String = when (value) {
        is JSONObject -> value.keys().asSequence().toList().sorted().joinToString(",", "{", "}") { "\"$it\":" + canon(value.get(it)) }
        is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { canon(value.get(it)) }
        is String -> JSONObject.quote(value)
        else -> value.toString()
    }

    private fun check(key: String, actual: List<JSONObject>, wanted: JSONArray) {
        assertEquals("$key differs", canon(wanted), canon(JSONArray(actual)))
    }

    @Test
    fun ics() = check(
        "ics",
        IcsEngine.parseIcs(SharedFixtures.read("imports/calendar.ics"), ZoneId.of("Europe/London"))
            .map { stored(CalendarSerialization.serializeEvent(it.toEvent("x", null))) },
        expected.getJSONObject("ics").getJSONArray("events"),
    )
}
