package com.sealbook.app.data.model

import uniffi.sealbook_core.CoreTask
import uniffi.sealbook_core.CoreTaskDraft
import uniffi.sealbook_core.CoreTaskList
import uniffi.sealbook_core.CoreTaskWrite

/**
 * Core's own records. Every task rule is core's and takes these, so a mapped
 * copy here would only be one more place for a field to be dropped.
 */
typealias Task = CoreTask
typealias TaskDraft = CoreTaskDraft
typealias TaskList = CoreTaskList
typealias TaskWrite = CoreTaskWrite

const val TASK_CONTENT_TYPE = "application/sealbook.task+json"
const val TASK_LIST_CONTENT_TYPE = "application/sealbook.task-list+json"

/** Reserved by `sealbook-protocol`, so each client adopts the list another created. */
const val DEFAULT_TASK_LIST_ID = "00000000-0000-0000-0000-000000000006"
const val DEFAULT_TASK_LIST_NAME = "Default Task List"

/** The views that cut across lists. Any other scope is a list's id. */
enum class TaskScope(val key: String, val label: String) {
    TODAY("today", "Today"),
    OVERDUE("overdue", "Overdue"),
    ALL("all", "All tasks"),
    COMPLETED("completed", "Completed");

    companion object {
        fun from(key: String): TaskScope? = entries.firstOrNull { it.key == key }
    }
}
