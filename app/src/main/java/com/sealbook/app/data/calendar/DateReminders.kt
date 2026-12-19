package com.sealbook.app.data.calendar

import com.sealbook.app.data.storage.DateReminderSettings
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import uniffi.sealbook_core.CoreContact
import uniffi.sealbook_core.CoreContactDateKind
import uniffi.sealbook_core.CoreContactDateOccurrence
import uniffi.sealbook_core.contactDatesBetween

/**
 * The reminders for birthdays, anniversaries and other dates on contact cards.
 *
 * Core says which dates fall on which days, the same way for every client and
 * for the Overview; this attaches the lead and the time of day in the device's
 * zone and words the notification. Cards that are archived or trashed are left
 * out by core.
 */
object DateReminders {

    private val SHORT_DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)

    /**
     * Every date reminder firing in `(now, now + HORIZON_DAYS]`, soonest first.
     * Each comes [DateReminderSettings.leadDays] before its date, at
     * [DateReminderSettings.minutes] past midnight in [zone].
     */
    fun plan(
        contacts: List<CoreContact>,
        settings: DateReminderSettings,
        now: Instant,
        zone: ZoneId,
    ): List<ReminderEntry> {
        if (!settings.enabled || contacts.isEmpty()) return emptyList()
        val lead = settings.leadDays.toLong()
        val today = now.atZone(zone).toLocalDate()
        val horizon = now.plusSeconds(Reminders.HORIZON_DAYS * 86_400)
        // A reminder in the window is for a date `lead` days after the day it fires on.
        val dates = contactDatesBetween(
            contacts,
            today.plusDays(lead).toString(),
            today.plusDays(Reminders.HORIZON_DAYS + lead).toString(),
        )
        return dates.mapNotNull { date ->
            val day = runCatching { LocalDate.parse(date.day) }.getOrNull() ?: return@mapNotNull null
            val fireAt = day.minusDays(lead)
                .atStartOfDay(zone)
                .plusMinutes(settings.minutes.toLong())
                .toInstant()
            if (!fireAt.isAfter(now) || fireAt.isAfter(horizon)) return@mapNotNull null
            ReminderEntry(
                key = "date|${date.contactId}|${date.stored}|${date.day}|${settings.leadDays}",
                eventId = date.contactId,
                fireAt = fireAt.toEpochMilli(),
                title = date.contactName,
                allDay = true,
                startAt = day.atStartOfDay(zone).toInstant().toEpochMilli(),
                endAt = null,
                location = null,
                contactId = date.contactId,
                detail = detail(date, day, settings.leadDays),
            )
        }.sortedWith(compareBy({ it.fireAt }, { it.key }))
    }

    /** What it is, when, and for a birthday how old they turn: `Birthday tomorrow · turns 36`. */
    internal fun detail(date: CoreContactDateOccurrence, day: LocalDate, leadDays: Int): String {
        val whenText = when (leadDays) {
            0 -> "today"
            1 -> "tomorrow"
            else -> "on ${day.format(SHORT_DAY)}"
        }
        val years = date.years?.let { years ->
            when {
                date.kind == CoreContactDateKind.BIRTHDAY -> " · turns $years"
                years == 1 -> " · 1 year"
                else -> " · $years years"
            }
        }.orEmpty()
        return "${date.label} $whenText$years"
    }
}
