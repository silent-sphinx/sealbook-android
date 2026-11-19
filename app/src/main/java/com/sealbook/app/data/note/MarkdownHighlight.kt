package com.sealbook.app.data.note

/**
 * Where the markdown source has structure worth styling, by offset.
 *
 * The editor shows the source as typed, so this works on the text itself rather
 * than on [Markdown.parse]'s tree, which carries no positions. It follows the
 * parser's block rules (fences, headings, quotes, lists, rules) closely enough
 * that a line styled as a heading here is one the preview renders as a heading.
 */
object MarkdownHighlight {

    enum class Kind {
        HEADING1, HEADING2, HEADING3,

        /** Levels four to six, which the web sets small and muted. */
        HEADING4,
        QUOTE, RULE,
        CODE_BLOCK, CODE_FENCE, INLINE_CODE,
        STRONG, EM, STRIKE, LINK, IMAGE,

        /** The bracket pair of a task, drawn as a checkbox over the source. */
        TASK_BOX, TASK_DONE,

        /** What follows a ticked box, which reads as done. */
        TASK_DONE_TEXT,

        /** A bullet's `-`, `*` or `+`, drawn as a disc. */
        BULLET,

        /** The `-` ahead of a task's box, which the box replaces. */
        TASK_LEAD,
        ORDERED,

        /** Syntax characters, drawn dim so the text around them leads. */
        MARKER,
    }

    data class Span(val start: Int, val end: Int, val kind: Kind)

    /**
     * Inline styling is skipped past these sizes. Finding a closing delimiter
     * scans forward, so a long line of stray asterisks would otherwise cost
     * quadratic time on every keystroke.
     */
    private const val MAX_INLINE_LINE = 2_000
    private const val MAX_INLINE_TEXT = 300_000

    private val HEADING = Regex("^(#{1,6})[ \t]+")
    private val QUOTE = Regex("^[ ]{0,3}>[ ]?")
    private val TASK = Regex("^[ \\t]*(?:[-*+]|\\d{1,9}[.)])[ \\t]+(\\[([ xX])\\])[ \\t]")
    private val LIST = Regex("^[ \t]*([-*+]|\\d{1,9}[.)])[ \t]+")

    fun spans(text: String): List<Span> {
        val out = ArrayList<Span>()
        val inline = text.length <= MAX_INLINE_TEXT
        var fence: Pair<Char, Int>? = null
        var offset = 0
        while (offset <= text.length) {
            val newline = text.indexOf('\n', offset)
            val end = if (newline == -1) text.length else newline
            val line = text.substring(offset, end)
            fence = scanLine(text, line, offset, fence, inline, out)
            if (newline == -1) break
            offset = newline + 1
        }
        return out
    }

    private fun fenceOf(line: String): Pair<Char, Int>? {
        val trimmed = line.trimStart()
        val char = trimmed.firstOrNull() ?: return null
        if (char != '`' && char != '~') return null
        val length = trimmed.takeWhile { it == char }.length
        return if (length >= 3) char to length else null
    }

    private fun isRule(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.length < 3) return false
        val marker = trimmed[0]
        if (marker != '-' && marker != '*' && marker != '_') return false
        var count = 0
        for (char in trimmed) {
            if (char == marker) count += 1 else if (char != ' ' && char != '\t') return false
        }
        return count >= 3
    }

    /** Styles one line and returns the fence still open after it. */
    private fun scanLine(
        text: String,
        line: String,
        at: Int,
        fence: Pair<Char, Int>?,
        inline: Boolean,
        out: MutableList<Span>,
    ): Pair<Char, Int>? {
        val end = at + line.length
        if (fence != null) {
            val closing = fenceOf(line)
            return if (closing != null && closing.first == fence.first && closing.second >= fence.second &&
                line.trim().all { it == fence.first }
            ) {
                out += Span(at, end, Kind.CODE_FENCE)
                null
            } else {
                out += Span(at, end, Kind.CODE_BLOCK)
                fence
            }
        }
        fenceOf(line)?.let {
            out += Span(at, end, Kind.CODE_FENCE)
            return it
        }
        if (isRule(line)) {
            out += Span(at, end, Kind.RULE)
            return null
        }
        HEADING.find(line)?.let { match ->
            val kind = when (match.groupValues[1].length) {
                1 -> Kind.HEADING1
                2 -> Kind.HEADING2
                3 -> Kind.HEADING3
                else -> Kind.HEADING4
            }
            out += Span(at, end, kind)
            out += Span(at, at + match.range.last + 1, Kind.MARKER)
            if (inline) scanInline(text, at + match.range.last + 1, end, line.length, out)
            return null
        }
        QUOTE.find(line)?.let { match ->
            out += Span(at, end, Kind.QUOTE)
            out += Span(at, at + match.range.last + 1, Kind.MARKER)
            if (inline) scanInline(text, at + match.range.last + 1, end, line.length, out)
            return null
        }
        var contentStart = at
        TASK.find(line)?.let { match ->
            val box = match.groups[1]!!.range
            val done = match.groupValues[2] != " "
            val lead = LIST.find(line)!!.groups[1]!!.range
            out += Span(at + lead.first, at + lead.last + 1, Kind.TASK_LEAD)
            out += Span(at + box.first, at + box.last + 1, if (done) Kind.TASK_DONE else Kind.TASK_BOX)
            contentStart = at + match.range.last + 1
            if (done && contentStart < end) out += Span(contentStart, end, Kind.TASK_DONE_TEXT)
        } ?: LIST.find(line)?.let { match ->
            val marker = match.groups[1]!!.range
            val ordered = line[marker.first].isDigit()
            out += Span(at + marker.first, at + marker.last + 1, if (ordered) Kind.ORDERED else Kind.BULLET)
            contentStart = at + match.range.last + 1
        }
        if (inline) scanInline(text, contentStart, end, line.length, out)
        return null
    }

    private fun scanInline(text: String, from: Int, to: Int, lineLength: Int, out: MutableList<Span>) {
        if (lineLength > MAX_INLINE_LINE) return
        var i = from
        while (i < to) {
            val c = text[i]
            when {
                c == '\\' -> i += 2
                c == '`' -> i = code(text, i, to, out)
                c == '!' && text.getOrNull(i + 1) == '[' -> i = link(text, i, to, image = true, out)
                c == '[' -> i = link(text, i, to, image = false, out)
                c == '*' || c == '~' || c == '_' -> i = emphasis(text, i, to, out)
                c == 'h' && isUrlStart(text, i, to) -> {
                    var stop = i
                    while (stop < to && !text[stop].isWhitespace() && text[stop] !in "<>\"'") stop += 1
                    while (stop > i && text[stop - 1] in ".,;:!?)]}") stop -= 1
                    out += Span(i, stop, Kind.LINK)
                    i = stop
                }
                else -> i += 1
            }
        }
    }

    private fun isUrlStart(text: String, i: Int, to: Int): Boolean {
        if (i > 0 && text[i - 1].isLetterOrDigit()) return false
        return text.startsWith("http://", i) && i + 7 < to || text.startsWith("https://", i) && i + 8 < to
    }

    private fun code(text: String, start: Int, to: Int, out: MutableList<Span>): Int {
        val run = runLength(text, start, '`', to)
        var i = start + run
        while (i < to) {
            if (text[i] != '`') {
                i += 1
                continue
            }
            val closing = runLength(text, i, '`', to)
            if (closing == run) {
                out += Span(start, i + run, Kind.INLINE_CODE)
                out += Span(start, start + run, Kind.MARKER)
                out += Span(i, i + run, Kind.MARKER)
                return i + run
            }
            i += closing
        }
        return start + run
    }

    private fun link(text: String, start: Int, to: Int, image: Boolean, out: MutableList<Span>): Int {
        val open = if (image) start + 1 else start
        val labelEnd = text.indexOf(']', open + 1).takeIf { it in 0 until to } ?: return start + 1
        if (text.getOrNull(labelEnd + 1) != '(') return start + 1
        val close = text.indexOf(')', labelEnd + 2).takeIf { it in 0 until to } ?: return start + 1
        out += Span(start, close + 1, if (image) Kind.IMAGE else Kind.LINK)
        out += Span(start, open + 1, Kind.MARKER)
        out += Span(labelEnd, close + 1, Kind.MARKER)
        return close + 1
    }

    private fun emphasis(text: String, start: Int, to: Int, out: MutableList<Span>): Int {
        val char = text[start]
        val run = runLength(text, start, char, to)
        val delim = when {
            char == '~' -> if (run >= 2) "~~" else return start + run
            char == '_' -> if (run == 1) "_" else return start + run
            run >= 2 -> "**"
            else -> "*"
        }
        val inner = start + delim.length
        if (inner >= to || text[inner].isWhitespace()) return start + run
        if (char == '_' && start > 0 && text[start - 1].isLetterOrDigit()) return start + run
        var i = inner
        while (i < to) {
            if (text[i] == '\\') {
                i += 2
                continue
            }
            if (text[i] == '`') {
                i += runLength(text, i, '`', to)
                continue
            }
            if (text.startsWith(delim, i) && i > inner && !text[i - 1].isWhitespace() &&
                (delim.length > 1 || text.getOrNull(i + 1) != char) &&
                !(char == '_' && text.getOrNull(i + 1)?.isLetterOrDigit() == true)
            ) {
                val kind = when (delim) {
                    "**" -> Kind.STRONG
                    "~~" -> Kind.STRIKE
                    else -> Kind.EM
                }
                out += Span(start, i + delim.length, kind)
                out += Span(start, inner, Kind.MARKER)
                out += Span(i, i + delim.length, Kind.MARKER)
                scanInline(text, inner, i, i - inner, out)
                return i + delim.length
            }
            i += 1
        }
        return start + run
    }

    private fun runLength(text: String, start: Int, char: Char, to: Int): Int {
        var n = 0
        while (start + n < to && text[start + n] == char) n += 1
        return n
    }
}
