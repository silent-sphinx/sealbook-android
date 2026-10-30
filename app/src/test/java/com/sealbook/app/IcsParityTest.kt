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

    private fun stored(raw: String) = JSONObject(raw).apply {
        listOf("created", "updated").forEach { remove(it) }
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
