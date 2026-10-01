package com.sealbook.app.ui.calendar

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.calendar.CalendarTime
import com.sealbook.app.data.calendar.EventSpans
import com.sealbook.app.data.model.Calendar
import com.sealbook.app.data.model.CalendarEvent
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.components.SealbookTab
import com.sealbook.app.ui.components.SealbookTabBar
import com.sealbook.app.ui.contacts.formTextFieldColors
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
    onNavigateContacts: () -> Unit,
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

    val visibleEvents = uiState.visibleEvents
    val days = remember(anchorMonth) { monthGridDays(anchorMonth) }
    val week = remember(selected) { weekDays(selected) }

    // Each mode expands repeat rules over just the window it draws, so the year
    // view does not pay for a month view and vice versa.
    val window = remember(mode, days, week, selected, anchorMonth, visibleEvents, zone) {
        val (from, to) = when (mode) {
            CalendarMode.DAY -> selected to selected
            CalendarMode.WEEK -> week.first() to week.last()
            CalendarMode.MONTH -> days.first() to days.last()
            CalendarMode.YEAR -> LocalDate.of(anchorMonth.year, 1, 1) to LocalDate.of(anchorMonth.year, 12, 31)
        }
        EventSpans.inWindow(visibleEvents, from, to, zone)
    }

    val searchResults = remember(searchQuery, uiState.events, uiState.calendars, today, zone) {
        searchEvents(uiState.events, uiState.calendars, searchQuery, today, zone)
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
            Column(modifier = Modifier.fillMaxWidth().background(Background).statusBarsPadding()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(Accent.copy(alpha = 0.6f), Accent, Accent.copy(alpha = 0.6f))
                            )
                        )
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Calendar",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            letterSpacing = (-0.3).sp,
                        )
                        Text(
                            text = "@${session.state.username}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                        )
                    }

                    IconButton(onClick = { showSearch = !showSearch }, modifier = Modifier.size(38.dp)) {
                        Icon(
                            if (showSearch) Icons.Default.Close else Icons.Default.Search,
                            contentDescription = if (showSearch) "Close search" else "Search events",
                            tint = TextMuted,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    IconButton(onClick = { showCalendarSheet = true }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Default.Layers, contentDescription = "Calendars", tint = TextMuted, modifier = Modifier.size(19.dp))
                    }
                    IconButton(onClick = { viewModel.loadVault() }, modifier = Modifier.size(38.dp)) {
                        if (uiState.isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(17.dp), color = Accent, strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh vault", tint = TextMuted, modifier = Modifier.size(19.dp))
                        }
                    }
                    IconButton(onClick = onSettings, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings", tint = TextMuted, modifier = Modifier.size(19.dp))
                    }
                    Button(
                        onClick = onLock,
                        colors = ButtonDefaults.buttonColors(containerColor = Surface, contentColor = TextPrimary),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp),
                    ) {
                        Text("Lock", fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                }

                // Period navigation and the view switch.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { shiftView(-1) }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = "Previous ${mode.label.lowercase()}",
                            tint = TextMuted,
                        )
                    }
                    Text(
                        text = heading,
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 2.dp),
                    )
                    IconButton(onClick = { shiftView(1) }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Next ${mode.label.lowercase()}",
                            tint = TextMuted,
                        )
                    }
                    TextButton(
                        onClick = {
                            anchorMonth = today.withDayOfMonth(1)
                            selected = today
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text("Today", color = TextMuted, fontSize = 11.sp)
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 10.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CalendarMode.entries.forEach { entry ->
                        val active = entry == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) Surface else Panel.copy(alpha = 0.5f))
                                .clickable { mode = entry }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = entry.label,
                                color = if (active) TextPrimary else TextMuted,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                            )
                        }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = Line)
            }
        },
        bottomBar = {
            SealbookTabBar(
                current = SealbookTab.CALENDAR,
                onSelect = { tab -> if (tab == SealbookTab.CONTACTS) onNavigateContacts() },
            )
        },
        floatingActionButton = {
            if (uiState.calendars.isNotEmpty()) {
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

            MessageBanners(
                errorMessage = uiState.errorMessage,
                successMessage = uiState.successMessage,
                onDismiss = { viewModel.clearMessages() },
            )

            if (uiState.calendars.isEmpty() && !uiState.isLoading) {
                EmptyCalendarState(onCreate = { editingCalendar = null; calendarComposerOpen = true })
            } else {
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
                        onAddEvent = { openNewEvent(it) },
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

    if (showCalendarSheet) {
        CalendarListSheet(
            calendars = uiState.orderedCalendars,
            hiddenCalendarIds = uiState.hiddenCalendarIds,
            eventCounts = uiState.events.groupingBy { it.calendarId ?: "" }.eachCount(),
            onDismiss = { showCalendarSheet = false },
            onToggleVisibility = { viewModel.toggleCalendarVisibility(it) },
            onShowAll = { viewModel.showAllCalendars() },
            onToggleFavorite = { viewModel.toggleFavorite(it) },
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
        )
    }

    if (calendarComposerOpen) {
        val target = editingCalendar
        CalendarEditDialog(
            editing = target,
            isLoading = uiState.isLoading,
            eventCount = uiState.events.count { it.calendarId == target?.id },
            onDismiss = {
                calendarComposerOpen = false
                editingCalendar = null
            },
            onSave = { name, color, favorite ->
                viewModel.saveCalendar(name, color, favorite, target?.id)
                calendarComposerOpen = false
                editingCalendar = null
            },
            onDelete = target?.let {
                {
                    viewModel.deleteCalendar(it.id)
                    calendarComposerOpen = false
                    editingCalendar = null
                }
            },
        )
    }

    eventComposer?.let { composer ->
        EventDialog(
            initialDraft = composer.draft,
            editing = composer.existingId != null,
            calendars = uiState.orderedCalendars,
            zone = zone,
            isLoading = uiState.isLoading,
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

@Composable
private fun EmptyCalendarState(onCreate: () -> Unit) {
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
            Text("No calendars yet", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "Events belong to a calendar, so create one first.",
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(modifier = Modifier.height(20.dp))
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
