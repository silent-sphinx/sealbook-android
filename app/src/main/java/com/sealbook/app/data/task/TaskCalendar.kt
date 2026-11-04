package com.sealbook.app.data.task

import com.sealbook.app.data.calendar.CalendarTime
import com.sealbook.app.data.model.Task
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import uniffi.sealbook_core.normalizeDueDate

/** An open task drawn on the calendar on the day it is due. */
data class TaskMark(val id: String, val title: String, val timeLabel: String?, val overdue: Boolean)

/** The web's `dueTaskMarks`: open tasks with a due date, keyed by the local day they are due on. */
object TaskCalendar {
    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun marks(tasks: List<Task>, now: Instant, zone: ZoneId): Map<LocalDate, List<TaskMark>> {
        val marks = linkedMapOf<LocalDate, MutableList<TaskMark>>()
        for (task in TaskRules.sort(tasks, zone)) {
            if (task.done || !task.readable) continue
            val due = task.dueDate?.let { normalizeDueDate(it) } ?: continue
            val day = TaskTime.dueDay(task, zone) ?: continue
            val time = if (TaskTime.isAllDay(due)) null else CalendarTime.storedToLocal(due, zone)?.format(TIME)
            marks.getOrPut(day) { mutableListOf() } += TaskMark(task.id, task.title, time, TaskTime.isOverdue(task, now, zone))
        }
        return marks
    }
}
