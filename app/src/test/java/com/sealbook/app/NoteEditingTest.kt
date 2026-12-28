package com.sealbook.app

import com.sealbook.app.data.note.Markdown
import com.sealbook.app.data.note.MarkdownEditing
import com.sealbook.app.data.note.MarkdownEditing.Edit
import com.sealbook.app.data.note.MarkdownEditing.LinePrefix
import com.sealbook.app.data.note.MarkdownHighlight.Kind
import com.sealbook.app.data.note.NoteMarks
import org.junit.Assert.assertEquals
import org.junit.Test

class NoteEditingTest {

    @Test
    fun aCodeBlockComesOffWithTheCursorInsideIt() {
        val code = "a\n```kotlin\nx = 1\ny = 2\n```\nb"
        val plain = "a\nx = 1\ny = 2\nb"
        assertEquals(Edit(plain, 4, 4), MarkdownEditing.codeBlock(Edit(code, 14, 14)))
        assertEquals("from its fence", Edit(plain, 2, 2), MarkdownEditing.codeBlock(Edit(code, 4, 4)))
        assertEquals("left open", Edit("x", 1, 1), MarkdownEditing.codeBlock(Edit("```\nx", 5, 5)))
        assertEquals("empty", Edit("", 0, 0), MarkdownEditing.codeBlock(Edit("```\n```", 3, 3)))
        assertEquals("outside it", "```\na\n```" + code.drop(1), MarkdownEditing.codeBlock(Edit(code, 0, 0)).text)
    }

    @Test
    fun aLineHasOneStyleAtATime() {
        assertEquals("# item", MarkdownEditing.setHeading(Edit("- item", 3, 3), 1).text)
        assertEquals("## item", MarkdownEditing.setHeading(Edit("  1. [ ] item", 9, 9), 2).text)
        assertEquals("- Title", MarkdownEditing.linePrefix(Edit("## Title", 4, 4), LinePrefix.BULLET).text)
        assertEquals("the cursor keeps its place", Edit("```\nTitle\n```", 5, 5), MarkdownEditing.codeBlock(Edit("## Title", 4, 4)))
    }

    @Test
    fun anyStyleGoesBackToPlainText() {
        for (styled in listOf("### words", "  - [x] words", "12. words", "> words", "```\nwords\n```", "words")) {
            assertEquals(styled, "words", MarkdownEditing.plain(Edit(styled, styled.indexOf('w'), styled.indexOf('w'))).text)
        }
        assertEquals(Edit("one\nwords", 6, 6), MarkdownEditing.plain(Edit("one\n## words", 9, 9)))
    }

    @Test
    fun aLitListButtonAlwaysTakesItsMarkerOff() {
        val markers = mapOf(
            LinePrefix.BULLET to listOf("- ", "* ", "+ ", "-   "),
            LinePrefix.NUMBERED to listOf("1. ", "12) "),
            LinePrefix.TASK to listOf("- [ ] ", "- [x] ", "* [ ] ", "3. [X] "),
            LinePrefix.QUOTE to listOf("> ", ">", "> > "),
        )
        for ((prefix, spellings) in markers) for (marker in spellings) {
            val line = marker + "words"
            assertEquals(line, "words", MarkdownEditing.linePrefix(Edit(line, line.length, line.length), prefix).text)
            val nested = "  $line"
            assertEquals(nested, "  words", MarkdownEditing.linePrefix(Edit(nested, nested.length, nested.length), prefix).text)
        }
        assertEquals("- words", MarkdownEditing.linePrefix(Edit("1. [ ] words", 9, 9), LinePrefix.BULLET).text)
        assertEquals("  - [ ] words", MarkdownEditing.linePrefix(Edit("  words", 4, 4), LinePrefix.TASK).text)
    }

    @Test
    fun theToolbarLightsWhatTheCursorIsIn() {
        fun at(text: String, word: String = "here") =
            MarkdownEditing.formatsAt(text.indexOf(word).let { Edit(text, it + 1, it + 1) })
        val lines = mapOf(
            "# here" to Kind.HEADING1, "## here" to Kind.HEADING2, "### here" to Kind.HEADING3, "##### here" to Kind.HEADING4,
            "> here" to Kind.QUOTE, "```\nhere\n```" to Kind.CODE_BLOCK, "```here\n\n```" to Kind.CODE_BLOCK,
            "- here" to Kind.BULLET, "2) here" to Kind.ORDERED, "- [x] here" to Kind.TASK_LEAD, "1. [ ] here" to Kind.TASK_LEAD,
            "here" to null, "# not\nhere\n- nor" to null,
        )
        for ((text, kind) in lines) assertEquals(text, kind, at(text).line)
        assertEquals("only its own line counts", Kind.QUOTE, at("- a\n> here\n# b").line)
        assertEquals(listOf(true, true, true, false), listOf("- here", "1. here", "- [ ] here", "> here").map { at(it).inList })

        assertEquals(true, at("see [here](x)").link)
        assertEquals("an address has no words to change", false, at("https://here.example").link)
        assertEquals(emptySet<NoteMarks.Mark>(), at("**here**").marks)
        assertEquals(setOf(NoteMarks.Mark.BOLD), MarkdownEditing.formatsAt(Edit("**here**", 2, 6)).marks)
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
    fun blocksLandOnLinesOfTheirOwn() {
        val photo = MarkdownEditing.photo(Edit("before", 6, 6), "beach [1].jpg", "abc")
        assertEquals("before\n\n![beach  1 .jpg](attachment:abc)", photo.text)
        assertEquals(photo.text.length, photo.start)

        val table = MarkdownEditing.table(Edit("a\n\nb", 2, 2))
        assertEquals("a\n\n|  |  |\n| --- | --- |\n|  |  |\n\nb", table.text)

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
