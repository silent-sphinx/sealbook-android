package com.sealbook.app

import com.sealbook.app.data.model.Bookmark
import com.sealbook.app.data.model.BookmarkCollection
import com.sealbook.app.data.model.Note
import com.sealbook.app.data.model.Notebook
import com.sealbook.app.data.task.TaskRules
import com.sealbook.app.viewmodel.BookmarksUiState
import com.sealbook.app.viewmodel.NotesUiState
import com.sealbook.app.viewmodel.TasksUiState
import org.junit.Assert.assertEquals
import org.junit.Test

/** Archived collections stay out of every overview and every search. */
class ArchiveSearchTest {
    @Test
    fun aNoteInAnArchivedNotebookIsNeitherListedNorSearched() {
        val state = NotesUiState(
            notebooks = listOf(Notebook("live", "Live"), Notebook("old", "Old", archived = true)),
            notes = listOf(
                Note("a", "Lunch plan", notebookId = "live"),
                Note("b", "Lunch plan", notebookId = "old"),
            ),
        )
        assertEquals(listOf("a"), state.visibleNotes.map { it.id })
        assertEquals(listOf("a"), state.liveNotes.map { it.id })
        assertEquals(listOf("a"), state.copy(searchQuery = "lunch").visibleNotes.map { it.id })
        // Opened from the archive, the notebook lists its notes, but a search in it finds none.
        val inside = state.copy(selectedNotebookId = "old")
        assertEquals(listOf("b"), inside.visibleNotes.map { it.id })
        assertEquals(emptyList<String>(), inside.copy(searchQuery = "lunch").visibleNotes.map { it.id })
    }

    @Test
    fun aBookmarkInAnArchivedCollectionIsNeitherListedNorSearched() {
        val collections = listOf(
            BookmarkCollection("live", "Live"),
            BookmarkCollection("old", "Old", archived = true),
            BookmarkCollection("sub", "Sub", parentId = "old"),
        )
        val state = BookmarksUiState(
            collections = collections,
            bookmarks = listOf(
                Bookmark("a", "https://a.example", "Lunch spots", collectionId = "live"),
                Bookmark("b", "https://b.example", "Lunch spots", collectionId = "old"),
                Bookmark("c", "https://c.example", "Lunch spots", collectionId = "sub"),
            ),
        )
        assertEquals(listOf("a"), state.visibleBookmarks.map { it.id })
        assertEquals(listOf("a"), state.liveBookmarks.map { it.id })
        val inside = state.copy(selectedCollectionId = "old")
        assertEquals(setOf("b", "c"), inside.visibleBookmarks.map { it.id }.toSet())
        assertEquals(emptyList<String>(), inside.copy(searchQuery = "lunch").visibleBookmarks.map { it.id })
        assertEquals(listOf("a"), state.copy(selectedTag = null, searchQuery = "lunch").visibleBookmarks.map { it.id })
    }

    @Test
    fun aTaskInAnArchivedListOrOneNestedInItIsLeftOutOfLiveTasks() {
        val lists = listOf(
            TaskRules.parseList("old", """{"name":"Old","archived":true}"""),
            TaskRules.parseList("sub", """{"name":"Sub","parentId":"old"}"""),
            TaskRules.parseList("live", """{"name":"Live"}"""),
        )
        val tasks = listOf(
            TaskRules.parseTask("a", """{"title":"Lunch","taskListId":"live"}"""),
            TaskRules.parseTask("b", """{"title":"Lunch","taskListId":"old"}"""),
            TaskRules.parseTask("c", """{"title":"Lunch","taskListId":"sub"}"""),
        )
        val state = TasksUiState(tasks = tasks, lists = lists)
        assertEquals(setOf("old", "sub"), state.awayListIds)
        assertEquals(listOf("a"), state.liveTasks.map { it.id })
    }
}
