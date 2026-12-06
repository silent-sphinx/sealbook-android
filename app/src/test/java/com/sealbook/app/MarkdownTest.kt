package com.sealbook.app

import com.sealbook.app.data.note.Markdown
import com.sealbook.app.data.note.NoteTables
import org.junit.Assert.*
import org.junit.Test

/**
 * The note body grammar, which is shared with `sealbook-web`: a construct one
 * client renders and the other flattens is a note that looks different
 * depending on the device.
 */
class MarkdownTest {

    private fun text(blocks: List<Markdown.Block>): String =
        blocks.joinToString("\n") { block ->
            when (block) {
                is Markdown.Block.Heading -> "h${block.level}:${Markdown.inlineText(block.children)}"
                is Markdown.Block.Paragraph -> "p:${Markdown.inlineText(block.children)}"
                is Markdown.Block.Code -> "code:${block.text}"
                is Markdown.Block.Quote -> "quote:${text(block.blocks)}"
                is Markdown.Block.Bullets -> "list:" + block.items.joinToString("|") {
                    Markdown.inlineText(it.children)
                }
                is Markdown.Block.Table -> "table:${block.header.size}x${block.rows.size}"
                Markdown.Block.Rule -> "rule"
            }
        }

    @Test
    fun headingsAndParagraphs() {
        assertEquals("h2:Title\np:Body text", text(Markdown.parse("## Title\n\nBody text")))
    }

    @Test
    fun aWrappedParagraphReadsAsOneLine() {
        assertEquals("p:one two", text(Markdown.parse("one\ntwo")))
    }

    @Test
    fun aTrailingBackslashIsAHardBreak() {
        val blocks = Markdown.parse("one\\\ntwo")
        val paragraph = blocks.single() as Markdown.Block.Paragraph
        assertTrue(paragraph.children.any { it is Markdown.Inline.Break })
    }

    @Test
    fun emphasisNestsAndDoesNotPairInsideAWordForUnderscores() {
        val strong = Markdown.parse("**bold**").single() as Markdown.Block.Paragraph
        assertTrue(strong.children.single() is Markdown.Inline.Strong)

        val intraword = Markdown.parse("compose_portainer_stack").single() as Markdown.Block.Paragraph
        assertEquals("compose_portainer_stack", Markdown.inlineText(intraword.children))
    }

    @Test
    fun tripleEmphasisIsBoldItalic() {
        val paragraph = Markdown.parse("***both***").single() as Markdown.Block.Paragraph
        val strong = paragraph.children.single() as Markdown.Inline.Strong
        assertTrue(strong.children.single() is Markdown.Inline.Em)
    }

    @Test
    fun anUnmatchedDelimiterStaysLiteral() {
        val paragraph = Markdown.parse("a * b _ c ~~ d").single() as Markdown.Block.Paragraph
        assertEquals("a * b _ c ~~ d", Markdown.inlineText(paragraph.children))
    }

    @Test
    fun aCodeSpanSwallowsItsDelimiters() {
        val paragraph = Markdown.parse("use `a * b` here").single() as Markdown.Block.Paragraph
        val code = paragraph.children.filterIsInstance<Markdown.Inline.Code>().single()
        assertEquals("a * b", code.text)
    }

    @Test
    fun aFenceRunsToTheEndRatherThanSwallowingTheNote() {
        val blocks = Markdown.parse("```kotlin\nval a = 1")
        val code = blocks.single() as Markdown.Block.Code
        assertEquals("kotlin", code.language)
        assertEquals("val a = 1", code.text)
    }

    @Test
    fun threeMarkersAreARuleNotAList() {
        assertEquals("rule", text(Markdown.parse("- - -")))
        assertEquals("rule", text(Markdown.parse("***")))
    }

    @Test
    fun taskItemsCarryTheirCheckedState() {
        val list = Markdown.parse("- [x] done\n- [ ] todo").single() as Markdown.Block.Bullets
        assertEquals(2, list.items.size)
        assertTrue(list.items[0].task)
        assertTrue(list.items[0].checked)
        assertFalse(list.items[1].checked)
        assertEquals(0, list.items[0].line)
    }

    @Test
    fun anIndentedRunNestsUnderTheItemAbove() {
        val list = Markdown.parse("- outer\n    - inner").single() as Markdown.Block.Bullets
        assertEquals(1, list.items.size)
        val nested = list.items[0].blocks.single() as Markdown.Block.Bullets
        assertEquals("inner", Markdown.inlineText(nested.items.single().children))
    }

    @Test
    fun quotesNestAndStopAtAHeading() {
        val blocks = Markdown.parse("> quoted\n# Heading")
        assertEquals("quote:p:quoted\nh1:Heading", text(blocks))
    }

    @Test
    fun onlySafeSchemesBecomeLinks() {
        assertNotNull(Markdown.safeHref("https://example.com/a"))
        assertNotNull(Markdown.safeHref("mailto:someone@example.com"))
        assertNull(Markdown.safeHref("javascript:alert(1)"))
        assertNull(Markdown.safeHref("data:text/html,<script>"))
        assertNull(Markdown.safeHref(""))
    }

    @Test
    fun aLinkToANoteIsKeptAsWritten() {
        val href = "sealbook:note/0b7e-A_1"
        assertEquals(href, Markdown.safeHref(href))
        listOf(
            "sealbook:note/",
            "sealbook:note/a/b",
            "sealbook:note/a?x=1",
            "sealbook:note/a%2F",
            "sealbook:contact/a",
            "sealbook://note/a",
            "SEALBOOK:note/a",
        ).forEach { assertNull(it, Markdown.safeHref(it)) }

        val paragraph = Markdown.parse("See [Plan](sealbook:note/abc).").single()
            as Markdown.Block.Paragraph
        val link = paragraph.children.filterIsInstance<Markdown.Inline.Link>().single()
        assertEquals("sealbook:note/abc", link.href)
    }

    @Test
    fun editingATableKeepsALinkToANote() {
        val source = "| a | b |\n| --- | --- |\n| [Plan](sealbook:note/abc) | x |"
        assertTrue(NoteTables.addRow(source).contains("[Plan](sealbook:note/abc)"))
    }

    @Test
    fun aRejectedLinkTargetRendersAsItsOwnSource() {
        val paragraph = Markdown.parse("[click](javascript:alert(1))").single()
            as Markdown.Block.Paragraph
        assertTrue(paragraph.children.none { it is Markdown.Inline.Link })
        assertTrue(Markdown.inlineText(paragraph.children).contains("javascript:"))
    }

    @Test
    fun barePlainUrlsAutolink() {
        val paragraph = Markdown.parse("see https://example.com/a, then stop").single()
            as Markdown.Block.Paragraph
        val link = paragraph.children.filterIsInstance<Markdown.Inline.Link>().single()
        assertEquals("https://example.com/a", Markdown.inlineText(listOf(link)))
    }

    @Test
    fun aPipeTableParsesWithAlignmentAndSpans() {
        val source = """
            | a | b | c |
            | :-- | :-: | --: |
            | 1 | 2 | 3 |
            | wide || 4 |
        """.trimIndent()
        val table = Markdown.parse(source).single() as Markdown.Block.Table

        assertEquals(listOf(Markdown.Align.LEFT, Markdown.Align.CENTER, Markdown.Align.RIGHT), table.align)
        assertEquals(3, table.header.size)
        assertEquals(2, table.rows.size)
        assertEquals(2, table.rows[1][0].span)
    }

    @Test
    fun theTableSidecarIsReadAndWrittenBack() {
        val source = """
            | a | b |
            | --- | --- |
            | 1 | 2 |
            <!-- sealbook:table h=1:48 bg=0.0:amber rs=1.0:2 w=0:700,1:300 -->
        """.trimIndent()
        val table = Markdown.parse(source).single() as Markdown.Block.Table

        assertEquals(48, table.layout.heights[1])
        assertEquals("amber", table.layout.fills["0.0"])
        assertEquals(2, table.layout.rowspans["1.0"])
        assertEquals(mapOf(0 to 700, 1 to 300), table.layout.widths)
        assertEquals(
            "<!-- sealbook:table h=1:48 bg=0.0:amber rs=1.0:2 w=0:700,1:300 -->",
            Markdown.writeTableLayout(table.layout),
        )
    }

    @Test
    fun anUnreadableSidecarKeyIsDroppedRatherThanFailingTheLine() {
        val source = """
            | a |
            | --- |
            | 1 |
            <!-- sealbook:table h=1:nonsense bg=0.0:fuchsia rs=0.0:1 -->
        """.trimIndent()
        val table = Markdown.parse(source).single() as Markdown.Block.Table

        assertTrue(table.layout.heights.isEmpty())
        assertTrue("a colour outside the palette is dropped", table.layout.fills.isEmpty())
        assertTrue("a rowspan of one carries nothing", table.layout.rowspans.isEmpty())
    }

    @Test
    fun aSidecarCarryingNothingWritesNothing() {
        assertEquals("", Markdown.writeTableLayout(Markdown.TableLayout()))
    }

    @Test
    fun aTableDoesNotInterruptAParagraph() {
        val blocks = Markdown.parse("text | with a pipe\nmore text")
        assertEquals("p:text | with a pipe more text", text(blocks))
    }

    @Test
    fun aLooseDelimiterRowIsRepairedOnImportOnly() {
        val loose = "| a | b | c |\n| --- |  |  |\n| 1 | 2 |"
        val repaired = uniffi.sealbook_core.repairPipeTables(loose)
        val table = Markdown.parse(repaired).single() as Markdown.Block.Table

        assertEquals("no cell is dropped", 3, table.header.size)
        assertEquals(1, table.rows.size)

        val valid = "| a | b |\n| --- | --- |\n| 1 | 2 |"
        assertEquals("a table the parser accepts is untouched", valid, uniffi.sealbook_core.repairPipeTables(valid))
    }

    @Test
    fun strippingLeavesPlainText() {
        val stripped = Markdown.stripMarkdown(
            "# Title\n\n> quoted\n\n- [ ] item\n\n1. first\n\n`code`\n\n**bold** [link](https://a.b)\n\n| a | b |\n| --- | --- |"
        )
        assertEquals("Title quoted item first code bold link a b", stripped)
    }

    @Test
    fun anEscapedMarkerIsLiteral() {
        val paragraph = Markdown.parse("\\*not emphasis\\*").single() as Markdown.Block.Paragraph
        assertEquals("*not emphasis*", Markdown.inlineText(paragraph.children))
    }
}
