package com.sealbook.app.data.calendar

import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.RecurrenceRule
import com.sealbook.app.data.model.UNTITLED_EVENT_TITLE
import org.json.JSONArray
import org.json.JSONObject
import uniffi.sealbook_core.CoreIcsExportEvent
import uniffi.sealbook_core.icsParse
import uniffi.sealbook_core.icsWrite
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * RFC 5545 in and out, for moving a calendar between Sealbook and everything
 * else.
 *
 * Import is deliberately forgiving — real `.ics` files from real calendar
 * services carry HTML descriptions, mailto attendees and rules richer than the
 * protocol stores — and lossy in one direction only: a rule that cannot be
 * expressed as a [RecurrenceRule] is dropped rather than approximated, so an
 * imported series never lands on days the file did not name.
 */
object IcsEngine {

    /** One parsed event, before it is given an object id and written. */
    data class EventDraft(
        val title: String,
        val start: String,
        val end: String? = null,
        val notes: String? = null,
        val location: String? = null,
        val participants: List<String> = emptyList(),
        val timezone: String? = null,
        val recurrence: RecurrenceRule? = null,
    ) {
        fun toEvent(id: String, calendarId: String?): CalendarEvent = CalendarEvent(
            id = id,
            title = title,
            start = start,
            end = end,
            notes = notes,
            location = location,
            participants = participants,
            timezone = timezone,
            calendarId = calendarId,
            recurrence = recurrence,
        )
    }

    // --- Import -------------------------------------------------------------

    /** The events read, the ones that could not be, and the repeat rules that could not be kept. */
    data class Import(val events: List<EventDraft>, val skipped: Int = 0, val droppedRules: Int = 0)

    /** Either an `.ics` calendar or a Sealbook JSON export, whichever this is. */
    fun parseImport(content: String, fallbackZone: ZoneId): List<EventDraft> =
        readImport(content, fallbackZone).events

    fun readImport(content: String, fallbackZone: ZoneId): Import {
        val trimmed = content.trimStart()
        return if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            Import(parseJson(trimmed, fallbackZone))
        } else {
            readIcs(content, fallbackZone)
        }
    }

    fun parseIcs(input: String, fallbackZone: ZoneId): List<EventDraft> = readIcs(input, fallbackZone).events

    fun readIcs(input: String, fallbackZone: ZoneId): Import {
        val read = icsParse(input)
        val events = read.events.map { event ->
            val startZone = CalendarTime.zoneOf(event.startZone, fallbackZone)
            val endZone = CalendarTime.zoneOf(event.endZone, fallbackZone)
            EventDraft(
                title = event.title,
                start = resolved(event.start, startZone),
                end = event.end?.let { resolved(it, endZone) },
                notes = event.notes,
                location = event.location,
                participants = event.participants,
                timezone = event.startZone ?: fallbackZone.id,
                recurrence = event.recurrence?.let(CalendarSerialization::ruleOf),
            )
        }
        return Import(events, read.skipped.size, read.droppedRules.toInt())
    }

    /** A time core left as local wall-clock text, as the instant it names in `zone`. */
    private fun resolved(value: String, zone: ZoneId): String =
        if (!value.contains('T') || value.endsWith("Z")) {
            value
        } else {
            CalendarTime.localToStored(LocalDateTime.parse(value), zone)
        }

    /**
     * A Sealbook JSON export, in either shape it comes in: bare event objects,
     * or the sealed rows an export of the raw vault produces, whose `payload`
     * is the event as a string.
     */
    fun parseJson(input: String, fallbackZone: ZoneId): List<EventDraft> {
        val trimmed = input.trim()
        val entries = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            else -> {
                val root = JSONObject(trimmed)
                root.optJSONArray("events") ?: JSONArray().apply { put(root) }
            }
        }
        val drafts = mutableListOf<EventDraft>()
        for (index in 0 until entries.length()) {
            val entry = entries.optJSONObject(index) ?: continue
            val payload = entry.optString("payload").takeIf { it.isNotBlank() }
                ?.let { runCatching { JSONObject(it) }.getOrNull() }
                ?: entry
            val title = payload.optString("title").trim()
            val start = payload.optString("start").trim()
            if (title.isEmpty() || start.isEmpty()) continue
            val parsed = CalendarSerialization.parseEvent("", payload.toString())
            drafts.add(
                EventDraft(
                    title = parsed.title,
                    start = parsed.start,
                    end = parsed.end,
                    notes = parsed.notes,
                    location = parsed.location,
                    participants = parsed.participants,
                    timezone = parsed.timezone ?: fallbackZone.id,
                    recurrence = parsed.recurrence,
                )
            )
        }
        return drafts
    }

    // --- Export -------------------------------------------------------------

    /** The events as an RFC 5545 calendar, written by core. */
    fun formatIcs(events: List<CalendarEvent>, calendarName: String = "Sealbook"): String =
        icsWrite(
            events.map { CoreIcsExportEvent(id = it.id, event = CalendarSerialization.draftOf(it)) },
            calendarName,
            Instant.now().toString(),
        )

    /** The same events as the JSON [parseJson] reads back. */
    fun formatJson(events: List<CalendarEvent>): String {
        val array = JSONArray()
        for (event in events) {
            array.put(JSONObject(CalendarSerialization.serializeEvent(event)).apply { put("id", event.id) })
        }
        return JSONObject().apply {
            put("version", "1.0")
            put("exportedAt", Instant.now().toString())
            put("events", array)
        }.toString(2)
    }
}
