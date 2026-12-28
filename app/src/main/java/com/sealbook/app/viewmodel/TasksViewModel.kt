package com.sealbook.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sealbook.app.data.trashIds
import com.sealbook.app.data.ArchiveRules
import com.sealbook.app.data.api.ManifestException
import com.sealbook.app.data.api.RosterTooOldException
import com.sealbook.app.data.model.*
import com.sealbook.app.data.offline.Queued
import com.sealbook.app.data.repository.VaultRepository
import com.sealbook.app.data.repository.VaultState
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.data.settings.AccountSettingsCollector
import com.sealbook.app.data.task.TaskRules
import com.sealbook.app.data.task.TaskTime
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.sealbook_android.newUuid
import uniffi.sealbook_core.CorePayloadKind
import uniffi.sealbook_core.CoreTaskListDraft
import uniffi.sealbook_core.CoreTaskPlan
import com.sealbook.app.data.payload.kindOf

/** A recurring task that rolled on, with what to write back if it is undone. */
data class TaskRollNotice(val message: String, val previous: Task, val reopened: List<Task>)

/** A task another screen asked the Tasks tab to open, such as a mark on the calendar. */
object PendingTaskOpen {
    val id = MutableStateFlow<String?>(null)
}

data class TasksUiState(
    val tasks: List<Task> = emptyList(),
    val lists: List<TaskList> = emptyList(),
    /** A [TaskScope] key, or a list's id. */
    val scope: String = TaskScope.UP_NEXT.key,
    val searchQuery: String = "",
    /** Tasks whose subtasks are shown in a list's tree. */
    val expanded: Set<String> = emptySet(),
    /** The task open in the form, by id, so a reload keeps the right one. */
    val editingId: String? = null,
    val draft: TaskDraft? = null,
    /** True while the form holds a task not yet written. */
    val creating: Boolean = false,
    val saving: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    /** Something done only in part, or that has to wait. */
    val warningMessage: String? = null,
    val successMessage: String? = null,
    val rollNotice: TaskRollNotice? = null,
    val importProgress: ImportProgress? = null,
) {
    /** Archived lists and the lists nested under them. */
    val awayListIds: Set<String>
        get() = ArchiveRules.away(lists, { it.id }, { it.parentId }, { it.archived })

    /** Hidden lists and the lists nested under them. */
    val hiddenListIds: Set<String>
        get() = ArchiveRules.away(lists, { it.id }, { it.parentId }, { it.hideFromAll })

    /**
     * Tasks outside the archive: what every search reads, so an archived list's
     * tasks are never retrieved by one. A hidden list's tasks are still here.
     */
    val liveTasks: List<Task>
        get() = awayListIds.let { away -> tasks.filter { TaskRules.resolveListId(it.taskListId) !in away } }

    /** Tasks the smart views and the agenda read: outside the archive and not hidden. */
    val overviewTasks: List<Task>
        get() = (awayListIds + hiddenListIds).let { away ->
            tasks.filter { TaskRules.resolveListId(it.taskListId) !in away }
        }
}

/** A finished export, waiting for the file picker to say where it goes. */
data class TaskExportFile(val filename: String, val data: String)

/**
 * The tasks screen's state, over the vault every screen shares.
 *
 * Every write is one of core's: a tick, or a plan naming the tasks and lists to
 * write and the ids to delete. This writes them in order and reloads once.
 */
class TasksViewModel(
    val session: Session,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val clock: () -> Instant = { Instant.now() },
) : ViewModel() {

    private val vault: VaultRepository = VaultStore.of(session)

    private val _uiState = MutableStateFlow(TasksUiState())
    val uiState: StateFlow<TasksUiState> = _uiState.asStateFlow()

    /** Set on the first attempt, successful or not. See [ensureDefaultList]. */
    private var ensuredDefaultList = false

    private val writable: Boolean get() = !session.rotationPending

    init {
        observeVault()
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, warningMessage = null, successMessage = null) }
    }

    fun setScope(scope: String) {
        _uiState.update { it.copy(scope = scope) }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun toggleExpanded(id: String) {
        _uiState.update {
            it.copy(expanded = if (id in it.expanded) it.expanded - id else it.expanded + id)
        }
    }

    fun loadVault() {
        vault.refresh()
    }

    private data class Loaded(val tasks: List<Task>, val lists: List<TaskList>)

    private fun observeVault() {
        val mapper = vault.mapper("tasks/${zone().id}", ::mapTasks)
        viewModelScope.launch {
            vault.state.collect { vs ->
                val loaded = mapper.of(vs.objects)
                applyLoaded(loaded, vs)
                if (vs.synced && vs.error == null) ensureDefaultList()
            }
        }
        vault.start()
    }

    private fun mapTasks(objects: List<VaultObject>): Loaded {
        val tasks = mutableListOf<Task>()
        val lists = mutableListOf<TaskList>()
        val settings = AccountSettingsCollector()
        for (obj in objects) {
            val kind = kindOf(obj.contentType, obj.payload)
            when {
                settings.offer(obj.id, kind, obj.payload) -> Unit
                kind == CorePayloadKind.TASK -> tasks.add(vault.parsed.of("task", obj) { TaskRules.parseTask(it.id, it.payload) })
                kind == CorePayloadKind.TASK_LIST -> lists.add(vault.parsed.of("taskList", obj) { TaskRules.parseList(it.id, it.payload) })
                else -> Unit
            }
        }
        settings.publish()
        return Loaded(TaskRules.sort(tasks, zone()), TaskRules.sortLists(lists))
    }

    private fun applyLoaded(loaded: Loaded, vs: VaultState) {
        _uiState.update { state ->
            val listIds = loaded.lists.map { it.id }.toSet()
            val gone = state.editingId != null && !state.creating &&
                loaded.tasks.none { it.id == state.editingId }
            state.copy(
                isLoading = vs.isLoading,
                errorMessage = when {
                    vs.error != null -> vaultErrorMessage(vs.error, "Failed to load tasks")
                    vs.isLoading -> null
                    else -> state.errorMessage
                },
                tasks = loaded.tasks,
                lists = loaded.lists,
                // A list deleted on another device must not leave the screen
                // on an id that is gone.
                scope = if (TaskScope.from(state.scope) != null || state.scope in listIds) {
                    state.scope
                } else {
                    TaskScope.ALL.key
                },
                editingId = if (gone) null else state.editingId,
                draft = if (gone) null else state.draft,
            )
        }
    }

    /**
     * Creates the reserved default list if the vault has none. Attempted once
     * per session, so a failed write does not loop on every refresh.
     */
    private suspend fun ensureDefaultList() {
        if (ensuredDefaultList || session.offline || !writable) return
        ensuredDefaultList = true
        if (_uiState.value.lists.any { it.id == DEFAULT_TASK_LIST_ID }) return
        try {
            withContext(Dispatchers.IO) {
                vault.put(
                    objectId = DEFAULT_TASK_LIST_ID,
                    contentType = TASK_LIST_CONTENT_TYPE,
                    plaintext = TaskRules.serializeList(TaskRules.newList(DEFAULT_TASK_LIST_NAME)),
                )
            }
            vault.refresh()
        } catch (t: Throwable) {
            _uiState.update {
                it.copy(errorMessage = vaultErrorMessage(t, "Failed to create the default task list"))
            }
        }
    }

    private fun vaultErrorMessage(error: Throwable, fallback: String): String = when (error) {
        is RosterTooOldException -> error.message ?: fallback
        is ManifestException ->
            "This vault does not match what your devices signed for, so it was not opened. " +
                (error.message ?: "")
        else -> error.message ?: fallback
    }

    /** Runs [writes] off the main thread, then reloads once. */
    private fun write(fallback: String, after: () -> Unit = {}, writes: suspend () -> Unit) {
        if (!writable) {
            _uiState.update { it.copy(errorMessage = session.rotationOwedMessage()) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(saving = true, errorMessage = null) }
            try {
                withContext(Dispatchers.IO) { writes() }
                _uiState.update { it.copy(saving = false) }
                after()
            } catch (t: Throwable) {
                _uiState.update { it.copy(saving = false, errorMessage = vaultErrorMessage(t, fallback)) }
            }
            vault.refresh()
        }
    }

    private suspend fun putTask(id: String, draft: TaskDraft) {
        vault.put(id, TASK_CONTENT_TYPE, TaskRules.serializeTask(draft, TaskTime.stamp(clock())))
    }

    private suspend fun putTasks(drafts: List<Pair<String, TaskDraft>>) {
        val stamp = TaskTime.stamp(clock())
        vault.putAll(drafts.map { (id, draft) -> Queued(id, TASK_CONTENT_TYPE, TaskRules.serializeTask(draft, stamp)) })
    }

    private suspend fun putList(id: String, draft: CoreTaskListDraft) {
        vault.put(id, TASK_LIST_CONTENT_TYPE, TaskRules.serializeList(draft))
    }

    /** Lists, then tasks, then the deletes, so nothing goes before what it held has moved. */
    private suspend fun writePlan(plan: CoreTaskPlan) {
        val stamp = TaskTime.stamp(clock())
        vault.putAll(
            plan.lists.map { Queued(it.id, TASK_LIST_CONTENT_TYPE, TaskRules.serializeList(it.draft)) } +
                plan.tasks.map { Queued(it.id, TASK_CONTENT_TYPE, TaskRules.serializeTask(it.draft, stamp)) } +
                plan.removedTasks.map { Queued(it, TASK_CONTENT_TYPE, "", tombstone = true) } +
                plan.removedLists.map { Queued(it, TASK_LIST_CONTENT_TYPE, "", tombstone = true) }
        )
    }

    /** Applies [plan] unless core refused it, in which case its sentence is shown. */
    private fun runPlan(plan: CoreTaskPlan, fallback: String, after: () -> Unit = {}) {
        plan.refusal?.let { refusal ->
            _uiState.update { it.copy(errorMessage = refusal) }
            return
        }
        if (plan.tasks.isEmpty() && plan.lists.isEmpty() &&
            plan.removedTasks.isEmpty() && plan.removedLists.isEmpty()
        ) {
            return
        }
        write(fallback, after) { writePlan(plan) }
    }

    // --- The form -----------------------------------------------------------

    /** Opens an empty form. The id is issued now, so repeated saves write one object. */
    fun newTask(parentId: String? = null, dueInDays: Long? = null) {
        val state = _uiState.value
        val parent = parentId?.let { id -> state.tasks.firstOrNull { it.id == id } }
        val listId = parent?.let { TaskRules.resolveListId(it.taskListId) } ?: TaskRules.listForScope(state.scope)
        var draft = TaskRules.emptyDraft(listId, parent?.id)
        if (parent == null && dueInDays != null) {
            val day = clock().atZone(zone()).toLocalDate().plusDays(dueInDays)
            draft = draft.copy(dueDate = day.toString())
        }
        _uiState.update {
            it.copy(
                editingId = newUuid(),
                draft = draft,
                creating = true,
                errorMessage = null,
                expanded = if (parent != null) it.expanded + parent.id else it.expanded,
            )
        }
    }

    /** Adds a task with only a title, from the field above the list. False when there was nothing to add. */
    fun quickAdd(title: String): Boolean {
        val draft = TaskRules.quickDraft(title, _uiState.value.scope) ?: return false
        write(
            fallback = "Failed to add task",
            after = { _uiState.update { it.copy(successMessage = "Task added") } },
        ) { putTask(newUuid(), draft) }
        return writable
    }

    /** Opens the full form with what was typed in the quick-add field. */
    fun newTaskTitled(title: String) {
        newTask()
        editDraft { it.copy(title = title.trim()) }
    }

    fun editTask(task: Task) {
        _uiState.update {
            it.copy(editingId = task.id, draft = TaskRules.draftOf(task), creating = false, errorMessage = null)
        }
    }

    fun editDraft(update: (TaskDraft) -> TaskDraft) {
        val draft = _uiState.value.draft ?: return
        _uiState.update { it.copy(draft = update(draft)) }
    }

    fun closeForm() {
        _uiState.update { it.copy(editingId = null, draft = null, creating = false) }
    }

    /**
     * Saves the form. A task edited into another list leaves its parent, and
     * core names the subtasks that follow it.
     */
    fun saveDraft() {
        val state = _uiState.value
        val draft = state.draft ?: return
        val id = state.editingId ?: return
        val original = state.tasks.firstOrNull { it.id == id }
        TaskRules.problemWith(draft)?.let { problem ->
            _uiState.update { it.copy(errorMessage = problem) }
            return
        }
        val listId = TaskRules.resolveListId(draft.taskListId)
        val relisted = original != null && TaskRules.resolveListId(original.taskListId) != listId
        val anchored = TaskRules.withAnchor(draft, original)
        val toWrite = if (relisted) anchored.copy(parentId = null) else anchored
        write(
            fallback = "Failed to save task",
            after = {
                _uiState.update {
                    it.copy(
                        editingId = null,
                        draft = null,
                        creating = false,
                        successMessage = if (original == null) "Task added" else "Task updated",
                    )
                }
            },
        ) {
            putTask(id, toWrite)
            if (relisted) writePlan(TaskRules.relistPlan(state.tasks, id, listId))
        }
    }

    // --- Actions on one task -------------------------------------------------

    /**
     * Ticks or unticks a task. A recurring task that rolls on stays open, and
     * the notice it leaves can put it and its reopened subtasks back.
     */
    fun toggleDone(task: Task) {
        val state = _uiState.value
        _uiState.update { it.copy(rollNotice = null) }
        if (task.done) {
            write("Failed to reopen task") { putTask(task.id, TaskRules.reopen(task)) }
            return
        }
        val tick = TaskRules.tick(task, state.tasks, clock(), zone())
        val reopenedIds = tick.reopened.map { it.id }.toSet()
        val reopened = state.tasks.filter { it.id in reopenedIds }
        write(
            fallback = "Failed to complete task",
            after = {
                if (tick.rolled) {
                    val label = TaskTime.dueLabel(task.copy(dueDate = tick.draft.dueDate), clock(), zone())
                    _uiState.update {
                        it.copy(
                            rollNotice = TaskRollNotice(
                                "\"${task.title}\" is next due ${label ?: "later"}.",
                                task,
                                reopened,
                            ),
                        )
                    }
                }
            },
        ) {
            putTasks(listOf(task.id to tick.draft) + tick.reopened.map { it.id to it.draft })
        }
    }

    fun undoRoll() {
        val notice = _uiState.value.rollNotice ?: return
        _uiState.update { it.copy(rollNotice = null) }
        write("Failed to undo") {
            putTasks((listOf(notice.previous) + notice.reopened).map { it.id to TaskRules.draftOf(it) })
        }
    }

    fun dismissRoll() {
        _uiState.update { it.copy(rollNotice = null) }
    }

    /** Moves a task to the trash; its subtasks go with it, and come back with it. */
    fun deleteTask(task: Task) {
        write("Failed to delete task", after = {
            _uiState.update {
                val open = it.editingId == task.id
                it.copy(
                    editingId = if (open) null else it.editingId,
                    draft = if (open) null else it.draft,
                    successMessage = "Task moved to the trash",
                )
            }
        }) {
            vault.trashIds(listOf(task.id))
        }
    }

    /** Moves a task under [parentId], or to the top level of its list. */
    fun moveTask(task: Task, parentId: String?) {
        if (parentId != null) _uiState.update { it.copy(expanded = it.expanded + parentId) }
        runPlan(TaskRules.movePlan(_uiState.value.tasks, task.id, parentId), "Failed to move task")
    }

    /** Moves a task to the top level of another list, its subtasks with it. */
    fun moveTaskToList(task: Task, listId: String) {
        val tasks = _uiState.value.tasks
        if (TaskRules.resolveListId(task.taskListId) == listId && task.parentId == null) return
        write("Failed to move task") {
            putTask(task.id, TaskRules.draftOf(task).copy(taskListId = listId, parentId = null))
            writePlan(TaskRules.relistPlan(tasks, task.id, listId))
        }
    }

    // --- Lists ---------------------------------------------------------------

    fun createList(name: String, parentId: String? = null) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val id = newUuid()
        write("Failed to create list", after = { setScope(id) }) {
            putList(id, TaskRules.newList(trimmed, parentId))
        }
    }

    fun renameList(list: TaskList, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == list.name) return
        write("Failed to rename list") {
            putList(list.id, CoreTaskListDraft(trimmed, list.parentId, list.color, list.archived, list.hideFromAll, list.raw))
        }
    }

    fun setListColor(list: TaskList, color: String?) {
        if (color == list.color) return
        write("Failed to change the list's colour") {
            putList(list.id, CoreTaskListDraft(list.name, list.parentId, color, list.archived, list.hideFromAll, list.raw))
        }
    }

    fun setListHideFromAll(list: TaskList, hide: Boolean) {
        if (list.hideFromAll == hide) return
        write("Failed to ${if (hide) "hide" else "show"} the list") {
            putList(list.id, CoreTaskListDraft(list.name, list.parentId, list.color, list.archived, hide, list.raw))
        }
    }

    fun setListArchived(list: TaskList, archived: Boolean) {
        if (list.archived == archived || list.id == DEFAULT_TASK_LIST_ID) return
        write(
            "Failed to ${if (archived) "archive" else "restore"} the list",
            after = {
                _uiState.update {
                    val away = it.awayListIds
                    it.copy(
                        scope = if (archived && it.scope in away) TaskScope.ALL.key else it.scope,
                        successMessage = if (archived) "List archived" else "List restored",
                    )
                }
            },
        ) {
            putList(list.id, CoreTaskListDraft(list.name, list.parentId, list.color, archived, list.hideFromAll, list.raw))
        }
    }

    fun moveList(list: TaskList, parentId: String?) {
        runPlan(TaskRules.listMovePlan(_uiState.value.lists, list.id, parentId), "Failed to move list")
    }

    /** Moves a list to the trash, with the tasks and lists inside it. */
    fun deleteList(list: TaskList) {
        write("Failed to delete list", after = {
            _uiState.update {
                it.copy(
                    scope = if (it.scope == list.id) list.parentId ?: TaskScope.ALL.key else it.scope,
                    successMessage = "List moved to the trash",
                )
            }
        }) {
            vault.trashIds(listOf(list.id))
        }
    }

    // --- Import and export ---------------------------------------------------

    /** Every task, or one list's, in core's task export file. */
    fun exportTasks(listId: String?): TaskExportFile {
        val state = _uiState.value
        val tasks = state.tasks.filter { listId == null || TaskRules.resolveListId(it.taskListId) == listId }
        val now = clock()
        return TaskExportFile(
            filename = "sealbook-tasks-${now.atZone(zone()).toLocalDate()}.json",
            data = TaskRules.exportFile(TaskRules.sort(tasks, zone()), state.lists, TaskTime.stamp(now)),
        )
    }

    /**
     * Writes a task file's tasks into [listId] under new ids. Core hands them
     * back parents first, so each subtask's parent already has its new id.
     */
    fun importTasks(content: String, listId: String) {
        val read = try {
            TaskRules.readImport(content)
        } catch (t: Throwable) {
            _uiState.update { it.copy(errorMessage = t.message ?: "That file could not be read.") }
            return
        }
        if (read.tasks.isEmpty()) {
            _uiState.update {
                it.copy(
                    errorMessage = if (read.skipped > 0u) {
                        "Every entry in that file was missing a title."
                    } else {
                        "No tasks could be read from that file."
                    },
                )
            }
            return
        }
        val total = read.tasks.size
        val listName = TaskRules.listName(_uiState.value.lists, listId)
        _uiState.update { it.copy(importProgress = ImportProgress(0, total)) }
        var written = 0
        write(
            fallback = "Import stopped",
            after = {
                val skipped = read.skipped.toInt()
                val done = "Imported $written task${if (written == 1) "" else "s"} into \"$listName\"." +
                    if (skipped > 0) " $skipped entr${if (skipped == 1) "y" else "ies"} had no title and " +
                        "${if (skipped == 1) "was" else "were"} skipped." else ""
                _uiState.update {
                    it.copy(
                        importProgress = null,
                        warningMessage = done.takeIf { skipped > 0 },
                        successMessage = done.takeIf { skipped == 0 },
                    )
                }
            },
        ) {
            try {
                val newIds = mutableMapOf<String, String>()
                for (entry in read.tasks) {
                    val id = newUuid()
                    entry.sourceId?.let { newIds[it] = id }
                    putTask(id, entry.draft.copy(taskListId = listId, parentId = entry.draft.parentId?.let { newIds[it] }))
                    written += 1
                    _uiState.update { it.copy(importProgress = ImportProgress(written, total)) }
                }
            } catch (t: Throwable) {
                _uiState.update { it.copy(importProgress = null) }
                throw IllegalStateException("Import stopped after $written of $total: ${t.message}", t)
            }
        }
    }
}

class TasksViewModelFactory(private val session: Session) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(TasksViewModel::class.java)) {
            return TasksViewModel(session) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
