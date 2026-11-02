package com.sealbook.app.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.bookmark.BookmarkSerialization
import com.sealbook.app.data.calendar.CalendarSerialization
import com.sealbook.app.data.calendar.CalendarTime
import com.sealbook.app.data.model.AccentKey
import com.sealbook.app.data.model.DEFAULT_TASK_LIST_ID
import com.sealbook.app.data.model.DEFAULT_TASK_LIST_NAME
import com.sealbook.app.data.model.RecurrenceFrequency
import com.sealbook.app.data.model.Task
import com.sealbook.app.data.model.TaskDraft
import com.sealbook.app.data.model.TaskList
import com.sealbook.app.data.task.TaskRules
import com.sealbook.app.data.task.TaskTime
import com.sealbook.app.data.task.TaskTree
import com.sealbook.app.ui.bookmarks.bookmarkFieldColors
import com.sealbook.app.ui.calendar.CalendarDatePicker
import com.sealbook.app.ui.calendar.CalendarTimePicker
import com.sealbook.app.ui.calendar.RepeatChoice
import com.sealbook.app.ui.calendar.RepeatField
import com.sealbook.app.ui.calendar.repeatChoiceOf
import com.sealbook.app.ui.calendar.ruleFor
import com.sealbook.app.ui.theme.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val PRIORITIES = listOf(0u to "None", 1u to "Low", 2u to "Medium", 3u to "High")

/**
 * The form a task is written in: a sheet over the list, as a bookmark's is.
 *
 * The due date and time are edited as the device's wall clock and stored as a
 * plain date or a UTC instant. The repeat rule is rebuilt only once the repeat
 * field is touched, so a rule with an end date or count set elsewhere survives
 * an edit of the title.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskFormSheet(
    draft: TaskDraft,
    creating: Boolean,
    lists: List<TaskList>,
    zone: ZoneId,
    saving: Boolean,
    problem: String?,
    onEdit: ((TaskDraft) -> TaskDraft) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val writable = remember(draft.raw) { draft.raw?.let { TaskRules.parseTask("", it).readable } ?: true }
    val initialDue = remember { draft.dueDate }
    var date by remember {
        mutableStateOf(initialDue?.let { CalendarTime.localDateOf(it, zone) })
    }
    var time by remember {
        mutableStateOf(
            initialDue?.takeIf { CalendarTime.isTimed(it) }
                ?.let { CalendarTime.storedToLocal(it, zone)?.toLocalTime() },
        )
    }
    val initialRule = remember { draft.recurrence?.let(CalendarSerialization::ruleOf) }
    var repeat by remember { mutableStateOf(repeatChoiceOf(initialRule)) }
    var frequency by remember { mutableStateOf(initialRule?.frequency ?: RecurrenceFrequency.WEEKLY) }
    var interval by remember { mutableStateOf(initialRule?.interval ?: 1) }
    var repeatTouched by remember { mutableStateOf(false) }
    var tagText by remember { mutableStateOf(BookmarkSerialization.formatTagInput(draft.tags)) }
    var picking by remember { mutableStateOf<String?>(null) }
    var showLists by remember { mutableStateOf(false) }

    fun push() {
        val stored = date?.let { day ->
            val at = time
            if (at == null) day.toString() else CalendarTime.localToStored(LocalDateTime.of(day, at), zone)
        }
        onEdit { current ->
            val rule = if (repeatTouched) {
                repeat.ruleFor(date ?: LocalDate.now(zone), frequency, interval)
                    ?.let(CalendarSerialization::coreRule)
            } else {
                current.recurrence
            }
            current.copy(
                dueDate = stored,
                recurrence = rule,
                unreadableRecurrence = if (repeatTouched) null else current.unreadableRecurrence,
            )
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Panel) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (creating) "New task" else "Edit task",
                color = TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (!writable) {
                Text(
                    "A newer version of Sealbook wrote this task. Update this app to edit it.",
                    color = Danger,
                    fontSize = 12.sp,
                )
            }

            OutlinedTextField(
                value = draft.title,
                onValueChange = { value -> onEdit { it.copy(title = value) } },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Title", color = TextMuted, fontSize = 12.sp) },
                singleLine = true,
                enabled = writable,
                colors = bookmarkFieldColors(),
                shape = RoundedCornerShape(10.dp),
            )

            Text("Due", color = TextMuted, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FieldButton(
                    text = date?.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.getDefault()))
                        ?: "No due date",
                    enabled = writable,
                    modifier = Modifier.weight(1f),
                    onClick = { picking = "date" },
                )
                if (date != null) {
                    FieldButton(
                        text = time?.format(DateTimeFormatter.ofPattern("HH:mm")) ?: "Any time",
                        enabled = writable,
                        onClick = { picking = "time" },
                    )
                    IconButton(
                        onClick = {
                            if (time != null) time = null else date = null
                            push()
                        },
                        enabled = writable,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = if (time != null) "Clear the time" else "Clear the due date",
                            tint = TextMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            if (writable) {
                RepeatField(
                    choice = repeat,
                    customFrequency = frequency,
                    customInterval = interval,
                    onChoice = {
                        repeat = it
                        repeatTouched = true
                        push()
                    },
                    onCustom = { nextFrequency, nextInterval ->
                        frequency = nextFrequency
                        interval = nextInterval
                        repeatTouched = true
                        push()
                    },
                )
            }

            Text("Priority", color = TextMuted, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PRIORITIES.forEach { (value, label) ->
                    val selected = (draft.priority ?: 0u) == value
                    Text(
                        text = label,
                        color = if (selected) TextPrimary else TextMuted,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) AccentGlow else Surface)
                            .border(1.dp, if (selected) AccentDim else Line, RoundedCornerShape(8.dp))
                            .clickable(enabled = writable) {
                                onEdit { it.copy(priority = value.takeIf { p -> p > 0u }) }
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            Text("List", color = TextMuted, fontSize = 12.sp)
            Box {
                val listId = TaskRules.resolveListId(draft.taskListId)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Surface)
                        .clickable(enabled = writable) { showLists = true }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ToneDot(Color(TaskRules.listTone(lists, listId)))
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(TaskRules.listName(lists, listId), color = TextPrimary, fontSize = 13.sp)
                }
                DropdownMenu(expanded = showLists, onDismissRequest = { showLists = false }, containerColor = Elevated) {
                    TaskTree.flatten(TaskTree.lists(lists)).forEach { node ->
                        DropdownMenuItem(
                            text = {
                                Text("${"  ".repeat(node.depth)}${node.item.name}", color = TextPrimary, fontSize = 13.sp)
                            },
                            onClick = {
                                showLists = false
                                onEdit { it.copy(taskListId = node.item.id) }
                            },
                        )
                    }
                }
            }
            if (!creating && draft.parentId != null) {
                Text(
                    "A subtask moved to another list leaves its parent and takes its own subtasks along.",
                    color = TextMuted,
                    fontSize = 11.sp,
                )
            }

            OutlinedTextField(
                value = tagText,
                onValueChange = { value ->
                    tagText = value
                    onEdit { it.copy(tags = BookmarkSerialization.parseTagInput(value)) }
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Tags", color = TextMuted, fontSize = 12.sp) },
                placeholder = { Text("Comma separated", color = TextMuted, fontSize = 13.sp) },
                singleLine = true,
                enabled = writable,
                colors = bookmarkFieldColors(),
                shape = RoundedCornerShape(10.dp),
            )

            OutlinedTextField(
                value = draft.notes,
                onValueChange = { value -> onEdit { it.copy(notes = value) } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp),
                label = { Text("Notes", color = TextMuted, fontSize = 12.sp) },
                enabled = writable,
                colors = bookmarkFieldColors(),
                shape = RoundedCornerShape(10.dp),
            )

            problem?.let { Text(it, color = Danger, fontSize = 12.sp) }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text(if (writable) "Cancel" else "Close", color = TextMuted)
                }
                if (writable) {
                    Button(
                        onClick = onSave,
                        enabled = !saving && draft.title.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Accent,
                            contentColor = Background,
                            disabledContainerColor = Surface,
                            disabledContentColor = TextMuted,
                        ),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        if (saving) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Background, strokeWidth = 2.dp)
                        } else {
                            Text("Save", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }

    when (picking) {
        "date" -> CalendarDatePicker(
            initial = date ?: LocalDate.now(zone),
            onDismiss = { picking = null },
            onPick = {
                date = it
                picking = null
                push()
            },
        )

        "time" -> CalendarTimePicker(
            initial = time ?: LocalTime.of(9, 0),
            onDismiss = { picking = null },
            onPick = {
                time = it
                picking = null
                push()
            },
        )
    }
}

@Composable
private fun FieldButton(text: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text = text,
        color = TextPrimary,
        fontSize = 13.sp,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Surface)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    )
}

@Composable
internal fun ToneDot(color: Color, size: Int = 9) {
    Box(modifier = Modifier.size(size.dp).clip(CircleShape).background(color))
}

/**
 * Where a task can go: under another task in any list, or to the top level
 * of a list. Core decides which parents are allowed, so a task never lands
 * inside its own subtree.
 */
@Composable
fun MoveTaskDialog(
    task: Task,
    tasks: List<Task>,
    lists: List<TaskList>,
    zone: ZoneId,
    onUnder: (String?) -> Unit,
    onToList: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val listId = TaskRules.resolveListId(task.taskListId)
    val parents = remember(tasks, task.id) {
        val open = tasks.filter { TaskRules.resolveListId(it.taskListId) == listId }
        TaskTree.flatten(TaskTree.tasks(open, zone))
            .filter { it.item.id != task.parentId && TaskRules.canMove(tasks, task.id, it.item.id) }
    }
    val otherLists = remember(lists) {
        TaskTree.flatten(TaskTree.lists(lists)).filter { it.item.id != listId || task.parentId != null }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        shape = RoundedCornerShape(14.dp),
        title = { Text("Move \"${task.title}\"", color = TextPrimary, fontSize = 16.sp) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("To the top of a list", color = TextMuted, fontSize = 11.sp)
                otherLists.forEach { node ->
                    MoveOption(node.item.name, node.depth, Color(TaskRules.listTone(lists, node.item.id))) {
                        onToList(node.item.id)
                    }
                }
                if (parents.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Under a task in ${TaskRules.listName(lists, listId)}", color = TextMuted, fontSize = 11.sp)
                    parents.forEach { node ->
                        MoveOption(node.item.title, node.depth, null) { onUnder(node.item.id) }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) } },
    )
}

@Composable
private fun MoveOption(label: String, depth: Int, tone: Color?, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = (depth * 14).dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tone != null) {
            ToneDot(tone, 8)
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(label, color = TextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun DeleteTaskDialog(task: Task, subtaskCount: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        shape = RoundedCornerShape(14.dp),
        title = { Text("Delete task", color = TextPrimary, fontSize = 16.sp) },
        text = {
            Text(
                text = "\"${task.title}\" will be removed from every device." +
                    if (subtaskCount > 0) " Its subtasks are kept and move up one level." else "",
                color = TextMuted,
                fontSize = 13.sp,
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Delete", color = Danger) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) } },
    )
}

/** The list tree, with the controls that create, rename, colour, move and delete one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskListSheet(
    lists: List<TaskList>,
    tasks: List<Task>,
    onDismiss: () -> Unit,
    onCreate: (String, String?) -> Unit,
    onRename: (TaskList, String) -> Unit,
    onColor: (TaskList, String?) -> Unit,
    onMove: (TaskList, String?) -> Unit,
    onDelete: (TaskList) -> Unit,
) {
    var creatingUnder by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<TaskList?>(null) }
    var coloring by remember { mutableStateOf<TaskList?>(null) }
    var moving by remember { mutableStateOf<TaskList?>(null) }
    var deleting by remember { mutableStateOf<TaskList?>(null) }
    val nodes = remember(lists) { TaskTree.flatten(TaskTree.lists(lists)) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Panel) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Task lists",
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = {
                    creatingUnder = null
                    creating = true
                }) {
                    Icon(Icons.Default.Add, contentDescription = "Add list", tint = Accent)
                }
            }
            nodes.forEach { node ->
                val list = node.item
                val open = tasks.count { !it.done && TaskRules.resolveListId(it.taskListId) == list.id }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = (node.depth * 14).dp).padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ToneDot(Color(TaskRules.listTone(lists, list.id)))
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(list.name, color = TextPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("$open open", color = TextMuted, fontSize = 11.sp)
                    }
                    SheetAction(Icons.Default.Add, "Add list inside") {
                        creatingUnder = list.id
                        creating = true
                    }
                    SheetAction(Icons.Default.Edit, "Rename") { renaming = list }
                    // Only a top-level list carries a colour; one inside takes its root's.
                    if (list.parentId == null) SheetAction(Icons.Default.Palette, "Colour") { coloring = list }
                    if (list.id != DEFAULT_TASK_LIST_ID) {
                        SheetAction(Icons.Default.DriveFileMove, "Move") { moving = list }
                        SheetAction(Icons.Default.Delete, "Delete", Danger) { deleting = list }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = Line)
            }
        }
    }

    if (creating) {
        var name by remember { mutableStateOf("") }
        NameDialog(
            title = creatingUnder?.let { "New list in ${TaskRules.listName(lists, it)}" } ?: "New list",
            value = name,
            onValueChange = { name = it },
            confirmLabel = "Create",
            onConfirm = {
                onCreate(name, creatingUnder)
                creating = false
            },
            onDismiss = { creating = false },
        )
    }

    renaming?.let { list ->
        var name by remember(list.id) { mutableStateOf(list.name) }
        NameDialog(
            title = "Rename list",
            value = name,
            onValueChange = { name = it },
            confirmLabel = "Rename",
            onConfirm = {
                onRename(list, name)
                renaming = null
            },
            onDismiss = { renaming = null },
        )
    }

    coloring?.let { list ->
        AlertDialog(
            onDismissRequest = { coloring = null },
            containerColor = Panel,
            shape = RoundedCornerShape(14.dp),
            title = { Text("Colour for ${list.name}", color = TextPrimary, fontSize = 16.sp) },
            text = {
                Column {
                    MoveOption("Automatic", 0, Color(TaskRules.listTone(lists.map { if (it.id == list.id) it.copy(color = null) else it }, list.id))) {
                        onColor(list, null)
                        coloring = null
                    }
                    AccentKey.entries.forEach { accent ->
                        MoveOption(accent.label, 0, Color(accent.base)) {
                            // Stored as hex, the form web's colour picker writes.
                            onColor(list, "#%06x".format(accent.base and 0xFFFFFF))
                            coloring = null
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { coloring = null }) { Text("Cancel", color = TextMuted) } },
        )
    }

    moving?.let { list ->
        val options = remember(lists, list.id) {
            TaskTree.flatten(TaskTree.lists(lists)).filter {
                it.item.id != list.parentId && TaskRules.canMoveList(lists, list.id, it.item.id)
            }
        }
        AlertDialog(
            onDismissRequest = { moving = null },
            containerColor = Panel,
            shape = RoundedCornerShape(14.dp),
            title = { Text("Move ${list.name}", color = TextPrimary, fontSize = 16.sp) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (list.parentId != null) {
                        MoveOption("Top level", 0, null) {
                            onMove(list, null)
                            moving = null
                        }
                    }
                    options.forEach { node ->
                        MoveOption(node.item.name, node.depth, Color(TaskRules.listTone(lists, node.item.id))) {
                            onMove(list, node.item.id)
                            moving = null
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { moving = null }) { Text("Cancel", color = TextMuted) } },
        )
    }

    deleting?.let { list ->
        val taskCount = tasks.count { TaskRules.resolveListId(it.taskListId) == list.id }
        val childCount = lists.count { it.parentId == list.id }
        val home = list.parentId?.let { TaskRules.listName(lists, it) } ?: DEFAULT_TASK_LIST_NAME
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = Panel,
            shape = RoundedCornerShape(14.dp),
            title = { Text("Delete list", color = TextPrimary, fontSize = 16.sp) },
            text = {
                Text(
                    text = if (taskCount == 0 && childCount == 0) {
                        "\"${list.name}\" is empty."
                    } else {
                        buildString {
                            append("\"${list.name}\" holds ")
                            if (taskCount > 0) append("$taskCount task${if (taskCount == 1) "" else "s"}")
                            if (taskCount > 0 && childCount > 0) append(" and ")
                            if (childCount > 0) append("$childCount list${if (childCount == 1) "" else "s"}")
                            append(". They move to $home.")
                        }
                    },
                    color = TextMuted,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(list)
                    deleting = null
                }) { Text("Delete", color = Danger) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel", color = TextMuted) } },
        )
    }
}

@Composable
private fun SheetAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = TextMuted,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = Modifier.size(34.dp)) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun NameDialog(
    title: String,
    value: String,
    onValueChange: (String) -> Unit,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        shape = RoundedCornerShape(14.dp),
        title = { Text(title, color = TextPrimary, fontSize = 16.sp) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                placeholder = { Text("Name", color = TextMuted) },
                colors = bookmarkFieldColors(),
                shape = RoundedCornerShape(10.dp),
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = value.isNotBlank()) {
                Text(confirmLabel, color = if (value.isNotBlank()) Accent else TextMuted)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) } },
    )
}

/** The due line's colour: red once a task is overdue. */
internal fun dueTone(task: Task, now: java.time.Instant, zone: ZoneId): Color =
    if (TaskTime.isOverdue(task, now, zone)) Danger else TextMuted
