package com.sealbook.app

import com.sealbook.app.data.model.NoteDraft
import com.sealbook.app.data.note.NoteEditSession
import com.sealbook.app.data.note.NoteSerialization
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteEditSessionTest {

    private fun stored(title: String = "Title", body: String = "a\nb\nc") =
        NoteSerialization.parseNote("id", NoteSerialization.serializeNote(NoteDraft(title = title, body = body), "2026-01-01T00:00:00Z"))

    private val opened = stored().toDraft()

    @Test
    fun aNewNoteNeedsSavingOnlyOnceItHoldsTextOrTags() {
        assertFalse(NoteEditSession.needsSaving(NoteDraft(notebookId = "other"), null))
        assertTrue(NoteEditSession.needsSaving(NoteDraft(title = "a"), null))
        assertTrue(NoteEditSession.needsSaving(NoteDraft(body = "a"), null))
        assertTrue(NoteEditSession.needsSaving(NoteDraft(tags = listOf("a")), null))
    }

    @Test
    fun aStoredNoteNeedsSavingWhenItsContentChanges() {
        assertFalse(NoteEditSession.needsSaving(opened.copy(raw = "{}", updatedAt = "later"), opened))
        assertTrue(NoteEditSession.needsSaving(opened.copy(title = "", body = ""), opened))
        assertTrue(NoteEditSession.needsSaving(opened.copy(notebookId = "other"), opened))
    }

    @Test
    fun changesToDifferentFieldsAndLinesAreBothKept() {
        val theirs = stored(title = "Theirs", body = "A\nb\nc")

        val rebased = NoteEditSession.rebase(opened.copy(body = "a\nb\nC"), theirs, "2026-01-02")

        assertEquals("Theirs", rebased.draft.title)
        assertEquals("A\nb\nC", rebased.draft.body)
        assertEquals(theirs.raw, rebased.draft.raw)
        assertNull(rebased.conflictCopy)
    }

    @Test
    fun tagsChangedOnBothDevicesAreMerged() {
        fun tagged(vararg tags: String) = NoteSerialization.parseNote(
            "id",
            NoteSerialization.serializeNote(NoteDraft(title = "Title", tags = tags.toList()), "2026-01-01T00:00:00Z"),
        )
        val opened = tagged("work", "old").toDraft()

        val rebased = NoteEditSession.rebase(opened.copy(tags = listOf("work", "mine")), tagged("work", "old", "theirs"), "2026-01-02")

        assertEquals(setOf("work", "mine", "theirs"), rebased.draft.tags.toSet())
        assertNull(rebased.conflictCopy)
    }

    @Test
    fun theSameLineChangedTwiceKeepsTheirsAndCopiesOurs() {
        val rebased = NoteEditSession.rebase(opened.copy(body = "a\nours\nc"), stored(body = "a\ntheirs\nc"), "2026-01-02")

        assertEquals("a\ntheirs\nc", rebased.draft.body)
        assertEquals("a\nours\nc", NoteSerialization.parseNote("copy", rebased.conflictCopy!!).body)
    }

    @Test
    fun aSpaceJustTypedInTheTitleIsKept() {
        val rebased = NoteEditSession.rebase(opened.copy(title = "Title "), stored(body = "a\nb\nc\nd"), "2026-01-02")

        assertEquals("Title ", rebased.draft.title)
        assertEquals("a\nb\nc\nd", rebased.draft.body)
    }

    @Test
    fun theCursorKeepsItsPlaceInTheText() {
        assertEquals(1, NoteEditSession.carryOffset("abc", "abcd", 1))
        assertEquals(5, NoteEditSession.carryOffset("abc", "new\nabc", 1))
        assertEquals(1, NoteEditSession.carryOffset("abcd", "ad", 2))
        assertEquals(0, NoteEditSession.carryOffset("", "abc", 0))
    }
}
