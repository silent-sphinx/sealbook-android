package com.sealbook.app

import com.sealbook.app.ui.notes.editedLabel
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class NoteEditedLabelTest {

    private val london = ZoneId.of("Europe/London")
    private val now = ZonedDateTime.of(2026, 12, 9, 15, 0, 0, 0, london)
    private lateinit var saved: Locale

    @Before
    fun pinLocale() {
        saved = Locale.getDefault()
        Locale.setDefault(Locale.UK)
    }

    @After
    fun restoreLocale() = Locale.setDefault(saved)

    @Test
    fun todayShowsTheTime() {
        assertEquals("Edited 09:30", editedLabel("2026-12-09T09:30:00Z", now))
    }

    @Test
    fun earlierThisYearShowsDayAndMonth() {
        assertEquals("Edited 20 Oct", editedLabel("2026-10-20T12:00:00Z", now))
    }

    @Test
    fun anEarlierYearShowsTheFullDate() {
        assertEquals("Edited 3 Mar 2025", editedLabel("2025-03-03T12:00:00Z", now))
    }

    @Test
    fun neverSavedOrUnreadableIsNull() {
        assertNull(editedLabel(null, now))
        assertNull(editedLabel("yesterday", now))
    }
}
