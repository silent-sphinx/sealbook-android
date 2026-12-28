package com.sealbook.app

import com.sealbook.app.data.note.Markdown
import com.sealbook.app.data.note.MarkdownHighlight
import com.sealbook.app.data.note.MarkdownHighlight.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownHighlightTest {

    private fun spans(text: String) = MarkdownHighlight.spans(text)

    private fun covered(text: String, kind: Kind): List<String> =
        spans(text).filter { it.kind == kind }.map { text.substring(it.start, it.end) }

    @Test
    fun headingsQuotesAndRulesStyleTheirWholeLine() {
        val text = "# One\n## Two\n#### Four\n> quoted\n---"
        assertEquals(listOf("# One"), covered(text, Kind.HEADING1))
        assertEquals(listOf("## Two"), covered(text, Kind.HEADING2))
        assertEquals(listOf("#### Four"), covered(text, Kind.HEADING4))
        assertEquals(listOf("> quoted"), covered(text, Kind.QUOTE))
        assertEquals(listOf("---"), covered(text, Kind.RULE))
        assertTrue(covered(text, Kind.MARKER).containsAll(listOf("# ", "## ", "> ")))
    }

    @Test
    fun aHashWithoutASpaceIsNotAHeading() {
        assertTrue(covered("#tag", Kind.HEADING1).isEmpty())
    }

    @Test
    fun inlineMarksSpanTheirDelimiters() {
        val text = "a **bold** and *it* and ~~gone~~ and `code` and [site](https://e.example) here"
        assertEquals(listOf("**bold**"), covered(text, Kind.STRONG))
        assertEquals(listOf("*it*"), covered(text, Kind.EM))
        assertEquals(listOf("~~gone~~"), covered(text, Kind.STRIKE))
        assertEquals(listOf("`code`"), covered(text, Kind.INLINE_CODE))
        assertEquals(listOf("[site](https://e.example)"), covered(text, Kind.LINK))
    }

    @Test
    fun marksOnTheSameWordsAreReadAsCoreWritesThem() {
        assertEquals(listOf("***both***"), covered("a ***both*** b", Kind.STRONG))
        assertEquals(listOf("***both***"), covered("a ***both*** b", Kind.EM))
        assertEquals(listOf("***", "***"), covered("a ***both*** b", Kind.MARKER))
        assertEquals("side by side", listOf("*a*", "***c***"), covered("*a***b*****c***", Kind.EM))
        assertEquals("side by side", listOf("**b**", "***c***"), covered("*a***b*****c***", Kind.STRONG))
        assertEquals("a star in code closes nothing", listOf("*a `*` b*"), covered("*a `*` b*", Kind.EM))
    }

    @Test
    fun theWordsOfALinkAreStyledButHoldNoOther() {
        assertEquals(listOf("**bold**"), covered("[a **bold** link](x)", Kind.STRONG))
        assertEquals(1, spans("[https://a.b](https://a.b)").count { it.kind == Kind.LINK })
        assertTrue(covered("![**a**](attachment:p1)", Kind.STRONG).isEmpty())
    }

    @Test
    fun photosAndBareAddressesAreFound() {
        val text = "![Beach](attachment:p1)\nsee https://e.example/a, ok"
        assertEquals(listOf("![Beach](attachment:p1)"), covered(text, Kind.IMAGE))
        assertEquals(listOf("https://e.example/a"), covered(text, Kind.LINK))
    }

    @Test
    fun nothingInsideCodeIsStyledAsMarkdown() {
        val fenced = "```\n# not a heading\n**not bold**\n```\nafter **bold**"
        assertTrue(covered(fenced, Kind.HEADING1).isEmpty())
        assertEquals(listOf("**bold**"), covered(fenced, Kind.STRONG))
        assertEquals(listOf("# not a heading", "**not bold**"), covered(fenced, Kind.CODE_BLOCK))

        val inline = "`*a* **b**` and *c*"
        assertEquals(listOf("*c*"), covered(inline, Kind.EM))
        assertTrue(covered(inline, Kind.STRONG).isEmpty())
    }

    @Test
    fun anUnclosedFenceRunsToTheEnd() {
        val text = "```\nline\n# still code"
        assertEquals(listOf("line", "# still code"), covered(text, Kind.CODE_BLOCK))
    }

    @Test
    fun tasksMarkTheirBoxAndStateForBulletsAndNumbers() {
        val text = "- [ ] open\n- [x] done\n1. [ ] numbered"
        assertEquals(listOf("[ ]", "[ ]"), covered(text, Kind.TASK_BOX))
        assertEquals(listOf("[x]"), covered(text, Kind.TASK_DONE))
        assertEquals(listOf("done"), covered(text, Kind.TASK_DONE_TEXT))
        assertEquals(listOf("-", "-", "1."), covered(text, Kind.TASK_LEAD))
    }

    @Test
    fun bulletsAndNumbersAreToldApart() {
        val text = "- a\n* b\n1. c\n  2) d"
        assertEquals(listOf("-", "*"), covered(text, Kind.BULLET))
        assertEquals(listOf("1.", "2)"), covered(text, Kind.ORDERED))
    }

    @Test
    fun strayDelimitersStyleNothing() {
        val text = "2 * 3 * 4 and snake_case_name and ** loose **"
        assertTrue(covered(text, Kind.EM).isEmpty())
        assertTrue(covered(text, Kind.STRONG).isEmpty())
    }

    @Test
    fun spansStayWithinTheText() {
        val text = "# a\n**b** *c* `d` [e](f) ![g](attachment:h)\n```\nx"
        spans(text).forEach {
            assertTrue("$it", it.start in 0..it.end && it.end <= text.length)
        }
    }

    @Test
    fun hugeLinesAreLeftUnstyledInlineButStillTerminate() {
        val text = "*".repeat(100_000)
        assertFalse(spans(text).any { it.kind == Kind.EM })
    }

    @Test
    fun theLinesStyledAsBlocksAreTheOnesTheParserRendersAsBlocks() {
        val text = listOf(
            "# Title", "", "para with **bold**", "", "## Sub", "", "> quote", "",
            "- a", "- b", "", "```kotlin", "# code", "```", "", "### Deep",
        ).joinToString("\n")
        val parsed = Markdown.parse(text)
        val headings = parsed.filterIsInstance<Markdown.Block.Heading>().size
        val quotes = parsed.filterIsInstance<Markdown.Block.Quote>().size
        val code = parsed.filterIsInstance<Markdown.Block.Code>().size
        val styled = spans(text)
        assertEquals(headings, styled.count { it.kind in setOf(Kind.HEADING1, Kind.HEADING2, Kind.HEADING3) })
        assertEquals(quotes, styled.count { it.kind == Kind.QUOTE })
        assertEquals(code, styled.count { it.kind == Kind.CODE_FENCE } / 2)
    }
}
