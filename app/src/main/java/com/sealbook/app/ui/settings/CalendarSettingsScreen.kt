package com.sealbook.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.calendar.CalendarTime
import com.sealbook.app.data.calendar.IcsEngine
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.calendar.CalendarProgressDialog
import com.sealbook.app.ui.contacts.formTextFieldColors
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.CalendarViewModel
import com.sealbook.app.viewmodel.CalendarViewModelFactory

/**
 * Moving a calendar in and out of the vault.
 *
 * Import and export both happen on this device: an `.ics` file is parsed here
 * and each event written as its own sealed object, and an export is assembled
 * from already-decrypted events. The server sees neither — it only ever handles
 * the ciphertext of the individual writes.
 */
@Composable
fun CalendarSettingsScreen(
    session: Session,
    onBack: () -> Unit,
    viewModel: CalendarViewModel = viewModel(factory = CalendarViewModelFactory(session)),
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val zone = remember { CalendarTime.deviceZone() }

    var parsed by remember { mutableStateOf<List<IcsEngine.EventDraft>>(emptyList()) }
    var importFileName by remember { mutableStateOf<String?>(null) }
    var importNotes by remember { mutableStateOf("") }
    var targetCalendarId by remember { mutableStateOf<String?>(null) }
    var newCalendarName by remember { mutableStateOf("") }

    var exportFormat by remember { mutableStateOf("ics") }
    var exportCalendarId by remember { mutableStateOf(CalendarViewModel.ALL_CALENDARS) }

    // Default the import target to the first calendar once the vault has
    // loaded, so the common case needs no choice at all. A target that has since
    // been deleted or archived elsewhere is replaced rather than imported into.
    LaunchedEffect(uiState.calendars) {
        if (uiState.orderedCalendars.none { it.id == targetCalendarId }) {
            targetCalendarId = uiState.orderedCalendars.firstOrNull()?.id
        }
    }

    /** Reads [uri] into [parsed] for review, or returns why it cannot be imported. */
    fun readImport(uri: android.net.Uri): String? {
        parsed = emptyList()
        val size = getFileSizeFromUri(context, uri)
        if (size != null && size > CalendarViewModel.MAX_IMPORT_BYTES) {
            return "Calendar files must be 5 MB or smaller."
        }
        val name = getFileNameFromUri(context, uri)
        val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            ?: return "The file could not be opened."
        if (text.toByteArray(Charsets.UTF_8).size > CalendarViewModel.MAX_IMPORT_BYTES) {
            return "Calendar files must be 5 MB or smaller."
        }
        val read = IcsEngine.readImport(text, zone)
        val events = read.events
        return when {
            events.isEmpty() ->
                "No calendar events could be read from “$name”. It must be a valid .ics or Sealbook .json file."

            events.size > CalendarViewModel.MAX_IMPORTED_EVENTS ->
                "Calendar files may contain at most ${CalendarViewModel.MAX_IMPORTED_EVENTS} events."

            else -> {
                importFileName = name
                parsed = events
                importNotes = listOfNotNull(
                    read.skipped.takeIf { it > 0 }?.let { "$it could not be read and will be skipped." },
                    read.droppedRules.takeIf { it > 0 }?.let {
                        "$it repeat${if (it == 1) "s" else ""} by a rule that is not supported, " +
                            "so ${if (it == 1) "it" else "they"} will be imported once."
                    },
                ).joinToString(" ")
                null
            }
        }
    }

    val exportCount = uiState.events.count {
        exportCalendarId == CalendarViewModel.ALL_CALENDARS || it.calendarId == exportCalendarId
    }

    Scaffold(
        containerColor = Background,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .background(Background)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                }
                Text("Calendar", color = TextPrimary, style = MaterialTheme.typography.titleLarge)
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            uiState.errorMessage?.let {
                VaultSettingsNotice(message = it, tone = Danger, onDismiss = viewModel::clearMessages)
            }
            uiState.successMessage?.let {
                VaultSettingsNotice(message = it, tone = Success, onDismiss = viewModel::clearMessages)
            }

            VaultSettingsCard(
                title = "Time zone",
                subtitle = "New events are composed in this device's time zone and stored as an instant, so they " +
                    "keep their wall-clock time on every paired client.",
            ) {
                Text(zone.id, color = TextPrimary, fontSize = 13.sp)
            }

            ImportCard(
                noun = "events",
                sources = "an iCalendar file (.ics) or a Sealbook JSON export (.json)",
                mimeTypes = arrayOf("text/calendar", "application/json", "*/*"),
                enabled = !uiState.isLoading,
                onFile = ::readImport,
                targets = {
                    if (uiState.orderedCalendars.isEmpty()) {
                        OutlinedTextField(
                            value = newCalendarName,
                            onValueChange = { newCalendarName = it },
                            label = { Text("New calendar name", fontSize = 11.sp) },
                            placeholder = { Text("Imported", color = TextMuted, fontSize = 13.sp) },
                            singleLine = true,
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                            colors = formTextFieldColors(),
                            textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "You have no calendar in use, so one will be created for these events.",
                            color = TextMuted,
                            fontSize = 11.sp,
                        )
                    } else {
                        SettingsDropdown<String?>(
                            label = "Import into",
                            options = uiState.orderedCalendars.map { DropdownOption(it.id, it.name) },
                            selected = targetCalendarId,
                            onSelect = { targetCalendarId = it },
                            placeholder = "Select a calendar",
                        )
                    }
                },
                review = {
                    if (parsed.isNotEmpty()) {
                        ImportReview(
                            title = "${parsed.size} event${if (parsed.size == 1) "" else "s"} found",
                            subtitle = listOf("Read from “${importFileName ?: "file"}”.", importNotes)
                                .filter { it.isNotEmpty() }
                                .joinToString(" "),
                        ) {
                            ImportReviewActions(
                                confirmLabel = "Import ${parsed.size} event${if (parsed.size == 1) "" else "s"}",
                                confirmEnabled = !uiState.isLoading &&
                                    (uiState.orderedCalendars.isEmpty() || targetCalendarId != null),
                                onCancel = {
                                    parsed = emptyList()
                                    importFileName = null
                                },
                                onConfirm = {
                                    viewModel.importEvents(
                                        drafts = parsed,
                                        targetCalendarId = if (uiState.orderedCalendars.isEmpty()) null else targetCalendarId,
                                        newCalendarName = newCalendarName,
                                    )
                                    parsed = emptyList()
                                    importFileName = null
                                },
                            )
                        }
                    }
                },
            )

            ExportCard(
                noun = "events",
                available = exportCount,
                onExport = {
                    val result = viewModel.exportEvents(exportFormat, exportCalendarId)
                    ExportFile(result.filename, result.mimeType, result.data)
                },
                choices = {
                    SettingsDropdown(
                        label = "Export from",
                        options = listOf(DropdownOption(CalendarViewModel.ALL_CALENDARS, "All calendars")) +
                            (uiState.orderedCalendars + uiState.archivedCalendars).map { calendar ->
                                DropdownOption(
                                    calendar.id,
                                    if (calendar.archived) "${calendar.name} (archived)" else calendar.name,
                                )
                            },
                        selected = exportCalendarId,
                        onSelect = { exportCalendarId = it },
                    )
                    SettingsDropdown(
                        label = "Format",
                        options = listOf(
                            DropdownOption("ics", "iCalendar (.ics)"),
                            DropdownOption("json", "Sealbook JSON (.json)"),
                        ),
                        selected = exportFormat,
                        onSelect = { exportFormat = it },
                    )
                },
            )

            Spacer(modifier = Modifier.height(8.dp))
        }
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
