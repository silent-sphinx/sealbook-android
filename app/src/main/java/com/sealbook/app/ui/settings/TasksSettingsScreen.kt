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
import com.sealbook.app.data.model.DEFAULT_TASK_LIST_ID
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.model.TaskList
import com.sealbook.app.data.task.TaskRules
import com.sealbook.app.data.task.TaskTree
import com.sealbook.app.ui.calendar.CalendarProgressDialog
import com.sealbook.app.ui.contacts.formTextFieldColors
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.TaskExportFile
import com.sealbook.app.viewmodel.TasksViewModel
import com.sealbook.app.viewmodel.TasksViewModelFactory

/**
 * Moving tasks in and out of the vault in the task export file core reads and
 * writes, the same file the web client's Tasks settings make. An import lands
 * in one chosen list, as on the web.
 */
@Composable
fun TasksSettingsScreen(
    session: Session,
    onBack: () -> Unit,
    viewModel: TasksViewModel = viewModel(factory = TasksViewModelFactory(session)),
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    var exportListId by remember { mutableStateOf<String?>(null) }
    var importListId by remember { mutableStateOf(DEFAULT_TASK_LIST_ID) }
    var pendingExport by remember { mutableStateOf<TaskExportFile?>(null) }
    val listRows = remember(uiState.lists) { TaskTree.flatten(TaskTree.lists(uiState.lists)) }

    LaunchedEffect(uiState.lists) {
        if (uiState.lists.none { it.id == importListId }) {
            importListId = uiState.lists.firstOrNull()?.id ?: DEFAULT_TASK_LIST_ID
        }
    }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val data = pendingExport
        if (uri != null && data != null) {
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(data.data.toByteArray(Charsets.UTF_8))
            }
        }
        pendingExport = null
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val content = context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.readBytes().toString(Charsets.UTF_8)
            }
            if (content != null) viewModel.importTasks(content, importListId)
        }
    }

    val exportCount = uiState.tasks.count {
        exportListId == null || TaskRules.resolveListId(it.taskListId) == exportListId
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
                Text("Tasks Settings", color = TextPrimary, style = MaterialTheme.typography.titleLarge)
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
                title = "Export tasks",
                subtitle = "A Sealbook task file, which the web client and this app both import. " +
                    "The file leaves the vault unencrypted, so keep it somewhere you trust.",
            ) {
                ListPicker(
                    label = "List",
                    lists = listRows,
                    allLabel = "All lists",
                    selected = exportListId,
                    onSelect = { exportListId = it },
                )
                Button(
                    onClick = {
                        val data = viewModel.exportTasks(exportListId)
                        pendingExport = data
                        saveLauncher.launch(data.filename)
                    },
                    enabled = exportCount > 0,
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                ) {
                    Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Export & save", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                if (exportCount == 0) {
                    Text("There are no tasks to export here yet.", color = TextMuted, fontSize = 11.sp)
                }
            }

            VaultSettingsCard(
                title = "Import tasks",
                subtitle = "Read a Sealbook task file, or a JSON list of tasks, into the chosen list. " +
                    "Subtasks stay under their parents.",
            ) {
                ListPicker(
                    label = "Import into",
                    lists = listRows,
                    allLabel = null,
                    selected = importListId,
                    onSelect = { it?.let { id -> importListId = id } },
                )
                OutlinedButton(
                    onClick = { openLauncher.launch(arrayOf("application/json", "*/*")) },
                    enabled = !uiState.saving && uiState.lists.any { it.id == importListId },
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
            title = "Importing tasks",
            description = "Each task is written and signed separately. Keep the app open.",
            current = progress.current,
            total = progress.total,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListPicker(
    label: String,
    lists: List<TaskTree.Node<TaskList>>,
    allLabel: String?,
    selected: String?,
    onSelect: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
        OutlinedTextField(
            value = lists.firstOrNull { it.item.id == selected }?.item?.name ?: allLabel ?: "Select a list",
            onValueChange = {},
            readOnly = true,
            label = { Text(label, fontSize = 11.sp) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            colors = formTextFieldColors(),
            textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (allLabel != null) {
                DropdownMenuItem(
                    text = { Text(allLabel, color = TextPrimary) },
                    onClick = {
                        onSelect(null)
                        open = false
                    },
                )
            }
            lists.forEach { node ->
                DropdownMenuItem(
                    text = { Text("${"  ".repeat(node.depth)}${node.item.name}", color = TextPrimary) },
                    onClick = {
                        onSelect(node.item.id)
                        open = false
                    },
                )
            }
        }
    }
}
