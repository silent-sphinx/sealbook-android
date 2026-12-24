package com.sealbook.app.data.note

import com.sealbook.app.data.model.Note
import com.sealbook.app.data.model.NoteSort

/**
 * The notebook's note tree.
 *
 * A note points at its parent, so the shape lives in the notes rather than in a
 * stored tree. Nothing validates those pointers: two devices editing offline can
 * each make the other's note the parent, and a note whose parent was deleted
 * keeps pointing at an id that is gone. Both are read here as "no parent" rather
 * than being allowed to hide a note or spin a walk forever.
 */
object NoteTree {

    data class Node(
        val note: Note,
        val depth: Int,
        val children: List<Node>,
    )

    /**
     * Whether the note [id] was deleted between two reads of the vault. A new note
     * is missing from both until its first save lands, which is not a deletion.
     */
    fun wasRemoved(id: String, before: List<Note>, after: List<Note>): Boolean =
        before.any { it.id == id } && after.none { it.id == id }

    /**
     * The parent to actually use for a note: its own, unless that is missing, is
     * itself, or sits on a chain that leads back to it.
     */
    private fun resolveParent(id: String, byId: Map<String, Note>): String? {
        val parentId = byId[id]?.parentId
        if (parentId.isNullOrEmpty() || parentId == id || !byId.containsKey(parentId)) return null
        val seen = mutableSetOf(id)
        var cursor: String? = parentId
        while (cursor != null) {
            if (cursor in seen) return null
            seen.add(cursor)
            val next = byId[cursor]?.parentId
            cursor = if (next != null && byId.containsKey(next)) next else null
        }
        return parentId
    }

    /**
     * The tree for one notebook. A note whose parent is in another notebook sits
     * at this notebook's top level, so moving a parent never hides its children.
     */
    fun build(notes: List<Note>, notebookId: String, sort: NoteSort = NoteSort.UPDATED): List<Node> {
        val scoped = notes.filter { NoteSerialization.resolveNotebookId(it.notebookId) == notebookId }
        val byId = scoped.associateBy { it.id }
        val children = mutableMapOf<String?, MutableList<Note>>()
        for (note in scoped) {
            val parent = resolveParent(note.id, byId)
            children.getOrPut(parent) { mutableListOf() }.add(note)
        }
        fun walk(parent: String?, depth: Int): List<Node> =
            NoteSerialization.sortNotes(children[parent] ?: emptyList(), sort).map { note ->
                Node(note = note, depth = depth, children = walk(note.id, depth + 1))
            }
        return walk(null, 0)
    }

    /**
     * The notes above [parentId], outermost first, for a breadcrumb. Stops at a
     * missing parent or a cycle rather than walking forever.
     */
    fun ancestors(notes: List<Note>, parentId: String?): List<Note> {
        val byId = notes.associateBy { it.id }
        val chain = ArrayDeque<Note>()
        val seen = mutableSetOf<String>()
        var cursor = parentId
        while (cursor != null && seen.add(cursor)) {
            val note = byId[cursor] ?: break
            chain.addFirst(note)
            cursor = note.parentId?.takeIf { it.isNotEmpty() }
        }
        return chain.toList()
    }

    /** The note and everything under it, the note itself first. */
    fun subtree(notes: List<Note>, id: String): List<String> {
        val byId = notes.associateBy { it.id }
        val childrenOf = mutableMapOf<String, MutableList<String>>()
        for (note in notes) {
            val parent = resolveParent(note.id, byId) ?: continue
            childrenOf.getOrPut(parent) { mutableListOf() }.add(note.id)
        }
        val out = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        val stack = ArrayDeque<String>()
        stack.addLast(id)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            if (!seen.add(current)) continue
            out.add(current)
            childrenOf[current]?.forEach { stack.addLast(it) }
        }
        return out
    }

    /** Whether [id] may be dropped under [parentId] without the tree eating itself. */
    fun canReparent(notes: List<Note>, id: String, parentId: String?): Boolean {
        if (parentId == null) return true
        if (parentId == id) return false
        if (notes.none { it.id == parentId }) return false
        return parentId !in subtree(notes, id)
    }

    /** Depth-first order, which is the order the list draws rows in. */
    fun flatten(nodes: List<Node>): List<Node> {
        val out = mutableListOf<Node>()
        fun walk(list: List<Node>) {
            for (node in list) {
                out.add(node)
                walk(node.children)
            }
        }
        walk(nodes)
        return out
    }

    /** The ancestors of a note, nearest first, so the list can reveal it. */
    fun ancestorsOf(notes: List<Note>, id: String): List<String> {
        val byId = notes.associateBy { it.id }
        val out = mutableListOf<String>()
        val seen = mutableSetOf(id)
        var cursor = resolveParent(id, byId)
        while (cursor != null && cursor !in seen) {
            out.add(cursor)
            seen.add(cursor)
            cursor = resolveParent(cursor, byId)
        }
        return out
    }
}
