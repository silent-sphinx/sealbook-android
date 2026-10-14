package com.sealbook.app.data.calendar

import com.sealbook.app.data.model.Calendar
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.DEFAULT_CALENDAR_COLOR
import com.sealbook.app.data.model.NthWeekday
import com.sealbook.app.data.model.RecurrenceFrequency
import com.sealbook.app.data.model.RecurrenceRule
import com.sealbook.app.data.model.UNTITLED_CALENDAR_NAME
import com.sealbook.app.data.model.UNTITLED_EVENT_TITLE
import com.sealbook.app.data.payload.PAYLOAD_SCHEMA_VERSION
import com.sealbook.app.data.payload.mergePayload
import org.json.JSONArray
import org.json.JSONObject

/**
 * The wire form of a calendar and an event.
 *
 * This is the plaintext that goes inside the sealed envelope, so it is shared
 * with every other client and is not ours to change unilaterally: a key this
 * writes that the web client does not read, or a shape it writes that this does
 * not, shows up as an event that silently loses a field on a round trip.
 * Absent optional values are omitted rather than written as null, which is what
 * the other clients do and what keeps the padded ciphertext small.
 */
object CalendarSerialization {

    private val CALENDAR_KEYS = listOf("@type", "version", "name", "color", "favorite", "archived")

    /** Every key this build writes for an event. See [mergePayload]. */
    private val CALENDAR_EVENT_KEYS = listOf(
        "@type",
        "version",
        "title",
        "start",
        "end",
        "notes",
        "location",
        "participants",
        "timezone",
        "calendarId",
        "recurrence",
    )

    fun serializeCalendar(
        name: String,
        color: String,
        favorite: Boolean,
        archived: Boolean = false,
        previousRaw: String? = null,
    ): String {
        val root = JSONObject().apply {
            put("@type", "Calendar")
            put("version", PAYLOAD_SCHEMA_VERSION)
            put("name", name.trim())
            put("color", color)
            put("favorite", favorite)
            // Written only when set, so a calendar that was never archived is
            // byte-identical to one from a build predating the field.
            if (archived) put("archived", true)
        }
        return mergePayload(previousRaw, root, CALENDAR_KEYS)
    }

    fun parseCalendar(id: String, raw: String): Calendar {
        val root = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return Calendar(id = id, name = UNTITLED_CALENDAR_NAME, raw = raw)
        }
        return Calendar(
            id = id,
            name = root.optString("name").trim().ifEmpty { UNTITLED_CALENDAR_NAME },
            color = root.optString("color").trim().ifEmpty { DEFAULT_CALENDAR_COLOR },
            favorite = root.optBoolean("favorite", false),
            archived = root.optBoolean("archived", false),
            raw = raw,
        )
    }

    fun serializeEvent(event: CalendarEvent): String {
        val root = JSONObject().apply {
            put("@type", "CalendarEvent")
            put("version", PAYLOAD_SCHEMA_VERSION)
            put("title", event.title.trim())
            put("start", event.start)
            event.end?.trim()?.takeIf { it.isNotEmpty() }?.let { put("end", it) }
            event.notes?.trim()?.takeIf { it.isNotEmpty() }?.let { put("notes", it) }
            event.location?.trim()?.takeIf { it.isNotEmpty() }?.let { put("location", it) }
            val participants = event.participants.map { it.trim() }.filter { it.isNotEmpty() }
            if (participants.isNotEmpty()) put("participants", JSONArray(participants))
            event.timezone?.takeIf { it.isNotBlank() }?.let { put("timezone", it) }
            event.calendarId?.takeIf { it.isNotBlank() }?.let { put("calendarId", it) }
            event.recurrence?.let { put("recurrence", serializeRecurrence(it)) }
        }
        return mergePayload(event.raw, root, CALENDAR_EVENT_KEYS)
    }

    fun parseEvent(id: String, raw: String): CalendarEvent {
        val root = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return CalendarEvent(id = id, title = UNTITLED_EVENT_TITLE)
        }
        val participants = root.optJSONArray("participants")?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                array.optString(index).trim().takeIf { it.isNotEmpty() }
            }
        } ?: emptyList()
        return CalendarEvent(
            id = id,
            title = root.optString("title").trim().ifEmpty { UNTITLED_EVENT_TITLE },
            start = root.optString("start").trim(),
            end = root.optNullableString("end"),
            notes = root.optNullableString("notes"),
            location = root.optNullableString("location"),
            participants = participants,
            timezone = root.optNullableString("timezone"),
            calendarId = root.optNullableString("calendarId"),
            recurrence = root.optJSONObject("recurrence")?.let { parseRecurrence(it) },
            raw = raw,
        )
    }

    fun serializeRecurrence(rule: RecurrenceRule): JSONObject = JSONObject().apply {
        put("frequency", rule.frequency.name.lowercase())
        rule.interval?.takeIf { it > 1 }?.let { put("interval", it) }
        rule.until?.takeIf { it.isNotBlank() }?.let { put("until", it) }
        rule.count?.takeIf { it > 0 }?.let { put("count", it) }
        rule.weekdays?.takeIf { it.isNotEmpty() }?.let { put("weekdays", JSONArray(it)) }
        rule.dayOfMonth?.let { put("dayOfMonth", it) }
        rule.nthWeekday?.let { nth ->
            put("nthWeekday", JSONObject().apply {
                put("ordinal", nth.ordinal)
                put("weekday", nth.weekday)
            })
        }
    }

    /**
     * A stored rule, or null when it names a frequency this build does not know.
     *
     * Dropping the rule rather than guessing at one keeps a single event on the
     * grid, which is wrong but visible, instead of inventing a series on dates
     * the client that wrote it never meant.
     */
    fun parseRecurrence(root: JSONObject): RecurrenceRule? {
        val frequency = when (root.optString("frequency").lowercase()) {
            "daily" -> RecurrenceFrequency.DAILY
            "weekly" -> RecurrenceFrequency.WEEKLY
            "monthly" -> RecurrenceFrequency.MONTHLY
            "yearly" -> RecurrenceFrequency.YEARLY
            else -> return null
        }
        val weekdays = root.optJSONArray("weekdays")?.let { array ->
            (0 until array.length())
                .map { array.optInt(it, -1) }
                .filter { it in 0..6 }
        }?.takeIf { it.isNotEmpty() }
        val nthWeekday = root.optJSONObject("nthWeekday")?.let { nth ->
            val ordinal = nth.optInt("ordinal", 0)
            val weekday = nth.optInt("weekday", -1)
            if (ordinal in 1..5 && weekday in 0..6) NthWeekday(ordinal, weekday) else null
        }
        return RecurrenceRule(
            frequency = frequency,
            interval = root.optInt("interval", 1).takeIf { it > 1 },
            until = root.optNullableString("until"),
            count = root.optInt("count", 0).takeIf { it > 0 },
            weekdays = weekdays,
            dayOfMonth = root.optInt("dayOfMonth", 0).takeIf { it in 1..31 },
            nthWeekday = nthWeekday,
        )
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).trim().ifEmpty { null }
    }
}
