package com.sealbook.app

import com.sealbook.app.data.note.Markdown
import com.sealbook.app.data.note.MarkdownEditing.Edit
import com.sealbook.app.data.note.NoteMarks
import com.sealbook.app.data.note.NoteMarks.Mark
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class NoteMarksTest {

    /** [marked] with what is selected between braces. */
    private fun read(marked: String) = Edit(marked.replace(Regex("[{}]"), ""), marked.indexOf('{'), marked.indexOf('}') - 1)
    private fun show(edit: Edit) = StringBuilder(edit.text).insert(edit.end, "}").insert(edit.start, "{").toString()
    private fun toggled(marked: String, mark: Mark) = show(NoteMarks.toggle(read(marked), mark))

    @Test
    fun aMarkGoesOnAndComesOffAgain() {
        assertEquals("say **{hi}** now", toggled("say {hi} now", Mark.BOLD))
        assertEquals("say {hi} now", toggled("say **{hi}** now", Mark.BOLD))
        assertEquals("the markers may be selected too", "say {hi} now", toggled("say {**hi**} now", Mark.BOLD))
        assertEquals("nothing selected", Edit("a``", 2, 2), NoteMarks.toggle(Edit("a", 1, 1), Mark.CODE))
    }

    @Test
    fun italicAndBoldAreToldApart() {
        assertEquals("***{x}***", toggled("**{x}**", Mark.ITALIC))
        assertEquals("**{x}**", toggled("***{x}***", Mark.ITALIC))
        assertEquals("*{x}*", toggled("***{x}***", Mark.BOLD))
        assertEquals(setOf(Mark.BOLD, Mark.ITALIC), NoteMarks.on(read("***{x}***")))
        assertEquals(setOf(Mark.BOLD), NoteMarks.on(read("**{x}**")))
    }

    @Test
    fun aPartComesOutOfALongerRun() {
        assertEquals("**one** {two} **three**", toggled("**one {two} three**", Mark.BOLD))
        assertEquals("`a` {b}", toggled("`a {b}`", Mark.CODE))
        assertEquals("{one} *two*", toggled("_{one} two_", Mark.ITALIC))
    }

    @Test
    fun wordsPartlyMarkedAllGetTheMark() {
        assertEquals("**{one two three}**", toggled("{one **two** three}", Mark.BOLD))
        assertEquals("**one {two three}**", toggled("**one {two** three}", Mark.BOLD))
        assertEquals("**one{two}**", toggled("**one**{two}", Mark.BOLD))
        assertEquals("**a** ***{b}*** **c**", toggled("**a {b} c**", Mark.ITALIC))
        assertEquals(emptySet<Mark>(), NoteMarks.on(read("{one **two**}")))
        assertEquals(setOf(Mark.BOLD), NoteMarks.on(read("{**one** **two**}")))
    }

    @Test
    fun spacesStayOutsideAndGetNoMarkOfTheirOwn() {
        assertEquals("a ~~{word}~~ ", toggled("a{ word }", Mark.STRIKE))
        assertEquals("a{ }b", toggled("a{ }b", Mark.BOLD))
    }

    @Test
    fun eachLineIsMarkedOnItsOwnAfterItsMarker() {
        assertEquals("## **{One**\n\n- [ ] **two**\n> **three}**", toggled("{## One\n\n- [ ] two\n> three}", Mark.BOLD))
        assertEquals("{One\ntwo}", toggled("**{One**\n**two}**", Mark.BOLD))
        assertEquals("```\n{code}\n```", toggled("```\n{code}\n```", Mark.BOLD))
    }

    @Test
    fun linksAndAddressesStayWhole() {
        assertEquals("see [the **{docs**](x) **now}**", toggled("see [the {docs](x) now}", Mark.BOLD))
        assertEquals(setOf(Mark.BOLD), NoteMarks.on(read("[**{docs}**](x)")))
        assertEquals("**{https://a.b/c}**", toggled("https://a.{b}/c", Mark.BOLD))
        assertEquals("a **{\\*b}**", toggled("a \\{*b}", Mark.BOLD))
    }

    @Test
    fun aBacktickInCodeKeepsItsWiderFence() {
        assertEquals("**``{a`b}``**", toggled("``{a`b}``", Mark.BOLD))
        assertEquals("*`` {`a} ``*", toggled("`` {`a} ``", Mark.ITALIC))
    }

    /** Every letter of [body] with the marks a reader sees on it. */
    private fun seen(body: String): List<Pair<Char, Set<Mark>>> {
        val out = mutableListOf<Pair<Char, Set<Mark>>>()
        fun walk(nodes: List<Markdown.Inline>, marks: Set<Mark>) {
            for (node in nodes) when (node) {
                is Markdown.Inline.Text -> node.text.forEach { out += it to marks }
                is Markdown.Inline.Code -> node.text.forEach { out += it to marks + Mark.CODE }
                is Markdown.Inline.Strong -> walk(node.children, marks + Mark.BOLD)
                is Markdown.Inline.Em -> walk(node.children, marks + Mark.ITALIC)
                is Markdown.Inline.Strike -> walk(node.children, marks + Mark.STRIKE)
                is Markdown.Inline.Link -> walk(node.children, marks)
                else -> Unit
            }
        }
        (Markdown.parse(body).single() as Markdown.Block.Paragraph).children.let { walk(it, emptySet()) }
        return out.filterNot { it.first.isWhitespace() }
    }

    @Test
    fun onlyWhatIsSelectedChangesAndTheTextNeverDoes() {
        val random = Random(7)
        repeat(4_000) {
            // Every word is a different letter, so each one can be followed.
            var coded = false
            val body = ('a'..'h').joinToString("") { letter ->
                val marks = Mark.entries.filter { random.nextInt(4) == 0 }
                val open = marks.joinToString("") { it.marker }
                val link = random.nextInt(6) == 0
                // Two stretches of code side by side would read as one.
                val apart = random.nextInt(3) > 0 || coded && Mark.CODE in marks
                coded = Mark.CODE in marks
                val word = "$open$letter$letter${open.reversed()}"
                (if (apart) " " else "") + if (link) "[$word](u)" else word
            }.trim()
            val before = seen(body)
            val from = random.nextInt(body.length)
            val edit = Edit(body, from, random.nextInt(from, body.length) + 1)
            val mark = Mark.entries.random(random)

            val once = NoteMarks.toggle(edit, mark)
            val after = seen(once.text)
            val what = "$mark on ${show(edit)} gave ${show(once)}"
            assertEquals(what, before.map { it.first }, after.map { it.first })
            val changed = before.zip(after).count { (a, b) -> a.second != b.second }
            val picked = NoteMarks.on(once)
            if (once != edit) {
                val wasOn = mark in NoteMarks.on(edit)
                assertEquals(what, !wasOn, mark in picked)
                assertEquals(what, before.map { it.second - mark }, after.map { it.second - mark })
                assertEquals(what, true, changed > 0)
                assertEquals("and again: $what", once.text, NoteMarks.toggle(NoteMarks.toggle(once, mark), mark).text)
            }
        }
    }
}
