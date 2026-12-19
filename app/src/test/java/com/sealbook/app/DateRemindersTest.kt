package com.sealbook.app

import com.sealbook.app.data.calendar.DateReminders
import com.sealbook.app.data.storage.DateReminderSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_core.CoreContact
import uniffi.sealbook_core.CoreContactDate
import uniffi.sealbook_core.CoreContactDateKind
import uniffi.sealbook_core.CoreContactDraft
import uniffi.sealbook_core.contactParse
import uniffi.sealbook_core.contactWrite
import java.time.Instant
import java.time.ZoneId

/** When date reminders fire and what they say, with core deciding which dates fall when. */
class DateRemindersTest {

    private val london = ZoneId.of("Europe/London")
    private val on = DateReminderSettings(enabled = true, leadDays = 0, minutes = 9 * 60)

    private fun card(
        id: String,
        name: String,
        vararg dates: Pair<CoreContactDateKind, String>,
        archived: Boolean = false,
    ): CoreContact {
        val draft = CoreContactDraft(
            name = name,
            nickname = null,
            pronouns = null,
            emails = emptyList(),
            phones = emptyList(),
            addresses = emptyList(),
            work = emptyList(),
            dates = dates.map { (kind, date) -> CoreContactDate(kind, null, date, null) },
            socials = emptyList(),
            notes = null,
            avatar = null,
            profile = null,
            attachments = emptyList(),
            addressBookId = "personal",
            archived = archived,
            createdAt = null,
            raw = null,
        )
        return contactParse(id, contactWrite(draft, "2026-01-01T00:00:00Z"))
    }

    private fun birthday(id: String, name: String, date: String, archived: Boolean = false) =
        card(id, name, CoreContactDateKind.BIRTHDAY to date, archived = archived)

    @Test
    fun a_birthday_fires_at_the_chosen_time_on_the_day_in_the_zone_and_says_how_old() {
        val now = Instant.parse("2026-11-05T08:00:00Z")
        val entries = DateReminders.plan(listOf(birthday("a", "Ada Lovelace", "1990-11-07")), on, now, london)
        assertEquals(1, entries.size)
        assertEquals(Instant.parse("2026-11-07T09:00:00Z").toEpochMilli(), entries[0].fireAt)
        assertEquals("Ada Lovelace", entries[0].title)
        assertEquals("Birthday today · turns 36", entries[0].detail)
        assertEquals("a", entries[0].contactId)

        val summer = DateReminders.plan(
            listOf(birthday("a", "Ada", "1990-07-07")),
            on,
            Instant.parse("2026-07-05T00:00:00Z"),
            london,
        )
        assertEquals(Instant.parse("2026-07-07T08:00:00Z").toEpochMilli(), summer[0].fireAt)
    }

    @Test
    fun a_lead_moves_the_reminder_back_and_the_words_with_it() {
        val now = Instant.parse("2026-11-05T08:00:00Z")
        val week = DateReminders.plan(
            listOf(birthday("a", "Ada", "--11-14")),
            on.copy(leadDays = 7, minutes = 8 * 60),
            now,
            ZoneId.of("UTC"),
        )
        assertEquals(Instant.parse("2026-11-07T08:00:00Z").toEpochMilli(), week[0].fireAt)
        assertEquals("Birthday on Sat 14 Nov", week[0].detail)

        val day = DateReminders.plan(
            listOf(birthday("a", "Ada", "1990-11-08")),
            on.copy(leadDays = 1, minutes = 8 * 60),
            now,
            ZoneId.of("UTC"),
        )
        assertEquals(Instant.parse("2026-11-07T08:00:00Z").toEpochMilli(), day[0].fireAt)
        assertEquals("Birthday tomorrow · turns 36", day[0].detail)
    }

    @Test
    fun a_29_february_fires_on_the_28th_and_other_dates_say_how_many_years() {
        val leap = card(
            "a",
            "Leap",
            CoreContactDateKind.BIRTHDAY to "2000-02-29",
            CoreContactDateKind.ANNIVERSARY to "2025-02-28",
        )
        val entries = DateReminders.plan(
            listOf(leap),
            on,
            Instant.parse("2027-02-25T00:00:00Z"),
            ZoneId.of("UTC"),
        )
        assertEquals(listOf("Birthday today · turns 27", "Anniversary today · 2 years"), entries.map { it.detail })
        assertTrue(entries.all { it.fireAt == Instant.parse("2027-02-28T09:00:00Z").toEpochMilli() })
    }

    @Test
    fun nothing_is_planned_when_off_or_for_cards_put_away_or_dates_already_past() {
        val now = Instant.parse("2026-11-05T10:00:00Z")
        val zone = ZoneId.of("UTC")
        assertTrue(DateReminders.plan(listOf(birthday("a", "Ada", "1990-11-07")), on.copy(enabled = false), now, zone).isEmpty())
        assertTrue(DateReminders.plan(listOf(birthday("a", "Ada", "1990-11-07", archived = true)), on, now, zone).isEmpty())
        // Today's reminder time has gone, so it is not planned for today.
        assertTrue(DateReminders.plan(listOf(birthday("a", "Ada", "1990-11-05")), on, now, zone).isEmpty())
        // Beyond the 30 days a schedule reaches.
        assertTrue(DateReminders.plan(listOf(birthday("a", "Ada", "1990-12-20")), on, now, zone).isEmpty())
    }
}
