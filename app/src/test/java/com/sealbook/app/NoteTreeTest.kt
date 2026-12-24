package com.sealbook.app

import com.sealbook.app.data.model.DEFAULT_NOTEBOOK_ID
import com.sealbook.app.data.model.Note
import com.sealbook.app.data.model.NoteSort
import com.sealbook.app.data.note.NoteTree
import org.junit.Assert.*
import org.junit.Test

/**
 * Nothing validates a note's parent pointer, so the tree has to survive the
 * shapes two devices editing offline can produce.
 */
class NoteTreeTest {

    private fun note(id: String, parent: String? = null, notebook: String = DEFAULT_NOTEBOOK_ID) =
        Note(id = id, title = id, parentId = parent, notebookId = notebook)

    @Test
    fun ancestorsRunOutermostFirstAndStopAtGapsAndCycles() {
        val notes = listOf(note("a"), note("b", parent = "a"), note("c", parent = "b"))
        assertEquals(listOf("a", "b"), NoteTree.ancestors(notes, "b").map { it.id })
        assertEquals(emptyList<String>(), NoteTree.ancestors(notes, null))
        assertEquals(emptyList<String>(), NoteTree.ancestors(notes, "gone"))

        val loop = listOf(note("x", parent = "y"), note("y", parent = "x"))
        assertEquals(2, NoteTree.ancestors(loop, "y").size)
    }

    @Test
    fun childrenNestUnderTheirParent() {
        val notes = listOf(note("a"), note("b", parent = "a"), note("c", parent = "b"))
        val tree = NoteTree.build(notes, DEFAULT_NOTEBOOK_ID)

        assertEquals(1, tree.size)
        assertEquals("a", tree[0].note.id)
        assertEquals("b", tree[0].children[0].note.id)
        assertEquals("c", tree[0].children[0].children[0].note.id)
        assertEquals(2, tree[0].children[0].children[0].depth)
    }

    @Test
    fun aMissingParentPutsTheNoteAtTheTopLevelRatherThanHidingIt() {
        val notes = listOf(note("a", parent = "deleted"))
        val tree = NoteTree.build(notes, DEFAULT_NOTEBOOK_ID)

        assertEquals(1, tree.size)
        assertEquals("a", tree[0].note.id)
    }

    @Test
    fun aCycleDoesNotSpinTheWalkForEver() {
        val notes = listOf(note("a", parent = "b"), note("b", parent = "a"))
        val tree = NoteTree.build(notes, DEFAULT_NOTEBOOK_ID)

        assertEquals("both ends of a cycle sit at the top level", 2, tree.size)
    }

    @Test
    fun aNoteIsNeverItsOwnParent() {
        val tree = NoteTree.build(listOf(note("a", parent = "a")), DEFAULT_NOTEBOOK_ID)
        assertEquals(1, tree.size)
        assertTrue(tree[0].children.isEmpty())
    }

    @Test
    fun aParentInAnotherNotebookLeavesTheChildAtThisNotebooksTopLevel() {
        val notes = listOf(
            note("parent", notebook = "other"),
            note("child", parent = "parent", notebook = DEFAULT_NOTEBOOK_ID),
        )
        val tree = NoteTree.build(notes, DEFAULT_NOTEBOOK_ID)

        assertEquals(1, tree.size)
        assertEquals("child", tree[0].note.id)
    }

    @Test
    fun aSubtreeCarriesTheNoteAndEverythingUnderIt() {
        val notes = listOf(note("a"), note("b", parent = "a"), note("c", parent = "b"), note("d"))
        val subtree = NoteTree.subtree(notes, "a")

        assertEquals(setOf("a", "b", "c"), subtree.toSet())
        assertEquals("a", subtree.first())
    }

    @Test
    fun reparentingIntoOwnSubtreeIsRefused() {
        val notes = listOf(note("a"), note("b", parent = "a"), note("c"))

        assertTrue(NoteTree.canReparent(notes, "a", null))
        assertTrue(NoteTree.canReparent(notes, "a", "c"))
        assertFalse("a note cannot become its own child", NoteTree.canReparent(notes, "a", "a"))
        assertFalse("that would detach the subtree", NoteTree.canReparent(notes, "a", "b"))
        assertFalse(NoteTree.canReparent(notes, "a", "missing"))
    }

    @Test
    fun aNewNoteNotYetWrittenHasNotBeenRemoved() {
        val others = listOf(note("a"))
        assertFalse(NoteTree.wasRemoved("new", before = others, after = others))
    }

    @Test
    fun aNoteIsRemovedOnlyOnceItHasBeenReadAndThenIsGone() {
        val with = listOf(note("a"), note("b"))
        val without = listOf(note("a"))

        assertTrue(NoteTree.wasRemoved("b", before = with, after = without))
        assertFalse(NoteTree.wasRemoved("b", before = with, after = with))
        assertFalse(NoteTree.wasRemoved("b", before = without, after = with))
    }

    @Test
    fun ancestorsRunNearestFirst() {
        val notes = listOf(note("a"), note("b", parent = "a"), note("c", parent = "b"))
        assertEquals(listOf("b", "a"), NoteTree.ancestorsOf(notes, "c"))
    }

    @Test
    fun flatteningGivesTheOrderTheListDrawsIn() {
        val notes = listOf(
            note("a"),
            note("b", parent = "a"),
            note("z"),
        )
        val flat = NoteTree.flatten(NoteTree.build(notes, DEFAULT_NOTEBOOK_ID))
        assertEquals(listOf("a", "b", "z"), flat.map { it.note.id })
    }

    @Test
    fun everySortOrdersEachLevel() {
        fun made(id: String, title: String, created: String?, updated: String, parent: String? = null) =
            Note(id = id, title = title, parentId = parent, createdAt = created?.plus("T00:00:00Z"), updatedAt = "${updated}T00:00:00Z")
        val notes = listOf(
            made("1", "banana 10", "2026-01-01", "2026-01-01"),
            made("2", "Banana 9", "2025-01-01", "2026-03-01"),
            made("3", "cherry", "2026-02-01", "2026-02-01"),
            made("4", "b", null, "2026-02-01", parent = "3"),
            made("5", "a", "2026-02-01", "2026-01-01", parent = "3"),
        )
        fun order(sort: NoteSort) = NoteTree.flatten(NoteTree.build(notes, DEFAULT_NOTEBOOK_ID, sort)).joinToString("") { it.note.id }
        assertEquals("23451", order(NoteSort.UPDATED))
        assertEquals("35412", order(NoteSort.CREATED_NEWEST))
        assertEquals("21345", order(NoteSort.CREATED_OLDEST))
        assertEquals("21354", order(NoteSort.TITLE_ASC))
        assertEquals("34512", order(NoteSort.TITLE_DESC))
        for (sort in NoteSort.entries) assertEquals(sort, NoteSort.fromKey(sort.key))
        assertEquals(NoteSort.UPDATED, NoteSort.fromKey("nonsense"))
    }
}
