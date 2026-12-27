package com.sealbook.app

import com.sealbook.app.data.calendar.ReminderEntry
import com.sealbook.app.reminders.ReminderScheduler
import org.junit.Assert.assertEquals
import org.junit.Test

class ReminderSwitchTest {
    private val now = 10 * 60 * 60 * 1000L
    private val minute = 60_000L

    private fun entry(key: String, fireAt: Long, contactId: String? = null) = ReminderEntry(
        key = key,
        eventId = key,
        fireAt = fireAt,
        title = key,
        allDay = false,
        startAt = fireAt,
        endAt = null,
        location = null,
        contactId = contactId,
    )

    private val stored = listOf(
        entry("stale", now - 61 * minute),
        entry("event", now - minute),
        entry("birthday", now - minute, contactId = "card"),
        entry("later", now + minute),
    )

    private fun kept(eventsOn: Boolean) =
        ReminderScheduler.undelivered(stored, now, eventsOn).map { it.key }

    @Test
    fun whatIsDueAndNotStaleWaitsForItsAlarm() {
        assertEquals(listOf("event", "birthday"), kept(eventsOn = true))
    }

    @Test
    fun turningEventRemindersOffDropsADueEventButNotABirthday() {
        assertEquals(listOf("birthday"), kept(eventsOn = false))
    }
}
