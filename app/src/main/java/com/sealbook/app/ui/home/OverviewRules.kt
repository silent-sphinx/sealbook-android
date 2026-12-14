package com.sealbook.app.ui.home

import com.sealbook.app.data.ArchiveRules
import com.sealbook.app.data.bookmark.BookmarkSerialization
import com.sealbook.app.data.calendar.CalendarTime
import com.sealbook.app.data.calendar.EventSpans
import com.sealbook.app.data.calendar.Recurrence
import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.Bookmark
import com.sealbook.app.data.model.BookmarkCollection
import com.sealbook.app.data.model.Calendar
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.ContactDateKind
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.FeatureKey
import com.sealbook.app.data.model.Note
import com.sealbook.app.data.model.Notebook
import com.sealbook.app.data.model.Task
import com.sealbook.app.data.model.TaskList
import com.sealbook.app.data.note.NoteSerialization
import com.sealbook.app.data.task.TaskRules
import com.sealbook.app.data.task.TaskTime
import com.sealbook.app.ui.drive.formatSize
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** The records to summarise, with the trash already left out. */
data class OverviewInput(
    val contacts: List<Contact> = emptyList(),
    val books: List<AddressBook> = emptyList(),
    val calendars: List<Calendar> = emptyList(),
    val events: List<CalendarEvent> = emptyList(),
    val tasks: List<Task> = emptyList(),
    val taskLists: List<TaskList> = emptyList(),
    val notes: List<Note> = emptyList(),
    val notebooks: List<Notebook> = emptyList(),
    val bookmarks: List<Bookmark> = emptyList(),
    val collections: List<BookmarkCollection> = emptyList(),
    val files: List<DriveFile> = emptyList(),
)

data class OverviewStat(
    val feature: FeatureKey,
    val label: String,
    val value: Int,
    val detail: String,
    val warn: Boolean = false,
)

data class OverviewEvent(
    /** The stored event, which every occurrence of a series shares. */
    val eventId: String,
    val day: LocalDate,
    val title: String,
    val time: String,
    val color: String?,
)

data class OverviewDay(val heading: String, val rows: List<OverviewEvent>)

data class OverviewTask(val id: String, val title: String, val due: String)

data class OverviewTaskGroup(val label: String, val overdue: Boolean, val rows: List<OverviewTask>)

data class OverviewDate(
    val contactId: String,
    val name: String,
    val avatar: String?,
    val detail: String,
    val whenLabel: String,
    val today: Boolean,
)

/** A recent note, bookmark or file. */
data class OverviewRecent(val id: String, val title: String, val detail: String, val date: String)

data class Overview(
    val greeting: String = "",
    val dateLine: String = "",
    val stats: List<OverviewStat> = emptyList(),
    val days: List<OverviewDay> = emptyList(),
    val moreEvents: Int = 0,
    val taskGroups: List<OverviewTaskGroup> = emptyList(),
    val moreTasks: Int = 0,
    val dates: List<OverviewDate> = emptyList(),
    val moreDates: Int = 0,
    val notes: List<OverviewRecent> = emptyList(),
    val bookmarks: List<OverviewRecent> = emptyList(),
    val files: List<OverviewRecent> = emptyList(),
)

/** A date on a contact that comes round soon. */
data class UpcomingDate(
    val contact: Contact,
    val kind: ContactDateKind,
    val label: String,
    /** The day it next falls on. */
    val day: LocalDate,
    val daysAway: Long,
    /** Years since the stored year, when one is stored and it is in the past. */
    val years: Int?,
)

fun greeting(hour: Int): String = when (hour) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}

/**
 * What Home shows: what is coming up and what changed lately, across every
 * feature that is switched on. A port of desktop's `overview::model`, with the
 * same windows, limits and wording, so the two clients agree.
 */
object OverviewRules {
    const val AGENDA_DAYS = 7
    private const val DATES_WINDOW = 30L
    private const val AGENDA_LIMIT = 10
    private const val TASK_LIMIT = 8
    private const val DATES_LIMIT = 6
    private const val RECENT_LIMIT = 5
    private const val UNTITLED_EVENT = "Untitled event"

    private val ENGLISH = Locale.UK
    private val DATE_LINE = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", ENGLISH)
    private val DAY_HEADING = DateTimeFormatter.ofPattern("EEEE d MMM", ENGLISH)
    private val SHORT_DATE = DateTimeFormatter.ofPattern("d MMM", ENGLISH)
    private val LONG_DATE = DateTimeFormatter.ofPattern("d MMM yyyy", ENGLISH)
    private val WEEKDAY = DateTimeFormatter.ofPattern("EEE", ENGLISH)
    private val TIME = DateTimeFormatter.ofPattern("HH:mm")

    /** `[year, month, day]` from `YYYY-MM-DD`, or the `--MM-DD` and `--MMDD` a vCard import leaves for a date without its year. */
    internal fun storedDate(text: String): Triple<Int?, Int, Int>? {
        val value = text.trim()
        if (value.any { it.code > 127 }) return null
        fun digits(part: String): Int? = part.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }?.toIntOrNull()
        val year: Int?
        val rest: String
        if (value.startsWith("--")) {
            year = null
            rest = value.drop(2)
        } else {
            if (value.length < 4) return null
            year = digits(value.take(4)) ?: return null
            rest = value.drop(4).removePrefix("-")
        }
        val (month, day) = when {
            rest.length == 4 -> rest.take(2) to rest.drop(2)
            rest.length == 5 && rest[2] == '-' -> rest.take(2) to rest.drop(3)
            else -> return null
        }
        val m = digits(month) ?: return null
        val d = digits(day) ?: return null
        // A leap year, so that 29 February counts as a real day.
        runCatching { LocalDate.of(2000, m, d) }.getOrNull() ?: return null
        return Triple(year, m, d)
    }

    private fun nextOn(month: Int, day: Int, today: LocalDate): LocalDate? {
        // A 29 February outside a leap year is marked on the 28th.
        fun on(year: Int): LocalDate? =
            runCatching { LocalDate.of(year, month, day) }.getOrNull()
                ?: runCatching { LocalDate.of(year, month, day - 1) }.getOrNull()
        val thisYear = on(today.year) ?: return null
        return if (thisYear.isBefore(today)) on(today.year + 1) else thisYear
    }

    private fun kindLabel(kind: ContactDateKind, label: String?): String = when (kind) {
        ContactDateKind.BIRTHDAY -> "Birthday"
        ContactDateKind.ANNIVERSARY -> "Anniversary"
        ContactDateKind.CUSTOM -> label?.trim()?.ifEmpty { null } ?: "Event"
    }

    /** Birthdays, anniversaries and other dates on contacts within the window, soonest first. */
    fun upcomingDates(contacts: List<Contact>, today: LocalDate): List<UpcomingDate> {
        val found = mutableListOf<UpcomingDate>()
        for (contact in contacts.filter { !it.archived }) {
            for (date in contact.dates) {
                val (year, month, day) = storedDate(date.date) ?: continue
                val next = nextOn(month, day, today) ?: continue
                val away = ChronoUnit.DAYS.between(today, next)
                if (away > DATES_WINDOW) continue
                found += UpcomingDate(
                    contact = contact,
                    kind = date.kind,
                    label = kindLabel(date.kind, date.label),
                    day = next,
                    daysAway = away,
                    years = year?.let { next.year - it }?.takeIf { it > 0 },
                )
            }
        }
        return found.sortedWith(compareBy({ it.daysAway }, { it.contact.name.lowercase() }))
    }

    private fun instant(value: String?): Instant? = value?.let { CalendarTime.parseInstant(it) }

    private fun <T> newestFirst(items: List<T>, stamp: (T) -> String?): List<T> =
        items.sortedWith(compareByDescending(nullsFirst()) { item: T -> instant(stamp(item)) }).take(RECENT_LIMIT)

    fun recentNotes(notes: List<Note>): List<Note> = newestFirst(notes) { it.updatedAt ?: it.createdAt }

    fun recentBookmarks(bookmarks: List<Bookmark>): List<Bookmark> = newestFirst(bookmarks) { it.createdAt ?: it.updatedAt }

    fun recentFiles(files: List<DriveFile>): List<DriveFile> = newestFirst(files) { it.updatedAt ?: it.createdAt }

    private fun plural(count: Int, one: String) = "$count $one${if (count == 1) "" else "s"}"

    private fun dayHeading(day: LocalDate, today: LocalDate): String = when (ChronoUnit.DAYS.between(today, day)) {
        0L -> "Today"
        1L -> "Tomorrow"
        else -> day.format(DAY_HEADING)
    }

    /** Desktop's task due wording: `Today`, `Mon`, `21 Nov`, `3 Jan 2027`, with the time for a timed task. */
    internal fun dueLabel(task: Task, now: ZonedDateTime): String {
        val local = TaskTime.localValue(task.dueDate, now.zone) ?: return ""
        val date = runCatching { LocalDate.parse(local.take(10)) }.getOrNull() ?: return local.take(10)
        val today = now.toLocalDate()
        val label = when (ChronoUnit.DAYS.between(today, date)) {
            0L -> "Today"
            1L -> "Tomorrow"
            -1L -> "Yesterday"
            in 2L..6L -> date.format(WEEKDAY)
            else -> date.format(if (date.year == today.year) SHORT_DATE else LONG_DATE)
        }
        return if (local.length >= 16) "$label ${local.substring(11, 16)}" else label
    }

    private fun whenAway(date: UpcomingDate): String = when (date.daysAway) {
        0L -> "Today"
        1L -> "Tomorrow"
        in 2L..6L -> date.day.format(WEEKDAY)
        else -> date.day.format(SHORT_DATE)
    }

    private fun dateDetail(date: UpcomingDate): String {
        val years = date.years ?: return date.label
        return if (date.kind == ContactDateKind.BIRTHDAY) {
            "${date.label} · turns $years"
        } else {
            "${date.label} · ${plural(years, "year")}"
        }
    }

    private fun shortDate(value: String?, now: ZonedDateTime): String =
        instant(value)?.atZone(now.zone)?.toLocalDate()?.format(SHORT_DATE) ?: ""

    private class AgendaEntry(val key: String, val start: String, val row: OverviewEvent)

    /**
     * The next [AGENDA_DAYS] days from today, each with the events on it, all-day first.
     * Events of a calendar the grid hides are left out, so Home never shows what the
     * calendar does not. As sealbook-vault's `agenda_days`.
     */
    private fun agenda(input: OverviewInput, today: LocalDate, now: ZonedDateTime): List<Pair<LocalDate, List<AgendaEntry>>> {
        val hidden = input.calendars.filter { it.archived || it.hideFromAll }.map { it.id }.toSet()
        val colors = input.calendars.associate { it.id to it.color }
        val shown = input.events.filter { it.calendarId == null || it.calendarId !in hidden }
        val longest = shown.maxOfOrNull { event ->
            val from = CalendarTime.localDateOf(event.start, now.zone) ?: return@maxOfOrNull 0L
            val to = event.end?.let { CalendarTime.localDateOf(it, now.zone) } ?: from
            ChronoUnit.DAYS.between(from, to).coerceAtLeast(0L)
        } ?: 0L
        val last = today.plusDays(AGENDA_DAYS - 1L)
        val spans = Recurrence.expand(shown, today.minusDays(longest), last, now.zone).mapNotNull { occurrence ->
            EventSpans.of(occurrence.event, now.zone)?.let { it to occurrence }
        }
        return (0 until AGENDA_DAYS).map { offset ->
            val day = today.plusDays(offset.toLong())
            val entries = spans
                .filter { (span, _) -> span.covers(day) }
                .map { (span, occurrence) ->
                    val event = occurrence.event
                    val time = span.startTime?.takeIf { span.startDate == day }?.format(TIME)
                    AgendaEntry(
                        key = "${occurrence.sourceId}@${occurrence.occurrenceDate}",
                        start = event.start,
                        row = OverviewEvent(
                            eventId = occurrence.sourceId,
                            day = day,
                            title = event.title.trim().ifEmpty { UNTITLED_EVENT },
                            time = time ?: "All day",
                            color = event.calendarId?.let(colors::get),
                        ),
                    )
                }
                .sortedWith(compareBy({ it.row.time != "All day" }, { it.start }, { it.row.title }))
            day to entries
        }
    }

    /** Today is kept even when empty, so the card can say so; later days only with something on them. */
    private fun agendaCard(agenda: List<Pair<LocalDate, List<AgendaEntry>>>, today: LocalDate): Pair<List<OverviewDay>, Int> {
        var room = AGENDA_LIMIT
        val days = mutableListOf<OverviewDay>()
        agenda.forEachIndexed { index, (day, entries) ->
            val shown = entries.take(room)
            room -= shown.size
            if (index > 0 && shown.isEmpty()) return@forEachIndexed
            days += OverviewDay(dayHeading(day, today), shown.map { it.row })
        }
        val total = agenda.sumOf { it.second.size }
        return days to total - (AGENDA_LIMIT - room)
    }

    /** The containers' archived and hidden ids, nested ones included, as each section's own overview leaves out. */
    private fun <T> away(items: List<T>, id: (T) -> String, parentId: (T) -> String?, archived: (T) -> Boolean, hidden: (T) -> Boolean) =
        ArchiveRules.away(items, id, parentId, archived) + ArchiveRules.away(items, id, parentId, hidden)

    /** `now` is in the device's zone, which says what day it is and places the events. */
    fun build(input: OverviewInput, enabled: Set<FeatureKey>, now: ZonedDateTime): Overview {
        val today = now.toLocalDate()
        val weekAgo = now.toInstant().minus(7, ChronoUnit.DAYS)
        val stats = mutableListOf<OverviewStat>()
        var overview = Overview(greeting = greeting(now.hour), dateLine = now.format(DATE_LINE))

        if (FeatureKey.CALENDAR in enabled) {
            val agenda = agenda(input, today, now)
            val inWeek = agenda.flatMap { (_, entries) -> entries.map { it.key } }.toSet().size
            stats += OverviewStat(
                FeatureKey.CALENDAR, "Today", agenda.firstOrNull()?.second?.size ?: 0,
                "${plural(inWeek, "event")} in $AGENDA_DAYS days",
            )
            val (days, more) = agendaCard(agenda, today)
            overview = overview.copy(days = days, moreEvents = more)
        }

        if (FeatureKey.TASKS in enabled) {
            val awayLists = away(input.taskLists, { it.id }, { it.parentId }, { it.archived }, { it.hideFromAll })
            val tasks = input.tasks.filter { TaskRules.resolveListId(it.taskListId) !in awayLists }
            val instant = now.toInstant()
            val due = TaskTime.agenda(tasks, instant, now.zone)
            val byId = tasks.associateBy { it.id }
            var room = TASK_LIMIT
            var total = 0
            val groups = mutableListOf<OverviewTaskGroup>()
            for ((label, ids) in listOf("Overdue" to due.overdue, "Today" to due.today, "Next 7 days" to due.tomorrow + due.week)) {
                total += ids.size
                val rows = ids.mapNotNull(byId::get).take(room).map { task ->
                    OverviewTask(task.id, task.title, dueLabel(task, now))
                }
                room -= rows.size
                if (rows.isNotEmpty()) groups += OverviewTaskGroup(label, label == "Overdue", rows)
            }
            stats += OverviewStat(
                FeatureKey.TASKS, "Open tasks", tasks.count { !it.done },
                if (due.overdue.isNotEmpty()) "${due.overdue.size} overdue" else "${due.today.size} due today",
                warn = due.overdue.isNotEmpty(),
            )
            overview = overview.copy(taskGroups = groups, moreTasks = total - (TASK_LIMIT - room))
        }

        if (FeatureKey.CONTACTS in enabled) {
            val awayBooks = input.books.filter { it.archived || it.hideFromAll }.map { it.id }.toSet()
            val contacts = input.contacts.filter { it.addressBookId !in awayBooks }
            val dates = upcomingDates(contacts, today)
            val thisWeek = dates.count { it.daysAway < 7 }
            stats += OverviewStat(
                FeatureKey.CONTACTS, "Contacts", contacts.count { !it.archived },
                if (thisWeek > 0) "${plural(thisWeek, "date")} this week" else "No dates this week",
            )
            overview = overview.copy(
                moreDates = (dates.size - DATES_LIMIT).coerceAtLeast(0),
                dates = dates.take(DATES_LIMIT).map { date ->
                    OverviewDate(
                        contactId = date.contact.id,
                        name = date.contact.name,
                        avatar = date.contact.avatar,
                        detail = dateDetail(date),
                        whenLabel = whenAway(date),
                        today = date.daysAway == 0L,
                    )
                },
            )
        }

        if (FeatureKey.NOTES in enabled) {
            val awayBooks = away(input.notebooks, { it.id }, { it.parentId }, { it.archived }, { it.hideFromAll })
            val notes = input.notes.filter { NoteSerialization.resolveNotebookId(it.notebookId) !in awayBooks }
            val editedToday = notes.count { instant(it.updatedAt)?.atZone(now.zone)?.toLocalDate() == today }
            stats += OverviewStat(FeatureKey.NOTES, "Notes", notes.size, "$editedToday edited today")
            overview = overview.copy(
                notes = recentNotes(notes).map { note ->
                    OverviewRecent(
                        id = note.id,
                        title = note.title.ifEmpty { "Untitled note" },
                        detail = NoteSerialization.notePreview(note.body).ifEmpty { "Empty note" },
                        date = shortDate(note.updatedAt ?: note.createdAt, now),
                    )
                },
            )
        }

        if (FeatureKey.BOOKMARKS in enabled) {
            val awayCollections = away(input.collections, { it.id }, { it.parentId }, { it.archived }, { it.hideFromAll })
            val bookmarks = input.bookmarks.filter { BookmarkSerialization.resolveCollectionId(it.collectionId) !in awayCollections }
            val thisWeek = bookmarks.count { bookmark -> instant(bookmark.createdAt)?.let { !it.isBefore(weekAgo) } == true }
            stats += OverviewStat(FeatureKey.BOOKMARKS, "Bookmarks", bookmarks.size, "$thisWeek saved this week")
            overview = overview.copy(
                bookmarks = recentBookmarks(bookmarks).map { bookmark ->
                    OverviewRecent(
                        id = bookmark.id,
                        title = bookmark.title,
                        detail = BookmarkSerialization.bookmarkHost(bookmark.url),
                        date = shortDate(bookmark.createdAt ?: bookmark.updatedAt, now),
                    )
                },
            )
        }

        if (FeatureKey.DRIVE in enabled) {
            val thisWeek = input.files.count { file -> instant(file.createdAt)?.let { !it.isBefore(weekAgo) } == true }
            stats += OverviewStat(FeatureKey.DRIVE, "Files", input.files.size, "$thisWeek added this week")
            overview = overview.copy(
                files = recentFiles(input.files).map { file ->
                    OverviewRecent(
                        id = file.id,
                        title = file.name,
                        detail = formatSize(file.size),
                        date = shortDate(file.updatedAt ?: file.createdAt, now),
                    )
                },
            )
        }

        return overview.copy(stats = stats)
    }
}
