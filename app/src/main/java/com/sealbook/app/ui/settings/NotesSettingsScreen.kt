package com.sealbook.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.model.ALL_NOTEBOOKS
import com.sealbook.app.data.model.DEFAULT_NOTEBOOK_ID
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.note.NoteExport
import com.sealbook.app.ui.calendar.CalendarProgressDialog
import com.sealbook.app.ui.contacts.formTextFieldColors
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.NotesViewModel
import com.sealbook.app.viewmodel.NotesViewModelFactory

/**
 * Moving notes in and out of the vault, mirroring the web client's Notes
 * settings page. Import parses the file on this device and writes each note as
 * its own sealed object; export assembles a bundle from already-decrypted
 * notes. The server only ever sees the ciphertext of the individual writes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesSettingsScreen(
    session: Session,
    onBack: () -> Unit,
    viewModel: NotesViewModel = viewModel(factory = NotesViewModelFactory(session)),
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    var importTarget by remember { mutableStateOf(DEFAULT_NOTEBOOK_ID) }
    var importMenu by remember { mutableStateOf(false) }

    var exportFormat by remember { mutableStateOf(NoteExport.Format.MARKDOWN) }
    var exportNotebookId by remember { mutableStateOf(ALL_NOTEBOOKS) }
    var exportMenu by remember { mutableStateOf(false) }
    var formatMenu by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<NoteExport.ExportData?>(null) }

    // Default the import target to the first notebook once the vault has loaded,
    // so the common case needs no choice at all.
    LaunchedEffect(uiState.notebooks) {
        if (uiState.notebooks.none { it.id == importTarget }) {
            importTarget = uiState.notebooks.firstOrNull()?.id ?: DEFAULT_NOTEBOOK_ID
        }
    }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val data = pendingExport
        if (uri != null && data != null) {
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(data.data.toByteArray(Charsets.UTF_8))
            }
        }
        pendingExport = null
    }

    val openLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "import.md"
            val content = context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.readBytes().toString(Charsets.UTF_8)
            }
            if (content != null) viewModel.importNotes(name, content, importTarget)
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
                Text("Notes Settings", color = TextPrimary, style = MaterialTheme.typography.titleLarge)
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
                title = "Export notes",
                subtitle = "Markdown reads back into the web client; JSON is a lossless backup. " +
                    "The file leaves the vault unencrypted, so keep it somewhere you trust.",
            ) {
                ExposedDropdownMenuBox(expanded = exportMenu, onExpandedChange = { exportMenu = it }) {
                    OutlinedTextField(
                        value = if (exportNotebookId == ALL_NOTEBOOKS) {
                            "All notebooks"
                        } else {
                            uiState.notebooks.firstOrNull { it.id == exportNotebookId }?.name ?: "All notebooks"
                        },
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Notebook", fontSize = 11.sp) },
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
                            text = { Text("All notebooks", color = TextPrimary) },
                            onClick = { exportNotebookId = ALL_NOTEBOOKS; exportMenu = false },
                        )
                        uiState.notebooks.forEach { notebook ->
                            DropdownMenuItem(
                                text = { Text(notebook.name, color = TextPrimary) },
                                onClick = { exportNotebookId = notebook.id; exportMenu = false },
                            )
                        }
                    }
                }

                ExposedDropdownMenuBox(expanded = formatMenu, onExpandedChange = { formatMenu = it }) {
                    OutlinedTextField(
                        value = if (exportFormat == NoteExport.Format.MARKDOWN) "Markdown (.md)" else "Sealbook JSON (.json)",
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
                            text = { Text("Markdown (.md)", color = TextPrimary) },
                            onClick = { exportFormat = NoteExport.Format.MARKDOWN; formatMenu = false },
                        )
                        DropdownMenuItem(
                            text = { Text("Sealbook JSON (.json)", color = TextPrimary) },
                            onClick = { exportFormat = NoteExport.Format.JSON; formatMenu = false },
                        )
                    }
                }

                Button(
                    onClick = {
                        val notebookId = exportNotebookId.takeIf { it != ALL_NOTEBOOKS }
                        val data = viewModel.exportNotes(exportFormat, notebookId)
                        pendingExport = data
                        saveLauncher.launch(data.filename)
                    },
                    enabled = uiState.notes.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                ) {
                    Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Export & save", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }

                if (uiState.notes.isEmpty()) {
                    Text("There are no notes to export yet.", color = TextMuted, fontSize = 11.sp)
                }
            }

            VaultSettingsCard(
                title = "Import notes",
                subtitle = "Read a Markdown bundle or a Sealbook JSON export into the chosen notebook.",
            ) {
                ExposedDropdownMenuBox(expanded = importMenu, onExpandedChange = { importMenu = it }) {
                    OutlinedTextField(
                        value = uiState.notebooks.firstOrNull { it.id == importTarget }?.name ?: "Select a notebook",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Import into", fontSize = 11.sp) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = importMenu) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = formTextFieldColors(),
                        textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                    )
                    ExposedDropdownMenu(expanded = importMenu, onDismissRequest = { importMenu = false }) {
                        uiState.notebooks.forEach { notebook ->
                            DropdownMenuItem(
                                text = { Text(notebook.name, color = TextPrimary) },
                                onClick = { importTarget = notebook.id; importMenu = false },
                            )
                        }
                    }
                }

                OutlinedButton(
                    onClick = { openLauncher.launch(arrayOf("text/markdown", "text/plain", "application/json", "*/*")) },
                    enabled = !uiState.isLoading && uiState.notebooks.any { it.id == importTarget },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Line),
                ) {
                    Icon(Icons.Default.FileUpload, contentDescription = null, tint = Accent, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Choose a file", color = TextPrimary, fontSize = 13.sp)
                }
            }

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
