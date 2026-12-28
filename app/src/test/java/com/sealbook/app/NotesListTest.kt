package com.sealbook.app

import com.sealbook.app.data.model.ALL_NOTEBOOKS
import com.sealbook.app.data.model.DEFAULT_NOTEBOOK_ID
import com.sealbook.app.data.model.Note
import com.sealbook.app.data.model.Notebook
import com.sealbook.app.ui.notes.noteDetails
import com.sealbook.app.viewmodel.NotesUiState
import org.junit.Assert.assertEquals
import org.junit.Test

class NotesListTest {

    private val state = NotesUiState(
        notebooks = listOf(
            Notebook(DEFAULT_NOTEBOOK_ID, "Notes"),
            Notebook("recipes", "Recipes"),
            Notebook("baking", "Baking", parentId = "recipes"),
            Notebook("bread", "Bread", parentId = "baking"),
            Notebook("burnt", "Burnt", parentId = "recipes", archived = true),
            Notebook("old", "Old", archived = true),
            Notebook("older", "Older", parentId = "old"),
            Notebook("quiet", "Quiet", hideFromAll = true),
        ),
        notes = listOf(
            Note("a", "Sourdough", notebookId = "baking", tags = listOf("bread")),
            Note("b", "Levain", notebookId = "baking", parentId = "a"),
        ),
    )

    private fun NotesUiState.cards() = notebookCards.map { it.id }
    private fun inside(id: String) = state.copy(selectedNotebookId = id)

    @Test
    fun theOverviewShowsTheTopLevelNotebooksThatAreInIt() {
        assertEquals(listOf(DEFAULT_NOTEBOOK_ID, "recipes"), state.cards())
    }

    @Test
    fun aNotebookShowsTheOnesDirectlyInsideIt() {
        assertEquals(listOf("baking"), inside("recipes").cards())
        assertEquals(listOf("bread"), inside("baking").cards())
        assertEquals(emptyList<String>(), inside("bread").cards())
        assertEquals("an archived notebook still leads to its own", listOf("older"), inside("old").cards())
    }

    @Test
    fun aSearchOrATagLeavesOnlyTheNotes() {
        assertEquals(emptyList<String>(), state.copy(searchQuery = "bread").cards())
        assertEquals(emptyList<String>(), inside("recipes").copy(selectedTag = "bread").cards())
    }

    @Test
    fun goingBackClimbsOneNotebookAtATime() {
        assertEquals("baking", inside("bread").notebookAbove)
        assertEquals("recipes", inside("baking").notebookAbove)
        assertEquals(ALL_NOTEBOOKS, inside("recipes").notebookAbove)

        val looped = state.copy(
            notebooks = listOf(Notebook("x", "X", parentId = "y"), Notebook("y", "Y", parentId = "x"), Notebook("z", "Z", parentId = "gone")),
        )
        assertEquals(ALL_NOTEBOOKS, looped.copy(selectedNotebookId = "x").notebookAbove)
        assertEquals(ALL_NOTEBOOKS, looped.copy(selectedNotebookId = "z").notebookAbove)
    }

    @Test
    fun cardsLeaveOutTheNesting() {
        val rows = inside("baking").copy(collapsed = setOf("a"))
        assertEquals(listOf("a"), rows.rows.map { it.note.id })
        assertEquals(listOf("b" to 0, "a" to 0), rows.copy(grid = true).rows.map { it.note.id to it.depth })
        assertEquals("the overview is always rows", false, state.copy(grid = true).asCards)
    }

    @Test
    fun theSecondLineSaysWhereANoteIsAndHowItBegins() {
        val note = Note("n", "Plan", body = "# Post\n\nAsk **Sam** first", tags = listOf("urgent", "work"))
        assertEquals("Work · #urgent #work · Post Ask Sam first", noteDetails(note, "Work"))
        assertEquals("#urgent #work · Post Ask Sam first", noteDetails(note, null))
        assertEquals("Work · Empty note", noteDetails(Note("n", "Plan"), "Work"))
    }
}
