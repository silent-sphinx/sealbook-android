package com.sealbook.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CoreTaskDraft
import uniffi.sealbook_core.CoreTaskListDraft
import uniffi.sealbook_core.defaultTaskListId
import uniffi.sealbook_core.taskKeys
import uniffi.sealbook_core.taskListKeys
import uniffi.sealbook_core.taskListWrite
import uniffi.sealbook_core.taskParse
import uniffi.sealbook_core.taskWrite

/**
 * The shared task fixture, through the same core the CLI and the web client run.
 *
 * Held to the same document as `sealbook-core/tests/tasks.rs` and
 * `sealbook-web/src/lib/taskParity.test.ts`. This app's tasks are core's own
 * records, so the payload is checked here and the rules in `TaskRulesTest`.
 */
class TaskPayloadTest {

    private val fixture = JSONObject(SharedFixtures.read("payloads/tasks.json"))
    private val now: String = fixture.getString("now")
    private val constants = fixture.getJSONObject("constants")

    private fun strings(array: JSONArray?): List<String> =
        if (array == null) emptyList() else (0 until array.length()).map { array.getString(it) }

    @Test
    fun `the constants and key sets are core's`() {
        assertEquals(constants.getString("default_list_id"), defaultTaskListId())
        assertEquals(strings(constants.getJSONArray("task_keys")), taskKeys())
        assertEquals(strings(constants.getJSONArray("list_keys")), taskListKeys())
    }

    @Test
    fun `a payload from a newer schema major is read but never written over`() {
        val refusals = fixture.getJSONArray("refusals")
        val future = """{"@type":"Task","version":"2.0","title":"t"}"""
        assertFalse(taskParse("t1", future).readable)
        assertEquals(
            refusals.getJSONObject(0).getString("error"),
            refusalOf { taskWrite(taskParse("t1", future).let { draftFrom(it.raw) }, now) },
        )
        assertEquals(
            refusals.getJSONObject(1).getString("error"),
            refusalOf {
                taskListWrite(
                    CoreTaskListDraft(
                        name = "edited",
                        parentId = null,
                        color = null,
                        archived = false,
                        hideFromAll = false,
                        raw = """{"@type":"TaskList","version":"3.1","name":"x"}""",
                    ),
                    "2026-05-01T00:00:00Z",
                )
            },
        )
    }

    @Test
    fun `a repeat rule this build cannot name is put back`() {
        val raw =
            """{"@type":"Task","title":"t","recurrence":{"frequency":"hourly"},"recurrenceAnchor":"2026-11-01"}"""
        val task = taskParse("t2", raw)
        assertNull(task.recurrence)
        val written = JSONObject(
            taskWrite(
                CoreTaskDraft(
                    title = task.title,
                    notes = "",
                    done = false,
                    completedAt = null,
                    completions = emptyList(),
                    dueDate = null,
                    priority = null,
                    tags = emptyList(),
                    taskListId = task.taskListId,
                    parentId = null,
                    recurrence = null,
                    unreadableRecurrence = task.unreadableRecurrence,
                    recurrenceAnchor = task.recurrenceAnchor,
                    createdAt = null,
                    raw = task.raw,
                ),
                now,
            ),
        )
        assertEquals("hourly", written.getJSONObject("recurrence").getString("frequency"))
        assertEquals("2026-11-01", written.getString("recurrenceAnchor"))
    }

    private fun draftFrom(raw: String) = CoreTaskDraft(
        title = "edited",
        notes = "",
        done = false,
        completedAt = null,
        completions = emptyList(),
        dueDate = null,
        priority = null,
        tags = emptyList(),
        taskListId = defaultTaskListId(),
        parentId = null,
        recurrence = null,
        unreadableRecurrence = null,
        recurrenceAnchor = null,
        createdAt = null,
        raw = raw,
    )

    private fun refusalOf(run: () -> Unit): String =
        try {
            run()
            "no refusal"
        } catch (_: CoreException.PayloadSchema) {
            "PayloadSchema"
        }
}
