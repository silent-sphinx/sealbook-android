package com.sealbook.app.ui.calendar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import com.sealbook.app.data.storage.CalendarPrefsStore
import com.sealbook.app.ui.theme.AccentFallback
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.WeekFields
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

/** "December 2026", or "Nov – Dec 2026" for a week that crosses into the next month. */
fun formatMonthSpan(start: LocalDate, end: LocalDate): String {
    val short = DateTimeFormatter.ofPattern("MMM", Locale.getDefault())
    return when {
        start.month == end.month && start.year == end.year -> formatMonthYear(start)
        start.year == end.year -> "${start.format(short)} – ${end.format(short)} ${end.year}"
        else -> "${start.format(short)} ${start.year} – ${end.format(short)} ${end.year}"
    }
}

/** A date label that leaves the year off when it is the current one. */
fun formatSearchDate(date: LocalDate, today: LocalDate): String =
    if (date.year == today.year) {
        "${formatWeekdayShort(date)} ${date.format(DAY_SHORT_MONTH)}"
    } else {
        date.format(DAY_MONTH_YEAR)
    }

/**
 * Which day the week starts on here.
 *
 * Taken from the locale rather than fixed, because there is no answer that is
 * right everywhere: a UK or European calendar starts on Monday and a US one on
 * Sunday, and either looks broken to the other. The parameter exists so tests
 * can pin a locale instead of inheriting whatever the machine running them has.
 */
fun firstDayOfWeek(locale: Locale = Locale.getDefault()): DayOfWeek =
    WeekFields.of(locale).firstDayOfWeek

/** The day weeks start on here: the choice made in Settings, or else the locale's. */
@Composable
fun rememberWeekStart(): DayOfWeek {
    val chosen by CalendarPrefsStore.weekStart.collectAsState()
    return chosen.day ?: firstDayOfWeek()
}

/** How far [day] sits into its week, 0 being the week's first day. */
fun indexInWeek(day: LocalDate, weekStart: DayOfWeek = firstDayOfWeek()): Int =
    Math.floorMod(day.dayOfWeek.value - weekStart.value, 7)

fun isFirstDayOfWeek(day: LocalDate, weekStart: DayOfWeek = firstDayOfWeek()): Boolean =
    indexInWeek(day, weekStart) == 0

/** Single-letter column headings, from the week's first day. */
fun weekdayInitials(
    weekStart: DayOfWeek = firstDayOfWeek(),
    locale: Locale = Locale.getDefault(),
): List<String> = (0 until 7).map { offset ->
    weekStart.plus(offset.toLong()).getDisplayName(TextStyle.NARROW, locale)
}

/** The seven days of [day]'s week, in display order. */
fun weekDays(day: LocalDate, weekStart: DayOfWeek = firstDayOfWeek()): List<LocalDate> {
    val start = day.minusDays(indexInWeek(day, weekStart).toLong())
    return (0 until 7).map { start.plusDays(it.toLong()) }
}

/**
 * The grid containing [month]: whole weeks, starting on the week's first day.
 *
 * As many weeks as the month actually reaches into and no more, which is four,
 * five or six. A fixed six would keep every month the same height, but most
 * months need five and a few need four, so the spare row is a seventh of the
 * screen showing nothing but the next month — and on a phone that row is worth
 * more given back to the weeks that have something in them.
 */
fun monthGridDays(month: LocalDate, weekStart: DayOfWeek = firstDayOfWeek()): List<LocalDate> {
    val first = month.withDayOfMonth(1)
    val offset = indexInWeek(first, weekStart)
    val start = first.minusDays(offset.toLong())
    // Rounded up, so the last week is included however little of it the month uses.
    val weeks = (offset + first.lengthOfMonth() + 6) / 7
    return (0 until weeks * 7).map { start.plusDays(it.toLong()) }
}

/** Saturday and Sunday, wherever the week happens to start. */
fun isWeekend(day: LocalDate): Boolean =
    day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY

/** Minutes past local midnight, for positioning on a timeline. */
fun minutesOf(time: LocalTime): Int = time.hour * 60 + time.minute

fun daysBetween(from: LocalDate, to: LocalDate): Long = ChronoUnit.DAYS.between(from, to)

/**
 * A stored `#rrggbb` as a [Color], falling back to the default accent for
 * anything malformed. Calendar colours are user-chosen and arrive from other
 * clients, so this never assumes the string parses. The fallback is the fixed
 * default rather than the account's accent: the value is persisted per calendar,
 * so it cannot follow the theme once a calendar exists.
 */
fun parseCalendarColor(hex: String?): Color {
    val match = Regex("^#([0-9a-fA-F]{6})$").find((hex ?: "").trim()) ?: return AccentFallback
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
