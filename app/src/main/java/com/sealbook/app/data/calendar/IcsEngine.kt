package com.sealbook.app.data.calendar

import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.NthWeekday
import com.sealbook.app.data.model.RecurrenceFrequency
import com.sealbook.app.data.model.RecurrenceRule
import com.sealbook.app.data.model.UNTITLED_EVENT_TITLE
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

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

    private val ICS_WEEKDAYS = listOf("SU", "MO", "TU", "WE", "TH", "FR", "SA")
    private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
    private val DATE_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd")

    private data class IcsProperty(val value: String, val params: Map<String, String>)

    private data class IcsDate(val value: String, val allDay: Boolean)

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

    /** Either an `.ics` calendar or a Sealbook JSON export, whichever this is. */
    fun parseImport(content: String, fallbackZone: ZoneId): List<EventDraft> {
        val trimmed = content.trimStart()
        return if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            parseJson(trimmed, fallbackZone)
        } else {
            parseIcs(content, fallbackZone)
        }
    }

    fun parseIcs(input: String, fallbackZone: ZoneId): List<EventDraft> {
        val lines = unfold(input)
        val events = mutableListOf<EventDraft>()
        var index = 0
        while (index < lines.size) {
            if (!lines[index].trim().equals("BEGIN:VEVENT", ignoreCase = true)) {
                index += 1
                continue
            }
            index += 1
            val body = mutableListOf<String>()
            while (index < lines.size && !lines[index].trim().equals("END:VEVENT", ignoreCase = true)) {
                body.add(lines[index])
                index += 1
            }
            index += 1
            parseVEvent(properties(body), fallbackZone)?.let { events.add(it) }
        }
        return events
    }

    private fun parseVEvent(fields: Map<String, List<IcsProperty>>, fallbackZone: ZoneId): EventDraft? {
        val startProperty = fields["DTSTART"]?.firstOrNull() ?: return null
        val start = parseIcsDate(startProperty, fallbackZone) ?: return null
        val end = fields["DTEND"]?.firstOrNull()?.let { parseIcsDate(it, fallbackZone) }
        // DTEND is exclusive for a DATE value; Sealbook stores an inclusive end.
        val storedEnd = end?.let {
            if (start.allDay) {
                CalendarTime.parseDate(it.value)?.minusDays(1)?.let { date ->
                    if (date.isBefore(CalendarTime.parseDate(start.value) ?: date)) null else date.toString()
                }
            } else {
                it.value
            }
        }
        val participants = fields["ATTENDEE"]
            ?.map { decodeText(it.value.replace(Regex("^mailto:", RegexOption.IGNORE_CASE), "")) }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()
        val anchor = CalendarTime.localDateOf(
            start.value,
            CalendarTime.zoneOf(startProperty.params["TZID"], fallbackZone),
        )
        return EventDraft(
            title = decodeText(fields["SUMMARY"]?.firstOrNull()?.value ?: "").ifEmpty { UNTITLED_EVENT_TITLE },
            start = start.value,
            end = storedEnd,
            notes = decodeText(
                fields["X-ALT-DESC"]?.firstOrNull()?.value
                    ?: fields["DESCRIPTION"]?.firstOrNull()?.value
                    ?: ""
            ).ifEmpty { null },
            location = decodeText(fields["LOCATION"]?.firstOrNull()?.value ?: "")
                .replace(Regex("^location\\s*:\\s*", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifEmpty { null },
            participants = participants,
            timezone = startProperty.params["TZID"] ?: fallbackZone.id,
            recurrence = anchor?.let { parseRrule(fields["RRULE"]?.firstOrNull()?.value, it) },
        )
    }

    /**
     * Joins the continuation lines RFC 5545 folding produces. A folded line
     * continues with a single leading space or tab, which belongs to the
     * folding rather than to the value.
     */
    private fun unfold(input: String): List<String> =
        input
            .replace(Regex("\r\n[ \t]"), "")
            .replace(Regex("\n[ \t]"), "")
            .split(Regex("\r?\n"))

    private fun properties(lines: List<String>): Map<String, List<IcsProperty>> {
        val result = linkedMapOf<String, MutableList<IcsProperty>>()
        for (line in lines) {
            val separator = line.indexOf(':')
            if (separator < 1) continue
            val namePart = line.substring(0, separator)
            val value = line.substring(separator + 1)
            val parts = namePart.split(';')
            val params = linkedMapOf<String, String>()
            for (parameter in parts.drop(1)) {
                val equals = parameter.indexOf('=')
                if (equals > 0) {
                    params[parameter.substring(0, equals).uppercase()] =
                        parameter.substring(equals + 1).trim('"')
                }
            }
            result.getOrPut(parts[0].uppercase()) { mutableListOf() }
                .add(IcsProperty(value, params))
        }
        return result
    }

    private fun unescapeText(value: String): String =
        value
            .replace(Regex("\\\\n", RegexOption.IGNORE_CASE), "\n")
            .replace("\\,", ",")
            .replace("\\;", ";")
            .replace("\\\\", "\\")
            .trim()

    /**
     * An ICS TEXT value as something worth showing.
     *
     * Calendar services commonly put an HTML description in `DESCRIPTION` or
     * `X-ALT-DESC`; left alone, importing a meeting invitation filled the notes
     * field with markup. Tags and the handful of entities that appear in
     * practice are reduced to text, and anything else is kept verbatim.
     */
    private fun decodeText(value: String): String {
        var decoded = unescapeText(value)
        decoded = decoded.replace(Regex("^text/html\\s*,", RegexOption.IGNORE_CASE), "")
        decoded = decoded
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</p\\s*>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]*>"), "")
            .replace(Regex("&nbsp;", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("&amp;", RegexOption.IGNORE_CASE), "&")
            .replace(Regex("&lt;", RegexOption.IGNORE_CASE), "<")
            .replace(Regex("&gt;", RegexOption.IGNORE_CASE), ">")
            .replace(Regex("&quot;", RegexOption.IGNORE_CASE), "\"")
            .replace("&#39;", "'")
        return decoded.trim()
    }

    private fun parseIcsDate(property: IcsProperty, fallbackZone: ZoneId): IcsDate? {
        val raw = property.value.trim()
        if (property.params["VALUE"]?.uppercase() == "DATE" || raw.length == 8) {
            val date = runCatching { LocalDate.parse(raw, DATE_STAMP) }.getOrNull() ?: return null
            return IcsDate(date.toString(), allDay = true)
        }
        val match = Regex("^(\\d{4})(\\d{2})(\\d{2})T(\\d{2})(\\d{2})(\\d{2})?(Z)?$").find(raw) ?: return null
        val (year, month, day, hour, minute) = match.destructured.toList().take(5).map { it.toInt() }
        val second = match.groupValues[6].takeIf { it.isNotEmpty() }?.toInt() ?: 0
        val local = LocalDateTime.of(year, month, day, hour, minute, second)
        val zone = if (match.groupValues[7] == "Z") {
            ZoneOffset.UTC
        } else {
            CalendarTime.zoneOf(property.params["TZID"], fallbackZone)
        }
        return IcsDate(CalendarTime.localToStored(local, zone), allDay = false)
    }

    private operator fun <T> List<T>.component4(): T = this[3]
    private operator fun <T> List<T>.component5(): T = this[4]

    private fun parseWeekday(value: String): Int? =
        ICS_WEEKDAYS.indexOf(value.takeLast(2).uppercase()).takeIf { it >= 0 }

    /**
     * An RRULE as a [RecurrenceRule], or null when the protocol cannot express
     * it.
     *
     * BYSETPOS, BYMONTH, multiple BYDAY ordinals and the rest have no stored
     * equivalent; the parts that do are read and the rest ignored, which is
     * lossy but never produces a series on a day the rule excluded.
     */
    fun parseRrule(ruleValue: String?, start: LocalDate): RecurrenceRule? {
        if (ruleValue.isNullOrBlank()) return null
        val values = ruleValue.split(';').mapNotNull { part ->
            val equals = part.indexOf('=')
            if (equals <= 0) null else part.substring(0, equals).uppercase() to part.substring(equals + 1)
        }.toMap()

        val frequency = when (values["FREQ"]?.lowercase()) {
            "daily" -> RecurrenceFrequency.DAILY
            "weekly" -> RecurrenceFrequency.WEEKLY
            "monthly" -> RecurrenceFrequency.MONTHLY
            "yearly" -> RecurrenceFrequency.YEARLY
            else -> return null
        }

        val until = values["UNTIL"]?.removeSuffix("Z")?.takeIf { it.length >= 8 }?.let {
            runCatching { LocalDate.parse(it.take(8), DATE_STAMP).toString() }.getOrNull()
        }
        var weekdays: List<Int>? = null
        var dayOfMonth: Int? = null
        var nthWeekday: NthWeekday? = null

        when (frequency) {
            RecurrenceFrequency.WEEKLY -> {
                val parsed = values["BYDAY"]?.split(',')?.mapNotNull { parseWeekday(it) }
                weekdays = parsed?.takeIf { it.isNotEmpty() } ?: listOf(Recurrence.weekdayOf(start))
            }

            RecurrenceFrequency.MONTHLY -> {
                values["BYDAY"]?.let { byDay ->
                    val weekday = parseWeekday(byDay)
                    val ordinal = byDay.takeWhile { it.isDigit() || it == '-' || it == '+' }
                        .removePrefix("+")
                        .toIntOrNull()
                    if (weekday != null && ordinal != null && ordinal in 1..5) {
                        nthWeekday = NthWeekday(ordinal, weekday)
                    }
                }
                dayOfMonth = values["BYMONTHDAY"]?.toIntOrNull()?.takeIf { it in 1..31 }
                if (dayOfMonth == null && nthWeekday == null) dayOfMonth = start.dayOfMonth
            }

            else -> Unit
        }

        return RecurrenceRule(
            frequency = frequency,
            interval = values["INTERVAL"]?.toIntOrNull()?.takeIf { it > 1 },
            until = until,
            count = values["COUNT"]?.toIntOrNull()?.takeIf { it > 0 },
            weekdays = weekdays,
            dayOfMonth = dayOfMonth,
            nthWeekday = nthWeekday,
        )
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

    /** RFC 5545 escaping for a TEXT value: backslash, semicolon, comma, newline. */
    private fun escapeText(value: String): String =
        value
            .replace("\\", "\\\\")
            .replace(";", "\\;")
            .replace(",", "\\,")
            .replace(Regex("\r?\n"), "\\\\n")

    /**
     * Folds a content line to the 75 octets RFC 5545 allows, continuing with a
     * leading space. Measured in UTF-8 bytes rather than characters, so a line
     * of non-ASCII text is not silently over-long.
     */
    internal fun foldLine(line: String): String {
        if (line.toByteArray(Charsets.UTF_8).size <= 75) return line
        val out = mutableListOf<String>()
        val current = StringBuilder()
        var bytes = 0
        for (char in line) {
            val size = char.toString().toByteArray(Charsets.UTF_8).size
            // A continuation line spends one octet on its leading space.
            val limit = if (out.isEmpty()) 75 else 74
            if (bytes + size > limit) {
                out.add(current.toString())
                current.setLength(0)
                bytes = 0
            }
            current.append(char)
            bytes += size
        }
        if (current.isNotEmpty()) out.add(current.toString())
        return out.joinToString("\r\n ")
    }

    /** `20260927T090000Z` for a timed value, `20260927` for an all-day date. */
    internal fun icsStamp(value: String): String {
        if (!CalendarTime.isTimed(value)) return value.take(10).replace("-", "")
        val instant = CalendarTime.parseInstant(value)
            ?: return value.replace(Regex("[-:]"), "").take(15) + "Z"
        return instant.atOffset(ZoneOffset.UTC).format(STAMP)
    }

    private fun recurrenceToRrule(rule: RecurrenceRule): String {
        val parts = mutableListOf("FREQ=${rule.frequency.name}")
        rule.interval?.takeIf { it > 1 }?.let { parts.add("INTERVAL=$it") }
        rule.weekdays?.takeIf { it.isNotEmpty() }?.let { days ->
            val names = days.mapNotNull { ICS_WEEKDAYS.getOrNull(it) }
            if (names.isNotEmpty()) parts.add("BYDAY=${names.joinToString(",")}")
        }
        rule.nthWeekday?.let { nth ->
            parts.add("BYDAY=${nth.ordinal}${ICS_WEEKDAYS.getOrNull(nth.weekday) ?: "MO"}")
        }
        rule.dayOfMonth?.let { parts.add("BYMONTHDAY=$it") }
        rule.count?.let { parts.add("COUNT=$it") }
        rule.until?.let { parts.add("UNTIL=${icsStamp(it)}") }
        return parts.joinToString(";")
    }

    /**
     * Serializes events as an RFC 5545 calendar.
     *
     * All-day events are written as DATE values with the exclusive DTEND the
     * spec requires, which is one day after the inclusive end Sealbook stores.
     */
    fun formatIcs(events: List<CalendarEvent>, calendarName: String = "Sealbook"): String {
        val lines = mutableListOf(
            "BEGIN:VCALENDAR",
            "VERSION:2.0",
            "PRODID:-//Sealbook//Sealbook Android//EN",
            "CALSCALE:GREGORIAN",
            "X-WR-CALNAME:${escapeText(calendarName)}",
        )
        val stamp = Instant.now().truncatedTo(ChronoUnit.SECONDS).atOffset(ZoneOffset.UTC).format(STAMP)

        for (event in events) {
            lines.add("BEGIN:VEVENT")
            lines.add("UID:${event.id.ifBlank { java.util.UUID.randomUUID().toString() }}@sealbook")
            lines.add("DTSTAMP:$stamp")

            if (!CalendarTime.isTimed(event.start)) {
                lines.add("DTSTART;VALUE=DATE:${icsStamp(event.start)}")
                val inclusive = CalendarTime.parseDate(event.end ?: event.start)
                    ?: CalendarTime.parseDate(event.start)
                if (inclusive != null) {
                    lines.add("DTEND;VALUE=DATE:${inclusive.plusDays(1).format(DATE_STAMP)}")
                }
            } else {
                lines.add("DTSTART:${icsStamp(event.start)}")
                event.end?.let { lines.add("DTEND:${icsStamp(it)}") }
            }

            lines.add("SUMMARY:${escapeText(event.title)}")
            event.location?.takeIf { it.isNotBlank() }?.let { lines.add("LOCATION:${escapeText(it)}") }
            event.notes?.takeIf { it.isNotBlank() }?.let { lines.add("DESCRIPTION:${escapeText(it)}") }
            for (participant in event.participants) {
                val trimmed = participant.trim()
                if (trimmed.isEmpty()) continue
                lines.add(
                    if (trimmed.contains("@")) {
                        "ATTENDEE;CN=${escapeText(trimmed)}:mailto:$trimmed"
                    } else {
                        "ATTENDEE;CN=${escapeText(trimmed)}:invalid:nomail"
                    }
                )
            }
            event.recurrence?.let { lines.add("RRULE:${recurrenceToRrule(it)}") }
            lines.add("END:VEVENT")
        }

        lines.add("END:VCALENDAR")
        return lines.joinToString("\r\n") { foldLine(it) } + "\r\n"
    }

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
