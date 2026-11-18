package com.sealbook.app

import com.sealbook.app.data.model.Calendar
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.viewmodel.CalendarUiState
import org.junit.Assert.*
import org.junit.Test

/**
 * Which calendars the grid draws.
 *
 * A calendar in play is drawn unless its synced hideFromAll flag is set; an
 * archived one is drawn only while it is in the device-local shown set.
 */
class CalendarVisibilityTest {

    private val work = Calendar(id = "work", name = "Work")
    private val hiddenWork = work.copy(hideFromAll = true)
    private val old = Calendar(id = "old", name = "Old Team", archived = true)

    private fun state(
        hidden: Set<String> = emptySet(),
        shownArchived: Set<String> = emptySet(),
    ) = CalendarUiState(
        calendars = listOf(if (hidden.contains("work")) hiddenWork else work, old),
        events = listOf(
            CalendarEvent(id = "e1", title = "Standup", start = "2026-10-01T09:00:00Z", calendarId = "work"),
            CalendarEvent(id = "e2", title = "Retro", start = "2026-10-02T09:00:00Z", calendarId = "old"),
            CalendarEvent(id = "e3", title = "Loose", start = "2026-10-03T09:00:00Z"),
        ),
        shownArchivedCalendarIds = shownArchived,
    )

    @Test
    fun `a calendar in play shows by default and an archived one does not`() {
        val state = state()

        assertTrue(state.isCalendarVisible(work))
        assertFalse(state.isCalendarVisible(old))
        assertEquals(setOf("work"), state.visibleCalendarIds)
    }

    @Test
    fun `an archived calendar switched on is drawn without being restored`() {
        val state = state(shownArchived = setOf("old"))

        assertTrue(state.isCalendarVisible(old))
        assertEquals(listOf("e1", "e2", "e3"), state.visibleEvents.map { it.id })
        // Still archived: out of the list in play and out of the pickers.
        assertEquals(listOf("work"), state.orderedCalendars.map { it.id })
        assertEquals(listOf("old"), state.archivedCalendars.map { it.id })
    }

    @Test
    fun `hiding a calendar in play takes its events off the grid`() {
        val state = state(hidden = setOf("work"))

        assertFalse(state.isCalendarVisible(hiddenWork))
        assertEquals(listOf("e3"), state.visibleEvents.map { it.id })
    }

    @Test
    fun `an event belonging to no calendar is always drawn`() {
        val state = state(hidden = setOf("work"))

        assertTrue(state.visibleEvents.any { it.id == "e3" })
    }

    @Test
    fun `search covers a hidden calendar but not an archived one`() {
        assertEquals(
            listOf("e1", "e3"),
            state(hidden = setOf("work")).searchableEvents.map { it.id },
        )
    }

    @Test
    fun `search covers an archived calendar once it is switched on`() {
        assertEquals(
            listOf("e1", "e2", "e3"),
            state(shownArchived = setOf("old")).searchableEvents.map { it.id },
        )
    }

    @Test
    fun `the last calendar in play cannot be archived`() {
        assertFalse(state().canArchive)
        assertTrue(
            CalendarUiState(calendars = listOf(work, work.copy(id = "second"))).canArchive,
        )
    }
}
