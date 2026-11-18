package com.sealbook.app.viewmodel

import com.sealbook.app.data.orderedContainers
import uniffi.sealbook_core.CorePayloadKind
import com.sealbook.app.data.payload.kindOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sealbook.app.data.api.ManifestException
import com.sealbook.app.data.api.RosterTooOldException
import android.util.Log
import com.sealbook.app.data.offline.Queued
import com.sealbook.app.data.repository.BULK_CHUNK
import com.sealbook.app.data.repository.VaultRepository
import com.sealbook.app.data.repository.VaultState
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.data.calendar.CalendarSerialization
import com.sealbook.app.data.calendar.CalendarTime
import com.sealbook.app.data.calendar.ParticipantContact
import com.sealbook.app.data.calendar.Participants
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.calendar.IcsEngine
import com.sealbook.app.data.importer.ExportResult
import com.sealbook.app.data.model.ADDRESS_BOOK_CONTENT_TYPE
import com.sealbook.app.data.model.CALENDAR_CONTENT_TYPE
import com.sealbook.app.data.model.CALENDAR_EVENT_CONTENT_TYPE
import com.sealbook.app.data.model.Calendar
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.Contact
import com.sealbook.app.data.model.DEFAULT_CALENDAR_COLOR
import com.sealbook.app.data.model.DEFAULT_CALENDAR_ID
import com.sealbook.app.data.model.DEFAULT_CALENDAR_NAME
import com.sealbook.app.data.model.JSCONTACT_CONTENT_TYPE
import com.sealbook.app.data.model.ACCOUNT_SETTINGS_CONTENT_TYPE
import com.sealbook.app.data.model.ACCOUNT_SETTINGS_ID
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.model.Task
import com.sealbook.app.data.model.VaultObject
import com.sealbook.app.data.settings.AccountSettingsCollector
import com.sealbook.app.data.task.TaskRules
import com.sealbook.app.data.settings.AccountSettingsSerialization
import com.sealbook.app.data.settings.AccountSettingsStore
import com.sealbook.app.data.storage.ViewSelectionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import uniffi.sealbook_android.newUuid
import java.time.LocalDate

data class DeleteProgress(val current: Int, val total: Int)

data class CalendarUiState(
    val calendars: List<Calendar> = emptyList(),
    val events: List<CalendarEvent> = emptyList(),
    /** Every task, for the due-date marks on the grid. */
    val tasks: List<Task> = emptyList(),
    /** Contacts the event form suggests as participants. */
    val participantContacts: List<ParticipantContact> = emptyList(),
    /** The web's "Show tasks with a due date"; in memory only. */
    val showTasks: Boolean = true,
    /**
     * Archived calendars that have been switched back on on the grid, kept on
     * this device. A calendar in play shows unless it is marked hidden, which is
     * stored on the calendar so every device agrees; an archived one hides
     * unless it is in here.
     */
    val shownArchivedCalendarIds: Set<String> = emptySet(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    val importProgress: ImportProgress? = null,
    val deleteProgress: DeleteProgress? = null,
) {
    /** Whether [calendar] is drawn on the grid, archived or not. */
    fun isCalendarVisible(calendar: Calendar): Boolean =
        if (calendar.archived) {
            shownArchivedCalendarIds.contains(calendar.id)
        } else {
            !calendar.hideFromAll
        }

    /** The calendars drawn on the grid right now. */
    val visibleCalendarIds: Set<String>
        get() = calendars.filter { isCalendarVisible(it) }.map { it.id }.toSet()

    /**
     * Events on a calendar that still exists and is switched on.
     *
     * An event whose calendar is missing is dropped rather than drawn without
     * one; an event belonging to no calendar at all is kept.
     */
    val visibleEvents: List<CalendarEvent>
        get() {
            val visible = visibleCalendarIds
            return events.filter { event ->
                val calendarId = event.calendarId ?: return@filter true
                visible.contains(calendarId)
            }
        }

    /**
     * Events search will look at: everything on a calendar in play, plus an
     * archived one that has been switched on.
     *
     * Hiding a calendar in play is a passing view toggle, so its events stay
     * findable. Archiving is the standing decision to put a calendar away, so
     * its events leave search with it — until it is switched back on, which is
     * the point at which the user has said they want to see it again.
     */
    val searchableEvents: List<CalendarEvent>
        get() = events.filter { event ->
            val calendarId = event.calendarId ?: return@filter true
            calendars.none { it.id == calendarId && it.archived && !isCalendarVisible(it) }
        }

    /** The calendars in play: favourites first, then the vault's own order. */
    val orderedCalendars: List<Calendar>
        get() = calendars.filter { !it.archived }.sortedByDescending { it.favorite }

    /** The ones put away, in the vault's order. See [Calendar.archived]. */
    val archivedCalendars: List<Calendar>
        get() = calendars.filter { it.archived }

    /**
     * Whether archiving one more calendar is allowed.
     *
     * An account with nothing in [orderedCalendars] has nowhere to put a new
     * event, so the last one standing cannot be archived. The same rule holds in
     * the other clients, but two devices archiving at once can still land there,
     * which is why nothing downstream assumes the list is non-empty.
     */
    val canArchive: Boolean
        get() = orderedCalendars.size > 1
}

class CalendarViewModel(val session: Session) : ViewModel() {

    /**
     * The one vault, shared with the contacts and notes screens: calendar
     * objects are ordinary objects in the same sealed collection, read and
     * decrypted once for all three rather than once per screen.
     */
    private val vault: VaultRepository = VaultStore.of(session)

    private val _uiState = MutableStateFlow(
        CalendarUiState(
            shownArchivedCalendarIds = ViewSelectionStore.load(session, ViewSelectionStore.SHOWN_ARCHIVED_CALENDARS),
        )
    )
    val uiState: StateFlow<CalendarUiState> = _uiState.asStateFlow()

    /** Set on the first attempt, successful or not. See `ensureDefaultCalendar`. */
    private var ensuredDefaultCalendar = false

    init {
        observeVault()
        viewModelScope.launch {
            _uiState.map { it.shownArchivedCalendarIds }
                .distinctUntilChanged()
                .drop(1)
                .collect { shownArchived ->
                    ViewSelectionStore.save(session, ViewSelectionStore.SHOWN_ARCHIVED_CALENDARS, shownArchived)
                }
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, successMessage = null) }
    }

    /** Triggers a fresh read of the shared vault; the collector applies the result. */
    fun loadVault() {
        vault.refresh()
    }

    /**
     * Keeps this screen in step with the shared vault.
     *
     * The repository reads and decrypts the collection once; every emission here
     * is only the inexpensive parse of the objects that are calendars or events.
     * [vault.start] shows this device's copy at once and kicks off the first
     * server read.
     */
    private fun observeVault() {
        val mapper = vault.mapper("calendars", ::mapCalendars)
        viewModelScope.launch {
            vault.state.collect { vs ->
                val loaded = mapper.of(vs.objects)
                applyLoaded(loaded, vs)
                if (vs.loaded && vs.error == null) {
                    ensureDefaultCalendar()
                    migrateHiddenCalendars(loaded.calendars)
                }
            }
        }
        vault.start()
    }

    private fun applyLoaded(loaded: LoadedCalendars, vs: VaultState) {
        _uiState.update {
            it.copy(
                isLoading = vs.isLoading,
                // A fresh read clears the previous load error; a failed one shows it.
                errorMessage = when {
                    vs.error != null -> vaultErrorMessage(vs.error, "Failed to load calendars")
                    vs.isLoading -> null
                    else -> it.errorMessage
                },
                calendars = loaded.calendars,
                events = loaded.events,
                tasks = loaded.tasks,
                participantContacts = loaded.contacts,
                // The set is narrowed to archived calendars, so a calendar
                // deleted elsewhere cannot keep a slot that would suppress a
                // later one reusing its id, and a calendar that leaves the
                // archive starts at its group's default. Waits for a
                // successful read so remembered toggles survive the empty
                // state before it.
                shownArchivedCalendarIds = if (vs.loaded && vs.error == null) {
                    it.shownArchivedCalendarIds.intersect(
                        loaded.calendars.filter { c -> c.archived }.map { c -> c.id }.toSet(),
                    )
                } else {
                    it.shownArchivedCalendarIds
                },
            )
        }
    }

    private var migratedHiddenCalendars = false

    /**
     * Hiding a calendar used to be a set this device kept. It is now a flag on
     * the calendar, so the first read since moves the old set onto the
     * calendars and drops it. Only ever adds a flag, and the old set is kept
     * until every write has landed. Waits while offline, as the default does.
     */
    private suspend fun migrateHiddenCalendars(calendars: List<Calendar>) {
        if (migratedHiddenCalendars || session.offline || session.recoveryPending || calendars.isEmpty()) return
        migratedHiddenCalendars = true
        val local = ViewSelectionStore.load(session, ViewSelectionStore.HIDDEN_CALENDARS)
        if (local.isEmpty()) return
        val targets = calendars.filter { it.id in local && !it.archived && !it.hideFromAll }
        try {
            withContext(Dispatchers.IO) {
                for (calendar in targets) putCalendarHidden(calendar, true)
            }
            ViewSelectionStore.save(session, ViewSelectionStore.HIDDEN_CALENDARS, emptySet())
            if (targets.isNotEmpty()) vault.refresh()
        } catch (t: Throwable) {
            Log.w("CalendarViewModel", "the hidden calendars could not be moved into the vault", t)
        }
    }

    private suspend fun putCalendarHidden(calendar: Calendar, hide: Boolean) {
        vault.put(
            objectId = calendar.id,
            contentType = CALENDAR_CONTENT_TYPE,
            plaintext = CalendarSerialization.serializeCalendar(
                calendar.name,
                calendar.color,
                calendar.favorite,
                calendar.archived,
                calendar.raw.ifEmpty { null },
                hideFromAll = hide,
            ),
        )
    }

    /**
     * Creates the reserved default calendar if the collection has none, so an
     * event has somewhere to live on an account nobody has set a calendar up on.
     *
     * Attempted once per session: a write can fail where the read did not, and
     * retrying on every refresh would turn one failure into a loop. What did
     * load stays on screen either way, and a vault awaiting recovery is left
     * alone, since every write to it is refused until its key is replaced.
     * Offline it waits too: the copy may predate the default, and a write at its
     * fixed id would merge over a rename made elsewhere.
     */
    private suspend fun ensureDefaultCalendar() {
        if (ensuredDefaultCalendar || session.offline || session.recoveryPending) return
        ensuredDefaultCalendar = true
        if (_uiState.value.calendars.any { it.id == DEFAULT_CALENDAR_ID }) return
        try {
            withContext(Dispatchers.IO) {
                // This id holds the settings on an account sealed before they
                // moved off it, and the write below would reset every
                // preference. Copied to the canonical id first, so the calendar
                // only lands once they are safe.
                if (AccountSettingsStore.storedUnderLegacyId) {
                    val settings = AccountSettingsStore.settings.value
                    val payload = AccountSettingsSerialization.serialize(
                        settings,
                        AccountSettingsStore.raw,
                    )
                    vault.put(
                        objectId = ACCOUNT_SETTINGS_ID,
                        contentType = ACCOUNT_SETTINGS_CONTENT_TYPE,
                        plaintext = payload,
                    )
                    AccountSettingsStore.adopt(settings, payload)
                }
                vault.put(
                    objectId = DEFAULT_CALENDAR_ID,
                    contentType = CALENDAR_CONTENT_TYPE,
                    plaintext = CalendarSerialization.serializeCalendar(
                        DEFAULT_CALENDAR_NAME,
                        DEFAULT_CALENDAR_COLOR,
                        false,
                    ),
                )
            }
            vault.refresh()
        } catch (t: Throwable) {
            _uiState.update {
                it.copy(errorMessage = vaultErrorMessage(t, "Failed to create the default calendar"))
            }
        }
    }

    private data class LoadedCalendars(
        val calendars: List<Calendar>,
        val events: List<CalendarEvent>,
        val tasks: List<Task>,
        val contacts: List<ParticipantContact>,
    )

    /**
     * Picks the calendar objects out of the shared read.
     *
     * The collection was verified against its signed manifest and decrypted by
     * the repository before this runs, so this is only the parse of what is
     * already in hand.
     */
    private fun mapCalendars(objects: List<VaultObject>): LoadedCalendars {
        val calendars = mutableListOf<Calendar>()
        val events = mutableListOf<CalendarEvent>()
        val tasks = mutableListOf<Task>()
        val contacts = mutableListOf<Contact>()
        // Picked up on the way past rather than in a second read: this walk
        // already sees every object in the collection.
        val settings = AccountSettingsCollector()

        for (obj in objects) {
            val plain = obj.payload
            // The envelope's type is the authenticated one, so it is what the
            // dispatch below reads. The label on the row is the server's, and
            // nothing signs it.
            val kind = kindOf(obj.contentType, plain)
            when {
                settings.offer(obj.id, kind, plain) -> Unit

                kind == CorePayloadKind.CALENDAR_EVENT ->
                    events.add(vault.parsed.of("event", obj) { CalendarSerialization.parseEvent(it.id, it.payload) })

                kind == CorePayloadKind.CALENDAR ->
                    calendars.add(vault.parsed.of("calendar", obj) { CalendarSerialization.parseCalendar(it.id, it.payload) })

                kind == CorePayloadKind.TASK -> tasks.add(vault.parsed.of("task", obj) { TaskRules.parseTask(it.id, it.payload) })

                kind == CorePayloadKind.CONTACT ->
                    contacts.add(vault.parsed.of("contact", obj) { ContactSerialization.parseCard(it.id, it.payload, it.ciphertext, it.paddedSize) })

                else -> Unit
            }
        }

        settings.publish()
        return LoadedCalendars(
            // The default calendar leads, as the default address book does in
            // Contacts; the rest sort by name.
            calendars = calendars.orderedContainers(DEFAULT_CALENDAR_ID, { it.id }, { it.name }),
            events = events.sortedWith(compareBy({ it.start }, { it.title })),
            tasks = tasks,
            contacts = Participants.from(contacts),
        )
    }

    /**
     * A manifest failure is not a transient network problem and must not read
     * like one: it means the server served something no device signed for.
     */
    private fun vaultErrorMessage(error: Throwable, fallback: String): String = when (error) {
        // Nothing was forged here: this device is behind the roster history the
        // server keeps, so the only way back is to pair it again.
        is RosterTooOldException -> error.message ?: fallback

        is ManifestException ->
            "This vault does not match what your devices signed for, so it was not opened. " +
                (error.message ?: "")

        else -> error.message ?: fallback
    }

    // --- Events -------------------------------------------------------------

    /**
     * The stored event an id belongs to.
     *
     * A repeating event is drawn as generated occurrences whose ids are the
     * stored id plus the day they fall on, so editing one from the grid has to
     * reach back to the single object a write can touch.
     */
    fun sourceEvent(id: String): CalendarEvent? {
        val events = _uiState.value.events
        return events.firstOrNull { it.id == id }
            ?: events.firstOrNull { id.startsWith("${it.id}:") }
    }

    fun saveEvent(event: CalendarEvent, existingId: String? = null) {
        if (event.title.isBlank() || event.start.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    val objectId = existingId ?: newUuid()
                    vault.put(
                        objectId = objectId,
                        contentType = CALENDAR_EVENT_CONTENT_TYPE,
                        plaintext = CalendarSerialization.serializeEvent(event),
                    )
                }
                _uiState.update {
                    it.copy(successMessage = if (existingId != null) "Event updated" else "Event added")
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Failed to save event") }
            }
        }
    }

    fun deleteEvent(eventId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) { tombstoneEvent(eventId) }
                _uiState.update { it.copy(successMessage = "Event deleted") }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Failed to delete event") }
            }
        }
    }

    private suspend fun tombstoneEvent(eventId: String) {
        vault.put(
            objectId = eventId,
            contentType = CALENDAR_EVENT_CONTENT_TYPE,
            plaintext = "",
            tombstone = true,
        )
    }

    // --- Calendars ----------------------------------------------------------

    fun saveCalendar(
        name: String,
        color: String,
        favorite: Boolean,
        archived: Boolean,
        existingId: String? = null,
        message: String? = null,
        hideFromAll: Boolean? = null,
    ) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        val previousRaw = existingId?.let { id ->
            _uiState.value.calendars.firstOrNull { it.id == id }?.raw?.ifEmpty { null }
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) {
                    vault.put(
                        objectId = existingId ?: newUuid(),
                        contentType = CALENDAR_CONTENT_TYPE,
                        plaintext = CalendarSerialization.serializeCalendar(
                            trimmed, color, favorite, archived, previousRaw, hideFromAll,
                        ),
                    )
                }
                _uiState.update {
                    it.copy(
                        successMessage = message
                            ?: if (existingId != null) "Calendar updated" else "Calendar created",
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Failed to save calendar") }
            }
        }
    }

    fun toggleFavorite(calendar: Calendar) {
        saveCalendar(
            name = calendar.name,
            color = calendar.color,
            favorite = !calendar.favorite,
            archived = calendar.archived,
            existingId = calendar.id,
        )
    }

    /**
     * Moves a calendar in or out of the archive.
     *
     * Refused where it would leave no calendar in play, since a new event would
     * then have nowhere to go. Checked here as well as disabled in the UI: this
     * is the only path a write can take.
     */
    fun toggleArchived(calendar: Calendar) {
        val archiving = !calendar.archived
        if (archiving && !_uiState.value.canArchive) {
            _uiState.update {
                it.copy(
                    errorMessage = "“${calendar.name}” is your only calendar in use. " +
                        "Create or restore another one before archiving it.",
                )
            }
            return
        }
        saveCalendar(
            name = calendar.name,
            color = calendar.color,
            favorite = calendar.favorite,
            archived = archiving,
            existingId = calendar.id,
            message = if (archiving) "Calendar archived" else "Calendar restored",
        )
    }

    /**
     * Deletes a calendar and everything on it.
     *
     * Each write carries its own manifest, so these run one at a time rather
     * than in parallel: the second would otherwise present a stale sequence and
     * be rejected. The calendar itself goes last, so an interrupted delete
     * leaves events that still have a calendar to belong to.
     */
    fun deleteCalendar(calendarId: String) {
        viewModelScope.launch {
            val doomed = _uiState.value.events.filter { it.calendarId == calendarId }
            _uiState.update {
                it.copy(
                    isLoading = true,
                    errorMessage = null,
                    deleteProgress = DeleteProgress(0, doomed.size + 1),
                )
            }
            try {
                withContext(Dispatchers.IO) {
                    var done = 0
                    for (chunk in doomed.chunked(BULK_CHUNK)) {
                        vault.putAll(chunk.map { Queued(it.id, CALENDAR_EVENT_CONTENT_TYPE, "", tombstone = true) })
                        done += chunk.size
                        _uiState.update { it.copy(deleteProgress = DeleteProgress(done, doomed.size + 1)) }
                    }
                    vault.put(
                        objectId = calendarId,
                        contentType = CALENDAR_CONTENT_TYPE,
                        plaintext = "",
                        tombstone = true,
                    )
                }
                _uiState.update {
                    it.copy(deleteProgress = null, successMessage = "Calendar deleted")
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        deleteProgress = null,
                        errorMessage = t.message ?: "Failed to delete calendar",
                    )
                }
            }
        }
    }

    /**
     * Switches one calendar on or off on the grid.
     *
     * A calendar in play is hidden or shown by a flag stored on it, so the
     * choice follows the account and needs a write. An archived one is switched
     * on for a look on this device only, without being restored.
     */
    fun toggleCalendarVisibility(calendarId: String) {
        val calendar = _uiState.value.calendars.firstOrNull { it.id == calendarId } ?: return
        if (calendar.archived) {
            _uiState.update { state ->
                val ids = state.shownArchivedCalendarIds.toMutableSet()
                if (!ids.remove(calendarId)) ids.add(calendarId)
                state.copy(shownArchivedCalendarIds = ids)
            }
            return
        }
        writeHidden(listOf(calendar), !calendar.hideFromAll)
    }

    fun toggleShowTasks() {
        _uiState.update { it.copy(showTasks = !it.showTasks) }
    }

    /** Shows the calendars in play that are hidden. The archive is left as it is. */
    fun showAllCalendars() {
        writeHidden(_uiState.value.calendars.filter { !it.archived && it.hideFromAll }, false)
    }

    private fun writeHidden(calendars: List<Calendar>, hide: Boolean) {
        if (calendars.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(errorMessage = null) }
            try {
                withContext(Dispatchers.IO) { for (calendar in calendars) putCalendarHidden(calendar, hide) }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(errorMessage = vaultErrorMessage(t, "Failed to ${if (hide) "hide" else "show"} the calendar"))
                }
            }
        }
    }

    // --- Import and export --------------------------------------------------

    /**
     * Writes imported events, creating a calendar for them first when the
     * caller has none to put them on.
     */
    fun importEvents(drafts: List<IcsEngine.EventDraft>, targetCalendarId: String?, newCalendarName: String?) {
        if (drafts.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, importProgress = ImportProgress(0, drafts.size)) }
            try {
                withContext(Dispatchers.IO) {
                    val calendarId = targetCalendarId ?: newUuid().also { id ->
                        vault.put(
                            objectId = id,
                            contentType = CALENDAR_CONTENT_TYPE,
                            plaintext = CalendarSerialization.serializeCalendar(
                                newCalendarName?.trim()?.ifEmpty { null } ?: "Imported",
                                DEFAULT_CALENDAR_COLOR,
                                false,
                            ),
                        )
                    }
                    var written = 0
                    for (chunk in drafts.chunked(BULK_CHUNK)) {
                        vault.putAll(chunk.map {
                            Queued(newUuid(), CALENDAR_EVENT_CONTENT_TYPE, CalendarSerialization.serializeEvent(it.toEvent("", calendarId)))
                        })
                        written += chunk.size
                        _uiState.update { it.copy(importProgress = ImportProgress(written, drafts.size)) }
                    }
                }
                _uiState.update {
                    it.copy(
                        importProgress = null,
                        successMessage = "Imported ${drafts.size} event${if (drafts.size == 1) "" else "s"}",
                    )
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        importProgress = null,
                        errorMessage = t.message ?: "Failed to import events",
                    )
                }
            }
        }
    }

    fun exportEvents(format: String, calendarId: String?): ExportResult {
        val state = _uiState.value
        val events = if (calendarId == null || calendarId == ALL_CALENDARS) {
            state.events
        } else {
            state.events.filter { it.calendarId == calendarId }
        }
        val calendarName = state.calendars.firstOrNull { it.id == calendarId }?.name ?: "Sealbook"
        val today = LocalDate.now(CalendarTime.deviceZone()).toString()
        return when (format.lowercase()) {
            "json" -> ExportResult(
                filename = "sealbook-calendar-backup-$today.json",
                mimeType = "application/json",
                data = IcsEngine.formatJson(events),
            )

            else -> ExportResult(
                filename = "sealbook-calendar-$today.ics",
                mimeType = "text/calendar",
                data = IcsEngine.formatIcs(events, calendarName),
            )
        }
    }

    companion object {
        const val ALL_CALENDARS = "all"
        const val MAX_IMPORT_BYTES = 5 * 1024 * 1024
        const val MAX_IMPORTED_EVENTS = 1_000
    }
}

class CalendarViewModelFactory(private val session: Session) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(CalendarViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return CalendarViewModel(session) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
