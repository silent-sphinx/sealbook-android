package com.sealbook.app.ui.tasks

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sealbook.app.data.model.Session
import com.sealbook.app.data.model.Task
import com.sealbook.app.data.model.TaskList
import com.sealbook.app.data.model.TaskScope
import com.sealbook.app.data.task.TaskRules
import com.sealbook.app.data.task.TaskTime
import com.sealbook.app.data.task.TaskTree
import com.sealbook.app.ui.bookmarks.BookmarkBanner
import com.sealbook.app.ui.bookmarks.bookmarkFieldColors
import com.sealbook.app.ui.components.SealbookLockButton
import com.sealbook.app.ui.components.SealbookRefreshAction
import com.sealbook.app.ui.components.SealbookTab
import com.sealbook.app.ui.components.SealbookTabBar
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.ui.components.SealbookTopBarAction
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.TasksViewModel
import com.sealbook.app.viewmodel.TasksViewModelFactory
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.delay

/**
 * The tasks screen: the four views across lists and each list's own tree.
 *
 * The same chrome as the other screens. A list shows its tree with subtasks
 * folded until opened; a view across lists, or a search, shows every match.
 * Moving a task is an action on its row rather than a drag.
 */
@Composable
fun TasksScreen(
    session: Session,
    onLock: () -> Unit,
    onSettings: () -> Unit,
    onNavigateTab: (SealbookTab) -> Unit,
    viewModel: TasksViewModel = viewModel(factory = TasksViewModelFactory(session)),
) {
    val uiState by viewModel.uiState.collectAsState()
    val zone = remember { ZoneId.systemDefault() }
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        // Today and overdue move with the clock, not only with a write.
        while (true) {
            delay(60_000)
            now = Instant.now()
        }
    }

    var showSearch by remember { mutableStateOf(false) }
    var showLists by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf<Task?>(null) }
    var deleting by remember { mutableStateOf<Task?>(null) }

    val rows = remember(uiState.tasks, uiState.scope, uiState.searchQuery, uiState.expanded, now) {
        TaskTree.rows(uiState.tasks, uiState.scope, uiState.searchQuery, uiState.expanded, now, zone)
    }
    val counts = remember(uiState.tasks) { TaskTree.childCounts(uiState.tasks) }
    val smartScope = TaskScope.from(uiState.scope) != null

    Scaffold(
        containerColor = Background,
        topBar = {
            SealbookTopBar(
                title = "Tasks",
                offline = session.offline,
                actions = {
                    SealbookTopBarAction(
                        icon = Icons.Default.Search,
                        contentDescription = "Search tasks",
                        onClick = {
                            showSearch = !showSearch
                            if (!showSearch) viewModel.setSearchQuery("")
                        },
                    )
                    SealbookTopBarAction(
                        icon = Icons.Default.Folder,
                        contentDescription = "Task lists",
                        onClick = { showLists = true },
                    )
                    SealbookTopBarAction(icon = Icons.Default.Settings, contentDescription = "Settings", onClick = onSettings)
                    SealbookRefreshAction(busy = uiState.isLoading, onClick = viewModel::loadVault)
                    SealbookLockButton(onClick = onLock)
                },
                content = {
                    AnimatedVisibility(visible = showSearch) {
                        OutlinedTextField(
                            value = uiState.searchQuery,
                            onValueChange = viewModel::setSearchQuery,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                            placeholder = { Text("Search tasks", color = TextMuted, fontSize = 14.sp) },
                            singleLine = true,
                            leadingIcon = {
                                Icon(Icons.Default.Search, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp))
                            },
                            trailingIcon = {
                                IconButton(onClick = {
                                    showSearch = false
                                    viewModel.setSearchQuery("")
                                }) {
                                    Icon(Icons.Default.Close, contentDescription = "Close search", tint = TextMuted, modifier = Modifier.size(18.dp))
                                }
                            },
                            colors = bookmarkFieldColors(),
                            shape = RoundedCornerShape(10.dp),
                        )
                    }
                    ScopeRow(
                        tasks = uiState.tasks,
                        lists = uiState.lists,
                        scope = uiState.scope,
                        now = now,
                        zone = zone,
                        onSelect = viewModel::setScope,
                    )
                },
            )
        },
        bottomBar = {
            SealbookTabBar(
                current = SealbookTab.TASKS,
                onSelect = { tab -> if (tab != SealbookTab.TASKS) onNavigateTab(tab) },
            )
        },
        floatingActionButton = {
            Box(
                modifier = Modifier
                    .padding(bottom = 4.dp)
                    .size(52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Accent)
                    .clickable { viewModel.newTask() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Add, contentDescription = "New task", tint = Background, modifier = Modifier.size(26.dp))
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (uiState.draft == null) {
                uiState.errorMessage?.let { message ->
                    BookmarkBanner(message = message, tone = Danger, icon = Icons.Default.ErrorOutline) {
                        viewModel.clearMessages()
                    }
                }
            }
            uiState.successMessage?.let { message ->
                BookmarkBanner(message = message, tone = Success, icon = Icons.Default.CheckCircle) {
                    viewModel.clearMessages()
                }
            }
            uiState.rollNotice?.let { notice ->
                RollBanner(message = notice.message, onUndo = viewModel::undoRoll, onDismiss = viewModel::dismissRoll)
            }

            if (rows.isEmpty()) {
                TasksEmptyState(scope = uiState.scope, searching = uiState.searchQuery.isNotBlank(), loading = uiState.isLoading)
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 92.dp)) {
                    items(rows, key = { it.task.id }) { row ->
                        TaskRow(
                            row = row,
                            count = counts[row.task.id],
                            lists = uiState.lists,
                            showList = smartScope || uiState.searchQuery.isNotBlank(),
                            canFold = !smartScope && uiState.searchQuery.isBlank(),
                            now = now,
                            zone = zone,
                            enabled = !uiState.saving,
                            onToggle = { viewModel.toggleDone(row.task) },
                            onFold = { viewModel.toggleExpanded(row.task.id) },
                            onEdit = { viewModel.editTask(row.task) },
                            onAddSubtask = { viewModel.newTask(row.task.id) },
                            onMove = { moving = row.task },
                            onDelete = { deleting = row.task },
                        )
                        HorizontalDivider(thickness = 1.dp, color = Line)
                    }
                }
            }
        }
    }

    val draft = uiState.draft
    if (draft != null) {
        TaskFormSheet(
            draft = draft,
            creating = uiState.creating,
            lists = uiState.lists,
            zone = zone,
            saving = uiState.saving,
            problem = uiState.errorMessage,
            onEdit = viewModel::editDraft,
            onSave = viewModel::saveDraft,
            onDismiss = viewModel::closeForm,
        )
    }

    if (showLists) {
        TaskListSheet(
            lists = uiState.lists,
            tasks = uiState.tasks,
            onDismiss = { showLists = false },
            onCreate = viewModel::createList,
            onRename = viewModel::renameList,
            onColor = viewModel::setListColor,
            onMove = viewModel::moveList,
            onDelete = viewModel::deleteList,
        )
    }

    moving?.let { task ->
        MoveTaskDialog(
            task = task,
            tasks = uiState.tasks,
            lists = uiState.lists,
            zone = zone,
            onUnder = { parentId ->
                viewModel.moveTask(task, parentId)
                moving = null
            },
            onToList = { listId ->
                viewModel.moveTaskToList(task, listId)
                moving = null
            },
            onDismiss = { moving = null },
        )
    }

    deleting?.let { task ->
        DeleteTaskDialog(
            task = task,
            subtaskCount = counts[task.id]?.total ?: 0,
            onConfirm = {
                viewModel.deleteTask(task)
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun ScopeRow(
    tasks: List<Task>,
    lists: List<TaskList>,
    scope: String,
    now: Instant,
    zone: ZoneId,
    onSelect: (String) -> Unit,
) {
    val smartCounts = remember(tasks, now) {
        TaskScope.entries.associateWith { view ->
            when (view) {
                TaskScope.ALL -> tasks.count { !it.done }
                else -> tasks.count { TaskTime.inScope(it, view, now, zone) }
            }
        }
    }
    val listRows = remember(lists) { TaskTree.flatten(TaskTree.lists(lists)) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        TaskScope.entries.forEach { view ->
            ScopeChip(view.label, smartCounts[view] ?: 0, scope == view.key, null) { onSelect(view.key) }
        }
        listRows.forEach { node ->
            val open = tasks.count { !it.done && TaskRules.resolveListId(it.taskListId) == node.item.id }
            ScopeChip(
                label = node.item.name,
                count = open,
                selected = scope == node.item.id,
                tone = Color(TaskRules.listTone(lists, node.item.id)),
            ) { onSelect(node.item.id) }
        }
    }
}

@Composable
private fun ScopeChip(label: String, count: Int, selected: Boolean, tone: Color?, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) AccentGlow else Surface)
            .border(1.dp, if (selected) AccentDim else Line, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (tone != null) ToneDot(tone, 7)
        Text(
            text = label,
            color = if (selected) TextPrimary else TextMuted,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
        Text(text = "$count", color = TextMuted, fontSize = 10.sp)
    }
}

@Composable
private fun TaskRow(
    row: TaskTree.Row,
    count: TaskTree.ChildCount?,
    lists: List<TaskList>,
    showList: Boolean,
    canFold: Boolean,
    now: Instant,
    zone: ZoneId,
    enabled: Boolean,
    onToggle: () -> Unit,
    onFold: () -> Unit,
    onEdit: () -> Unit,
    onAddSubtask: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    val task = row.task
    var showActions by remember { mutableStateOf(false) }
    val listId = TaskRules.resolveListId(task.taskListId)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
            .padding(start = (4 + row.depth * 18).dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            if (row.hasChildren && canFold) {
                IconButton(onClick = onFold, modifier = Modifier.size(28.dp)) {
                    Icon(
                        if (row.expanded) Icons.Default.ExpandMore else Icons.Default.ChevronRight,
                        contentDescription = if (row.expanded) "Hide subtasks" else "Show subtasks",
                        tint = TextMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        IconButton(onClick = onToggle, enabled = enabled && task.readable, modifier = Modifier.size(36.dp)) {
            Icon(
                if (task.done) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                contentDescription = if (task.done) "Mark as not done" else "Mark as done",
                tint = if (task.done) Accent else TextMuted,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = task.title,
                color = if (task.done) TextMuted else TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                textDecoration = if (task.done) TextDecoration.LineThrough else null,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val details = buildList {
                TaskTime.dueLabel(task, now, zone)?.let { add(it) }
                TaskRules.priorityLabel(task.priority)?.let { add(it) }
                count?.let { add("${it.done}/${it.total}") }
                if (task.tags.isNotEmpty()) add(task.tags.joinToString(" ") { "#$it" })
            }
            if (details.isNotEmpty() || task.recurrence != null || showList) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (task.recurrence != null || task.unreadableRecurrence != null) {
                        Icon(Icons.Default.Repeat, contentDescription = "Repeats", tint = TextMuted, modifier = Modifier.size(12.dp))
                    }
                    if (details.isNotEmpty()) {
                        Text(
                            text = details.joinToString("  ·  "),
                            color = dueTone(task, now, zone),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    if (showList) {
                        ToneDot(Color(TaskRules.listTone(lists, listId)), 6)
                        Text(TaskRules.listName(lists, listId), color = TextMuted, fontSize = 10.sp, maxLines = 1)
                    }
                }
            }
        }
        Box {
            IconButton(onClick = { showActions = true }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Default.MoreVert, contentDescription = "Task actions", tint = TextMuted, modifier = Modifier.size(16.dp))
            }
            DropdownMenu(expanded = showActions, onDismissRequest = { showActions = false }, containerColor = Elevated) {
                RowAction("Edit") {
                    showActions = false
                    onEdit()
                }
                if (task.readable) {
                    RowAction("Add subtask") {
                        showActions = false
                        onAddSubtask()
                    }
                    RowAction("Move") {
                        showActions = false
                        onMove()
                    }
                }
                RowAction("Delete", Danger) {
                    showActions = false
                    onDelete()
                }
            }
        }
    }
}

@Composable
private fun RowAction(label: String, tone: Color = TextPrimary, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(label, color = tone, fontSize = 13.sp) }, onClick = onClick)
}

@Composable
private fun RollBanner(message: String, onUndo: () -> Unit, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Accent.copy(alpha = 0.12f))
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Repeat, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = message, color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
        TextButton(onClick = onUndo) { Text("Undo", color = Accent, fontSize = 12.sp) }
        IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextMuted, modifier = Modifier.size(15.dp))
        }
    }
}

@Composable
private fun TasksEmptyState(scope: String, searching: Boolean, loading: Boolean) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(color = Accent, strokeWidth = 2.dp)
            return@Column
        }
        Icon(Icons.Default.Checklist, contentDescription = null, tint = TextMuted, modifier = Modifier.size(42.dp))
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = when {
                searching -> "No tasks match that."
                scope == TaskScope.TODAY.key -> "Nothing due today."
                scope == TaskScope.OVERDUE.key -> "Nothing overdue."
                scope == TaskScope.COMPLETED.key -> "No completed tasks."
                else -> "No tasks here yet."
            },
            color = TextMuted,
            fontSize = 14.sp,
        )
        if (!searching && scope != TaskScope.COMPLETED.key && scope != TaskScope.OVERDUE.key) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = "Tap the plus to add one.", color = TextMuted, fontSize = 12.sp)
        }
    }
}
