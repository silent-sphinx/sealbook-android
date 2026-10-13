package com.sealbook.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sealbook.app.data.api.ManifestException
import com.sealbook.app.data.api.RosterTooOldException
import com.sealbook.app.data.repository.VaultRepository
import com.sealbook.app.data.repository.VaultState
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.data.calendar.CalendarSerialization
import com.sealbook.app.data.calendar.CalendarTime
import com.sealbook.app.data.calendar.IcsEngine
import com.sealbook.app.data.importer.ExportResult
import com.sealbook.app.data.model.ADDRESS_BOOK_CONTENT_TYPE
import com.sealbook.app.data.model.CALENDAR_CONTENT_TYPE
import com.sealbook.app.data.model.CALENDAR_EVENT_CONTENT_TYPE
import com.sealbook.app.data.model.Calendar
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.DEFAULT_CALENDAR_COLOR
import com.sealbook.app.data.model.DEFAULT_CALENDAR_ID
import com.sealbook.app.data.model.DEFAULT_CALENDAR_NAME
import com.sealbook.app.data.model.JSCONTACT_CONTENT_TYPE
import com.sealbook.app.data.model.ACCOUNT_SETTINGS_CONTENT_TYPE
import com.sealbook.app.data.model.ACCOUNT_SETTINGS_ID
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.model.VaultObject
import com.sealbook.app.data.settings.AccountSettingsCollector
import com.sealbook.app.data.settings.AccountSettingsSerialization
import com.sealbook.app.data.settings.AccountSettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    /**
     * Calendars switched off on the grid.
     *
     * Kept in memory for the life of the session rather than written to disk:
     * which calendars exist is vault content, and the list of ids a device is
     * hiding is not worth leaving outside the sealed collection for the sake of
     * remembering a toggle.
     */
    val hiddenCalendarIds: Set<String> = emptySet(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    val importProgress: ImportProgress? = null,
    val deleteProgress: DeleteProgress? = null,
) {
    /** Events on a calendar that still exists and is not switched off. */
    val visibleEvents: List<CalendarEvent>
        get() = events.filter { event ->
            val calendarId = event.calendarId ?: return@filter true
            calendars.any { it.id == calendarId } && !hiddenCalendarIds.contains(calendarId)
        }

    /** Favourites first, then the order the vault handed them over in. */
    val orderedCalendars: List<Calendar>
        get() = calendars.sortedByDescending { it.favorite }
}

class CalendarViewModel(val session: Session) : ViewModel() {

    /**
     * The one vault, shared with the contacts and notes screens: calendar
     * objects are ordinary objects in the same sealed collection, read and
     * decrypted once for all three rather than once per screen.
     */
    private val vault: VaultRepository = VaultStore.of(session)

    private val _uiState = MutableStateFlow(CalendarUiState())
    val uiState: StateFlow<CalendarUiState> = _uiState.asStateFlow()

    /** Set on the first attempt, successful or not. See `ensureDefaultCalendar`. */
    private var ensuredDefaultCalendar = false

    init {
        observeVault()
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
     * [vault.start] shows the offline snapshot at once and kicks off the first
     * server read.
     */
    private fun observeVault() {
        viewModelScope.launch {
            vault.state.collect { vs ->
                val loaded = withContext(Dispatchers.Default) { mapCalendars(vs.objects) }
                applyLoaded(loaded, vs)
                if (vs.loaded && vs.error == null) ensureDefaultCalendar()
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
                // A calendar deleted on another device must not keep a slot in
                // the hidden set, or its id would suppress a later calendar that
                // happened to reuse it.
                hiddenCalendarIds = it.hiddenCalendarIds.intersect(loaded.calendars.map { c -> c.id }.toSet()),
            )
        }
    }

    /**
     * Creates the reserved default calendar if the collection has none, so an
     * event has somewhere to live on an account nobody has set a calendar up on.
     *
     * Attempted once per session: a write can fail where the read did not, and
     * retrying on every refresh would turn one failure into a loop. What did
     * load stays on screen either way, and a vault awaiting recovery is left
     * alone, since every write to it is refused until its key is replaced.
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
        // Picked up on the way past rather than in a second read: this walk
        // already sees every object in the collection.
        val settings = AccountSettingsCollector()

        for (obj in objects) {
            val plain = obj.payload
            // The envelope's type is the authenticated one, so it is what the
            // dispatch below reads. The label on the row is the server's, and
            // nothing signs it.
            val contentType = obj.contentType
            when {
                settings.offer(obj.id, contentType, payloadType(plain), plain) -> Unit

                contentType == CALENDAR_EVENT_CONTENT_TYPE || payloadType(plain) == "CalendarEvent" ->
                    events.add(CalendarSerialization.parseEvent(obj.id, plain))

                contentType == CALENDAR_CONTENT_TYPE || payloadType(plain) == "Calendar" ->
                    calendars.add(CalendarSerialization.parseCalendar(obj.id, plain))

                // Contacts and address books share the collection and are
                // simply not ours.
                else -> Unit
            }
        }

        settings.publish()
        return LoadedCalendars(
            // The default calendar leads, as the default address book does in
            // Contacts; the rest sort by name.
            calendars = calendars.sortedWith(
                compareByDescending<Calendar> { it.id == DEFAULT_CALENDAR_ID }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
            ),
            events = events.sortedWith(compareBy({ it.start }, { it.title })),
        )
    }

    private fun payloadType(raw: String): String? = try {
        JSONObject(raw).optString("@type").takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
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

    fun saveCalendar(name: String, color: String, favorite: Boolean, existingId: String? = null) {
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
                            trimmed, color, favorite, previousRaw,
                        ),
                    )
                }
                _uiState.update {
                    it.copy(successMessage = if (existingId != null) "Calendar updated" else "Calendar created")
                }
                loadVault()
            } catch (t: Throwable) {
                _uiState.update { it.copy(isLoading = false, errorMessage = t.message ?: "Failed to save calendar") }
            }
        }
    }

    fun toggleFavorite(calendar: Calendar) {
        saveCalendar(calendar.name, calendar.color, !calendar.favorite, calendar.id)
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
                    doomed.forEachIndexed { index, event ->
                        tombstoneEvent(event.id)
                        _uiState.update { it.copy(deleteProgress = DeleteProgress(index + 1, doomed.size + 1)) }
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

    fun toggleCalendarVisibility(calendarId: String) {
        _uiState.update { state ->
            val hidden = state.hiddenCalendarIds.toMutableSet()
            if (!hidden.remove(calendarId)) hidden.add(calendarId)
            state.copy(hiddenCalendarIds = hidden)
        }
    }

    fun showAllCalendars() {
        _uiState.update { it.copy(hiddenCalendarIds = emptySet()) }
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
                    drafts.forEachIndexed { index, draft ->
                        vault.put(
                            objectId = newUuid(),
                            contentType = CALENDAR_EVENT_CONTENT_TYPE,
                            plaintext = CalendarSerialization.serializeEvent(draft.toEvent("", calendarId)),
                        )
                        _uiState.update { it.copy(importProgress = ImportProgress(index + 1, drafts.size)) }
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
