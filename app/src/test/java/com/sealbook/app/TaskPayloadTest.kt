package com.sealbook.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CoreNthWeekday
import uniffi.sealbook_core.CoreRecurrence
import uniffi.sealbook_core.CoreRecurrenceFrequency
import uniffi.sealbook_core.CoreTaskDraft
import uniffi.sealbook_core.CoreTaskList
import uniffi.sealbook_core.CoreTaskListDraft
import uniffi.sealbook_core.defaultTaskListId
import uniffi.sealbook_core.normalizeDueDate
import uniffi.sealbook_core.taskKeys
import uniffi.sealbook_core.taskListKeys
import uniffi.sealbook_core.taskListParse
import uniffi.sealbook_core.taskListTone
import uniffi.sealbook_core.taskListWrite
import uniffi.sealbook_core.taskParse
import uniffi.sealbook_core.taskWrite

/**
 * The shared task fixture, through the same core the CLI and the web client run.
 *
 * Held to the same document as `sealbook-core/tests/tasks.rs` and
 * `sealbook-web/src/lib/taskParity.test.ts`. This app has no tasks screen yet, so
 * there is no app-side model to check: the test is what keeps a future one from
 * starting on different bytes.
 */
class TaskPayloadTest {

    private val fixture = JSONObject(SharedFixtures.read("payloads/tasks.json"))
    private val now: String = fixture.getString("now")
    private val constants = fixture.getJSONObject("constants")

    private fun strings(array: JSONArray?): List<String> =
        if (array == null) emptyList() else (0 until array.length()).map { array.getString(it) }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (has(key) && !isNull(key)) getString(key) else null

    private fun JSONObject.optUIntOrNull(key: String): UInt? =
        if (has(key) && !isNull(key)) getInt(key).toUInt() else null

    private fun ruleOf(json: JSONObject): CoreRecurrence = CoreRecurrence(
        frequency = when (json.getString("frequency")) {
            "daily" -> CoreRecurrenceFrequency.DAILY
            "weekly" -> CoreRecurrenceFrequency.WEEKLY
            "monthly" -> CoreRecurrenceFrequency.MONTHLY
            "yearly" -> CoreRecurrenceFrequency.YEARLY
            else -> error("the fixture names a frequency core does not: ${json.getString("frequency")}")
        },
        interval = json.optUIntOrNull("interval"),
        until = json.optStringOrNull("until"),
        count = json.optUIntOrNull("count"),
        weekdays = (json.optJSONArray("weekdays") ?: JSONArray()).let { array ->
            (0 until array.length()).map { array.getInt(it).toUInt() }
        },
        dayOfMonth = json.optUIntOrNull("day_of_month"),
        nthWeekday = json.optJSONObject("nth_weekday")?.let {
            CoreNthWeekday(it.getInt("ordinal").toUInt(), it.getInt("weekday").toUInt())
        },
    )

    private fun draftOf(json: JSONObject) = CoreTaskDraft(
        title = json.getString("title"),
        notes = json.getString("notes"),
        done = json.getBoolean("done"),
        completedAt = json.optStringOrNull("completed_at"),
        completions = strings(json.optJSONArray("completions")),
        dueDate = json.optStringOrNull("due_date"),
        priority = json.optUIntOrNull("priority"),
        tags = strings(json.optJSONArray("tags")),
        taskListId = json.getString("task_list_id"),
        parentId = json.optStringOrNull("parent_id"),
        recurrence = json.optJSONObject("recurrence")?.let { ruleOf(it) },
        unreadableRecurrence = json.optStringOrNull("unreadable_recurrence"),
        recurrenceAnchor = json.optStringOrNull("recurrence_anchor"),
        createdAt = json.optStringOrNull("created_at"),
        raw = json.optStringOrNull("raw"),
    )

    private fun listDraftOf(json: JSONObject) = CoreTaskListDraft(
        name = json.getString("name"),
        parentId = json.optStringOrNull("parent_id"),
        color = json.optStringOrNull("color"),
        raw = json.optStringOrNull("raw"),
    )

    private fun listOf(json: JSONObject) = CoreTaskList(
        id = json.getString("id"),
        name = json.getString("name"),
        parentId = json.optStringOrNull("parent_id"),
        color = json.optStringOrNull("color"),
        readable = json.getBoolean("readable"),
        raw = json.getString("raw"),
    )

    @Test
    fun `the constants and key sets are core's`() {
        assertEquals(constants.getString("default_list_id"), defaultTaskListId())
        assertEquals(strings(constants.getJSONArray("task_keys")), taskKeys())
        assertEquals(strings(constants.getJSONArray("list_keys")), taskListKeys())
    }

    @Test
    fun `every task payload has the one spelling the fixture holds`() {
        val writes = fixture.getJSONArray("writes")
        for (index in 0 until writes.length()) {
            val write = writes.getJSONObject(index)
            assertEquals(
                write.getString("case"),
                write.getString("payload"),
                taskWrite(draftOf(write.getJSONObject("draft")), now),
            )
        }
    }

    @Test
    fun `every task reads back as the record the fixture holds`() {
        val parses = fixture.getJSONArray("parses")
        for (index in 0 until parses.length()) {
            val parse = parses.getJSONObject(index)
            val case = parse.getString("case")
            val expected = parse.getJSONObject("task")
            val task = taskParse(parse.getString("id"), parse.getString("raw"))

            assertEquals(case, expected.getString("title"), task.title)
            assertEquals(case, expected.getBoolean("derived_title"), task.derivedTitle)
            assertEquals(case, expected.getString("notes"), task.notes)
            assertEquals(case, expected.getBoolean("done"), task.done)
            assertEquals(case, expected.optStringOrNull("completed_at"), task.completedAt)
            assertEquals(case, strings(expected.optJSONArray("completions")), task.completions)
            assertEquals(case, expected.optStringOrNull("due_date"), task.dueDate)
            assertEquals(case, expected.optUIntOrNull("priority"), task.priority)
            assertEquals(case, strings(expected.optJSONArray("tags")), task.tags)
            assertEquals(case, expected.getString("task_list_id"), task.taskListId)
            assertEquals(case, expected.optStringOrNull("parent_id"), task.parentId)
            assertEquals(
                case,
                expected.optJSONObject("recurrence")?.let { ruleOf(it) },
                task.recurrence,
            )
            assertEquals(
                case,
                expected.optStringOrNull("unreadable_recurrence"),
                task.unreadableRecurrence,
            )
            assertEquals(case, expected.optStringOrNull("recurrence_anchor"), task.recurrenceAnchor)
            assertEquals(case, expected.optStringOrNull("created_at"), task.createdAt)
            assertEquals(case, expected.optStringOrNull("updated_at"), task.updatedAt)
            assertEquals(case, expected.getBoolean("readable"), task.readable)
        }
    }

    @Test
    fun `every due value normalises as the fixture holds`() {
        val dues = fixture.getJSONArray("due_dates")
        for (index in 0 until dues.length()) {
            val due = dues.getJSONObject(index)
            assertEquals(
                due.getString("case"),
                due.optStringOrNull("normalized"),
                normalizeDueDate(due.getString("value")),
            )
        }
    }

    @Test
    fun `every list payload has the one spelling the fixture holds`() {
        val writes = fixture.getJSONArray("list_writes")
        for (index in 0 until writes.length()) {
            val write = writes.getJSONObject(index)
            assertEquals(
                write.getString("case"),
                write.getString("payload"),
                taskListWrite(listDraftOf(write.getJSONObject("draft"))),
            )
        }
    }

    @Test
    fun `every list reads back as the record the fixture holds`() {
        val parses = fixture.getJSONArray("list_parses")
        for (index in 0 until parses.length()) {
            val parse = parses.getJSONObject(index)
            assertEquals(
                parse.getString("case"),
                listOf(parse.getJSONObject("list")),
                taskListParse(parse.getString("id"), parse.getString("raw")),
            )
        }
    }

    @Test
    fun `every list resolves to the colour the fixture holds`() {
        val tones = fixture.getJSONArray("tones")
        for (index in 0 until tones.length()) {
            val tone = tones.getJSONObject(index)
            val lists = tone.getJSONArray("lists")
            assertEquals(
                tone.getString("case"),
                tone.getString("tone"),
                taskListTone((0 until lists.length()).map { listOf(lists.getJSONObject(it)) }, tone.getString("id")),
            )
        }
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
                        raw = """{"@type":"TaskList","version":"3.1","name":"x"}""",
                    ),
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
