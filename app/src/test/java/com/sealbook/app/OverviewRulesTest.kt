package com.sealbook.app

import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.Bookmark
import com.sealbook.app.data.model.BookmarkCollection
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.ContactDate
import com.sealbook.app.data.model.ContactDateKind
import com.sealbook.app.data.model.FeatureKey
import com.sealbook.app.data.model.Note
import com.sealbook.app.data.model.Notebook
import com.sealbook.app.data.task.TaskRules
import com.sealbook.app.ui.home.OverviewInput
import com.sealbook.app.ui.home.OverviewRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** The cases of desktop's `overview/model_tests.rs`. */
class OverviewRulesTest {
    private val today = LocalDate.of(2026, 11, 21)
    private val now = ZonedDateTime.of(2026, 11, 21, 9, 30, 0, 0, ZoneId.of("Europe/London"))
    private val everything = FeatureKey.entries.toSet()

    private fun contact(name: String, vararg dates: Pair<ContactDateKind, String>, archived: Boolean = false) =
        Contact(id = name, name = name, dates = dates.map { ContactDate(kind = it.first, date = it.second) }, archived = archived)

    private fun birthday(name: String, value: String) = contact(name, ContactDateKind.BIRTHDAY to value)

    private fun found(contacts: List<Contact>, on: LocalDate = today) =
        OverviewRules.upcomingDates(contacts, on).map { listOf(it.contact.name, it.label, it.daysAway, it.years) }

    private fun row(name: String, label: String, days: Long, years: Int?) = listOf(name, label, days, years)

    private fun event(id: String, start: String) = CalendarEvent(id = id, title = id, start = start)

    private fun task(id: String, due: String?, done: Boolean = false) = TaskRules.parseTask(
        id,
        """{"title":"$id"${due?.let { ""","dueDate":"$it"""" } ?: ""},"done":$done}""",
    )

    private fun bookmark(id: String, created: String, collectionId: String = "00000000-0000-0000-0000-000000000003") =
        Bookmark(id = id, url = "https://$id.example", title = id, collectionId = collectionId, createdAt = created)

    @Test
    fun findsDatesInTheWindowSoonestFirstWithTheYearsTheyMark() {
        val contacts = listOf(
            birthday("Ada", "1990-12-01"),
            contact("Bo", ContactDateKind.ANNIVERSARY to "2016-11-21"),
            birthday("Cy", "1985-03-01"),
        )
        assertEquals(listOf(row("Bo", "Anniversary", 0, 10), row("Ada", "Birthday", 10, 36)), found(contacts))
    }

    @Test
    fun wrapsPastThisYearsDateToNextYears() {
        assertEquals(listOf(row("Di", "Birthday", 16, 27)), found(listOf(birthday("Di", "2000-01-05")), LocalDate.of(2026, 12, 20)))
    }

    @Test
    fun readsADateStoredWithoutItsYearAndGivesNoAge() {
        val named = Contact(id = "Fi", name = "Fi", dates = listOf(ContactDate(kind = ContactDateKind.CUSTOM, label = "Name day", date = "--1126")))
        assertEquals(
            listOf(row("Ed", "Birthday", 4, null), row("Fi", "Name day", 5, null)),
            found(listOf(birthday("Ed", "--11-25"), named)),
        )
    }

    @Test
    fun marks29FebruaryOnThe28thOutsideALeapYear() {
        assertEquals(
            LocalDate.of(2027, 2, 28),
            OverviewRules.upcomingDates(listOf(birthday("Gu", "2000-02-29")), LocalDate.of(2027, 2, 1))[0].day,
        )
    }

    @Test
    fun skipsArchivedContactsUnreadableDatesAndGivesNoAgeForAFutureYear() {
        val archived = contact("Hal", ContactDateKind.BIRTHDAY to "1990-11-22", archived = true)
        val unreadable = contact(
            "Ivy",
            ContactDateKind.BIRTHDAY to "sometime in November",
            ContactDateKind.BIRTHDAY to "1990-02-30",
            ContactDateKind.BIRTHDAY to "199é-11-22",
            ContactDateKind.BIRTHDAY to "+990-11-22",
        )
        val future = contact("Jo", ContactDateKind.ANNIVERSARY to "2027-11-22")
        assertEquals(listOf(row("Jo", "Anniversary", 1, null)), found(listOf(archived, unreadable, future)))
    }

    @Test
    fun ordersNotesByTheirLastEditFallingBackToWhenTheyWereMade() {
        val notes = listOf(
            Note(id = "old", title = "", updatedAt = "2026-01-01T00:00:00Z"),
            Note(id = "undated", title = ""),
            Note(id = "new", title = "", updatedAt = "2026-11-20T00:00:00Z"),
            Note(id = "made", title = "", createdAt = "2026-06-01T00:00:00Z"),
        )
        assertEquals(listOf("new", "made", "old"), OverviewRules.recentNotes(notes).take(3).map { it.id })
    }

    @Test
    fun ordersBookmarksByWhenTheyWereSaved() {
        val bookmarks = listOf(bookmark("a", "2026-01-01T00:00:00Z"), bookmark("b", "2026-11-01T00:00:00Z"))
        assertEquals(listOf("b", "a"), OverviewRules.recentBookmarks(bookmarks).map { it.id })
    }

    @Test
    fun todayIsListedEvenWhenEmptyAndLaterDaysOnlyWhenBusy() {
        val overview = OverviewRules.build(OverviewInput(events = listOf(event("Away", "2026-11-23"))), everything, now)
        assertEquals(listOf("Today" to 0, "Monday 23 Nov" to 1), overview.days.map { it.heading to it.rows.size })
        assertEquals("All day", overview.days[1].rows[0].time)
        assertEquals(LocalDate.of(2026, 11, 23), overview.days[1].rows[0].day)
        assertEquals("Saturday 21 November 2026", overview.dateLine)
    }

    @Test
    fun theAgendaStopsAtItsLimitAndCountsTheRest() {
        val events = (0 until 14).map { index -> event("e$index", if (index < 8) "2026-11-21" else "2026-11-22") } +
            event("later", "2026-11-24")
        val overview = OverviewRules.build(OverviewInput(events = events), everything, now)
        assertEquals(listOf(8, 2), overview.days.map { it.rows.size })
        assertEquals(5, overview.moreEvents)
        assertEquals(8, overview.stats[0].value)
        assertEquals("15 events in 7 days", overview.stats[0].detail)
    }

    @Test
    fun dueTasksAreGroupedLimitedAndCounted() {
        val tasks = listOf(
            task("late", "2026-11-19"),
            task("now", "2026-11-21"),
            task("finished", "2026-11-21", done = true),
            task("far", "2027-03-01"),
            task("someday", null),
        ) + (0 until 9).map { task("soon$it", "2026-11-23") }
        val overview = OverviewRules.build(OverviewInput(tasks = tasks), everything, now)
        assertEquals(
            listOf(Triple("Overdue", true, 1), Triple("Today", false, 1), Triple("Next 7 days", false, 6)),
            overview.taskGroups.map { Triple(it.label, it.overdue, it.rows.size) },
        )
        assertEquals(3, overview.moreTasks)
        assertEquals(listOf("19 Nov", "Today", "Mon"), overview.taskGroups.map { it.rows[0].due })
        val stat = overview.stats[1]
        assertEquals(Triple(13, "1 overdue", true), Triple(stat.value, stat.detail, stat.warn))
    }

    @Test
    fun theStatsCountWhatChangedLatelyAndDatesAreWorded() {
        val input = OverviewInput(
            contacts = listOf(birthday("Ada", "1990-11-21"), birthday("Bo", "--12-15")),
            notes = listOf(Note(id = "n", title = "", updatedAt = "2026-11-21T08:00:00Z")),
            bookmarks = listOf(bookmark("new", "2026-11-18T00:00:00Z"), bookmark("old", "2026-10-01T00:00:00Z")),
        )
        val overview = OverviewRules.build(input, everything, now)
        assertEquals(
            listOf(
                "0 events in 7 days",
                "0 due today",
                "1 date this week",
                "1 edited today",
                "1 saved this week",
                "0 added this week",
            ),
            overview.stats.map { it.detail },
        )
        assertEquals(
            listOf(Triple("Birthday · turns 36", "Today", true), Triple("Birthday", "15 Dec", false)),
            overview.dates.map { Triple(it.detail, it.whenLabel, it.today) },
        )
        assertEquals("Untitled note", overview.notes[0].title)
        assertEquals("Empty note", overview.notes[0].detail)
        assertEquals("21 Nov", overview.notes[0].date)
    }

    @Test
    fun aFeatureThatIsOffHasNoTileAndAnEmptyCard() {
        val overview = OverviewRules.build(OverviewInput(tasks = listOf(task("now", "2026-11-21"))), everything - FeatureKey.TASKS, now)
        assertEquals(
            listOf(FeatureKey.CALENDAR, FeatureKey.CONTACTS, FeatureKey.NOTES, FeatureKey.BOOKMARKS, FeatureKey.DRIVE),
            overview.stats.map { it.feature },
        )
        assertTrue(overview.taskGroups.isEmpty())
    }

    @Test
    fun recordsInArchivedOrHiddenContainersAreLeftOut() {
        val input = OverviewInput(
            books = listOf(AddressBook(id = "gone", name = "Gone", hideFromAll = true)),
            contacts = listOf(birthday("open", "1990-11-22"), birthday("hidden", "1990-11-22").copy(addressBookId = "gone")),
            notebooks = listOf(
                Notebook(id = "old", name = "Old", archived = true),
                Notebook(id = "under", name = "Under", parentId = "old"),
            ),
            notes = listOf(
                Note(id = "open", title = "Open"),
                Note(id = "nested", title = "Nested", notebookId = "under"),
            ),
            collections = listOf(BookmarkCollection(id = "quiet", name = "Quiet", hideFromAll = true)),
            bookmarks = listOf(bookmark("open", "2026-11-20T00:00:00Z"), bookmark("quiet", "2026-11-20T00:00:00Z", "quiet")),
        )
        val overview = OverviewRules.build(input, everything, now)
        assertEquals(listOf("open"), overview.dates.map { it.contactId })
        assertEquals(listOf("open"), overview.notes.map { it.id })
        assertEquals(listOf("open"), overview.bookmarks.map { it.id })
    }
}
