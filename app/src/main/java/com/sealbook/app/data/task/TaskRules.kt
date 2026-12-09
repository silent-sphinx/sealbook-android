package com.sealbook.app.data.task

import com.sealbook.app.data.model.DEFAULT_TASK_LIST_ID
import com.sealbook.app.data.model.Task
import com.sealbook.app.data.model.TaskDraft
import com.sealbook.app.data.model.TaskList
import com.sealbook.app.data.model.TaskScope
import com.sealbook.app.data.model.TaskWrite
import com.sealbook.app.data.orderedContainers
import java.time.Instant
import java.time.ZoneId
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CoreTaskDraft
import uniffi.sealbook_core.CoreTaskImport
import uniffi.sealbook_core.CoreTaskListDraft
import uniffi.sealbook_core.CoreTaskOrderItem
import uniffi.sealbook_core.CoreTaskPlan
import uniffi.sealbook_core.orderTasks
import uniffi.sealbook_core.resolveTaskListId
import uniffi.sealbook_core.taskCanMove
import uniffi.sealbook_core.taskComplete
import uniffi.sealbook_core.taskExport
import uniffi.sealbook_core.taskImport
import uniffi.sealbook_core.taskListCanMove
import uniffi.sealbook_core.taskListMovePlan
import uniffi.sealbook_core.taskListNameById
import uniffi.sealbook_core.taskListParse
import uniffi.sealbook_core.taskListRemovePlan
import uniffi.sealbook_core.taskListTone
import uniffi.sealbook_core.taskListWrite
import uniffi.sealbook_core.taskMovePlan
import uniffi.sealbook_core.taskParse
import uniffi.sealbook_core.taskRelistPlan
import uniffi.sealbook_core.taskRemovePlan
import uniffi.sealbook_core.taskReopen
import uniffi.sealbook_core.taskSubtree
import uniffi.sealbook_core.taskWrite

/** What ticking a task writes: the task, then the subtasks the roll reopened. */
data class TaskTick(val draft: TaskDraft, val rolled: Boolean, val reopened: List<TaskWrite>)

/**
 * The task and task list payloads, and every rule about what an action
 * writes. All of it is `sealbook-core`'s, shared with the web client; what is
 * here is the device's clock and zone, and the order of the calls.
 */
object TaskRules {

    fun parseTask(id: String, raw: String): Task = taskParse(id, raw)

    /** Throws for a task written by a newer schema major. */
    fun serializeTask(draft: TaskDraft, now: String = TaskTime.stamp()): String = taskWrite(draft, now)

    fun parseList(id: String, raw: String): TaskList = taskListParse(id, raw)

    fun serializeList(draft: CoreTaskListDraft, now: String = TaskTime.stamp()): String =
        taskListWrite(draft, now)

    fun newList(name: String, parentId: String? = null): CoreTaskListDraft =
        CoreTaskListDraft(name = name, parentId = parentId, color = null, archived = false, hideFromAll = false, raw = null)

    fun emptyDraft(taskListId: String, parentId: String? = null): TaskDraft = CoreTaskDraft(
        title = "",
        notes = "",
        done = false,
        completedAt = null,
        completions = emptyList(),
        dueDate = null,
        priority = null,
        tags = emptyList(),
        taskListId = resolveTaskListId(taskListId),
        parentId = parentId,
        recurrence = null,
        unreadableRecurrence = null,
        recurrenceAnchor = null,
        createdAt = null,
        raw = null,
    )

    /**
     * The draft that writes [task] back unchanged, as core's `CoreTask::draft`:
     * the stored title, never the listed fallback. Every field is named, so one
     * core adds fails the build here rather than being dropped.
     */
    fun draftOf(task: Task): TaskDraft = CoreTaskDraft(
        title = if (task.derivedTitle) "" else task.title,
        notes = task.notes,
        done = task.done,
        completedAt = task.completedAt,
        completions = task.completions,
        dueDate = task.dueDate,
        priority = task.priority,
        tags = task.tags,
        taskListId = task.taskListId,
        parentId = task.parentId,
        recurrence = task.recurrence,
        unreadableRecurrence = task.unreadableRecurrence,
        recurrenceAnchor = task.recurrenceAnchor,
        createdAt = task.createdAt,
        raw = task.raw,
    )

    /**
     * The anchor a saved form writes, as the web form does: the stored one while
     * the rule and the due date are unchanged, else the due date the rule now
     * counts from.
     */
    fun withAnchor(draft: TaskDraft, original: Task?): TaskDraft {
        if (draft.recurrence == null) return draft.copy(recurrenceAnchor = null)
        val unchanged = original != null &&
            draft.recurrence == original.recurrence &&
            draft.dueDate == original.dueDate
        return draft.copy(
            recurrenceAnchor = if (unchanged) original?.recurrenceAnchor ?: draft.dueDate else draft.dueDate,
        )
    }

    /** Why a form cannot be saved, or null when it can. */
    /** The list a new top-level task joins: the open list, or the default one under a view across lists. */
    fun listForScope(scope: String): String = if (TaskScope.from(scope) == null) scope else DEFAULT_TASK_LIST_ID

    /** A task from the quick-add field: the typed title alone, or null when nothing was typed. */
    fun quickDraft(title: String, scope: String): TaskDraft? =
        title.trim().takeIf { it.isNotEmpty() }?.let { emptyDraft(listForScope(scope)).copy(title = it) }

    fun problemWith(draft: TaskDraft): String? = when {
        draft.title.isBlank() -> "Give the task a title."
        draft.recurrence != null && draft.dueDate == null -> "Set a due date to repeat a task."
        !fitsObjectLimit(draft) -> "This task is too large to store. One task can hold about 8 MB."
        else -> null
    }

    /** Mirrors `MAX_PADDED_OBJECT_SIZE`, less the envelope's other keys. */
    private fun fitsObjectLimit(draft: TaskDraft): Boolean =
        org.json.JSONObject.quote(serializeTask(draft)).toByteArray(Charsets.UTF_8).size + 256 + 4 <= 8 * 1024 * 1024

    fun tick(task: Task, tasks: List<Task>, now: Instant, zone: ZoneId): TaskTick {
        val result = taskComplete(task, tasks, TaskTime.clock(task, now, zone))
        val draft = result.localDue
            ?.let { TaskTime.storedFromLocal(it, zone) }
            ?.let { result.task.copy(dueDate = it) }
            ?: result.task
        return TaskTick(draft, result.rolled, result.reopened)
    }

    fun reopen(task: Task): TaskDraft = taskReopen(task)

    fun removePlan(tasks: List<Task>, id: String): CoreTaskPlan = taskRemovePlan(tasks, id)

    fun movePlan(tasks: List<Task>, id: String, parentId: String?): CoreTaskPlan =
        taskMovePlan(tasks, id, parentId)

    fun relistPlan(tasks: List<Task>, id: String, taskListId: String): CoreTaskPlan =
        taskRelistPlan(tasks, id, taskListId)

    fun listMovePlan(lists: List<TaskList>, id: String, parentId: String?): CoreTaskPlan =
        taskListMovePlan(lists, id, parentId)

    fun listRemovePlan(lists: List<TaskList>, tasks: List<Task>, id: String): CoreTaskPlan =
        taskListRemovePlan(lists, tasks, id)

    fun canMove(tasks: List<Task>, id: String, parentId: String?): Boolean = taskCanMove(tasks, id, parentId)

    fun canMoveList(lists: List<TaskList>, id: String, parentId: String?): Boolean =
        taskListCanMove(lists, id, parentId)

    /** The task and every task under it, the task first. */
    fun subtree(tasks: List<Task>, id: String): List<String> = taskSubtree(tasks, id)

    fun resolveListId(taskListId: String?): String = resolveTaskListId(taskListId)

    /** Open before done, then soonest due, then highest priority, then title. */
    fun sort(tasks: List<Task>, zone: ZoneId): List<Task> {
        val byId = tasks.associateBy { it.id }
        val order = orderTasks(
            tasks.map { CoreTaskOrderItem(it.id, it.title, it.done, TaskTime.dueAt(it, zone), it.priority) },
        )
        return order.mapNotNull { byId[it] }
    }

    fun sortLists(lists: List<TaskList>): List<TaskList> =
        lists.orderedContainers(DEFAULT_TASK_LIST_ID, { it.id }, { it.name })

    fun listName(lists: List<TaskList>, taskListId: String?): String = taskListNameById(lists, taskListId)

    /** A list's colour as ARGB: its root's colour, or one hashed from the root's id. */
    fun listTone(lists: List<TaskList>, id: String): Long {
        val hex = taskListTone(lists, id).removePrefix("#")
        val rgb = hex.toLongOrNull(16)?.takeIf { hex.length == 6 } ?: return 0xFF7AA2F7
        return 0xFF000000 or rgb
    }

    fun matches(task: Task, query: String): Boolean {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return true
        return task.title.lowercase().contains(needle) ||
            task.tags.any { it.lowercase().contains(needle) } ||
            task.notes.lowercase().contains(needle)
    }

    fun priorityLabel(priority: UInt?): String? = when {
        priority == null || priority == 0u -> null
        priority >= 3u -> "High"
        priority >= 2u -> "Medium"
        else -> "Low"
    }

    fun exportFile(tasks: List<Task>, lists: List<TaskList>, now: String = TaskTime.stamp()): String =
        taskExport(tasks, lists, now)

    /** The tasks in an export file, parents first. Throws with a sentence to show. */
    fun readImport(text: String): CoreTaskImport = try {
        taskImport(text)
    } catch (e: CoreException.Malformed) {
        throw IllegalArgumentException(e.detail, e)
    }
}
