package com.sealbook.app.data.calendar

import com.sealbook.app.data.model.Calendar
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.DEFAULT_CALENDAR_COLOR
import com.sealbook.app.data.model.EventAlert
import com.sealbook.app.data.model.NthWeekday
import com.sealbook.app.data.model.RecurrenceFrequency
import com.sealbook.app.data.model.RecurrenceRule
import java.time.Instant
import uniffi.sealbook_core.CoreCalendar
import uniffi.sealbook_core.CoreCalendarDraft
import uniffi.sealbook_core.CoreCalendarEvent
import uniffi.sealbook_core.CoreCalendarEventDraft
import uniffi.sealbook_core.CoreEventAlert
import uniffi.sealbook_core.CoreNthWeekday
import uniffi.sealbook_core.CoreRecurrence
import uniffi.sealbook_core.CoreRecurrenceFrequency
import uniffi.sealbook_core.calendarNameById as coreCalendarNameById
import uniffi.sealbook_core.calendarParse
import uniffi.sealbook_core.calendarWrite
import uniffi.sealbook_core.eventParse
import uniffi.sealbook_core.eventWrite

/**
 * The wire form of a calendar and an event.
 *
 * This is the plaintext inside the sealed envelope, shared with every other
 * client, and the one layer with no server check behind it: objects are sealed
 * before they leave, so a key this writes that the others do not read is caught
 * by the shared fixture or by nothing. Both the writer and the reader are
 * `sealbook-core`'s as of the client unification's phase 8, so the owned key
 * sets, the trimming, the fallback names, the rule validation and the
 * omit-rather-than-null rule are one implementation rather than three. What
 * stays here is this app's view model and everything above the payload.
 */
object CalendarSerialization {

    fun serializeCalendar(
        name: String,
        color: String,
        favorite: Boolean,
        archived: Boolean = false,
        previousRaw: String? = null,
        hideFromAll: Boolean? = null,
        now: String = Instant.now().toString(),
    ): String = calendarWrite(
        CoreCalendarDraft(
            name = name,
            color = color,
            favorite = favorite,
            archived = archived,
            // Left out, the stored flag is kept, so a rename never un-hides.
            hideFromAll = hideFromAll ?: previousRaw?.let { calendarParse("", it).hideFromAll } ?: false,
            raw = previousRaw,
        ),
        now,
    )

    fun parseCalendar(id: String, raw: String): Calendar = calendarParse(id, raw).toCalendar()

    private fun CoreCalendar.toCalendar(): Calendar = Calendar(
        id = id,
        name = name,
        color = color.ifEmpty { DEFAULT_CALENDAR_COLOR },
        favorite = favorite,
        archived = archived,
        hideFromAll = hideFromAll,
        readable = readable,
        raw = raw,
    )

    /**
     * Writes an event's plaintext.
     *
     * `unreadableRecurrence` is the one field nothing in the app reads: it is
     * the stored rule core could not name, handed back so the write puts it
     * where it was.
     */
    fun serializeEvent(event: CalendarEvent, now: String = Instant.now().toString()): String =
        eventWrite(draftOf(event), now)

    /** The app's event as core's draft. */
    internal fun draftOf(event: CalendarEvent): CoreCalendarEventDraft = CoreCalendarEventDraft(
        title = event.title,
        start = event.start,
        end = event.end,
        notes = event.notes,
        location = event.location,
        participants = event.participants,
        timezone = event.timezone,
        calendarId = event.calendarId,
        recurrence = event.recurrence?.toCore(),
        unreadableRecurrence = event.unreadableRecurrence,
        alerts = event.alerts.map { CoreEventAlert(it.minutesBefore, it.extra) },
        unreadableAlerts = event.unreadableAlerts,
        raw = event.raw,
    )

    fun parseEvent(id: String, raw: String): CalendarEvent = eventParse(id, raw).toEvent()

    private fun CoreCalendarEvent.toEvent(): CalendarEvent = CalendarEvent(
        id = id,
        title = title,
        start = start,
        end = end,
        notes = notes,
        location = location,
        participants = participants,
        timezone = timezone,
        calendarId = calendarId,
        recurrence = recurrence?.toRule(),
        unreadableRecurrence = unreadableRecurrence,
        alerts = alerts.map { EventAlert(it.minutesBefore, it.extra) },
        unreadableAlerts = unreadableAlerts,
        readable = readable,
        raw = raw,
    )

    /** The name to show for an event's calendar, against the list in hand. */
    fun calendarNameById(calendars: List<Calendar>, calendarId: String?): String? =
        coreCalendarNameById(
            calendars.map {
                CoreCalendar(
                    id = it.id,
                    name = it.name,
                    color = it.color,
                    favorite = it.favorite,
                    archived = it.archived,
                    hideFromAll = it.hideFromAll,
                    trashedAt = null,
                    createdAt = null,
                    updatedAt = null,
                    readable = it.readable,
                    raw = it.raw,
                )
            },
            calendarId,
        )

    internal fun ruleOf(rule: CoreRecurrence): RecurrenceRule = rule.toRule()

    private fun CoreRecurrence.toRule(): RecurrenceRule = RecurrenceRule(
        frequency = when (frequency) {
            CoreRecurrenceFrequency.DAILY -> RecurrenceFrequency.DAILY
            CoreRecurrenceFrequency.WEEKLY -> RecurrenceFrequency.WEEKLY
            CoreRecurrenceFrequency.MONTHLY -> RecurrenceFrequency.MONTHLY
            CoreRecurrenceFrequency.YEARLY -> RecurrenceFrequency.YEARLY
        },
        interval = interval?.toInt(),
        until = until,
        count = count?.toInt(),
        weekdays = weekdays.map { it.toInt() }.ifEmpty { null },
        dayOfMonth = dayOfMonth?.toInt(),
        nthWeekday = nthWeekday?.let { NthWeekday(it.ordinal.toInt(), it.weekday.toInt(), it.extra) },
        extra = extra,
    )

    internal fun coreRule(rule: RecurrenceRule): CoreRecurrence = rule.toCore()

    private fun RecurrenceRule.toCore(): CoreRecurrence = CoreRecurrence(
        frequency = when (frequency) {
            RecurrenceFrequency.DAILY -> CoreRecurrenceFrequency.DAILY
            RecurrenceFrequency.WEEKLY -> CoreRecurrenceFrequency.WEEKLY
            RecurrenceFrequency.MONTHLY -> CoreRecurrenceFrequency.MONTHLY
            RecurrenceFrequency.YEARLY -> CoreRecurrenceFrequency.YEARLY
        },
        interval = interval?.toUInt(),
        until = until,
        count = count?.toUInt(),
        weekdays = weekdays.orEmpty().map { it.toUInt() },
        dayOfMonth = dayOfMonth?.toUInt(),
        nthWeekday = nthWeekday?.let { CoreNthWeekday(it.ordinal.toUInt(), it.weekday.toUInt(), it.extra) },
        extra = extra,
    )
}
