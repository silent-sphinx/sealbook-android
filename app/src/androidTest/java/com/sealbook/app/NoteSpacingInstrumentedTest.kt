package com.sealbook.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sealbook.app.ui.notes.MarkdownPalette
import com.sealbook.app.ui.notes.MarkdownSpanCache
import com.sealbook.app.ui.notes.MarkdownVisualTransformation
import com.sealbook.app.ui.theme.NoteTextStyle
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Holds the space between a note's blocks to desktop's (`gap` in its `note-body.slint`). */
@RunWith(AndroidJUnit4::class)
class NoteSpacingInstrumentedTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val palette = Color.Black.let { MarkdownPalette(it, it, it, it, it, it, it, it) }

    private fun layOut(source: String): TextLayoutResult {
        val styled = MarkdownVisualTransformation(palette, MarkdownSpanCache(), active = null)
            .filter(AnnotatedString(source)).text
        return TextMeasurer(createFontFamilyResolver(context), Density(DENSITY), LayoutDirection.Ltr)
            .measure(styled, NoteTextStyle, constraints = Constraints(maxWidth = (400 * DENSITY).toInt()))
    }

    /** The space between the line that has [above] and the one that has [below], in dp. */
    private fun gap(source: String, above: String, below: String): Float {
        val result = layOut(source)
        val from = result.getLineBottom(result.getLineForOffset(source.indexOf(above)))
        return (result.getLineTop(result.getLineForOffset(source.indexOf(below))) - from) / DENSITY
    }

    private fun height(source: String, line: Int): Float =
        layOut(source).let { it.getLineBottom(line) - it.getLineTop(line) } / DENSITY

    @Test
    fun blocksSitAsFarApartAsOnDesktop() {
        assertEquals(12f, gap("one\n\ntwo", "one", "two"), SLACK)
        assertEquals(12f, gap("# one\n\ntwo", "one", "two"), SLACK)
        assertEquals(12f, gap("## one\n\ntwo", "one", "two"), SLACK)
        assertEquals(12f, gap("- one\n\ntwo", "one", "two"), SLACK)
        assertEquals(12f, gap("> one\n\ntwo", "one", "two"), SLACK)
        assertEquals(12f, gap("one\n\n> two", "one", "two"), SLACK)
        assertEquals(12f, gap("one\n\n```\ntwo\n```", "one", "```"), SLACK)
        assertEquals(24f, gap("one\n\n## two", "one", "two"), SLACK)
        assertEquals(24f, gap("one\n\n### two", "one", "two"), SLACK)
    }

    @Test
    fun aLineEndAddsNoSpaceOfItsOwn() {
        assertEquals(0f, gap("one\ntwo", "one", "two"), SLACK)
        assertEquals(0f, gap("# one\ntwo", "one", "two"), SLACK)
        assertEquals(0f, gap("> one\ntwo", "one", "two"), SLACK)
        assertEquals(4, layOut("> one\n## two\n\nthree").lineCount)
    }

    @Test
    fun linesAreAsTallAsOnDesktop() {
        assertEquals(24f, height("one\ntwo", 0), SLACK)
        assertEquals(24f, height("one\ntwo", 1), SLACK)
        assertEquals(24f, height("one **bold** *italic* `code`", 0), SLACK)
        assertEquals(24f, height("", 0), SLACK)
        assertEquals(24f, height("one\n", 1), SLACK)
        assertEquals(32f, height("## one", 0), SLACK)
        assertEquals(27.2f, height("### one", 0), SLACK)
        assertEquals("a blank line of code is a line", height("```\na\n\n```", 1), height("```\na\n\n```", 2), SLACK)
    }

    @Test
    fun aTickedTaskLinesUpWithTheOthers() {
        val result = layOut("- [ ] open\n- [x] done")
        val text = result.layoutInput.text.text
        fun left(word: String) = result.getBoundingBox(text.indexOf(word)).left / DENSITY
        assertEquals(left("open"), left("done"), 0.5f)
    }

    private companion object {
        const val DENSITY = 2.625f

        /** Android rounds each font's ascent and descent to whole pixels. */
        const val SLACK = 1f
    }
}
