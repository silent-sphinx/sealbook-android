package com.sealbook.app.ui.notes

import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.JetBrainsMono
import com.sealbook.app.ui.theme.NOTE_LINE
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.sealbook.app.data.note.MarkdownHighlight
import com.sealbook.app.data.note.MarkdownHighlight.Kind
import com.sealbook.app.data.note.NoteTyping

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

/** The highlighter's spans for the latest text, shared by all that needs them. */
internal class MarkdownSpanCache(
    private val read: (String) -> List<MarkdownHighlight.Span> = { MarkdownHighlight.spans(it) },
) {
    private var text: String? = null
    private var spans: List<MarkdownHighlight.Span> = emptyList()

    fun spans(source: String): List<MarkdownHighlight.Span> {
        if (source != text) {
            spans = read(source)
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
    private val place: NoteTyping.Place = NoteTyping.Place(),
    private val found: FoundHere = FoundHere(),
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
            sizeGaps(source, spans)
            for (span in spans) {
                val start = span.start.coerceIn(0, source.length)
                // The newline counts towards its line's height, so code takes its own.
                val newline = if (span.kind == Kind.CODE_BLOCK) 1 else 0
                val end = (span.end + newline).coerceIn(start, source.length)
                if (start == end) continue
                val shown = active != null && start >= active.first && start <= active.last
                spanStyle(span.kind, shown)?.let { addStyle(it, start, end) }
                if (span.kind == Kind.TASK_DONE) addStyle(SpanStyle(letterSpacing = TICK_EXCESS), start + 1, start + 2)
            }
            for (range in found.ranges) {
                val end = range.last + 1
                if (end > source.length) continue
                val alpha = if (range == found.current) 0.5f else 0.2f
                addStyle(SpanStyle(background = palette.accent.copy(alpha = alpha)), range.first, end)
            }
        }.toAnnotatedString()
    }

    /**
     * Cuts the blank line between two blocks down to the gap desktop draws there.
     * One above a second or third level heading stays whole, which is that gap.
     */
    private fun AnnotatedString.Builder.sizeGaps(source: String, spans: List<MarkdownHighlight.Span>) {
        val sections = spans.filter { it.kind == Kind.HEADING2 || it.kind == Kind.HEADING3 }.mapTo(HashSet()) { it.start }
        for (gap in NoteTyping.gaps(source, spans, place)) {
            val end = (gap.last + 1).coerceAtMost(source.length)
            if (end > gap.first && end !in sections) addStyle(SpanStyle(fontSize = PARAGRAPH_GAP / NOTE_LINE), gap.first, end)
        }
    }

    private fun spanStyle(kind: Kind, shown: Boolean): SpanStyle? = when (kind) {
        Kind.HEADING1 -> SpanStyle(fontSize = FontSize.Display, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.26).sp)
        Kind.HEADING2 -> SpanStyle(fontSize = FontSize.Large, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
        Kind.HEADING3 -> SpanStyle(fontSize = FontSize.Headline, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.17).sp)
        Kind.HEADING4 -> SpanStyle(fontSize = FontSize.Body, fontWeight = FontWeight.SemiBold, color = palette.muted)
        Kind.QUOTE -> SpanStyle(color = palette.text.copy(alpha = 0.8f))
        Kind.RULE -> SpanStyle(color = if (shown) palette.muted else Color.Transparent)
        Kind.CODE_BLOCK -> SpanStyle(fontFamily = JetBrainsMono, fontSize = FontSize.Small)
        Kind.CODE_FENCE -> SpanStyle(fontFamily = JetBrainsMono, fontSize = FontSize.Caption, color = palette.muted)
        Kind.INLINE_CODE -> SpanStyle(fontFamily = JetBrainsMono, fontSize = FontSize.Small, background = palette.surface)
        Kind.STRONG -> SpanStyle(fontWeight = FontWeight.Bold)
        Kind.EM -> SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
        Kind.STRIKE -> SpanStyle(textDecoration = TextDecoration.LineThrough)
        Kind.LINK -> SpanStyle(color = palette.accent, textDecoration = TextDecoration.Underline)
        Kind.IMAGE -> SpanStyle(color = palette.accent, background = palette.surface)
        Kind.TASK_BOX, Kind.TASK_DONE, Kind.TASK_LEAD, Kind.BULLET -> SpanStyle(color = Color.Transparent)
        Kind.TASK_DONE_TEXT -> SpanStyle(color = palette.muted, textDecoration = TextDecoration.LineThrough)
        Kind.ORDERED -> null
        Kind.MARKER -> if (shown) SpanStyle(color = palette.muted) else SpanStyle(fontSize = 0.sp, color = Color.Transparent)
    }

    companion object {
        /** What desktop leaves between two blocks. */
        val PARAGRAPH_GAP = 12.sp

        /** How much wider an "x" is than the space in an open box, taken off so that ticked tasks line up with the others. */
        private val TICK_EXCESS = (-0.265).em
    }
}
