package com.sealbook.app.data.note

import com.sealbook.app.data.model.DEFAULT_NOTEBOOK_ID
import com.sealbook.app.data.model.Notebook
import com.sealbook.app.data.task.TaskTree

/**
 * The notebook tree.
 *
 * A notebook points at its parent, as a note does, so the shape lives in the
 * notebooks. A pointer that is missing or loops reads as "no parent"; that walk
 * is [TaskTree]'s, which every nested list shares.
 */
object NotebookTree {

    fun build(notebooks: List<Notebook>): List<TaskTree.Node<Notebook>> =
        TaskTree.build(notebooks, { it.id }, { it.parentId }, NoteSerialization::sortNotebooks)

    /** The notebook and every one nested under it, itself first. */
    fun subtree(notebooks: List<Notebook>, id: String): List<String> {
        val root = TaskTree.flatten(build(notebooks)).firstOrNull { it.item.id == id } ?: return listOf(id)
        return TaskTree.flatten(listOf(root)).map { it.item.id }
    }

    /** The top-level notebook [id] sits under, itself when it is one. */
    fun root(notebooks: List<Notebook>, id: String): Notebook? {
        val byId = notebooks.associateBy { it.id }
        var current = byId[id] ?: return null
        val seen = mutableSetOf(current.id)
        while (true) {
            val parent = current.parentId?.let { byId[it] } ?: return current
            if (!seen.add(parent.id)) return current
            current = parent
        }
    }

    /** The notebook [id] sits directly in, or null at the top level. */
    fun parent(notebooks: List<Notebook>, id: String): Notebook? =
        TaskTree.flatten(build(notebooks)).firstOrNull { node -> node.children.any { it.item.id == id } }?.item

    /** The notebooks directly inside [id]. */
    fun children(notebooks: List<Notebook>, id: String): List<Notebook> =
        TaskTree.flatten(build(notebooks)).firstOrNull { it.item.id == id }?.children.orEmpty().map { it.item }

    /**
     * Whether [notebook] is offered the overview switch. Only a top-level one can
     * be hidden, taking everything inside it along. A nested one that is already
     * hidden keeps the switch, or it could never be shown again.
     */
    fun canToggleHidden(notebooks: List<Notebook>, notebook: Notebook): Boolean =
        notebook.hideFromAll || build(notebooks).any { it.item.id == notebook.id }

    /**
     * Whether [id] may sit under [parentId]. The default notebook stays at the top
     * level: it is where a note with no notebook lands, so burying it would hide
     * those notes.
     */
    fun canMove(notebooks: List<Notebook>, id: String, parentId: String?): Boolean {
        if (id == DEFAULT_NOTEBOOK_ID) return parentId == null
        if (parentId == null) return true
        if (notebooks.none { it.id == parentId }) return false
        return parentId !in subtree(notebooks, id)
    }
}
