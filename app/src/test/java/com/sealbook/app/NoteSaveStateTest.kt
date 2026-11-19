package com.sealbook.app

import com.sealbook.app.data.note.NoteAutosave
import com.sealbook.app.data.note.NoteSaveState
import com.sealbook.app.data.note.noteSaveLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class NoteSaveStateTest {

    @Test
    fun anEditWaitsForTheIdleTimeWhileTheTypingIsFresh() {
        assertEquals(NoteAutosave.IDLE_MS, NoteAutosave.delayMs(dirtySince = 1_000, now = 1_000))
        assertEquals(NoteAutosave.IDLE_MS, NoteAutosave.delayMs(dirtySince = 1_000, now = 2_000))
    }

    @Test
    fun steadyTypingIsCutOffAtTheCap() {
        assertEquals(400L, NoteAutosave.delayMs(dirtySince = 0, now = 2_600))
        assertEquals(0L, NoteAutosave.delayMs(dirtySince = 0, now = 3_000))
        assertEquals(0L, NoteAutosave.delayMs(dirtySince = 0, now = 9_000))
    }

    @Test
    fun theLabelReflectsTheStateThenTheOutbox() {
        assertEquals("Saving...", noteSaveLabel(NoteSaveState.Pending, false, null))
        assertEquals("Saving...", noteSaveLabel(NoteSaveState.Saving, false, null))
        assertEquals("Not saved", noteSaveLabel(NoteSaveState.Failed("x"), false, null))
        assertEquals("Saved", noteSaveLabel(NoteSaveState.Clean, false, null))
        assertEquals("Saved on this device", noteSaveLabel(NoteSaveState.Clean, true, null))
        assertEquals("Not saved: too big", noteSaveLabel(NoteSaveState.Clean, true, "too big"))
    }
}
