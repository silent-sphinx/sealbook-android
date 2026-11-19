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
import com.sealbook.app.data.model.DEFAULT_TASK_LIST_ID
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.task.TaskRules
import com.sealbook.app.data.task.TaskTree
import com.sealbook.app.ui.calendar.CalendarProgressDialog
import com.sealbook.app.ui.theme.*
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
    val listOptions = remember(uiState.lists) {
        TaskTree.flatten(TaskTree.lists(uiState.lists)).map { DropdownOption(it.item.id, it.item.name, it.depth) }
    }

    LaunchedEffect(uiState.lists) {
        if (uiState.lists.none { it.id == importListId }) {
            importListId = uiState.lists.firstOrNull()?.id ?: DEFAULT_TASK_LIST_ID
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
                Text("Tasks", color = TextPrimary, style = MaterialTheme.typography.titleLarge)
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
                noun = "tasks",
                sources = "a Sealbook task file or a JSON list of tasks (.json). Subtasks stay under their parents",
                mimeTypes = arrayOf("application/json", "*/*"),
                enabled = !uiState.saving && uiState.lists.any { it.id == importListId },
                onFile = { uri ->
                    val content = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                    if (content == null) {
                        "The file could not be opened."
                    } else {
                        viewModel.importTasks(content, importListId)
                        null
                    }
                },
                targets = {
                    SettingsDropdown(
                        label = "Import into",
                        options = listOptions,
                        selected = importListId,
                        onSelect = { importListId = it },
                        placeholder = "Select a list",
                    )
                },
            )

            ExportCard(
                noun = "tasks",
                available = exportCount,
                onExport = {
                    val data = viewModel.exportTasks(exportListId)
                    ExportFile(data.filename, "application/json", data.data)
                },
                choices = {
                    SettingsDropdown<String?>(
                        label = "Export from",
                        options = listOf(DropdownOption<String?>(null, "All lists")) + listOptions,
                        selected = exportListId,
                        onSelect = { exportListId = it },
                    )
                    SettingsDropdown(
                        label = "Format",
                        options = listOf(DropdownOption(Unit, "Sealbook task file (.json)")),
                        selected = Unit,
                        onSelect = {},
                    )
                },
            )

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
