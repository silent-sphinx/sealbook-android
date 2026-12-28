package com.sealbook.app

import com.sealbook.app.data.model.DEFAULT_NOTEBOOK_ID
import com.sealbook.app.data.model.Notebook
import com.sealbook.app.data.note.NoteSerialization
import com.sealbook.app.data.note.NotebookTree
import com.sealbook.app.data.task.TaskTree
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotebookTreeTest {
    private fun book(id: String, parentId: String? = null) = Notebook(id = id, name = id, parentId = parentId)

    private val books = listOf(book("a"), book("b", "a"), book("c", "b"), book("d"))

    @Test
    fun `notebooks nest under their parent and draw depth first`() {
        val rows = TaskTree.flatten(NotebookTree.build(books)).map { it.item.id to it.depth }
        assertEquals(listOf("a" to 0, "b" to 1, "c" to 2, "d" to 0), rows)
    }

    @Test
    fun `a subtree lists the notebook first and everything inside it`() {
        assertEquals(listOf("a", "b", "c"), NotebookTree.subtree(books, "a"))
        assertEquals(listOf("d"), NotebookTree.subtree(books, "d"))
    }

    @Test
    fun `a notebook cannot move inside itself or its own descendants`() {
        assertTrue(NotebookTree.canMove(books, "c", "a"))
        assertTrue(NotebookTree.canMove(books, "a", null))
        assertFalse(NotebookTree.canMove(books, "a", "c"))
        assertFalse(NotebookTree.canMove(books, "a", "a"))
        assertFalse(NotebookTree.canMove(books, "a", "gone"))
    }

    @Test
    fun `the default notebook stays at the top level`() {
        val all = books + book(DEFAULT_NOTEBOOK_ID)
        assertFalse(NotebookTree.canMove(all, DEFAULT_NOTEBOOK_ID, "a"))
        assertTrue(NotebookTree.canMove(all, DEFAULT_NOTEBOOK_ID, null))
    }

    @Test
    fun `only a top-level notebook can be hidden from the overview`() {
        val hidden = book("e", "a").copy(hideFromAll = true)
        val orphan = book("f", "gone")
        val all = books + hidden + orphan
        assertEquals(
            listOf("a", "d", "e", "f"),
            all.filter { NotebookTree.canToggleHidden(all, it) }.map { it.id },
        )
    }

    @Test
    fun `a parent loop reads as the top level rather than spinning`() {
        val loop = listOf(book("x", "y"), book("y", "x"))
        assertEquals(2, TaskTree.flatten(NotebookTree.build(loop)).size)
    }

    @Test
    fun `a nested notebook takes its root's colour`() {
        val coloured = listOf(
            Notebook(id = "a", name = "a", color = "#4fae9f"),
            Notebook(id = "b", name = "b", parentId = "a", color = "#ff0000"),
            Notebook(id = "c", name = "c", parentId = "b"),
        )
        assertEquals("a", NotebookTree.root(coloured, "c")?.id)
        assertEquals(NoteSerialization.notebookTone("a", "#4fae9f"), NoteSerialization.notebookTone(coloured, coloured[2]))
    }
}
