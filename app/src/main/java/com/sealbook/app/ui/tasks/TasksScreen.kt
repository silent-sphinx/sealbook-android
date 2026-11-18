package com.sealbook.app.ui.tasks

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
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
import com.sealbook.app.ui.components.LegacyRosterBanner
import com.sealbook.app.ui.components.CollectionView
import com.sealbook.app.ui.components.ScopeBar
import com.sealbook.app.ui.components.SealbookLockButton
import com.sealbook.app.ui.components.SealbookMoreAction
import com.sealbook.app.ui.components.SealbookRefreshAction
import com.sealbook.app.ui.components.SealbookTab
import com.sealbook.app.ui.components.SealbookTabBar
import com.sealbook.app.ui.components.SealbookTopBar
import com.sealbook.app.ui.components.SealbookTopBarAction
import com.sealbook.app.ui.components.TonePill
import com.sealbook.app.ui.theme.*
import com.sealbook.app.viewmodel.PendingTaskOpen
import com.sealbook.app.viewmodel.TasksViewModel
import com.sealbook.app.viewmodel.TasksViewModelFactory
import java.time.Instant
import uniffi.sealbook_core.CoreTaskAgenda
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
    onTrash: (() -> Unit)? = null,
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

    // A smart view or a search never reaches an archived list's tasks; an
    // archived list opened from the archive still shows its own.
    // A hidden list is left out of the smart views and the agenda too, but a
    // search still reaches it.
    val liveTasks = remember(uiState.tasks, uiState.lists) { uiState.liveTasks }
    val overviewTasks = remember(uiState.tasks, uiState.lists) { uiState.overviewTasks }
    val searching = uiState.searchQuery.isNotBlank()
    val rows = remember(uiState.tasks, liveTasks, overviewTasks, uiState.scope, uiState.searchQuery, uiState.expanded, now) {
        val smart = TaskScope.from(uiState.scope) != null
        val source = when {
            searching -> liveTasks
            smart -> overviewTasks
            else -> uiState.tasks
        }
        TaskTree.rows(source, uiState.scope, uiState.searchQuery, uiState.expanded, now, zone)
    }
    val counts = remember(uiState.tasks) { TaskTree.childCounts(uiState.tasks) }
    val smartScope = TaskScope.from(uiState.scope) != null
    val agenda = remember(overviewTasks, now) { TaskTime.agenda(overviewTasks, now, zone) }
    val showAgenda = uiState.scope == TaskScope.UP_NEXT.key && uiState.searchQuery.isBlank()
    val byId = remember(uiState.tasks) { uiState.tasks.associateBy { it.id } }
    var folded by remember { mutableStateOf(AgendaGroup.entries.filter { it.folded }.toSet()) }
    var allUndated by remember { mutableStateOf(false) }
    val drawRow: @Composable (TaskTree.Row, String?) -> Unit = { row, parentTitle ->
        TaskRow(
            row = row,
            count = counts[row.task.id],
            lists = uiState.lists,
            parentTitle = parentTitle,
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
    val views = remember(overviewTasks, now) { scopeViews(overviewTasks, now, zone) }

    val pendingOpen by PendingTaskOpen.id.collectAsState()
    LaunchedEffect(pendingOpen, uiState.tasks) {
        val task = pendingOpen?.let { id -> uiState.tasks.firstOrNull { it.id == id } } ?: return@LaunchedEffect
        PendingTaskOpen.id.value = null
        viewModel.editTask(task)
    }

    Scaffold(
        containerColor = Background,
        topBar = {
            SealbookTopBar(
                title = "Tasks",
                session = session,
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
                    SealbookRefreshAction(busy = uiState.isLoading, onClick = viewModel::loadVault)
                    SealbookMoreAction(onSettings = onSettings, onTrash = onTrash)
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
                    val view = TaskScope.from(uiState.scope)
                    val list = uiState.lists.firstOrNull { it.id == uiState.scope }
                    ScopeBar(
                        name = view?.label ?: list?.name ?: TaskScope.ALL.label,
                        tone = list?.let { Color(TaskRules.listTone(uiState.lists, it.id)) },
                        count = views.firstOrNull { it.id == uiState.scope }?.count
                            ?: uiState.tasks.count { !it.done && TaskRules.resolveListId(it.taskListId) == uiState.scope },
                        onClick = { showLists = true },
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
            LegacyRosterBanner(session)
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

            if (showAgenda && !uiState.isLoading && AgendaGroup.entries.none { it.open && it.ids(agenda).isNotEmpty() }) {
                AllClear(doneToday = agenda.doneToday.size)
            } else if (showAgenda) {
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 92.dp)) {
                    for (group in AgendaGroup.entries) {
                        val ids = group.ids(agenda)
                        if (ids.isEmpty() && group != AgendaGroup.TODAY) continue
                        val closed = group in folded
                        item(key = "group-${group.name}") {
                            AgendaHeader(
                                group = group,
                                count = ids.size,
                                closed = closed,
                                onToggle = { folded = if (closed) folded - group else folded + group },
                                onAdd = group.addInDays?.let { days -> { viewModel.newTask(dueInDays = days) } },
                            )
                        }
                        if (closed) continue
                        if (ids.isEmpty()) {
                            item(key = "group-${group.name}-empty") {
                                Text(
                                    "Nothing due today.",
                                    color = TextMuted,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(start = 52.dp, top = 8.dp, bottom = 10.dp),
                                )
                            }
                            continue
                        }
                        val shown = if (group == AgendaGroup.UNDATED && !allUndated) ids.take(UNDATED_SHOWN) else ids
                        items(shown.mapNotNull { byId[it] }, key = { it.id }) { task ->
                            drawRow(TaskTree.Row(task, 0, false, false), task.parentId?.let { byId[it]?.title })
                        }
                        if (shown.size < ids.size) {
                            item(key = "group-${group.name}-more") {
                                TextButton(onClick = { allUndated = true }, modifier = Modifier.padding(start = 40.dp)) {
                                    Text("Show all ${ids.size}", color = Accent, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            } else if (rows.isEmpty()) {
                TasksEmptyState(scope = uiState.scope, searching = uiState.searchQuery.isNotBlank(), loading = uiState.isLoading)
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 92.dp)) {
                    items(rows, key = { it.task.id }) { row -> drawRow(row, null) }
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
            views = views,
            selectedId = uiState.scope,
            onSelect = viewModel::setScope,
            onDismiss = { showLists = false },
            onCreate = viewModel::createList,
            onRename = viewModel::renameList,
            onColor = viewModel::setListColor,
            onMove = viewModel::moveList,
            onArchive = viewModel::setListArchived,
            onHideFromAll = viewModel::setListHideFromAll,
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

/** The smart views, with the counts the web sidebar shows beside them. */
private fun scopeViews(tasks: List<Task>, now: Instant, zone: ZoneId): List<CollectionView> =
    TaskScope.entries.map { view ->
        val count = when (view) {
            TaskScope.ALL -> tasks.count { !it.done }
            else -> tasks.count { TaskTime.inScope(it, view, now, zone) }
        }
        CollectionView(view.key, view.label, count)
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TaskRow(
    row: TaskTree.Row,
    count: TaskTree.ChildCount?,
    lists: List<TaskList>,
    parentTitle: String?,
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
    val haptics = LocalHapticFeedback.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onEdit,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    showActions = true
                },
                onLongClickLabel = "Task actions",
            )
            .padding(start = (row.depth * 18).dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (canFold) {
            Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                if (row.hasChildren) {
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
        } else {
            Spacer(modifier = Modifier.width(4.dp))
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
                parentTitle?.let { add("in $it") }
                TaskTime.dueLabel(task, now, zone)?.let { add(it) }
                TaskRules.priorityLabel(task.priority)?.let { add(it) }
                count?.let { add("${it.done}/${it.total}") }
                if (task.tags.isNotEmpty()) add(task.tags.joinToString(" ") { "#$it" })
            }
            if (details.isNotEmpty() || task.recurrence != null) {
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
                }
            }
        }
        if (showList) {
            Spacer(modifier = Modifier.width(8.dp))
            TonePill(TaskRules.listName(lists, listId), Color(TaskRules.listTone(lists, listId)), maxWidth = 120.dp)
        }
        Box {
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
                scope == TaskScope.UP_NEXT.key -> "No open tasks."
                scope == TaskScope.COMPLETED.key -> "No completed tasks."
                else -> "No tasks here yet."
            },
            color = TextMuted,
            fontSize = 14.sp,
        )
        if (!searching && scope != TaskScope.COMPLETED.key) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = "Tap the plus to add one.", color = TextMuted, fontSize = 12.sp)
        }
    }
}

private const val UNDATED_SHOWN = 10

private enum class AgendaGroup(
    val label: String,
    val folded: Boolean = false,
    val addInDays: Long? = null,
    val open: Boolean = true,
) {
    OVERDUE("Overdue"),
    TODAY("Today", addInDays = 0),
    TOMORROW("Tomorrow", addInDays = 1),
    WEEK("This week"),
    LATER("Later", folded = true),
    UNDATED("No date"),
    DONE_TODAY("Done today", folded = true, open = false);

    fun ids(agenda: CoreTaskAgenda): List<String> = when (this) {
        OVERDUE -> agenda.overdue
        TODAY -> agenda.today
        TOMORROW -> agenda.tomorrow
        WEEK -> agenda.week
        LATER -> agenda.later
        UNDATED -> agenda.undated
        DONE_TODAY -> agenda.doneToday
    }
}

@Composable
private fun AgendaHeader(group: AgendaGroup, count: Int, closed: Boolean, onToggle: () -> Unit, onAdd: (() -> Unit)?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Surface)
            .clickable(onClick = onToggle)
            .padding(start = 12.dp, end = 4.dp)
            .heightIn(min = 36.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (closed) Icons.Default.ChevronRight else Icons.Default.ExpandMore,
            contentDescription = if (closed) "Show ${group.label}" else "Hide ${group.label}",
            tint = TextMuted,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = group.label.uppercase(),
            color = if (group == AgendaGroup.OVERDUE) Danger else TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
        )
        if (count > 0) {
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = count.toString(), color = if (group == AgendaGroup.OVERDUE) Danger else TextMuted, fontSize = 11.sp)
        }
        Spacer(modifier = Modifier.weight(1f))
        if (onAdd != null) {
            IconButton(onClick = onAdd, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = "Add a task due ${group.label.lowercase()}",
                    tint = TextMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun AllClear(doneToday: Int) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Accent, modifier = Modifier.size(42.dp))
        Spacer(modifier = Modifier.height(12.dp))
        Text(text = "All clear", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (doneToday > 0) {
                "$doneToday ${if (doneToday == 1) "task" else "tasks"} done today. Nothing else is open."
            } else {
                "No open tasks. Tap the plus to add one."
            },
            color = TextMuted,
            fontSize = 12.sp,
        )
    }
}
