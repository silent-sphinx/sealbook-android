package com.sealbook.app

import com.sealbook.app.data.note.Markdown
import com.sealbook.app.data.note.MarkdownEditing
import com.sealbook.app.data.note.MarkdownEditing.Edit
import com.sealbook.app.data.note.MarkdownEditing.LinePrefix
import org.junit.Assert.assertEquals
import org.junit.Test

class NoteEditingTest {

    @Test
    fun wrappingTogglesAroundTheSelection() {
        val bold = MarkdownEditing.wrap(Edit("say hi now", 4, 6), "**")
        assertEquals(Edit("say **hi** now", 6, 8), bold)
        assertEquals(Edit("say hi now", 4, 6), MarkdownEditing.wrap(bold, "**"))
        assertEquals(Edit("a``", 2, 2), MarkdownEditing.wrap(Edit("a", 1, 1), "`"))
    }

    @Test
    fun linePrefixesApplyToEverySelectedLineAndToggleOff() {
        val text = "one\ntwo\nthree"
        val bullets = MarkdownEditing.linePrefix(Edit(text, 0, 7), LinePrefix.BULLET)
        assertEquals("- one\n- two\nthree", bullets.text)
        assertEquals("one\ntwo\nthree", MarkdownEditing.linePrefix(bullets, LinePrefix.BULLET).text)

        val numbered = MarkdownEditing.linePrefix(bullets, LinePrefix.NUMBERED)
        assertEquals("1. one\n2. two\nthree", numbered.text)
        assertEquals("- [ ] one", MarkdownEditing.linePrefix(Edit("- one", 2, 2), LinePrefix.TASK).text)
    }

    @Test
    fun headingCyclesThroughThreeLevels() {
        var edit = Edit("Title\nbody", 2, 2)
        val seen = mutableListOf<String>()
        repeat(4) {
            edit = MarkdownEditing.heading(edit)
            seen += edit.text.substringBefore('\n')
        }
        assertEquals(listOf("# Title", "## Title", "### Title", "Title"), seen)
    }

    @Test
    fun blocksLandOnLinesOfTheirOwn() {
        val photo = MarkdownEditing.photo(Edit("before", 6, 6), "beach [1].jpg", "abc")
        assertEquals("before\n\n![beach  1 .jpg](attachment:abc)", photo.text)
        assertEquals(photo.text.length, photo.start)

        val table = MarkdownEditing.table(Edit("a\n\nb", 2, 2))
        assertEquals("a\n\n| Column | Column |\n| --- | --- |\n|  |  |\n\nb", table.text)
        assertEquals("Column", table.text.substring(table.start, table.end))

        val code = MarkdownEditing.codeBlock(Edit("x = 1", 0, 5))
        assertEquals("```\nx = 1\n```", code.text)
        assertEquals("x = 1", MarkdownEditing.codeBlock(Edit(code.text, 0, code.text.length)).text)
    }

    @Test
    fun aHeadingLevelIsSetNotCycled() {
        assertEquals("## Title", MarkdownEditing.setHeading(Edit("Title", 0, 0), 2).text)
        assertEquals("### Title", MarkdownEditing.setHeading(Edit("# Title", 3, 3), 3).text)
    }

    @Test
    fun aDividerLeavesTheCursorOnTheNextLine() {
        val rule = MarkdownEditing.rule(Edit("above", 5, 5))
        assertEquals("above\n\n---\n", rule.text)
        assertEquals(rule.text.length, rule.start)
    }

    @Test
    fun theSlashMenuOpensOnlyForASlashThatStartsAnEmptyLine() {
        assertEquals("", MarkdownEditing.slashQuery("/", 1))
        assertEquals("head", MarkdownEditing.slashQuery("text\n/head", 10))
        assertEquals(null, MarkdownEditing.slashQuery("and/or", 6))
        assertEquals(null, MarkdownEditing.slashQuery("see /path", 9))
        assertEquals(null, MarkdownEditing.slashQuery("/head tail", 5))
    }

    @Test
    fun theSlashCommandIsRemovedBeforeTheBlockIsApplied() {
        val cleared = MarkdownEditing.removeSlashCommand(Edit("one\n/ta", 7, 7))
        assertEquals(Edit("one\n", 4, 4), cleared)
        assertEquals("one\n- [ ] ", MarkdownEditing.linePrefix(cleared, LinePrefix.TASK).text)
    }

    @Test
    fun aLinkNamesTheSelectionOrTakesATitle() {
        val linked = Edit("see [docs](https://a.b/)!", 24, 24)
        assertEquals(linked, MarkdownEditing.setLink(Edit("see docs!", 4, 8), "https://a.b/", "Title"))
        assertEquals("see [A plan](x)", MarkdownEditing.setLink(Edit("see ", 4, 4), "x", "[A] pl\\an").text)
        assertEquals("one\ntwo[T](x)", MarkdownEditing.setLink(Edit("one\ntwo", 0, 7), "x", "T").text)
    }

    @Test
    fun theLinkUnderTheCursorIsChangedOrTakenOff() {
        val inside = Edit("see [docs](https://a.b/)!", 7, 7)
        assertEquals("https://a.b/", MarkdownEditing.linkTarget(inside))
        assertEquals("see [docs](x)!", MarkdownEditing.setLink(inside, "x", "T").text)
        assertEquals("see docs!", MarkdownEditing.setLink(inside, null).text)
        assertEquals(null, MarkdownEditing.linkTarget(inside.copy(start = 24, end = 24)))
        assertEquals("see docs", MarkdownEditing.setLink(Edit("see docs", 4, 8), null).text)
        assertEquals("[https://a.b](x)", MarkdownEditing.setLink(Edit("https://a.b", 5, 5), "x", "T").text)
    }

    @Test
    fun aTaskTogglesOnItsOwnSourceLineOnly() {
        val body = "intro\n\n- [ ] first\n  - [x] nested\n1. [ ] numbered"
        val lines = mutableListOf<Int>()
        fun walk(blocks: List<Markdown.Block>) {
            for (block in blocks) if (block is Markdown.Block.Bullets) block.items.forEach { item ->
                if (item.task) item.line?.let(lines::add)
                walk(item.blocks)
            }
        }
        walk(Markdown.parse(body))
        assertEquals(listOf(2, 3, 4), lines)

        assertEquals("intro\n\n- [x] first\n  - [x] nested\n1. [ ] numbered", Markdown.toggleTask(body, 2))
        assertEquals("intro\n\n- [ ] first\n  - [ ] nested\n1. [ ] numbered", Markdown.toggleTask(body, 3))
        assertEquals("intro\n\n- [ ] first\n  - [x] nested\n1. [x] numbered", Markdown.toggleTask(body, 4))
        assertEquals(body, Markdown.toggleTask(body, 0))
    }

    @Test
    fun onlyAttachmentImagesAreRead() {
        val body = "![Beach](attachment:p1) and ![x](https://e.example/a.png)\n\n> ![q](attachment:p2)"
        val first = Markdown.parse(body).first() as Markdown.Block.Paragraph
        assertEquals(Markdown.Inline.Image("p1", "Beach"), first.children.first())
        assertEquals(setOf("p1", "p2"), Markdown.attachmentIds(body))
        assertEquals(emptySet<String>(), Markdown.attachmentIds("![a](attachment: )"))
    }
}
