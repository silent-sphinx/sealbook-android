package com.sealbook.app.data.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * Converting between what the vault stores and what a screen shows.
 *
 * The protocol stores a timed event as a UTC instant and an all-day event as a
 * plain local date, which is what every Sealbook client reads and writes. A
 * phone that moves between zones must not silently reinterpret either, so the
 * zone an event was composed in travels with it and the conversions here are
 * the only place the two representations meet.
 */
object CalendarTime {

    /** `2026-10-01T09:00:00Z`, the form the other clients write. */
    private val INSTANT_SECONDS: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")

    fun deviceZone(): ZoneId = ZoneId.systemDefault()

    /** The zone an event was composed in, falling back to the device's. */
    fun zoneOf(timezone: String?, fallback: ZoneId): ZoneId {
        if (timezone.isNullOrBlank()) return fallback
        return try {
            ZoneId.of(timezone)
        } catch (_: Exception) {
            // A zone this device does not know (an old tzdata, or a stored
            // typo) must not hide the event; its wall-clock time is then read
            // in the device's own zone.
            fallback
        }
    }

    /** True when a stored value is a timed instant rather than an all-day date. */
    fun isTimed(value: String): Boolean = value.contains('T')

    /**
     * A wall-clock time in `zone`, as the UTC instant to store.
     *
     * A time that does not exist because the clocks went forward is moved to
     * the equivalent instant after the gap, and an ambiguous one at a
     * fall-back takes the earlier offset, which is what `java.time` does and
     * what every calendar does in practice.
     */
    fun localToStored(local: LocalDateTime, zone: ZoneId): String =
        local.atZone(zone).toInstant().atOffset(ZoneOffset.UTC).format(INSTANT_SECONDS)

    /** The wall-clock time a stored instant falls at in `zone`. */
    fun storedToLocal(value: String, zone: ZoneId): LocalDateTime? {
        val instant = parseInstant(value)
        if (instant != null) return LocalDateTime.ofInstant(instant, zone)
        // A value with no zone at all is the local wall-clock time already.
        return try {
            LocalDateTime.parse(value.take(19))
        } catch (_: DateTimeParseException) {
            null
        }
    }

    /**
     * A stored instant, whatever offset form it arrived in.
     *
     * The web client writes milliseconds and a `Z`; the CLI and this client
     * write whole seconds. An imported calendar may carry a numeric offset
     * instead. All three have to open.
     */
    fun parseInstant(value: String): Instant? {
        if (!isTimed(value)) return null
        return try {
            OffsetDateTime.parse(value).toInstant()
        } catch (_: DateTimeParseException) {
            try {
                Instant.parse(value)
            } catch (_: DateTimeParseException) {
                null
            }
        }
    }

    /** The local date a stored value falls on, for either shape. */
    fun localDateOf(value: String, zone: ZoneId): LocalDate? {
        if (!isTimed(value)) return parseDate(value)
        return storedToLocal(value, zone)?.toLocalDate()
    }

    fun parseDate(value: String): LocalDate? = try {
        LocalDate.parse(value.take(10))
    } catch (_: DateTimeParseException) {
        null
    }

    /** `YYYY-MM-DD`, the stored form of an all-day date. */
    fun storedDate(date: LocalDate): String = date.toString()

    fun startOfDay(date: LocalDate): LocalDateTime = date.atStartOfDay()

    fun atTime(date: LocalDate, time: LocalTime): LocalDateTime = LocalDateTime.of(date, time)
}
