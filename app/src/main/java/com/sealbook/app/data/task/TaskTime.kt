package com.sealbook.app.data.task

import com.sealbook.app.data.calendar.CalendarTime
import com.sealbook.app.data.model.Task
import com.sealbook.app.data.model.TaskScope
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import java.util.Locale
import uniffi.sealbook_core.CoreTaskAgenda
import uniffi.sealbook_core.CoreTaskAgendaItem
import uniffi.sealbook_core.CoreTaskClock
import uniffi.sealbook_core.normalizeDueDate
import uniffi.sealbook_core.taskAgenda

/**
 * Where a task's due value meets the device's zone.
 *
 * A timed due value is a UTC instant and an all-day one a plain date, as for a
 * calendar event. Core has no zones, so it is handed wall-clock values from
 * here and gives back a wall-clock time this turns into UTC again.
 */
object TaskTime {

    private val LOCAL_MINUTE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /** Whole seconds and a `Z`, the stamp this client writes everywhere. */
    fun stamp(now: Instant = Instant.now()): String = now.truncatedTo(ChronoUnit.SECONDS).toString()

    fun isAllDay(due: String): Boolean = !CalendarTime.isTimed(due)

    /** A stored due value as `zone`'s wall clock: the date itself, or `YYYY-MM-DDTHH:MM`. */
    fun localValue(stored: String?, zone: ZoneId): String? {
        val due = stored?.let { normalizeDueDate(it) } ?: return null
        if (isAllDay(due)) return due
        return CalendarTime.storedToLocal(due, zone)?.format(LOCAL_MINUTE)
    }

    /** A wall-clock time core handed back, as the UTC instant to store. */
    fun storedFromLocal(local: String, zone: ZoneId): String? = try {
        CalendarTime.localToStored(LocalDateTime.parse(local), zone)
    } catch (_: DateTimeParseException) {
        null
    }

    fun clock(task: Task, now: Instant, zone: ZoneId): CoreTaskClock = CoreTaskClock(
        now = stamp(now),
        today = now.atZone(zone).toLocalDate().toString(),
        dueLocal = localValue(task.dueDate, zone),
        anchorLocal = localValue(task.recurrenceAnchor, zone),
    )

    fun dueDay(task: Task, zone: ZoneId): LocalDate? =
        task.dueDate?.let { normalizeDueDate(it) }?.let { CalendarTime.localDateOf(it, zone) }

    /** The due moment in epoch milliseconds, local midnight for an all-day task. */
    fun dueAt(task: Task, zone: ZoneId): Double? {
        val due = task.dueDate?.let { normalizeDueDate(it) } ?: return null
        val instant = if (isAllDay(due)) {
            CalendarTime.parseDate(due)?.atStartOfDay(zone)?.toInstant()
        } else {
            CalendarTime.parseInstant(due)
        }
        return instant?.toEpochMilli()?.toDouble()
    }

    fun isOverdue(task: Task, now: Instant, zone: ZoneId): Boolean {
        if (task.done) return false
        val due = task.dueDate?.let { normalizeDueDate(it) } ?: return false
        if (!isAllDay(due)) return CalendarTime.parseInstant(due)?.isBefore(now) == true
        val day = CalendarTime.parseDate(due) ?: return false
        return day.isBefore(now.atZone(zone).toLocalDate())
    }

    fun inScope(task: Task, scope: TaskScope, now: Instant, zone: ZoneId): Boolean = when (scope) {
        TaskScope.ALL -> true
        TaskScope.COMPLETED -> task.done
        TaskScope.UP_NEXT -> !task.done
    }

    /** Open tasks by due day, and the tasks completed today, in [zone]. */
    fun agenda(tasks: List<Task>, now: Instant, zone: ZoneId): CoreTaskAgenda = taskAgenda(
        tasks.map { task ->
            CoreTaskAgendaItem(
                id = task.id,
                title = task.title,
                done = task.done,
                dueLocal = localValue(task.dueDate, zone),
                completedLocal = task.completedAt
                    ?.let { CalendarTime.storedToLocal(it, zone)?.format(LOCAL_MINUTE) },
                priority = task.priority,
            )
        },
        LocalDateTime.ofInstant(now, zone).format(LOCAL_MINUTE),
    )

    /** "Today", "Tomorrow", "Yesterday" or a short date, with the time for a timed task. */
    fun dueLabel(task: Task, now: Instant, zone: ZoneId): String? {
        val due = task.dueDate?.let { normalizeDueDate(it) } ?: return null
        val day = CalendarTime.localDateOf(due, zone) ?: return null
        val today = now.atZone(zone).toLocalDate()
        val label = when (ChronoUnit.DAYS.between(today, day)) {
            0L -> "Today"
            1L -> "Tomorrow"
            -1L -> "Yesterday"
            in 2L..6L -> day.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault()))
            else -> day.format(
                DateTimeFormatter.ofPattern(if (day.year == today.year) "MMM d" else "MMM d, yyyy", Locale.getDefault()),
            )
        }
        if (isAllDay(due)) return label
        val time = CalendarTime.storedToLocal(due, zone)?.format(TIME) ?: return label
        return "$label $time"
    }
}
