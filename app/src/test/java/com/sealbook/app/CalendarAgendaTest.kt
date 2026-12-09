package com.sealbook.app

import com.sealbook.app.data.calendar.EventSpans
import com.sealbook.app.data.model.Calendar
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.task.TaskMark
import com.sealbook.app.ui.calendar.AGENDA_SPAN_DAYS
import com.sealbook.app.ui.calendar.agendaDays
import com.sealbook.app.ui.calendar.agendaHeading
import com.sealbook.app.ui.calendar.agendaTime
import com.sealbook.app.ui.calendar.formatDayMonth
import com.sealbook.app.ui.calendar.formatTime
import com.sealbook.app.ui.calendar.formatWeekdayLong
import com.sealbook.app.ui.calendar.formatWeekdayShort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class CalendarAgendaTest {

    private val utc = ZoneId.of("UTC")
    private val today = LocalDate.of(2026, 12, 8)
    private val work = Calendar(id = "work", name = "Work")

    private val standup = CalendarEvent(
        id = "standup", title = "Standup", calendarId = "work",
        start = "2026-12-08T09:30:00Z", end = "2026-12-08T09:45:00Z",
    )
    private val review = CalendarEvent(
        id = "review", title = "Design review", calendarId = "work", location = "Room 2.14",
        start = "2026-12-08T10:00:00Z", end = "2026-12-08T11:00:00Z",
    )
    private val holiday = CalendarEvent(id = "holiday", title = "Holiday", calendarId = "work", start = "2026-12-08")
    private val trip = CalendarEvent(
        id = "trip", title = "Conference trip", calendarId = "work", start = "2026-12-10", end = "2026-12-12",
    )
    private val later = CalendarEvent(
        id = "later", title = "Lunch", start = "2026-12-14T12:30:00Z", end = "2026-12-14T13:30:00Z",
    )

    private fun spansOf(vararg events: CalendarEvent) = events.associate { it.id to EventSpans.of(it, utc)!! }

    private fun days(from: LocalDate, vararg events: CalendarEvent, marks: Map<LocalDate, List<TaskMark>> = emptyMap()) =
        agendaDays(from, today, events.toList(), spansOf(*events), listOf(work), marks)

    @Test
    fun theFirstDayIsAlwaysListedAndLaterOnesOnlyWithSomethingOnThem() {
        val listed = days(today, later)
        assertEquals(listOf(today, LocalDate.of(2026, 12, 14)), listed.map { it.day })
        assertTrue(listed.first().rows.isEmpty())
    }

    @Test
    fun allDayEventsComeFirstThenByStartTime() {
        val first = days(today, review, standup, holiday).first()
        assertEquals(listOf("holiday", "standup", "review"), first.rows.map { it.event.id })
        assertEquals(listOf(true, false, false), first.rows.map { it.allDay })
    }

    @Test
    fun theDetailIsTheLocationOrElseTheCalendar() {
        val rows = days(today, review, standup, later).flatMap { it.rows }.associate { it.event.id to it.detail }
        assertEquals("Room 2.14", rows["review"])
        assertEquals("Work", rows["standup"])
        assertEquals(null, rows["later"])
    }

    @Test
    fun aRunOfDaysIsListedOnceWhereItStarts() {
        val listed = days(today, trip)
        assertEquals(listOf(today, LocalDate.of(2026, 12, 10)), listed.map { it.day })
        assertEquals("All day · until ${formatWeekdayShort(LocalDate.of(2026, 12, 12))}", listed[1].rows.single().time)
    }

    @Test
    fun aRunAlreadyUnderWayIsListedOnTheFirstDay() {
        val from = LocalDate.of(2026, 12, 11)
        val listed = days(from, trip)
        assertEquals(listOf(from), listed.map { it.day })
        assertEquals("trip", listed.single().rows.single().event.id)
    }

    @Test
    fun theListCoversTwoWeeks() {
        val edge = CalendarEvent(id = "edge", title = "Edge", start = today.plusDays(AGENDA_SPAN_DAYS - 1L).toString())
        val past = CalendarEvent(id = "past", title = "Past", start = today.plusDays(AGENDA_SPAN_DAYS.toLong()).toString())
        val listed = days(today, edge, past)
        assertEquals(listOf("edge"), listed.flatMap { it.rows }.map { it.event.id })
    }

    @Test
    fun tasksDueOnADayKeepItInTheList() {
        val due = LocalDate.of(2026, 12, 9)
        val listed = days(today, marks = mapOf(due to listOf(TaskMark("t", "Pay rent", null, overdue = false))))
        assertEquals(listOf(today, due), listed.map { it.day })
        assertEquals("Pay rent", listed[1].tasks.single().title)
    }

    @Test
    fun timesReadStartToEnd() {
        val span = EventSpans.of(standup, utc)!!
        assertEquals("${formatTime(LocalTime.of(9, 30))} to ${formatTime(LocalTime.of(9, 45))}", agendaTime(span, today))
        assertEquals("All day", agendaTime(EventSpans.of(holiday, utc)!!, today))
    }

    @Test
    fun headingsNameTodayAndTomorrow() {
        val tomorrow = today.plusDays(1)
        assertEquals("Today · ${formatWeekdayLong(today)} ${formatDayMonth(today)}", agendaHeading(today, today))
        assertEquals("Tomorrow · ${formatWeekdayLong(tomorrow)} ${formatDayMonth(tomorrow)}", agendaHeading(tomorrow, today))
        val nextYear = LocalDate.of(2027, 1, 4)
        assertEquals("${formatWeekdayLong(nextYear)} ${formatDayMonth(nextYear)} 2027", agendaHeading(nextYear, today))
    }
}
