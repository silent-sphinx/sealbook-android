package com.sealbook.app

import com.sealbook.app.data.calendar.ParticipantContact
import com.sealbook.app.data.calendar.Participants
import com.sealbook.app.data.task.TaskCalendar
import com.sealbook.app.data.task.TaskRules
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarOverlayTest {

    private val zone = ZoneId.of("Europe/London")
    private val now = Instant.parse("2026-11-04T12:00:00Z")

    @Test
    fun openTasksWithADueDateAreMarkedOnTheirLocalDay() {
        val tasks = listOf(
            TaskRules.parseTask("a", """{"title":"Post letter","dueDate":"2026-11-02"}"""),
            TaskRules.parseTask("b", """{"title":"Call","dueDate":"2026-11-05T23:30:00Z"}"""),
            TaskRules.parseTask("c", """{"title":"Done","dueDate":"2026-11-05","done":true}"""),
            TaskRules.parseTask("d", """{"title":"Someday"}"""),
        )
        val marks = TaskCalendar.marks(tasks, now, zone)

        assertEquals(setOf(LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 5)), marks.keys)
        val overdue = marks.getValue(LocalDate.of(2026, 11, 2)).single()
        assertTrue(overdue.overdue)
        assertNull(overdue.timeLabel)
        val timed = marks.getValue(LocalDate.of(2026, 11, 5)).single()
        assertEquals("b", timed.id)
        assertEquals("23:30", timed.timeLabel)
        assertFalse(timed.overdue)
    }

    @Test
    fun participantSuggestionsMatchNameOrEmailAndSkipThoseAdded() {
        val contacts = listOf(
            ParticipantContact("1", "Ada Lovelace", "ada@example.com"),
            ParticipantContact("2", "Alan Turing", null),
            ParticipantContact("3", "Grace Hopper", "grace@navy.example"),
        )
        assertEquals(listOf("Ada Lovelace", "Alan Turing"), Participants.suggestions("a", contacts, emptyList()).map { it.name }.take(2))
        assertEquals(listOf("Grace Hopper"), Participants.suggestions("NAVY", contacts, emptyList()).map { it.name })
        assertEquals(emptyList<String>(), Participants.suggestions("ada", contacts, listOf("Ada Lovelace")).map { it.name })
        assertEquals(emptyList<String>(), Participants.suggestions("  ", contacts, emptyList()).map { it.name })
    }

    @Test
    fun aTypedParticipantIsTrimmedAndNotAddedTwice() {
        assertEquals(listOf("Bob"), Participants.add(emptyList(), "  Bob "))
        assertEquals(listOf("Bob"), Participants.add(listOf("Bob"), "Bob"))
        assertEquals(listOf("Bob"), Participants.add(listOf("Bob"), "   "))
    }
}
