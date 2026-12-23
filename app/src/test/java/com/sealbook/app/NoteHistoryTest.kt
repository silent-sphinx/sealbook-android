package com.sealbook.app

import com.sealbook.app.data.model.NoteDraft
import com.sealbook.app.data.note.NoteHistory
import com.sealbook.app.data.note.TextChange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_core.CoreNoteAttachment

class NoteHistoryTest {

    private val history = NoteHistory()
    private var draft = NoteDraft()
    private var now = 0L

    private fun edit(after: Long = 100, change: (NoteDraft) -> NoteDraft) {
        now += after
        val next = change(draft)
        history.record(draft, next, now)
        draft = next
    }

    private fun body(text: String, after: Long = 100) = edit(after) { it.copy(body = text) }
    private fun undo() = history.undo(draft)?.also { draft = it }
    private fun redo() = history.redo(draft)?.also { draft = it }

    @Test
    fun typingIsOneStepUntilItPauses() {
        body("a")
        body("ab")
        body("abc", after = 5_000)
        undo()
        assertEquals("ab", draft.body)
        undo()
        assertEquals("", draft.body)
        assertNull(undo())
    }

    @Test
    fun typingSomewhereElseIsAStepOfItsOwn() {
        draft = draft.copy(body = "one two three")
        body("one two three!")
        body("Xone two three!")
        edit { it.copy(title = "T") }
        undo()
        assertEquals("", draft.title)
        undo()
        assertEquals("one two three!", draft.body)
        undo()
        assertEquals("one two three", draft.body)
    }

    @Test
    fun redoGoesForwardUntilSomethingNewIsTyped() {
        body("a")
        body("a b", after = 5_000)
        undo()
        redo()
        assertEquals("a b", draft.body)
        undo()
        body("a c")
        assertFalse(history.canRedo)
        undo()
        assertEquals("a", draft.body)
    }

    @Test
    fun movingTheNoteIsNoStepAndIsNotUndone() {
        body("a")
        edit { it.copy(notebookId = "other", raw = "raw") }
        undo()
        assertEquals("other", draft.notebookId)
        assertEquals("raw", draft.raw)
        assertEquals("", draft.body)
    }

    @Test
    fun aPhotoTakenOutByUndoCanBePutBack() {
        edit { it.copy(attachments = listOf(photo(null))) }
        assertFalse("an upload alone shows nothing", history.canUndo)
        body("![](attachment:p)")
        edit { it.copy(attachments = listOf(photo(200u))) }
        undo()
        assertNull(draft.attachments.single().displayWidth)
        undo()
        assertEquals("", draft.body)
        redo()
        redo()
        assertEquals("![](attachment:p)", draft.body)
        assertEquals(200u, draft.attachments.single().displayWidth)
    }

    @Test
    fun stepsOfAHugeNoteAreLimitedByTheirSize() {
        val large = "x".repeat(3_000_000)
        for (i in 0..5) body("$i$large", after = 5_000)
        var steps = 0
        while (undo() != null) steps += 1
        assertTrue("$steps steps", steps in 1..3)
    }

    @Test
    fun aChangeNeverCutsAnEmojiInHalf() {
        assertEquals(TextChange(1, 3, 3), TextChange.between("a\uD83D\uDE00", "a\uD83D\uDE01"))
        assertEquals(TextChange(0, 2, 2), TextChange.between("\uD83D\uDE00b", "\uD83C\uDE00b"))
        assertEquals(TextChange(2, 2, 3), TextChange.between("\uD83D\uDE00", "\uD83D\uDE00b"))
    }

    private fun photo(width: UInt?) = CoreNoteAttachment(
        id = "p", filename = "p.jpg", mimeType = "image/jpeg", byteSize = 1uL, width = null, height = null,
        adk = "", contentHash = "", chunkSize = 1u, chunkCount = 1u, displayWidth = width, thumbnail = null, extra = "{}",
    )
}
