package com.sealbook.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sealbook.app.data.bookmark.BookmarkSerialization
import com.sealbook.app.data.calendar.CalendarSerialization
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.drive.DriveSerialization
import com.sealbook.app.data.model.AddressBook
import com.sealbook.app.data.model.Bookmark
import com.sealbook.app.data.model.BookmarkCollection
import com.sealbook.app.data.model.Calendar
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.DriveFile
import com.sealbook.app.data.model.Note
import com.sealbook.app.data.model.Notebook
import com.sealbook.app.data.model.Task
import com.sealbook.app.data.model.TaskList
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.model.VaultObject
import com.sealbook.app.data.note.NoteSerialization
import com.sealbook.app.data.payload.kindOf
import com.sealbook.app.data.repository.VaultRepository
import com.sealbook.app.data.repository.VaultState
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.data.settings.AccountSettingsCollector
import com.sealbook.app.data.settings.AccountSettingsStore
import com.sealbook.app.data.task.TaskRules
import com.sealbook.app.ui.home.Overview
import com.sealbook.app.ui.home.OverviewInput
import com.sealbook.app.ui.home.OverviewRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import uniffi.sealbook_core.CorePayloadKind
import java.time.ZonedDateTime

data class HomeUiState(
    val overview: Overview? = null,
    /** True while there is nothing to show yet or a sync is running, for the top bar's progress rule. */
    val loading: Boolean = true,
)

/**
 * Leaves the overview out until there is something to show. Built before the
 * vault copy is read, it would list every section as empty, and publish the
 * default settings with every feature on.
 */
internal suspend fun homeUiState(vs: VaultState, overview: suspend () -> Overview): HomeUiState =
    HomeUiState(
        overview = if (vs.loaded) overview() else null,
        loading = !vs.loaded || vs.isLoading || vs.connecting,
    )

class HomeViewModel(session: Session) : ViewModel() {

    private val vault: VaultRepository = VaultStore.of(session)
    private val mapper = vault.mapper("home", ::mapOverview)
    private val clock = MutableStateFlow(ZonedDateTime.now())

    val uiState: StateFlow<HomeUiState> =
        combine(vault.state, AccountSettingsStore.settings, clock) { vs, settings, now ->
            homeUiState(vs) { OverviewRules.build(mapper.of(vs.objects), settings.enabled.toSet(), now, settings.displayName) }
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    init {
        vault.start()
    }

    /** Brings the day, the greeting and the overdue line up to date when Home comes into view. */
    fun tick() {
        clock.value = ZonedDateTime.now()
    }

    private fun mapOverview(objects: List<VaultObject>): OverviewInput {
        val contacts = mutableListOf<Contact>()
        val books = mutableListOf<AddressBook>()
        val calendars = mutableListOf<Calendar>()
        val events = mutableListOf<CalendarEvent>()
        val tasks = mutableListOf<Task>()
        val lists = mutableListOf<TaskList>()
        val notes = mutableListOf<Note>()
        val notebooks = mutableListOf<Notebook>()
        val bookmarks = mutableListOf<Bookmark>()
        val collections = mutableListOf<BookmarkCollection>()
        val files = mutableListOf<DriveFile>()
        val parsed = vault.parsed
        // Home is where the app opens, so it is first to see the account's accent and features.
        val settings = AccountSettingsCollector()
        for (obj in objects) {
            // The envelope's type is the authenticated one; the server's label is not signed.
            val kind = kindOf(obj.contentType, obj.payload)
            if (settings.offer(obj.id, kind, obj.payload)) continue
            when (kind) {
                CorePayloadKind.CONTACT ->
                    contacts += parsed.of("contact", obj) { ContactSerialization.parseCard(it.id, it.payload, it.ciphertext, it.paddedSize) }
                CorePayloadKind.ADDRESS_BOOK ->
                    books += parsed.of("addressBook", obj) { ContactSerialization.parseAddressBook(it.id, it.payload) }
                CorePayloadKind.CALENDAR ->
                    calendars += parsed.of("calendar", obj) { CalendarSerialization.parseCalendar(it.id, it.payload) }
                CorePayloadKind.CALENDAR_EVENT ->
                    events += parsed.of("event", obj) { CalendarSerialization.parseEvent(it.id, it.payload) }
                CorePayloadKind.TASK -> tasks += parsed.of("task", obj) { TaskRules.parseTask(it.id, it.payload) }
                CorePayloadKind.TASK_LIST -> lists += parsed.of("taskList", obj) { TaskRules.parseList(it.id, it.payload) }
                CorePayloadKind.NOTE -> notes += parsed.of("note", obj) { NoteSerialization.parseNote(it.id, it.payload) }
                CorePayloadKind.NOTEBOOK ->
                    notebooks += parsed.of("notebook", obj) { NoteSerialization.parseNotebook(it.id, it.payload) }
                CorePayloadKind.BOOKMARK ->
                    bookmarks += parsed.of("bookmark", obj) { BookmarkSerialization.parseBookmark(it.id, it.payload) }
                CorePayloadKind.BOOKMARK_COLLECTION ->
                    collections += parsed.of("bookmarkCollection", obj) { BookmarkSerialization.parseCollection(it.id, it.payload) }
                CorePayloadKind.DRIVE_FILE ->
                    files += parsed.of("driveFile", obj) { DriveSerialization.parseFile(it.id, it.payload) }
                else -> Unit
            }
        }
        settings.publish()
        return OverviewInput(contacts, books, calendars, events, tasks, lists, notes, notebooks, bookmarks, collections, files)
    }
}

class HomeViewModelFactory(private val session: Session) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(HomeViewModel::class.java)) return HomeViewModel(session) as T
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
