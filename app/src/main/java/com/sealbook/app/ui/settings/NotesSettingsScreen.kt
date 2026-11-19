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
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.model.ALL_NOTEBOOKS
import com.sealbook.app.data.model.DEFAULT_NOTEBOOK_ID
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.note.NoteExport
import com.sealbook.app.data.note.NoteSerialization
import com.sealbook.app.ui.calendar.CalendarProgressDialog
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.NotesViewModel
import com.sealbook.app.viewmodel.NotesViewModelFactory

/**
 * Moving notes in and out of the vault, mirroring the web client's Notes
 * settings page. Import parses the file on this device and writes each note as
 * its own sealed object; export assembles a bundle from already-decrypted
 * notes. The server only ever sees the ciphertext of the individual writes.
 */
@Composable
fun NotesSettingsScreen(
    session: Session,
    onBack: () -> Unit,
    viewModel: NotesViewModel = viewModel(factory = NotesViewModelFactory(session)),
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    var importTarget by remember { mutableStateOf(DEFAULT_NOTEBOOK_ID) }
    var exportFormat by remember { mutableStateOf(NoteExport.Format.MARKDOWN) }
    var exportNotebookId by remember { mutableStateOf(ALL_NOTEBOOKS) }

    // Default the import target to the first notebook once the vault has loaded,
    // so the common case needs no choice at all.
    LaunchedEffect(uiState.notebooks) {
        if (uiState.notebooks.none { it.id == importTarget }) {
            importTarget = uiState.notebooks.firstOrNull()?.id ?: DEFAULT_NOTEBOOK_ID
        }
    }

    val exportCount = uiState.notes.count {
        exportNotebookId == ALL_NOTEBOOKS || NoteSerialization.resolveNotebookId(it.notebookId) == exportNotebookId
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
                Text("Notes", color = TextPrimary, style = MaterialTheme.typography.titleLarge)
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

            ImportCard(
                noun = "notes",
                sources = "a Markdown bundle (.md) or a Sealbook JSON export (.json)",
                mimeTypes = arrayOf("text/markdown", "text/plain", "application/json", "*/*"),
                enabled = !uiState.isLoading && uiState.notebooks.any { it.id == importTarget },
                onFile = { uri ->
                    val content = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                    if (content == null) {
                        "The file could not be opened."
                    } else {
                        viewModel.importNotes(getFileNameFromUri(context, uri), content, importTarget)
                        null
                    }
                },
                targets = {
                    SettingsDropdown(
                        label = "Import into",
                        options = uiState.notebooks.map { DropdownOption(it.id, it.name) },
                        selected = importTarget,
                        onSelect = { importTarget = it },
                        placeholder = "Select a notebook",
                    )
                },
            )

            ExportCard(
                noun = "notes",
                available = exportCount,
                onExport = {
                    val data = viewModel.exportNotes(exportFormat, exportNotebookId.takeIf { it != ALL_NOTEBOOKS })
                    ExportFile(data.filename, data.mime, data.data)
                },
                choices = {
                    SettingsDropdown(
                        label = "Export from",
                        options = listOf(DropdownOption(ALL_NOTEBOOKS, "All notebooks")) +
                            uiState.notebooks.map { DropdownOption(it.id, it.name) },
                        selected = exportNotebookId,
                        onSelect = { exportNotebookId = it },
                    )
                    SettingsDropdown(
                        label = "Format",
                        options = listOf(
                            DropdownOption(NoteExport.Format.MARKDOWN, "Markdown (.md)"),
                            DropdownOption(NoteExport.Format.JSON, "Sealbook JSON (.json)"),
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
            title = "Importing notes",
            description = "Each note is written and signed separately. Keep the app open.",
            current = progress.current,
            total = progress.total,
        )
    }
}
