package com.sealbook.app

import com.sealbook.app.data.calendar.CalendarSerialization
import com.sealbook.app.data.calendar.IcsEngine
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.importer.CsvEngine
import com.sealbook.app.data.importer.VCardEngine
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId

/** The import engines read the shared sample files into the stored payloads the web client does. */
class ImportParityTest {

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
    fun vcard() = check(
        "vcf",
        VCardEngine.parseVCard(SharedFixtures.read("imports/contacts.vcf"), "book")
            .map { stored(ContactSerialization.serializeCard(it)) },
        expected.getJSONArray("vcf"),
    )

    @Test
    fun csv() = check(
        "csv",
        CsvEngine.parseCsvContacts(SharedFixtures.read("imports/contacts.csv"), "book")
            .map { stored(ContactSerialization.serializeCard(it)) },
        expected.getJSONArray("csv"),
    )

    @Test
    fun ics() = check(
        "ics",
        IcsEngine.parseIcs(SharedFixtures.read("imports/calendar.ics"), ZoneId.of("Europe/London"))
            .map { stored(CalendarSerialization.serializeEvent(it.toEvent("x", null))) },
        expected.getJSONObject("ics").getJSONArray("events"),
    )
}
