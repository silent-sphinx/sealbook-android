package com.sealbook.app.ui.notes

import com.sealbook.app.ui.theme.FontSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.note.MarkdownHighlight
import com.sealbook.app.data.note.MarkdownHighlight.Kind

/** The colours the editor's styling and block decoration draw with, resolved from the theme. */
internal data class MarkdownPalette(
    val accent: Color,
    val accentDim: Color,
    val muted: Color,
    val text: Color,
    val surface: Color,
    val line: Color,
    val checked: Color,
    val onAccent: Color,
)

/** The highlighter's spans for the latest text, shared by the styling and the block decoration. */
internal class MarkdownSpanCache {
    private var text: String? = null
    private var spans: List<MarkdownHighlight.Span> = emptyList()

    fun spans(source: String): List<MarkdownHighlight.Span> {
        if (source != text) {
            spans = MarkdownHighlight.spans(source)
            text = source
        }
        return spans
    }
}

/**
 * Styles the markdown source as the web's editor sets the same blocks.
 *
 * Offsets map one to one, so the cursor, selection and IME composition never
 * have to be translated. Syntax characters are shrunk to nothing rather than
 * removed, except on the lines [active] covers, where they show dimmed so the
 * source can be edited.
 */
internal class MarkdownVisualTransformation(
    private val palette: MarkdownPalette,
    private val cache: MarkdownSpanCache,
    private val active: IntRange?,
) : VisualTransformation {

    private var lastText: String? = null
    private var lastResult: AnnotatedString? = null

    override fun filter(text: AnnotatedString): TransformedText {
        val source = text.text
        val styled = if (source == lastText) lastResult!! else style(source).also {
            lastText = source
            lastResult = it
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }

    private fun style(source: String): AnnotatedString {
        val spans = cache.spans(source)
        return AnnotatedString.Builder(source).apply {
            for (span in spans) {
                val start = span.start.coerceIn(0, source.length)
                val end = span.end.coerceIn(start, source.length)
                if (start == end) continue
                val shown = active != null && start >= active.first && start <= active.last
                spanStyle(span.kind, shown)?.let { addStyle(it, start, end) }
                paragraphStyle(span.kind)?.let {
                    // The paragraph takes the newline so the line height covers the whole line.
                    addStyle(it, start, (end + 1).coerceAtMost(source.length))
                }
            }
            shrinkBlankLines(source)
        }.toAnnotatedString()
    }

    /**
     * A blank line is the markdown paragraph break, which the web draws as a margin
     * rather than a whole line, so it is cut down to that margin here.
     */
    private fun AnnotatedString.Builder.shrinkBlankLines(source: String) {
        var lineStart = 0
        var previousIsHeading = false
        while (lineStart < source.length) {
            val newline = source.indexOf('\n', lineStart).let { if (it == -1) source.length else it }
            if (newline == lineStart) {
                val gap = if (previousIsHeading) HEADING_GAP else PARAGRAPH_GAP
                addStyle(ParagraphStyle(lineHeight = gap), lineStart, lineStart + 1)
            }
            previousIsHeading = source.startsWith("#", lineStart) && newline > lineStart
            lineStart = newline + 1
        }
    }

    private fun paragraphStyle(kind: Kind): ParagraphStyle? = when (kind) {
        Kind.HEADING1 -> ParagraphStyle(lineHeight = 36.sp)
        Kind.HEADING2 -> ParagraphStyle(lineHeight = 30.sp)
        Kind.HEADING3 -> ParagraphStyle(lineHeight = 26.sp)
        Kind.QUOTE -> ParagraphStyle(textIndent = TextIndent(QUOTE_INDENT, QUOTE_INDENT))
        else -> null
    }

    private fun spanStyle(kind: Kind, shown: Boolean): SpanStyle? = when (kind) {
        Kind.HEADING1 -> SpanStyle(fontSize = FontSize.Display, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.26).sp)
        Kind.HEADING2 -> SpanStyle(fontSize = FontSize.Large, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
        Kind.HEADING3 -> SpanStyle(fontSize = FontSize.Headline, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.17).sp)
        Kind.HEADING4 -> SpanStyle(fontSize = FontSize.Body, fontWeight = FontWeight.SemiBold, color = palette.muted)
        Kind.QUOTE -> SpanStyle(color = palette.text.copy(alpha = 0.8f))
        Kind.RULE -> SpanStyle(color = if (shown) palette.muted else Color.Transparent)
        Kind.CODE_BLOCK -> SpanStyle(fontFamily = FontFamily.Monospace, fontSize = FontSize.Small)
        Kind.CODE_FENCE -> SpanStyle(fontFamily = FontFamily.Monospace, fontSize = FontSize.Caption, color = palette.muted)
        Kind.INLINE_CODE -> SpanStyle(fontFamily = FontFamily.Monospace, fontSize = FontSize.Small, background = palette.surface)
        Kind.STRONG -> SpanStyle(fontWeight = FontWeight.Bold)
        Kind.EM -> SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
        Kind.STRIKE -> SpanStyle(textDecoration = TextDecoration.LineThrough)
        Kind.LINK -> SpanStyle(color = palette.accent, textDecoration = TextDecoration.Underline)
        Kind.IMAGE -> SpanStyle(color = palette.accent, background = palette.surface)
        Kind.TASK_BOX, Kind.TASK_DONE, Kind.TASK_LEAD, Kind.BULLET -> SpanStyle(color = Color.Transparent)
        Kind.TASK_DONE_TEXT -> SpanStyle(color = palette.muted, textDecoration = TextDecoration.LineThrough)
        Kind.ORDERED -> null
        Kind.MARKER -> if (shown) SpanStyle(color = palette.muted) else SpanStyle(fontSize = 1.sp, color = Color.Transparent)
    }

    private companion object {
        val QUOTE_INDENT = 14.sp
        val PARAGRAPH_GAP = 14.sp
        val HEADING_GAP = 8.sp
    }
}
