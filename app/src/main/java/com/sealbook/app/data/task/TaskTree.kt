package com.sealbook.app.data.task

import com.sealbook.app.data.model.Task
import com.sealbook.app.data.model.TaskList
import com.sealbook.app.data.model.TaskScope
import java.time.Instant
import java.time.ZoneId

/**
 * The task tree and the list tree, as the screen draws them.
 *
 * A pointer that is missing, points at itself or sits on a cycle reads as "no
 * parent", as in `CollectionTree`. Which moves are allowed is core's, through
 * [TaskRules.canMove] and [TaskRules.canMoveList].
 */
object TaskTree {

    data class Node<T>(val item: T, val depth: Int, val children: List<Node<T>>)

    /** One drawn task row. */
    data class Row(
        val task: Task,
        val depth: Int,
        val hasChildren: Boolean,
        val expanded: Boolean,
    )

    data class ChildCount(val done: Int, val total: Int)

    private fun <T> resolveParent(id: String, byId: Map<String, T>, parentOf: (T) -> String?): String? {
        val parentId = byId[id]?.let(parentOf)
        if (parentId.isNullOrEmpty() || parentId == id || !byId.containsKey(parentId)) return null
        val seen = mutableSetOf(id)
        var cursor: String? = parentId
        while (cursor != null) {
            if (!seen.add(cursor)) return null
            val next = byId[cursor]?.let(parentOf)
            cursor = if (next != null && byId.containsKey(next)) next else null
        }
        return parentId
    }

    /** The tree over [items]: one whose parent is outside them sits at the top. */
    private fun <T> build(
        items: List<T>,
        idOf: (T) -> String,
        parentOf: (T) -> String?,
        sort: (List<T>) -> List<T>,
    ): List<Node<T>> {
        val byId = items.associateBy(idOf)
        val children = mutableMapOf<String?, MutableList<T>>()
        for (item in items) {
            children.getOrPut(resolveParent(idOf(item), byId, parentOf)) { mutableListOf() }.add(item)
        }
        fun walk(parent: String?, depth: Int): List<Node<T>> =
            sort(children[parent] ?: emptyList()).map { Node(it, depth, walk(idOf(it), depth + 1)) }
        return walk(null, 0)
    }

    fun <T> flatten(nodes: List<Node<T>>): List<Node<T>> {
        val out = mutableListOf<Node<T>>()
        fun walk(list: List<Node<T>>) {
            for (node in list) {
                out.add(node)
                walk(node.children)
            }
        }
        walk(nodes)
        return out
    }

    fun tasks(scoped: List<Task>, zone: ZoneId): List<Node<Task>> =
        build(scoped, { it.id }, { it.parentId }, { TaskRules.sort(it, zone) })

    fun lists(lists: List<TaskList>): List<Node<TaskList>> =
        build(lists, { it.id }, { it.parentId }, TaskRules::sortLists)

    /**
     * The rows for [scope], a [TaskScope] key or a list's id. A list shows its
     * tree with only [expanded] tasks open; a smart view or a search shows every
     * match, each under whichever of its ancestors also matched.
     */
    fun rows(
        tasks: List<Task>,
        scope: String,
        query: String,
        expanded: Set<String>,
        now: Instant,
        zone: ZoneId,
    ): List<Row> {
        val smart = TaskScope.from(scope)
        val searching = query.isNotBlank()
        val scoped = tasks.filter { task ->
            val inScope = if (smart != null) {
                TaskTime.inScope(task, smart, now, zone)
            } else {
                TaskRules.resolveListId(task.taskListId) == scope
            }
            inScope && TaskRules.matches(task, query)
        }
        val openAll = smart != null || searching
        val out = mutableListOf<Row>()
        fun walk(nodes: List<Node<Task>>) {
            for (node in nodes) {
                val open = openAll || node.item.id in expanded
                out.add(Row(node.item, node.depth, node.children.isNotEmpty(), open))
                if (open) walk(node.children)
            }
        }
        walk(tasks(scoped, zone))
        return out
    }

    /** Direct subtasks per parent, for the "2/5" badge. */
    fun childCounts(tasks: List<Task>): Map<String, ChildCount> {
        val ids = tasks.map { it.id }.toSet()
        val counts = mutableMapOf<String, ChildCount>()
        for (task in tasks) {
            val parent = task.parentId ?: continue
            if (parent == task.id || parent !in ids) continue
            val entry = counts[parent] ?: ChildCount(0, 0)
            counts[parent] = ChildCount(entry.done + if (task.done) 1 else 0, entry.total + 1)
        }
        return counts
    }
}
