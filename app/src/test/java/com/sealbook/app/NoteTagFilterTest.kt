package com.sealbook.app

import com.sealbook.app.data.model.Note
import com.sealbook.app.data.model.Notebook
import com.sealbook.app.viewmodel.NotesUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoteTagFilterTest {

    private val state = NotesUiState(
        notebooks = listOf(Notebook("work", "Work"), Notebook("home", "Home"), Notebook("old", "Old", archived = true)),
        notes = listOf(
            Note("a", "Plan", notebookId = "work", tags = listOf("Ideas")),
            Note("b", "Under it", notebookId = "work", parentId = "a", tags = listOf("urgent")),
            Note("c", "Garden", notebookId = "home", tags = listOf("ideas", "urgent", "ideas-2")),
            Note("d", "Away", notebookId = "old", tags = listOf("gone")),
        ),
    )

    @Test
    fun theTagsOfferedAreThoseInViewMostUsedFirst() {
        assertEquals(listOf("Ideas", "urgent", "ideas-2"), state.tags)
        assertEquals(listOf("Ideas", "urgent"), state.copy(selectedNotebookId = "work").tags)
    }

    @Test
    fun aTagNarrowsTheListWhateverItsCasing() {
        assertEquals(setOf("a", "c"), state.copy(selectedTag = "Ideas").visibleNotes.map { it.id }.toSet())
        assertEquals(listOf("c"), state.copy(selectedTag = "Ideas", searchQuery = "garden").visibleNotes.map { it.id })
    }

    @Test
    fun aNoteWhoseParentLacksTheTagIsStillListed() {
        val rows = state.copy(selectedNotebookId = "work", selectedTag = "urgent").rows
        assertEquals(listOf("b"), rows.map { it.note.id })
        assertEquals(0, rows.single().depth)
    }

    @Test
    fun aTagNoNoteInViewCarriesIsDropped() {
        assertEquals("urgent", state.copy(selectedTag = "urgent").withoutLostTag().selectedTag)
        assertNull(state.copy(selectedTag = "gone").withoutLostTag().selectedTag)
    }
}
