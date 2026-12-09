package com.sealbook.app

import com.sealbook.app.data.model.DEFAULT_TASK_LIST_ID
import com.sealbook.app.data.model.Task
import com.sealbook.app.data.model.TaskScope
import com.sealbook.app.data.task.TaskRules
import com.sealbook.app.data.task.TaskTime
import com.sealbook.app.data.task.TaskTree
import java.time.Instant
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_core.CoreTaskAgendaItem
import uniffi.sealbook_core.CoreTaskClock
import uniffi.sealbook_core.CoreTaskOrderItem
import uniffi.sealbook_core.CoreTaskPlan
import uniffi.sealbook_core.taskAgenda
import uniffi.sealbook_core.taskComplete

/**
 * The shared task rules fixture through this app's wrappers, held to the same
 * document as `sealbook-core/tests/task_rules.rs` and the web client's
 * `taskRulesParity.test.ts`, then the zone boundary only this app draws.
 */
class TaskRulesTest {

    private val fixture = JSONObject(SharedFixtures.read("payloads/task-rules.json"))
    private val now: String = fixture.getString("now")
    private val paris: ZoneId = ZoneId.of("Europe/Paris")

    private fun objects(array: JSONArray): List<JSONObject> = (0 until array.length()).map { array.getJSONObject(it) }

    private fun strings(array: JSONArray): List<String> = (0 until array.length()).map { array.getString(it) }

    private fun tasksOf(array: JSONArray): List<Task> =
        objects(array).map { TaskRules.parseTask(it.getString("id"), it.getString("raw")) }

    private fun written(array: JSONArray): List<Pair<String, String>> =
        objects(array).map { it.getString("id") to it.getString("payload") }

    private fun JSONObject.optText(key: String): String? = if (isNull(key)) null else optString(key, null)

    @Test
    fun `every tick writes what the fixture holds`() {
        for (case in objects(fixture.getJSONArray("completions"))) {
            val name = case.getString("case")
            val tasks = tasksOf(case.getJSONArray("tasks"))
            val task = tasks.first { it.id == case.getString("id") }
            val clock = case.getJSONObject("clock")
            val result = taskComplete(
                task,
                tasks,
                CoreTaskClock(
                    now = clock.getString("now"),
                    today = clock.getString("today"),
                    dueLocal = clock.optText("due_local"),
                    anchorLocal = clock.optText("anchor_local"),
                ),
            )
            assertEquals(name, case.getBoolean("rolled"), result.rolled)
            assertEquals(name, case.optText("local_due"), result.localDue)
            val writes = listOf(task.id to TaskRules.serializeTask(result.task, now)) +
                result.reopened.map { it.id to TaskRules.serializeTask(it.draft, now) }
            assertEquals(name, written(case.getJSONArray("writes")), writes)
        }
    }

    @Test
    fun `this device's clock and zone give core the fixture's values`() {
        val case = objects(fixture.getJSONArray("completions")).first { !it.isNull("local_due") }
        val task = tasksOf(case.getJSONArray("tasks")).first { it.id == case.getString("id") }
        val clock = TaskTime.clock(task, Instant.parse(now), paris)
        val expected = case.getJSONObject("clock")
        assertEquals(expected.getString("today"), clock.today)
        assertEquals(expected.getString("due_local"), clock.dueLocal)

        val tick = TaskRules.tick(task, listOf(task), Instant.parse(now), paris)
        assertEquals(
            TaskTime.storedFromLocal(case.getString("local_due"), paris),
            tick.draft.dueDate,
        )
        assertEquals("2026-11-09T17:30:00Z", tick.draft.dueDate)
    }

    private fun planFor(case: JSONObject): CoreTaskPlan {
        val tasks = tasksOf(case.getJSONArray("tasks"))
        val lists = objects(case.getJSONArray("lists")).map {
            TaskRules.parseList(it.getString("id"), it.getString("raw"))
        }
        val id = case.getString("id")
        val parent = case.optText("parent_id")
        return when (val action = case.getString("action")) {
            "remove" -> TaskRules.removePlan(tasks, id)
            "move" -> TaskRules.movePlan(tasks, id, parent)
            "relist" -> TaskRules.relistPlan(tasks, id, parent.orEmpty())
            "list_move" -> TaskRules.listMovePlan(lists, id, parent)
            "list_remove" -> TaskRules.listRemovePlan(lists, tasks, id)
            else -> error("unknown action $action")
        }
    }

    @Test
    fun `every plan writes what the fixture holds`() {
        for (case in objects(fixture.getJSONArray("plans"))) {
            val name = case.getString("case")
            val plan = planFor(case)
            assertEquals(name, case.optText("refusal"), plan.refusal)
            assertEquals(
                name,
                written(case.getJSONArray("task_writes")),
                plan.tasks.map { it.id to TaskRules.serializeTask(it.draft, now) },
            )
            assertEquals(
                name,
                written(case.getJSONArray("list_writes")),
                plan.lists.map { it.id to TaskRules.serializeList(it.draft, now) },
            )
            assertEquals(name, strings(case.getJSONArray("removed_tasks")), plan.removedTasks)
            assertEquals(name, strings(case.getJSONArray("removed_lists")), plan.removedLists)
        }
    }

    @Test
    fun `every order is the one the fixture holds`() {
        for (case in objects(fixture.getJSONArray("orders"))) {
            val items = objects(case.getJSONArray("items")).map {
                CoreTaskOrderItem(
                    id = it.getString("id"),
                    title = it.getString("title"),
                    done = it.getBoolean("done"),
                    dueAt = if (it.has("due_at")) it.getDouble("due_at") else null,
                    priority = if (it.has("priority")) it.getInt("priority").toUInt() else null,
                )
            }
            assertEquals(case.getString("case"), strings(case.getJSONArray("order")), uniffi.sealbook_core.orderTasks(items))
        }
    }

    @Test
    fun `every agenda is the one the fixture holds`() {
        for (case in objects(fixture.getJSONArray("agendas"))) {
            val items = objects(case.getJSONArray("items")).map {
                CoreTaskAgendaItem(
                    id = it.getString("id"),
                    title = it.getString("title"),
                    done = it.getBoolean("done"),
                    dueLocal = it.optString("due_local").ifEmpty { null },
                    completedLocal = it.optString("completed_local").ifEmpty { null },
                    priority = if (it.has("priority")) it.getInt("priority").toUInt() else null,
                )
            }
            val expected = case.getJSONObject("agenda")
            val agenda = taskAgenda(items, case.getString("now_local"))
            val name = case.getString("case")
            assertEquals(name, strings(expected.getJSONArray("overdue")), agenda.overdue)
            assertEquals(name, strings(expected.getJSONArray("today")), agenda.today)
            assertEquals(name, strings(expected.getJSONArray("tomorrow")), agenda.tomorrow)
            assertEquals(name, strings(expected.getJSONArray("week")), agenda.week)
            assertEquals(name, strings(expected.getJSONArray("later")), agenda.later)
            assertEquals(name, strings(expected.getJSONArray("undated")), agenda.undated)
            assertEquals(name, strings(expected.getJSONArray("done_today")), agenda.doneToday)
        }
    }

    @Test
    fun `the coming week is labelled by weekday`() {
        val at = Instant.parse("2026-11-02T08:00:00Z")
        val label = { due: String -> TaskTime.dueLabel(task("w", """{"title":"W","dueDate":"$due"}"""), at, paris) }
        assertEquals(java.time.LocalDate.parse("2026-11-04").format(java.time.format.DateTimeFormatter.ofPattern("EEE")), label("2026-11-04"))
        assertEquals("Nov 9", label("2026-11-09"))
    }

    @Test
    fun `every import reads as the fixture holds`() {
        val refusal = fixture.getJSONObject("refusals").getString("import")
        for (case in objects(fixture.getJSONArray("imports"))) {
            val name = case.getString("case")
            if (case.getBoolean("refused")) {
                val message = runCatching { TaskRules.readImport(case.getString("text")) }.exceptionOrNull()?.message
                assertEquals(name, refusal, message)
                continue
            }
            val read = TaskRules.readImport(case.getString("text"))
            assertEquals(name, case.getInt("skipped"), read.skipped.toInt())
            assertEquals(
                name,
                objects(case.getJSONArray("tasks")).map { it.optText("source_id") to it.getString("payload") },
                read.tasks.map { it.sourceId to TaskRules.serializeTask(it.draft, now) },
            )
        }
    }

    // --- What only this app does --------------------------------------------

    private fun task(id: String, json: String): Task = TaskRules.parseTask(id, json)

    @Test
    fun `a draft writes a task back unchanged, untitled included`() {
        val untitled = task("u", """{"@type":"Task","dueDate":"2026-11-02","x":1}""")
        assertTrue(untitled.derivedTitle)
        val again = TaskRules.parseTask("u", TaskRules.serializeTask(TaskRules.draftOf(untitled), now))
        assertTrue(again.derivedTitle)
        assertEquals("2026-11-02", again.dueDate)
        assertTrue(again.raw.contains("\"x\":1"))
    }

    @Test
    fun `a timed task keeps its wall-clock time across a clock change`() {
        val london = ZoneId.of("Europe/London")
        val weekly = task(
            "w",
            """{"title":"Swim","dueDate":"2026-03-22T09:00:00Z","recurrence":{"frequency":"weekly"}}""",
        )
        val tick = TaskRules.tick(weekly, listOf(weekly), Instant.parse("2026-03-22T10:00:00Z"), london)
        // 09:00 in GMT, then 09:00 in BST, which is an hour earlier in UTC.
        assertEquals("2026-03-29T08:00:00Z", tick.draft.dueDate)
    }

    @Test
    fun `a task due just after local midnight is due on its local day`() {
        val late = task("l", """{"title":"Call","dueDate":"2026-11-02T23:30:00Z"}""")
        val evening = Instant.parse("2026-11-02T22:00:00Z")
        assertEquals("2026-11-03", TaskTime.dueDay(late, paris).toString())
        // 23:00 in Paris on the 2nd, with the task due at 00:30 on the 3rd.
        assertEquals(listOf("l"), TaskTime.agenda(listOf(late), evening, paris).tomorrow)
        assertEquals(listOf("l"), TaskTime.agenda(listOf(late), evening, ZoneId.of("UTC")).today)
        assertFalse(TaskTime.isOverdue(late, evening, paris))
        assertTrue(TaskTime.isOverdue(late, Instant.parse("2026-11-03T00:00:00Z"), paris))
    }

    @Test
    fun `an all-day task is overdue only from the next day`() {
        val due = task("d", """{"title":"Bins","dueDate":"2026-11-02"}""")
        assertFalse(TaskTime.isOverdue(due, Instant.parse("2026-11-02T22:59:00Z"), paris))
        assertTrue(TaskTime.isOverdue(due, Instant.parse("2026-11-02T23:00:00Z"), paris))
        assertEquals("Today", TaskTime.dueLabel(due, Instant.parse("2026-11-02T08:00:00Z"), paris))
        assertEquals("Tomorrow", TaskTime.dueLabel(due, Instant.parse("2026-11-01T08:00:00Z"), paris))
    }

    @Test
    fun `a list shows only expanded subtasks, a smart view shows every match`() {
        val list = "00000000-0000-0000-0000-000000000006"
        val tasks = listOf(
            task("p", """{"title":"Parent","dueDate":"2026-11-02"}"""),
            task("c", """{"title":"Child","parentId":"p","dueDate":"2026-11-02"}"""),
            task("g", """{"title":"Grandchild","parentId":"c","done":true}"""),
        )
        val at = Instant.parse("2026-11-02T08:00:00Z")
        val closed = TaskTree.rows(tasks, list, "", emptySet(), at, paris)
        assertEquals(listOf("p"), closed.map { it.task.id })
        assertTrue(closed[0].hasChildren)
        val open = TaskTree.rows(tasks, list, "", setOf("p", "c"), at, paris)
        assertEquals(listOf("p" to 0, "c" to 1, "g" to 2), open.map { it.task.id to it.depth })

        val upNext = TaskTree.rows(tasks, TaskScope.UP_NEXT.key, "", emptySet(), at, paris)
        assertEquals(listOf("p" to 0, "c" to 1), upNext.map { it.task.id to it.depth })
        val searched = TaskTree.rows(tasks, list, "grand", emptySet(), at, paris)
        assertEquals(listOf("g" to 0), searched.map { it.task.id to it.depth })

        assertEquals(TaskTree.ChildCount(0, 1), TaskTree.childCounts(tasks)["p"])
        assertEquals(TaskTree.ChildCount(1, 1), TaskTree.childCounts(tasks)["c"])
        assertNull(TaskTree.childCounts(tasks)["g"])
    }

    @Test
    fun `a saved form keeps the anchor only while the rule and the due date are unchanged`() {
        val stored = task(
            "r",
            """{"title":"Gym","dueDate":"2026-11-09","recurrence":{"frequency":"weekly"},"recurrenceAnchor":"2026-10-05"}""",
        )
        val renamed = TaskRules.draftOf(stored).copy(title = "Gym, legs")
        assertEquals("2026-10-05", TaskRules.withAnchor(renamed, stored).recurrenceAnchor)

        val moved = TaskRules.draftOf(stored).copy(dueDate = "2026-11-10")
        assertEquals("2026-11-10", TaskRules.withAnchor(moved, stored).recurrenceAnchor)

        val stopped = TaskRules.draftOf(stored).copy(recurrence = null)
        assertNull(TaskRules.withAnchor(stopped, stored).recurrenceAnchor)

        val fresh = TaskRules.draftOf(stored).copy(raw = null)
        assertEquals("2026-11-09", TaskRules.withAnchor(fresh, null).recurrenceAnchor)
    }

    @Test
    fun `a form without a title, or repeating without a due date, says why`() {
        val blank = TaskRules.emptyDraft("00000000-0000-0000-0000-000000000006")
        assertEquals("Give the task a title.", TaskRules.problemWith(blank))
        val repeating = TaskRules.draftOf(
            task("r", """{"title":"Gym","dueDate":"2026-11-09","recurrence":{"frequency":"weekly"}}"""),
        ).copy(dueDate = null)
        assertEquals("Set a due date to repeat a task.", TaskRules.problemWith(repeating))
        assertNull(TaskRules.problemWith(repeating.copy(dueDate = "2026-11-09")))
    }

    @Test
    fun quickDraftKeepsTheTrimmedTitleAndJoinsTheOpenList() {
        val draft = TaskRules.quickDraft("  Call Sam  ", "list-1")!!
        assertEquals("Call Sam", draft.title)
        assertEquals("list-1", draft.taskListId)
        assertNull(draft.dueDate)
        assertNull(draft.parentId)
    }

    @Test
    fun quickDraftUnderAViewAcrossListsJoinsTheDefaultList() {
        assertEquals(DEFAULT_TASK_LIST_ID, TaskRules.quickDraft("Call Sam", TaskScope.UP_NEXT.key)!!.taskListId)
        assertEquals(DEFAULT_TASK_LIST_ID, TaskRules.quickDraft("Call Sam", TaskScope.ALL.key)!!.taskListId)
    }

    @Test
    fun quickDraftIgnoresABlankTitle() {
        assertNull(TaskRules.quickDraft("   ", "list-1"))
    }
}
