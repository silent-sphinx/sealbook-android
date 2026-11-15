package com.sealbook.app.ui.calendar

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.calendar.CalendarTime
import com.sealbook.app.data.calendar.EventSpans
import com.sealbook.app.data.model.Calendar
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.DEFAULT_CALENDAR_COLOR
import com.sealbook.app.data.model.DEFAULT_CALENDAR_ID
import com.sealbook.app.data.model.FeatureKey
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.settings.AccountSettingsStore
import com.sealbook.app.data.task.TaskCalendar
import com.sealbook.app.viewmodel.PendingTaskOpen
import java.time.Instant
import com.sealbook.app.ui.components.LegacyRosterBanner
import com.sealbook.app.ui.components.SealbookLockButton
import com.sealbook.app.ui.components.SealbookMoreAction
import com.sealbook.app.ui.components.SealbookRefreshAction
import com.sealbook.app.ui.components.SealbookTab
import com.sealbook.app.ui.components.SealbookTabBar
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.ui.components.SealbookTopBarAction
import com.sealbook.app.ui.contacts.formTextFieldColors
import com.sealbook.app.ui.components.nextPaletteColor
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.CalendarViewModel
import com.sealbook.app.viewmodel.CalendarViewModelFactory
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalTime

enum class CalendarMode(val label: String) { DAY("Day"), WEEK("Week"), MONTH("Month"), YEAR("Year") }

/**
 * The calendar.
 *
 * Reads the same objects out of the same sealed collection the contacts screen
 * does, through the same [com.sealbook.app.data.api.VaultClient]: a calendar and
 * an event are ordinary objects in the vault, distinguished only by their
 * content type, so nothing here touches the protocol directly.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(
    session: Session,
    onLock: () -> Unit,
    onSettings: () -> Unit,
    onNavigateTab: (SealbookTab) -> Unit,
    viewModel: CalendarViewModel = viewModel(factory = CalendarViewModelFactory(session)),
) {
    val uiState by viewModel.uiState.collectAsState()
    val zone = remember { CalendarTime.deviceZone() }
    val today = remember { LocalDate.now(zone) }

    var mode by remember { mutableStateOf(CalendarMode.MONTH) }
    var anchorMonth by remember { mutableStateOf(today.withDayOfMonth(1)) }
    var selected by remember { mutableStateOf(today) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showCalendarSheet by remember { mutableStateOf(false) }
    var editingCalendar by remember { mutableStateOf<Calendar?>(null) }
    var calendarComposerOpen by remember { mutableStateOf(false) }
    var eventComposer by remember { mutableStateOf<EventComposerState?>(null) }

    // Minutes past midnight, for the "now" rule on today's timeline column.
    var nowMinutes by remember { mutableIntStateOf(minutesOf(LocalTime.now(zone))) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            nowMinutes = minutesOf(LocalTime.now(zone))
        }
    }

    val visibleEvents = remember(
        uiState.events,
        uiState.calendars,
        uiState.hiddenCalendarIds,
        uiState.shownArchivedCalendarIds,
    ) {
        uiState.visibleEvents
    }
    val settings by AccountSettingsStore.settings.collectAsState()
    val tasksOn = settings.isEnabled(FeatureKey.TASKS)
    val taskMarks = remember(uiState.tasks, uiState.showTasks, tasksOn, nowMinutes, zone) {
        if (tasksOn && uiState.showTasks) TaskCalendar.marks(uiState.tasks, Instant.now(), zone) else emptyMap()
    }
    val openTask = { id: String ->
        PendingTaskOpen.id.value = id
        onNavigateTab(SealbookTab.TASKS)
    }
    val days = remember(anchorMonth) { monthGridDays(anchorMonth) }
    val week = remember(selected) { weekDays(selected) }

    // Each mode expands repeat rules over just the window it draws, so the year
    // view does not pay for a month view and vice versa.
    // Keyed on the range rather than the selected day, so picking a day inside
    // the month on screen does not expand every repeat rule again.
    val range = when (mode) {
        CalendarMode.DAY -> selected to selected
        CalendarMode.WEEK -> week.first() to week.last()
        CalendarMode.MONTH -> days.first() to days.last()
        CalendarMode.YEAR -> LocalDate.of(anchorMonth.year, 1, 1) to LocalDate.of(anchorMonth.year, 12, 31)
    }
    val window = remember(range, visibleEvents, zone) {
        EventSpans.inWindow(visibleEvents, range.first, range.second, zone)
    }

    val searchResults = remember(
        searchQuery,
        uiState.events,
        uiState.calendars,
        uiState.shownArchivedCalendarIds,
        today,
        zone,
    ) {
        searchEvents(uiState.searchableEvents, uiState.calendars, searchQuery, today, zone)
    }

    /** Moves the view to a day, bringing the month heading with it. */
    fun selectDay(day: LocalDate) {
        selected = day
        if (day.month != anchorMonth.month || day.year != anchorMonth.year) {
            anchorMonth = day.withDayOfMonth(1)
        }
    }

    /** Steps the view by one of whatever it is currently showing. */
    fun shiftView(direction: Long) {
        when (mode) {
            CalendarMode.MONTH -> anchorMonth = anchorMonth.plusMonths(direction)
            CalendarMode.YEAR -> anchorMonth = anchorMonth.plusYears(direction)
            CalendarMode.WEEK -> selectDay(selected.plusDays(direction * 7))
            CalendarMode.DAY -> selectDay(selected.plusDays(direction))
        }
    }

    fun openNewEvent(day: LocalDate = selected, hour: Int? = null) {
        val startHour = hour?.coerceIn(0, 23) ?: 9
        eventComposer = EventComposerState(
            draft = EventDraft(
                startDate = day,
                endDate = day,
                startTime = LocalTime.of(startHour, 0),
                // The last hour of the day ends at 23:59 rather than rolling
                // past midnight into the next day.
                endTime = if (startHour == 23) LocalTime.of(23, 59) else LocalTime.of(startHour + 1, 0),
                calendarId = uiState.orderedCalendars.firstOrNull()?.id ?: "",
            ),
            existingId = null,
        )
    }

    /**
     * Opens an occurrence for editing against the object behind it, since a
     * repeating event is drawn as generated occurrences but stored once.
     */
    fun openEditEvent(event: CalendarEvent) {
        val source = viewModel.sourceEvent(event.id) ?: return
        eventComposer = EventComposerState(
            draft = source.toDraft(zone, uiState.orderedCalendars),
            existingId = source.id,
        )
    }

    val heading = when (mode) {
        CalendarMode.YEAR -> anchorMonth.year.toString()
        CalendarMode.DAY -> formatFullDate(selected)
        CalendarMode.WEEK -> formatWeekRange(week.first(), week.last())
        CalendarMode.MONTH -> formatMonthYear(anchorMonth)
    }

    Scaffold(
        containerColor = Background,
        topBar = {
            SealbookTopBar(
                title = "Calendar",
                session = session,
                actions = {
                    SealbookTopBarAction(
                        icon = if (showSearch) Icons.Default.Close else Icons.Default.Search,
                        contentDescription = if (showSearch) "Close search" else "Search events",
                    ) { showSearch = !showSearch }
                    SealbookTopBarAction(Icons.Default.Layers, "Calendars") { showCalendarSheet = true }
                    SealbookRefreshAction(busy = uiState.isLoading) { viewModel.loadVault() }
                    SealbookMoreAction(onSettings = onSettings)
                    SealbookLockButton(onClick = onLock)
                },
            ) {
                CalendarPeriodBar(
                    heading = heading,
                    mode = mode,
                    showingToday = when (mode) {
                        CalendarMode.DAY -> selected == today
                        CalendarMode.WEEK -> week.contains(today)
                        CalendarMode.MONTH -> anchorMonth.month == today.month && anchorMonth.year == today.year
                        CalendarMode.YEAR -> anchorMonth.year == today.year
                    },
                    onShift = { shiftView(it) },
                    onToday = {
                        anchorMonth = today.withDayOfMonth(1)
                        selected = today
                    },
                    onMode = { mode = it },
                )
            }
        },
        bottomBar = {
            SealbookTabBar(
                current = SealbookTab.CALENDAR,
                onSelect = { tab -> if (tab != SealbookTab.CALENDAR) onNavigateTab(tab) },
            )
        },
        floatingActionButton = {
            if (uiState.orderedCalendars.isNotEmpty()) {
                FloatingActionButton(
                    onClick = { openNewEvent() },
                    containerColor = Accent,
                    contentColor = Background,
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = "New event")
                }
            }
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            AnimatedVisibility(visible = showSearch) {
                EventSearchPanel(
                    query = searchQuery,
                    results = searchResults,
                    onQueryChange = { searchQuery = it },
                    onPick = { result ->
                        selectDay(result.date)
                        showSearch = false
                        searchQuery = ""
                        openEditEvent(result.event)
                    },
                )
            }

            LegacyRosterBanner(session)
            MessageBanners(
                errorMessage = uiState.errorMessage,
                successMessage = uiState.successMessage,
                onDismiss = { viewModel.clearMessages() },
            )

            if (uiState.orderedCalendars.isEmpty() && uiState.visibleCalendarIds.isEmpty() && !uiState.isLoading) {
                EmptyCalendarState(
                    archivedCount = uiState.archivedCalendars.size,
                    onCreate = { editingCalendar = null; calendarComposerOpen = true },
                    onOpenCalendars = { showCalendarSheet = true },
                )
            } else {
                HorizontalSwipePaging(onPage = { shiftView(it) }) {
                    when (mode) {
                        CalendarMode.MONTH -> MonthView(
                            month = anchorMonth,
                            days = days,
                            selected = selected,
                            today = today,
                            occurrences = window.events,
                            spans = window.spans,
                            calendars = uiState.calendars,
                            onSelectDay = { selectDay(it) },
                            onEditEvent = { openEditEvent(it) },
                            taskMarks = taskMarks,
                            onOpenTask = openTask,
                        )

                        CalendarMode.DAY -> DayTimelineView(
                            day = selected,
                            today = today,
                            occurrences = window.events,
                            spans = window.spans,
                            calendars = uiState.calendars,
                            nowMinutes = nowMinutes,
                            onAddEvent = { day, hour -> openNewEvent(day, hour) },
                            onEditEvent = { openEditEvent(it) },
                            taskMarks = taskMarks,
                            onOpenTask = openTask,
                        )

                        CalendarMode.WEEK -> WeekTimelineView(
                            days = week,
                            selected = selected,
                            today = today,
                            occurrences = window.events,
                            spans = window.spans,
                            calendars = uiState.calendars,
                            nowMinutes = nowMinutes,
                            onSelectDay = { selectDay(it) },
                            onAddEvent = { day, hour -> openNewEvent(day, hour) },
                            onEditEvent = { openEditEvent(it) },
                            taskMarks = taskMarks,
                            onOpenTask = openTask,
                        )

                        CalendarMode.YEAR -> YearView(
                            year = anchorMonth.year,
                            today = today,
                            selected = selected,
                            occurrences = window.events,
                            spans = window.spans,
                            onOpenDay = { day ->
                                selectDay(day)
                                mode = CalendarMode.DAY
                            },
                        )
                    }
                }
            }
        }
    }

    if (showCalendarSheet) {
        CalendarListSheet(
            calendars = uiState.orderedCalendars,
            archivedCalendars = uiState.archivedCalendars,
            visibleCalendarIds = uiState.visibleCalendarIds,
            eventCounts = uiState.events.groupingBy { it.calendarId ?: "" }.eachCount(),
            onDismiss = { showCalendarSheet = false },
            onToggleVisibility = { viewModel.toggleCalendarVisibility(it) },
            onShowAll = { viewModel.showAllCalendars() },
            onToggleFavorite = { viewModel.toggleFavorite(it) },
            onRestore = { viewModel.toggleArchived(it) },
            onEdit = { calendar ->
                showCalendarSheet = false
                editingCalendar = calendar
                calendarComposerOpen = true
            },
            onCreate = {
                showCalendarSheet = false
                editingCalendar = null
                calendarComposerOpen = true
            },
            showTasks = uiState.showTasks.takeIf { tasksOn },
            onToggleTasks = viewModel::toggleShowTasks,
        )
    }

    if (calendarComposerOpen) {
        val target = editingCalendar
        CalendarEditDialog(
            editing = target,
            isLoading = uiState.isLoading,
            eventCount = uiState.events.count { it.calendarId == target?.id },
            canArchive = uiState.canArchive,
            newColor = nextPaletteColor(uiState.calendars.map { it.color }, DEFAULT_CALENDAR_COLOR),
            onDismiss = {
                calendarComposerOpen = false
                editingCalendar = null
            },
            onSave = { name, color, favorite, archived ->
                viewModel.saveCalendar(name, color, favorite, archived, target?.id)
                calendarComposerOpen = false
                editingCalendar = null
            },
            // The default calendar renames but does not delete, as the default
            // address book does: deleting it only means the next open recreates
            // it.
            onDelete = target?.takeIf { it.id != DEFAULT_CALENDAR_ID }?.let {
                {
                    viewModel.deleteCalendar(it.id)
                    calendarComposerOpen = false
                    editingCalendar = null
                }
            },
        )
    }

    eventComposer?.let { composer ->
        // An event whose calendar was archived from another device keeps that
        // calendar in the picker, so editing it is not a dialog whose save is
        // refused for a field the user cannot reach.
        val composerCalendars = remember(uiState.calendars, composer.draft.calendarId) {
            val active = uiState.orderedCalendars
            val current = uiState.calendars.firstOrNull { it.id == composer.draft.calendarId }
            if (current != null && active.none { it.id == current.id }) active + current else active
        }
        EventDialog(
            initialDraft = composer.draft,
            editing = composer.existingId != null,
            calendars = composerCalendars,
            zone = zone,
            isLoading = uiState.isLoading,
            contacts = uiState.participantContacts,
            onDismiss = { eventComposer = null },
            onSave = { draft ->
                viewModel.saveEvent(draft.toEvent(composer.existingId ?: "", zone), composer.existingId)
                eventComposer = null
            },
            onDelete = composer.existingId?.let {
                {
                    viewModel.deleteEvent(it)
                    eventComposer = null
                }
            },
        )
    }

    uiState.deleteProgress?.let { progress ->
        CalendarProgressDialog(
            title = "Deleting calendar",
            description = "Removing events and calendar data. Keep the app open.",
            current = progress.current,
            total = progress.total,
        )
    }

    uiState.importProgress?.let { progress ->
        CalendarProgressDialog(
            title = "Importing events",
            description = "Each event is written and signed separately. Keep the app open.",
            current = progress.current,
            total = progress.total,
        )
    }
}

/**
 * The period heading, its navigation, and the view switch.
 *
 * The two step arrows sit together rather than either side of the heading, so
 * paging through months is one thumb position instead of a reach across the
 * screen each time, and "Today" sits between them where it reads as the reset
 * it is. It takes the accent only when there is somewhere to go back to, which
 * is the one bit of state this row can usefully carry.
 */
@Composable
private fun CalendarPeriodBar(
    heading: String,
    mode: CalendarMode,
    showingToday: Boolean,
    onShift: (Long) -> Unit,
    onToday: () -> Unit,
    onMode: (CalendarMode) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(36.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = heading,
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.2).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                StepButton(
                    icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "Previous ${mode.label.lowercase()}",
                    onClick = { onShift(-1) },
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .clickable(onClick = onToday)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = "Today",
                        color = if (showingToday) TextMuted else Accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                StepButton(
                    icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Next ${mode.label.lowercase()}",
                    onClick = { onShift(1) },
                )
            }
        }

        // One container with the selection inside it, rather than four separate
        // slabs: the old inactive fill was Panel at half opacity over Background,
        // which is almost no step at all, so nothing read as a group or as chosen.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(Panel)
                .border(1.dp, Line, RoundedCornerShape(9.dp))
                .padding(2.dp),
        ) {
            CalendarMode.entries.forEach { entry ->
                val active = entry == mode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (active) Surface else Color.Transparent)
                        .clickable(enabled = !active) { onMode(entry) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = entry.label,
                        color = if (active) Accent else TextMuted,
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
private fun StepButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = Modifier.size(30.dp)) {
        Icon(icon, contentDescription = contentDescription, tint = TextMuted, modifier = Modifier.size(20.dp))
    }
}

/** What the event composer was opened with, and the object it will write to. */
private data class EventComposerState(
    val draft: EventDraft,
    val existingId: String?,
)

@Composable
private fun MessageBanners(errorMessage: String?, successMessage: String?, onDismiss: () -> Unit) {
    if (errorMessage != null) {
        Banner(text = errorMessage, tint = Danger, icon = Icons.Default.ErrorOutline, onDismiss = onDismiss)
    }
    if (successMessage != null) {
        Banner(text = successMessage, tint = TextPrimary, icon = Icons.Default.CheckCircle, onDismiss = onDismiss)
    }
}

@Composable
private fun Banner(
    text: String,
    tint: androidx.compose.ui.graphics.Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Surface)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = if (tint == Danger) Danger else Accent, modifier = Modifier.size(17.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = text, color = tint, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        IconButton(onClick = onDismiss, modifier = Modifier.size(22.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextMuted, modifier = Modifier.size(13.dp))
        }
    }
}

/**
 * Shown when nothing is in play: either no calendar has been created yet, or
 * every one of them has been archived, which is a different problem with a
 * different way out.
 */
@Composable
private fun EmptyCalendarState(archivedCount: Int, onCreate: () -> Unit, onOpenCalendars: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize().padding(bottom = 60.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(Surface),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.Layers,
                    contentDescription = null,
                    tint = TextMuted.copy(alpha = 0.5f),
                    modifier = Modifier.size(32.dp),
                )
            }
            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = if (archivedCount > 0) "Every calendar is archived" else "No calendars yet",
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (archivedCount > 0) {
                    "Your events are still in the vault. Switch a calendar on to see them, or restore one to use it."
                } else {
                    "Events belong to a calendar, so create one first."
                },
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(modifier = Modifier.height(20.dp))
            if (archivedCount > 0) {
                Button(
                    onClick = onOpenCalendars,
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Default.Layers, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open calendars", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                Spacer(modifier = Modifier.height(10.dp))
                TextButton(onClick = onCreate) {
                    Text("Create a calendar", color = TextMuted, fontSize = 12.sp)
                }
            } else {
                Button(
                    onClick = onCreate,
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Create calendar", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
        }
    }
}

/**
 * Search over every stored event, as a panel under the header.
 *
 * Picking a result moves the calendar to the day it falls on and opens it, so
 * closing the event leaves you looking at the right place rather than back
 * where you started.
 */
@Composable
private fun EventSearchPanel(
    query: String,
    results: List<EventSearchResult>,
    onQueryChange: (String) -> Unit,
    onPick: (EventSearchResult) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().background(Panel.copy(alpha = 0.6f))) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text("Search events", color = TextMuted, fontSize = 13.sp) },
            leadingIcon = {
                Icon(Icons.Default.Search, contentDescription = null, tint = TextMuted, modifier = Modifier.size(17.dp))
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextMuted, modifier = Modifier.size(15.dp))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            colors = formTextFieldColors(),
            textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        )

        if (query.isNotBlank()) {
            if (results.isEmpty()) {
                Text(
                    text = "No events match “${query.trim()}”.",
                    color = TextMuted,
                    fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                    items(results, key = { "${it.event.id}-${it.date}" }) { result ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(result) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(result.color))
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = result.event.title,
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = listOfNotNull(
                                        result.dateLabel,
                                        result.timeLabel,
                                        result.event.location?.takeIf { it.isNotBlank() },
                                    ).joinToString(" · "),
                                    color = TextMuted,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            result.calendarName?.let {
                                Text(
                                    text = it,
                                    color = TextMuted.copy(alpha = 0.7f),
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 80.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = Line)
    }
}
