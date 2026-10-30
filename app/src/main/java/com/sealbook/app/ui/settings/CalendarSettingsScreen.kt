package com.sealbook.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.calendar.CalendarTime
import com.sealbook.app.data.calendar.IcsEngine
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.calendar.CalendarProgressDialog
import com.sealbook.app.ui.contacts.formTextFieldColors
import com.sealbook.app.ui.contacts.getFileNameFromUri
import com.sealbook.app.ui.contacts.getFileSizeFromUri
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
@OptIn(ExperimentalMaterial3Api::class)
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
    var importError by remember { mutableStateOf<String?>(null) }
    var targetCalendarId by remember { mutableStateOf<String?>(null) }
    var newCalendarName by remember { mutableStateOf("") }
    var targetMenu by remember { mutableStateOf(false) }

    var exportFormat by remember { mutableStateOf("ics") }
    var exportCalendarId by remember { mutableStateOf(CalendarViewModel.ALL_CALENDARS) }
    var exportMenu by remember { mutableStateOf(false) }
    var formatMenu by remember { mutableStateOf(false) }

    // Default the import target to the first calendar once the vault has
    // loaded, so the common case needs no choice at all. A target that has since
    // been deleted or archived elsewhere is replaced rather than imported into.
    LaunchedEffect(uiState.calendars) {
        if (uiState.orderedCalendars.none { it.id == targetCalendarId }) {
            targetCalendarId = uiState.orderedCalendars.firstOrNull()?.id
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        importError = null
        parsed = emptyList()
        try {
            val size = getFileSizeFromUri(context, uri)
            if (size != null && size > CalendarViewModel.MAX_IMPORT_BYTES) {
                importError = "Calendar files must be 5 MB or smaller."
                return@rememberLauncherForActivityResult
            }
            val name = getFileNameFromUri(context, uri)
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
            if (text.toByteArray(Charsets.UTF_8).size > CalendarViewModel.MAX_IMPORT_BYTES) {
                importError = "Calendar files must be 5 MB or smaller."
                return@rememberLauncherForActivityResult
            }
            val read = IcsEngine.readImport(text, zone)
            val events = read.events
            when {
                events.isEmpty() ->
                    importError = "No calendar events could be read from “$name”. " +
                        "It must be a valid .ics or Sealbook .json file."

                events.size > CalendarViewModel.MAX_IMPORTED_EVENTS ->
                    importError = "Calendar files may contain at most ${CalendarViewModel.MAX_IMPORTED_EVENTS} events."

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
                }
            }
        } catch (t: Throwable) {
            importError = "Failed to read file: ${t.message}"
        }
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
                Text("Calendar Settings", color = TextPrimary, style = MaterialTheme.typography.titleLarge)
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
                Text(it, color = Danger, fontSize = 12.sp)
            }
            uiState.successMessage?.let {
                Text(it, color = Accent, fontSize = 12.sp)
            }

            SettingsCard(title = "Time zone", description = null) {
                Text(zone.id, color = TextPrimary, fontSize = 13.sp)
                Text(
                    "New events are composed in this device's time zone and stored as an instant, so they keep " +
                        "their wall-clock time on every paired client.",
                    color = TextMuted,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            SettingsCard(title = "Import events", description = "Read an .ics calendar or a Sealbook JSON export.") {
                OutlinedButton(
                    onClick = { picker.launch("*/*") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Line),
                ) {
                    Icon(Icons.Default.FileUpload, contentDescription = null, tint = Accent, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Choose a file", color = TextPrimary, fontSize = 13.sp)
                }

                importError?.let {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(it, color = Danger, fontSize = 12.sp)
                }

                if (parsed.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "${parsed.size} event${if (parsed.size == 1) "" else "s"} read from " +
                            "“${importFileName ?: "file"}”.",
                        color = TextPrimary,
                        fontSize = 12.sp,
                    )
                    if (importNotes.isNotEmpty()) {
                        Text(importNotes, color = TextMuted, fontSize = 12.sp)
                    }
                    Spacer(modifier = Modifier.height(10.dp))

                    if (uiState.orderedCalendars.isEmpty()) {
                        OutlinedTextField(
                            value = newCalendarName,
                            onValueChange = { newCalendarName = it },
                            label = { Text("New calendar name", fontSize = 11.sp) },
                            placeholder = { Text("Imported", color = TextMuted, fontSize = 13.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            colors = formTextFieldColors(),
                            textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "You have no calendar in use, so one will be created for these events.",
                            color = TextMuted,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    } else {
                        ExposedDropdownMenuBox(expanded = targetMenu, onExpandedChange = { targetMenu = it }) {
                            OutlinedTextField(
                                value = uiState.calendars.firstOrNull { it.id == targetCalendarId }?.name
                                    ?: "Select a calendar",
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Import into", fontSize = 11.sp) },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = targetMenu) },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                colors = formTextFieldColors(),
                                textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                                modifier = Modifier
                                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth(),
                            )
                            ExposedDropdownMenu(expanded = targetMenu, onDismissRequest = { targetMenu = false }) {
                                uiState.orderedCalendars.forEach { calendar ->
                                    DropdownMenuItem(
                                        text = { Text(calendar.name, color = TextPrimary) },
                                        onClick = {
                                            targetCalendarId = calendar.id
                                            targetMenu = false
                                        },
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = {
                            viewModel.importEvents(
                                drafts = parsed,
                                targetCalendarId = if (uiState.orderedCalendars.isEmpty()) null else targetCalendarId,
                                newCalendarName = newCalendarName,
                            )
                            parsed = emptyList()
                            importFileName = null
                        },
                        enabled = !uiState.isLoading &&
                            (uiState.orderedCalendars.isEmpty() || targetCalendarId != null),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                    ) {
                        Text(
                            "Import ${parsed.size} event${if (parsed.size == 1) "" else "s"}",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                        )
                    }
                }
            }

            SettingsCard(
                title = "Export events",
                description = "Hand a copy to another app. The file leaves the vault unencrypted, so send it somewhere you trust.",
            ) {
                ExposedDropdownMenuBox(expanded = exportMenu, onExpandedChange = { exportMenu = it }) {
                    OutlinedTextField(
                        value = if (exportCalendarId == CalendarViewModel.ALL_CALENDARS) {
                            "All calendars"
                        } else {
                            uiState.calendars.firstOrNull { it.id == exportCalendarId }?.name ?: "All calendars"
                        },
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Calendar", fontSize = 11.sp) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = exportMenu) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = formTextFieldColors(),
                        textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                    )
                    ExposedDropdownMenu(expanded = exportMenu, onDismissRequest = { exportMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("All calendars", color = TextPrimary) },
                            onClick = {
                                exportCalendarId = CalendarViewModel.ALL_CALENDARS
                                exportMenu = false
                            },
                        )
                        (uiState.orderedCalendars + uiState.archivedCalendars).forEach { calendar ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (calendar.archived) "${calendar.name} (archived)" else calendar.name,
                                        color = TextPrimary,
                                    )
                                },
                                onClick = {
                                    exportCalendarId = calendar.id
                                    exportMenu = false
                                },
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                ExposedDropdownMenuBox(expanded = formatMenu, onExpandedChange = { formatMenu = it }) {
                    OutlinedTextField(
                        value = if (exportFormat == "ics") "iCalendar (.ics)" else "Sealbook JSON (.json)",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Format", fontSize = 11.sp) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = formatMenu) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = formTextFieldColors(),
                        textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                    )
                    ExposedDropdownMenu(expanded = formatMenu, onDismissRequest = { formatMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("iCalendar (.ics)", color = TextPrimary) },
                            onClick = { exportFormat = "ics"; formatMenu = false },
                        )
                        DropdownMenuItem(
                            text = { Text("Sealbook JSON (.json)", color = TextPrimary) },
                            onClick = { exportFormat = "json"; formatMenu = false },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = {
                        val result = viewModel.exportEvents(exportFormat, exportCalendarId)
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = result.mimeType
                            putExtra(Intent.EXTRA_SUBJECT, result.filename)
                            putExtra(Intent.EXTRA_TEXT, result.data)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Export calendar"))
                    },
                    enabled = uiState.events.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Export & share", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }

                if (uiState.events.isEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("There are no events to export yet.", color = TextMuted, fontSize = 11.sp)
                }
            }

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

@Composable
private fun SettingsCard(title: String, description: String?, content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = Panel),
        border = androidx.compose.foundation.BorderStroke(1.dp, Line),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, color = TextPrimary, style = MaterialTheme.typography.titleMedium)
            if (description != null) {
                Text(
                    description,
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
                )
            } else {
                Spacer(modifier = Modifier.height(8.dp))
            }
            content()
        }
    }
}
