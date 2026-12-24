package com.sealbook.app

import com.sealbook.app.data.note.MarkdownEditing.Edit
import com.sealbook.app.data.note.NoteTyping
import com.sealbook.app.data.note.NoteTyping.Place
import org.junit.Assert.assertEquals
import org.junit.Test

/** The cursor is the `|` in each text. */
class NoteTypingTest {

    private fun read(marked: String) = marked.indexOf('|').let { Edit(marked.replace("|", ""), it, it) }

    private fun show(edit: Edit) = edit.text.substring(0, edit.start) + "|" + edit.text.substring(edit.start)

    private fun change(marked: String, place: Place, make: (Edit) -> Edit): String {
        val old = read(marked)
        return show(NoteTyping.settle(old, make(old), place))
    }

    private fun enter(marked: String, place: Place = Place()) = change(marked, place) {
        Edit(it.text.replaceRange(it.start, it.end, "\n"), it.start + 1, it.start + 1)
    }

    private fun backspace(marked: String, place: Place = Place()) = change(marked, place) {
        Edit(it.text.removeRange(it.start - 1, it.start), it.start - 1, it.start - 1)
    }

    private fun delete(marked: String, place: Place = Place()) = change(marked, place) {
        Edit(it.text.removeRange(it.start, it.start + 1), it.start, it.start)
    }

    private fun move(from: String, to: Int, place: Place = Place()) = change(from, place) { it.copy(start = to, end = to) }

    @Test
    fun theCursorPassesOverTheGapBetweenParagraphs() {
        assertEquals("one\n\n|two", move("one|\n\ntwo", 4))
        assertEquals("one|\n\ntwo", move("one\n\n|two", 4))
        assertEquals("> a\n>\n> |b", move("> a\n>\n> |b", 8))
        assertEquals("> a|\n>\n> b", move("> a\n>\n> |b", 4))
    }

    @Test
    fun anEmptyParagraphTakesTheCursor() {
        assertEquals("one\n\n|\n\ntwo", move("|one\n\n\n\ntwo", 5))
        assertEquals("|\n\none", move("\n\n|one", 0))
        assertEquals("one\n|", move("|one\n", 4))
        assertEquals("|", move("|", 0, Place(above = true, below = true)))
    }

    @Test
    fun theGapBesideATableIsPassedOverToo() {
        assertEquals("\n|one", move("\non|e", 0, Place(above = true)))
        assertEquals("one|\n", move("|one\n", 4, Place(below = true)))
    }

    @Test
    fun blankLinesOfCodeAreLines() {
        assertEquals("```\na\n|\nb\n```", move("|```\na\n\nb\n```", 6))
        assertEquals("```\na\n|\n```", enter("```\na|\n```"))
    }

    @Test
    fun aSelectionKeepsItsEndsOffTheGap() {
        val text = "one\n\ntwo"
        assertEquals(Edit(text, 0, 3), NoteTyping.settle(Edit(text, 0, 0), Edit(text, 0, 4), Place()))
        assertEquals(Edit(text, 5, 8), NoteTyping.settle(Edit(text, 8, 8), Edit(text, 4, 8), Place()))
    }

    @Test
    fun enterStartsAParagraph() {
        assertEquals("one\n\n|", enter("one|"))
        assertEquals("on\n\n|e", enter("on|e"))
        assertEquals("one\n\n|\n\ntwo", enter("one|\n\ntwo"))
        assertEquals("one\n\n|\n\ntwo", enter("one|\ntwo"))
        assertEquals("# one\n\n|", enter("# one|"))
        assertEquals("\n\n# |one", enter("# |one"))
        assertEquals("one\n\n|\n", enter("one|\n", Place(below = true)))
        assertEquals("one\n\n|\n", enter("one|", Place(below = true)))
    }

    @Test
    fun enterGoesOnWithAListAndLeavesItFromAnEmptyItem() {
        assertEquals("- one\n- |", enter("- one|"))
        assertEquals("- [x] one\n- [ ] |", enter("- [x] one|"))
        assertEquals("1. one\n2. |\n3. two\n4. three", enter("1. one|\n2. two\n3. three"))
        assertEquals("- one\n\n|", enter("- one\n- |"))
        assertEquals("- one\n\n|\n\n- two", enter("- one\n- |\n- two"))
        assertEquals("- one\n- |", enter("- one\n  - |"))
    }

    @Test
    fun enterStaysInAQuoteUntilItIsEmpty() {
        assertEquals("> one\n>\n> |", enter("> one|"))
        assertEquals("> one\n\n|", enter("> one\n>\n> |"))
    }

    @Test
    fun enterOnAFenceOpensACodeBlock() {
        assertEquals("```\n|\n```", enter("```|"))
        assertEquals("```\n|\n```\n\ntext", enter("```|\n\ntext"))
        assertEquals("```\na\n```\n\n|", enter("```\na\n```|"))
    }

    @Test
    fun backspaceAtAParagraphsStartJoinsItToTheOneAbove() {
        assertEquals("one|two", backspace("one\n\n|two"))
        assertEquals("one|", backspace("one\n\n|"))
        assertEquals("one\n\n|two", backspace("one\n\n\n\n|two"))
        assertEquals("> one|two", backspace("> one\n>\n> |two"))
        assertEquals("on|", backspace("one|"))
    }

    @Test
    fun backspaceTakesAMarkerOffWhole() {
        assertEquals("|one", backspace("- |one"))
        assertEquals("|one", backspace("## |one"))
        assertEquals("|one", backspace("> |one"))
        assertEquals("- a\n\n|b\n\n- c", backspace("- a\n- |b\n- c"))
        assertEquals("- a\n- |b", backspace("- a\n  - |b"))
    }

    @Test
    fun aStrayBackspaceCannotBreakTheBlockAbove() {
        assertEquals("\n|one", backspace("\n|one", Place(above = true)))
        assertEquals("```\na\n```\n\n|one", backspace("```\na\n```\n\n|one"))
        assertEquals("```\na\n```|", backspace("```\na\n```\n\n|"))
        assertEquals("a\n\n|b", backspace("a\n\n---\n\n|b"))
    }

    @Test
    fun deleteAtAParagraphsEndTakesUpTheNext() {
        assertEquals("one|two", delete("one|\n\ntwo"))
        assertEquals("one|two", delete("one|\n\n- two"))
        assertEquals("one|\n", delete("one|\n", Place(below = true)))
        assertEquals("one|\n\n```\na\n```", delete("one|\n\n```\na\n```"))
    }

    @Test
    fun otherChangesAreLeftAlone() {
        val old = Edit("one", 3, 3)
        val pasted = Edit("one\ntwo\n\nthree", 14, 14)
        assertEquals(pasted, NoteTyping.settle(old, pasted, Place()))
    }
}
