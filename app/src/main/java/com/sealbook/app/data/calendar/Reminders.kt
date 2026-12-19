package com.sealbook.app.data.calendar

import com.sealbook.app.data.model.Calendar
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.EventAlert
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import uniffi.sealbook_core.alertLabel
import uniffi.sealbook_core.alertPresets
import uniffi.sealbook_core.alertRetimed

/** One reminder to post, with what the notification shows. */
data class ReminderEntry(
    val key: String,
    val eventId: String,
    val fireAt: Long,
    val title: String,
    val allDay: Boolean,
    /** Epoch millis of a timed start, or local midnight of an all-day start. */
    val startAt: Long,
    val endAt: Long?,
    val location: String?,
    /** The card a contact date's reminder is for; `null` for an event's. */
    val contactId: String? = null,
    /** A contact date's second line: what it is, when, and how old they turn. */
    val detail: String? = null,
)

object Reminders {

    const val MAX_EVENT_ALERTS = 10

    /** How far ahead a schedule reaches; the app rebuilds it whenever the vault changes. */
    const val HORIZON_DAYS = 30L

    /** The most entries a schedule keeps, soonest first. */
    const val MAX_ENTRIES = 500

    private const val MAX_MINUTES_BEFORE = 40_320L

    fun presets(allDay: Boolean): List<Int> = alertPresets(allDay)

    fun label(minutesBefore: Int, allDay: Boolean): String = alertLabel(minutesBefore, allDay)

    /** The reminders kept when an event switches to all-day or back. */
    fun retimed(alerts: List<EventAlert>, allDay: Boolean): List<EventAlert> =
        alerts
            .map { it.copy(minutesBefore = alertRetimed(it.minutesBefore, allDay)) }
            .distinctBy { it.minutesBefore }
            .sortedByDescending { it.minutesBefore }

    fun withAdded(alerts: List<EventAlert>, minutesBefore: Int): List<EventAlert> =
        (alerts + EventAlert(minutesBefore))
            .distinctBy { it.minutesBefore }
            .sortedByDescending { it.minutesBefore }

    /**
     * Every reminder firing in `(now, now + HORIZON_DAYS]`, soonest first.
     *
     * Events in an archived calendar are put away and stay quiet. An all-day
     * event's reminders count from local midnight in [deviceZone], since an
     * all-day event has no zone of its own.
     */
    fun plan(
        events: List<CalendarEvent>,
        calendars: List<Calendar>,
        now: Instant,
        deviceZone: ZoneId,
    ): List<ReminderEntry> {
        val archived = calendars.filter { it.archived }.map { it.id }.toSet()
        val withAlerts = events.filter { it.alerts.isNotEmpty() && it.calendarId !in archived }
        if (withAlerts.isEmpty()) return emptyList()

        val horizon = now.plusSeconds(HORIZON_DAYS * 86_400)
        val today = now.atZone(deviceZone).toLocalDate()
        val occurrences = Recurrence.expand(
            withAlerts,
            today.minusDays(2),
            today.plusDays(HORIZON_DAYS + MAX_MINUTES_BEFORE / 1_440 + 2),
            deviceZone,
        )

        val entries = mutableListOf<ReminderEntry>()
        for (occurrence in occurrences) {
            val event = occurrence.event
            val allDay = !CalendarTime.isTimed(event.start)
            val start = startOf(event, allDay, deviceZone) ?: continue
            val end = if (allDay) null else event.end?.let { CalendarTime.parseInstant(it) }
            for (alert in event.alerts) {
                val fireAt = start.minusSeconds(alert.minutesBefore * 60L)
                if (!fireAt.isAfter(now) || fireAt.isAfter(horizon)) continue
                entries.add(
                    ReminderEntry(
                        key = "${occurrence.sourceId}|${occurrence.occurrenceDate}|${alert.minutesBefore}",
                        eventId = occurrence.sourceId,
                        fireAt = fireAt.toEpochMilli(),
                        title = event.title,
                        allDay = allDay,
                        startAt = start.toEpochMilli(),
                        endAt = end?.toEpochMilli(),
                        location = event.location,
                    ),
                )
            }
        }
        return entries.sortedWith(compareBy({ it.fireAt }, { it.key })).take(MAX_ENTRIES)
    }

    private fun startOf(event: CalendarEvent, allDay: Boolean, deviceZone: ZoneId): Instant? =
        if (allDay) {
            CalendarTime.parseDate(event.start)?.atStartOfDay(deviceZone)?.toInstant()
        } else {
            CalendarTime.parseInstant(event.start)
        }
}
