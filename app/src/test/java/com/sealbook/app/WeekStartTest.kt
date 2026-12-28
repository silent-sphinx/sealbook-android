package com.sealbook.app

import com.sealbook.app.data.storage.WeekStart
import com.sealbook.app.ui.calendar.firstDayOfWeek
import com.sealbook.app.ui.calendar.indexInWeek
import com.sealbook.app.ui.calendar.isFirstDayOfWeek
import com.sealbook.app.ui.calendar.isWeekend
import com.sealbook.app.ui.calendar.monthGridDays
import com.sealbook.app.ui.calendar.weekDays
import com.sealbook.app.ui.calendar.weekdayInitials
import org.junit.Assert.*
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale

/**
 * Which day the week starts on comes from the locale, so every case here pins
 * one rather than inheriting whatever the machine running the tests has.
 */
class WeekStartTest {

    private val uk = Locale.UK
    private val us = Locale.US

    @Test
    fun `the week starts where the locale says it does`() {
        assertEquals(DayOfWeek.MONDAY, firstDayOfWeek(uk))
        assertEquals(DayOfWeek.SUNDAY, firstDayOfWeek(us))
    }

    @Test
    fun `a saved choice names its day and anything else leaves it to the phone`() {
        assertEquals(DayOfWeek.SUNDAY, WeekStart.from("sunday").day)
        assertEquals(DayOfWeek.MONDAY, WeekStart.from("monday").day)
        for (key in listOf(null, "phone", "friday")) assertNull(WeekStart.from(key).day)
    }

    @Test
    fun `column headings run from the week's first day`() {
        assertEquals(listOf("M", "T", "W", "T", "F", "S", "S"), weekdayInitials(DayOfWeek.MONDAY, uk))
        assertEquals(listOf("S", "M", "T", "W", "T", "F", "S"), weekdayInitials(DayOfWeek.SUNDAY, us))
    }

    @Test
    fun `a day's column depends on where the week starts`() {
        val sunday = LocalDate.of(2026, 10, 4)

        assertEquals("last column of a Monday-first week", 6, indexInWeek(sunday, DayOfWeek.MONDAY))
        assertEquals("first column of a Sunday-first week", 0, indexInWeek(sunday, DayOfWeek.SUNDAY))
    }

    @Test
    fun `the first day of the week is the one the locale names`() {
        val monday = LocalDate.of(2026, 10, 5)
        val sunday = LocalDate.of(2026, 10, 4)

        assertTrue(isFirstDayOfWeek(monday, DayOfWeek.MONDAY))
        assertFalse(isFirstDayOfWeek(sunday, DayOfWeek.MONDAY))
        assertTrue(isFirstDayOfWeek(sunday, DayOfWeek.SUNDAY))
        assertFalse(isFirstDayOfWeek(monday, DayOfWeek.SUNDAY))
    }

    @Test
    fun `a week runs seven consecutive days from its first`() {
        val week = weekDays(LocalDate.of(2026, 10, 7), DayOfWeek.MONDAY)

        assertEquals(7, week.size)
        assertEquals(LocalDate.of(2026, 10, 5), week.first())
        assertEquals(LocalDate.of(2026, 10, 11), week.last())
        week.zipWithNext().forEach { (a, b) -> assertEquals(b, a.plusDays(1)) }
    }

    @Test
    fun `the month grid is always whole weeks from the week's first day`() {
        for (month in 1..12) {
            val grid = monthGridDays(LocalDate.of(2026, month, 1), DayOfWeek.MONDAY)

            assertEquals("month $month is whole weeks", 0, grid.size % 7)
            assertTrue("month $month spans 4 to 6 weeks, was ${grid.size / 7}", grid.size / 7 in 4..6)
            assertEquals("month $month starts on the week's first day", DayOfWeek.MONDAY, grid.first().dayOfWeek)
            grid.zipWithNext().forEach { (a, b) -> assertEquals(b, a.plusDays(1)) }
        }
    }

    @Test
    fun `no trailing week is entirely outside the month`() {
        // The spare row this guards against was a seventh of the screen showing
        // nothing but the following month.
        for (year in 2024..2030) {
            for (month in 1..12) {
                for (weekStart in listOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY)) {
                    val subject = LocalDate.of(year, month, 1)
                    val lastWeek = monthGridDays(subject, weekStart).takeLast(7)

                    assertTrue(
                        "$year-$month from $weekStart ends with a week of the next month",
                        lastWeek.any { it.month == subject.month && it.year == subject.year },
                    )
                }
            }
        }
    }

    @Test
    fun `a month needs only the weeks it reaches into`() {
        // October 2026 runs Thursday to Saturday, which is exactly five weeks
        // either way round — a sixth would have been entirely November.
        assertEquals(35, monthGridDays(LocalDate.of(2026, 10, 1), DayOfWeek.SUNDAY).size)
        assertEquals(35, monthGridDays(LocalDate.of(2026, 10, 1), DayOfWeek.MONDAY).size)

        // A 28-day February starting on the week's first day is four weeks flat.
        assertEquals(28, monthGridDays(LocalDate.of(2027, 2, 1), DayOfWeek.MONDAY).size)

        // A 31-day month starting on the week's last day needs all six.
        assertEquals(42, monthGridDays(LocalDate.of(2026, 8, 1), DayOfWeek.MONDAY).size)
    }

    @Test
    fun `the month grid covers every day of its month`() {
        val month = LocalDate.of(2026, 10, 1)
        val grid = monthGridDays(month, DayOfWeek.MONDAY)

        (1..month.lengthOfMonth()).forEach { dayOfMonth ->
            assertTrue("day $dayOfMonth missing", grid.contains(LocalDate.of(2026, 10, dayOfMonth)))
        }
    }

    @Test
    fun `a Monday-first grid leads with the previous month's tail`() {
        // 1 October 2026 is a Thursday, so a Monday-first grid opens on 28 September.
        val grid = monthGridDays(LocalDate.of(2026, 10, 1), DayOfWeek.MONDAY)

        assertEquals(LocalDate.of(2026, 9, 28), grid.first())
    }

    @Test
    fun `a Sunday-first grid opens a day later for the same month`() {
        val grid = monthGridDays(LocalDate.of(2026, 10, 1), DayOfWeek.SUNDAY)

        assertEquals(LocalDate.of(2026, 9, 27), grid.first())
    }

    @Test
    fun `the weekend is Saturday and Sunday wherever the week starts`() {
        assertTrue(isWeekend(LocalDate.of(2026, 10, 3)))
        assertTrue(isWeekend(LocalDate.of(2026, 10, 4)))
        assertFalse(isWeekend(LocalDate.of(2026, 10, 5)))
        assertFalse(isWeekend(LocalDate.of(2026, 10, 2)))
    }
}
