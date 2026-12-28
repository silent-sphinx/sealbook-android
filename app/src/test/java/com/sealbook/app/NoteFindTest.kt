package com.sealbook.app

import com.sealbook.app.data.note.NoteFind
import com.sealbook.app.data.note.NoteFind.Cell
import com.sealbook.app.data.note.NoteFind.Match
import com.sealbook.app.data.note.NoteSegments
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Follows desktop's find tests, in its `editor/ops_tests.rs`. */
class NoteFindTest {

    private fun found(source: String, query: String) = NoteFind.hits(source, query).map { source.substring(it) }

    @Test
    fun findIgnoresCaseAndCoversCodeAndCells() {
        val segments = NoteSegments.split("Tea and TEA\n\n```\ntea\n```\n\n| a | tea |\n| --- | --- |\n| 1 | *Tea*s |")
        val found = NoteFind.matches(segments, "tea")
        assertEquals(5, found.size)
        assertEquals(Match(0, null, 8..10), found[1])
        assertEquals(Match(1, Cell(0, 1), 0..2), found[3])
        assertEquals(Match(1, Cell(1, 1), 1..3), found[4])
        assertTrue(NoteFind.matches(segments, "").isEmpty())
    }

    @Test
    fun findReadsTheTextAsShown() {
        assertEquals(listOf("bo**ld"), found("**bo**ld", "bold"))
        assertEquals(listOf("docs"), found("see [the docs](https://example.com/)", "docs"))
        assertTrue(found("see [here](https://example.com/)", "example").isEmpty())
        assertEquals(listOf("example"), found("https://example.com/", "example"))
        assertEquals(listOf("x"), found("- [x] x", "x"))
    }

    @Test
    fun aCellThatStartsAsAnotherBlockIsFoundAsItReads() {
        val segments = NoteSegments.split("| limit | step |\n| --- | --- |\n| > 5 | # 3 |")
        assertEquals(listOf(Match(1, Cell(1, 0), 0..2)), NoteFind.matches(segments, "> 5"))
        assertEquals(listOf(Match(1, Cell(1, 1), 0..2)), NoteFind.matches(segments, "# 3"))
    }

    @Test
    fun matchesDoNotOverlap() {
        assertEquals(listOf(0..1, 2..3), NoteFind.hits("aaaa", "aa"))
        assertEquals(listOf(2..2), NoteFind.hits("x\u0130y \u0130", "y"))
        assertEquals(listOf(0..4), NoteFind.hits("\u00C9COLE", "\u00E9cole"))
    }

    private fun replaceAll(body: String, query: String, with: String): String {
        val segments = NoteSegments.split(body)
        return NoteFind.replace(segments, NoteFind.matches(segments, query), with)
    }

    @Test
    fun replaceReachesTextCodeAndCells() {
        assertEquals(
            "milk and milk\n\n```\nmilk\n```\n\n| a | milk |\n| --- | --- |\n| 1 | *milk*s |\n\nmilk",
            replaceAll("Tea and TEA\n\n```\ntea\n```\n\n| a | tea |\n| --- | --- |\n| 1 | *Tea*s |\n\ntea", "tea", "milk"),
        )
        assertEquals("[my docs](https://docs.com/)", replaceAll("[the docs](https://docs.com/)", "the", "my"))
        assertEquals("teatea x", replaceAll("tt x", "t", "tea"))
        assertEquals(" x", replaceAll("tea x", "tea", ""))
    }

    @Test
    fun replaceLeavesAMatchThatFormattingRunsThrough() {
        val segments = NoteSegments.split("**bo**ld bold")
        assertEquals(listOf(false, true), NoteFind.matches(segments, "bold").map { it.whole })
        assertEquals("**bo**ld thin", replaceAll("**bo**ld bold", "bold", "thin"))
    }

    @Test
    fun replacementCannotBreakATableOrALine() {
        val table = replaceAll("| a | b |\n| --- | --- |\n| x | y |", "x", "1|2\n3")
        assertEquals("| a | b |\n| --- | --- |\n| 1\\|2 3 | y |", table)
        assertEquals("- one two", replaceAll("- x", "x", "one\ntwo"))
    }

    @Test
    fun anOffsetInTheBodyIsFoundInItsSegment() {
        val body = "| a |\n| --- |\n| b |\n\nafter\n\n| c |\n| --- |\n| d |"
        val segments = NoteSegments.split(body)
        for (offset in 0..body.length) {
            val (index, within) = NoteSegments.locate(segments, offset)
            assertEquals(body.substring(0, offset).takeLast(within), segments[index].text.take(within))
        }
        assertEquals(2 to 1, NoteSegments.locate(segments, body.indexOf("after")))
        assertEquals(0 to 0, NoteSegments.locate(NoteSegments.split(""), 0))
    }
}
