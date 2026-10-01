package com.sealbook.app.ui.calendar

import androidx.compose.ui.graphics.Color
import com.sealbook.app.ui.theme.Accent
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Row height of one hour in the day and week timelines, in dp. */
const val HOUR_HEIGHT_DP = 56
const val DAY_MINUTES = 24 * 60

private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
private val HOUR_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("h a", Locale.getDefault())
private val MONTH_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())
private val MONTH_ONLY: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM", Locale.getDefault())
private val WEEKDAY_LONG: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE", Locale.getDefault())
private val WEEKDAY_SHORT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())
private val DAY_MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM", Locale.getDefault())
private val DAY_MONTH_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault())
private val DAY_SHORT_MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())

fun formatTime(time: LocalTime): String = time.format(TIME_FORMAT)

fun formatHour(hour: Int): String = LocalTime.of(hour, 0).format(HOUR_FORMAT)

fun formatMonthYear(date: LocalDate): String = date.format(MONTH_YEAR)

fun formatMonth(date: LocalDate): String = date.format(MONTH_ONLY)

fun formatWeekdayLong(date: LocalDate): String = date.format(WEEKDAY_LONG)

fun formatWeekdayShort(date: LocalDate): String = date.format(WEEKDAY_SHORT)

fun formatDayMonth(date: LocalDate): String = date.format(DAY_MONTH)

fun formatFullDate(date: LocalDate): String = "${formatWeekdayLong(date)}, ${date.format(DAY_MONTH_YEAR)}"

/** "5 – 11 October 2026", collapsing the parts the two ends share. */
fun formatWeekRange(start: LocalDate, end: LocalDate): String {
    val startLabel = when {
        start.month == end.month && start.year == end.year -> start.dayOfMonth.toString()
        start.year == end.year -> start.format(DAY_SHORT_MONTH)
        else -> "${start.format(DAY_SHORT_MONTH)} ${start.year}"
    }
    return "$startLabel – ${end.format(DAY_MONTH_YEAR)}"
}

/** A date label that leaves the year off when it is the current one. */
fun formatSearchDate(date: LocalDate, today: LocalDate): String =
    if (date.year == today.year) {
        "${formatWeekdayShort(date)} ${date.format(DAY_SHORT_MONTH)}"
    } else {
        date.format(DAY_MONTH_YEAR)
    }

/**
 * The six-week grid containing [month], starting on the Sunday on or before the
 * first of the month. Always 42 days, so the grid does not change height as the
 * months go by.
 */
fun monthGridDays(month: LocalDate): List<LocalDate> {
    val first = month.withDayOfMonth(1)
    val start = first.minusDays(((first.dayOfWeek.value % 7)).toLong())
    return (0 until 42).map { start.plusDays(it.toLong()) }
}

/** The Sunday-to-Saturday week containing [day], matching the month grid's week start. */
fun weekDays(day: LocalDate): List<LocalDate> {
    val start = day.minusDays((day.dayOfWeek.value % 7).toLong())
    return (0 until 7).map { start.plusDays(it.toLong()) }
}

fun isWeekend(day: LocalDate): Boolean = (day.dayOfWeek.value % 7).let { it == 0 || it == 6 }

/** Minutes past local midnight, for positioning on a timeline. */
fun minutesOf(time: LocalTime): Int = time.hour * 60 + time.minute

fun daysBetween(from: LocalDate, to: LocalDate): Long = ChronoUnit.DAYS.between(from, to)

/**
 * A stored `#rrggbb` as a [Color], falling back to the accent for anything
 * malformed. Calendar colours are user-chosen and arrive from other clients, so
 * this never assumes the string parses.
 */
fun parseCalendarColor(hex: String?): Color {
    val match = Regex("^#([0-9a-fA-F]{6})$").find((hex ?: "").trim()) ?: return Accent
    val value = match.groupValues[1].toLong(16)
    return Color(
        red = ((value shr 16) and 0xFF) / 255f,
        green = ((value shr 8) and 0xFF) / 255f,
        blue = (value and 0xFF) / 255f,
        alpha = 1f,
    )
}

/**
 * Whether a calendar colour can carry text against the dark surface.
 *
 * Calendar colours are user-chosen, so a dark one would otherwise render an
 * event title that is effectively invisible; those fall back to the primary
 * text colour instead.
 */
fun isLegibleOnDark(color: Color): Boolean {
    fun channel(raw: Float): Float =
        if (raw <= 0.03928f) raw / 12.92f else Math.pow(((raw + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
    val luminance = 0.2126f * channel(color.red) + 0.7152f * channel(color.green) + 0.0722f * channel(color.blue)
    return luminance > 0.18f
}

/** The colour swatches offered when creating a calendar. */
val CALENDAR_PALETTE = listOf(
    "#7aa2f7",
    "#73daca",
    "#9ece6a",
    "#e0af68",
    "#f7768e",
    "#bb9af7",
    "#2ac3de",
    "#ff9e64",
)
