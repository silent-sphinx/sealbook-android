package com.sealbook.app

import com.sealbook.app.data.note.MarkdownEditing.Edit
import com.sealbook.app.data.note.NoteLists
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cursor is the `|` in each text, or a selection runs between two. */
class NoteListsTest {

    private fun read(marked: String): Edit {
        val start = marked.indexOf('|')
        val end = marked.lastIndexOf('|')
        return Edit(marked.replace("|", ""), start, if (end == start) start else end - 1)
    }

    private fun show(edit: Edit) = StringBuilder(edit.text).apply {
        if (edit.end != edit.start) insert(edit.end, '|')
        insert(edit.start, '|')
    }.toString()

    private fun deeper(marked: String) = show(NoteLists.move(read(marked), deeper = true))
    private fun out(marked: String) = show(NoteLists.move(read(marked), deeper = false))

    @Test
    fun anItemMovesWithWhatIsUnderIt() {
        assertEquals("- a\n  - |b\n    - c\n- d", deeper("- a\n- |b\n  - c\n- d"))
        assertEquals("- a\n- |b\n  - c\n- d", out("- a\n  - |b\n    - c\n- d"))
        assertEquals("- a\n\n  - b|", deeper("- a\n\n- b|"))
    }

    @Test
    fun anItemWithNothingToNestUnderStays() {
        for (text in listOf("- |a", "- a\n  - |b", "text\n\n- |a", "te|xt", "```\n- a\n- |b\n```")) assertEquals(text, deeper(text))
        for (text in listOf("- |a", "te|xt")) assertEquals(text, out(text))
    }

    @Test
    fun itTakesUpTheListItJoins() {
        assertEquals("1. a\n   - b\n   - |c", deeper("1. a\n   - b\n2. |c"))
        assertEquals("1. a\n2. |b\n3. c", out("1. a\n   - |b\n2. c"))
        assertEquals("- a\n    - b\n    - [ ] |c", deeper("- a\n    - b\n- [ ] |c"))
    }

    @Test
    fun numbersCountOnAtBothLevels() {
        assertEquals("1. a\n   1. |b\n2. c\n3. d", deeper("1. a\n2. |b\n3. c\n4. d"))
        assertEquals("1. a\n2. |b\n   1. c\n   2. d\n3. e", out("1. a\n   1. |b\n   2. c\n   3. d\n2. e"))
        assertEquals("1. a\n2. |b\n   1. x\n   2. c", out("1. a\n   1. |b\n      1. x\n   2. c"))
    }

    @Test
    fun whatIsNestedStaysClearOfAWiderMarker() {
        assertEquals("1. a\n2. |b\n   - c\n     - d", out("1. a\n   - |b\n     - c\n       - d"))
    }

    @Test
    fun everySelectedItemMoves() {
        assertEquals("- a\n  - |b\n  - c|\n- d", deeper("- a\n- |b\n- c|\n- d"))
        assertEquals("- a\n- |b\n- c|", out("- a\n  - |b\n  - c|"))
    }

    @Test
    fun aTabIsReadAsItsWidth() {
        assertEquals("- a\n- |b\n  - c", out("- a\n\t- |b\n\t  - c"))
    }

    @Test
    fun nestingStopsWhereTheParserDoes() {
        val nested = (0..5).joinToString("\n") { "  ".repeat(it) + "- x" }
        val at = "$nested\n" + "  ".repeat(5) + "- |y"
        assertEquals(at, deeper(at))
    }

    @Test
    fun onlyAListItemIsOne() {
        assertTrue(NoteLists.inItem(read("a\n\n1. |b")))
        assertFalse(NoteLists.inItem(read("a|\n\n1. b")))
        assertFalse(NoteLists.inItem(read("```\n- |b\n```")))
        assertFalse(NoteLists.inItem(read("- - |-")))
    }
}
