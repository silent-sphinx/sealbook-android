package com.sealbook.app.data.note

import com.sealbook.app.data.note.MarkdownEditing.Edit
import com.sealbook.app.data.note.MarkdownHighlight.Kind
import com.sealbook.app.data.note.MarkdownHighlight.Span

/**
 * Bold, italic, strikethrough and code on the words selected, going on and coming
 * off as they do in desktop's editor: a part comes out of a longer run, and words
 * of which only some have a mark all get it. No mark runs over a line's end, so
 * each line gets its own.
 */
object NoteMarks {

    /** From the outermost in, which is how core writes several on the same words. */
    enum class Mark(internal val marker: String, internal val kind: Kind) {
        ITALIC("*", Kind.EM),
        BOLD("**", Kind.STRONG),
        STRIKE("~~", Kind.STRIKE),
        CODE("`", Kind.INLINE_CODE),
    }

    private val KINDS = Mark.entries.map { it.kind }.toSet()

    /** Lines whose text is shown as typed. */
    private val LITERAL = setOf(Kind.CODE_BLOCK, Kind.CODE_FENCE, Kind.RULE)

    /** The marks that all of the words selected have. [spans] are those of the whole text. */
    fun on(edit: Edit, spans: List<Span> = MarkdownHighlight.spans(edit.text)): Set<Mark> {
        val parts = parts(edit, spans)
        return if (parts.isEmpty()) emptySet() else Mark.entries.filterTo(mutableSetOf()) { mark -> parts.all { it.has(mark) } }
    }

    /**
     * Puts [mark] on the words selected, or takes it off when all of them have it.
     * With nothing selected, the cursor is left between an empty pair.
     */
    fun toggle(edit: Edit, mark: Mark): Edit {
        if (edit.start == edit.end) {
            val at = edit.start + mark.marker.length
            return Edit(edit.text.replaceRange(edit.start, edit.end, mark.marker + mark.marker), at, at)
        }
        val parts = parts(edit, MarkdownHighlight.spans(edit.text))
        if (parts.isEmpty()) return edit
        val on = !parts.all { it.has(mark) }
        val written = parts.map { it.write(mark, on) }
        val out = StringBuilder(edit.text)
        for ((part, new) in parts.zip(written).asReversed()) out.replace(part.from, part.to, new.text)
        val last = parts.last()
        val after = edit.text.length - last.to + written.last().run { text.length - end }
        return Edit(out.toString(), parts.first().from + written.first().start, out.length - after)
    }

    private fun parts(edit: Edit, spans: List<Span>): List<Part> {
        val out = mutableListOf<Part>()
        if (edit.start == edit.end) return out
        val literal = spans.filter { it.kind in LITERAL }.mapTo(HashSet()) { it.start }
        var at = edit.text.lastIndexOf('\n', edit.start - 1) + 1
        while (at < edit.end) {
            val end = edit.text.indexOf('\n', at).let { if (it == -1) edit.text.length else it }
            if (at !in literal) {
                Part.of(edit.text.substring(at, end), at, (edit.start - at).coerceAtLeast(0), minOf(edit.end, end) - at)?.let(out::add)
            }
            at = end + 1
        }
        return out
    }

    /** What is selected of one [line], from [first] to [last], and the marks it touches, which are written afresh. */
    private class Part(
        private val line: String,
        private val at: Int,
        private val picked: List<Int>,
        private val first: Int,
        private val last: Int,
        private val marks: List<Span>,
        /** The marks' own characters. */
        private val syntax: BooleanArray,
        /** Those of links and photos, which no mark goes around half of. */
        private val fixed: BooleanArray,
    ) {
        private val start: Int
        private val end: Int

        init {
            // Words that only touch are taken in too, as they join up if they end with the same marks.
            var reach = first to last + 1
            do {
                val before = reach
                val touched = marks.filter { it.start <= before.second && it.end >= before.first }
                reach = minOf(before.first, touched.minOfOrNull { it.start } ?: before.first) to
                    maxOf(before.second, touched.maxOfOrNull { it.end } ?: before.second)
            } while (reach != before)
            start = reach.first
            end = reach.second
        }

        val from = at + start
        val to = at + end

        private fun marksAt(i: Int): Set<Mark> =
            Mark.entries.filterTo(HashSet()) { mark -> marks.any { it.kind == mark.kind && i in it.start until it.end } }

        fun has(mark: Mark) = picked.all { mark in marksAt(it) }

        /** The new text between [from] and [to], with what is selected still selected. */
        fun write(mark: Mark, on: Boolean): Edit {
            val out = StringBuilder()
            var selected = 0
            var selectedEnd = 0
            fun keep(i: Int) {
                if (i == first) selected = out.length
                out.append(line[i])
                if (i == last) selectedEnd = out.length
            }
            fun wanted(i: Int) = marksAt(i).let { if (i !in first..last) it else if (on) it + mark else it - mark }

            var i = start
            while (i < end) {
                if (syntax[i]) {
                    i += 1
                    continue
                }
                if (fixed[i]) {
                    keep(i++)
                    continue
                }
                val wearing = wanted(i)
                val run = mutableListOf<Int>()
                while (i < end && !fixed[i] && (syntax[i] || wanted(i) == wearing)) {
                    if (!syntax[i]) run += i
                    i += 1
                }
                // A marker has to hug its text to count, so the spaces at its ends stay outside.
                val words = run.dropWhile { line[it].isWhitespace() }.dropLastWhile { line[it].isWhitespace() }
                val open = if (words.isEmpty()) "" else opening(wearing, words.map { line[it] }.joinToString(""))
                run.takeWhile { it != words.firstOrNull() }.forEach(::keep)
                out.append(open)
                words.forEach(::keep)
                out.append(open.reversed())
                if (words.isNotEmpty()) run.takeLastWhile { it != words.last() }.forEach(::keep)
            }
            return Edit(out.toString(), selected, selectedEnd)
        }

        private fun opening(marks: Set<Mark>, words: String): String {
            val outer = Mark.entries.filter { it in marks && it != Mark.CODE }.joinToString("") { it.marker }
            if (Mark.CODE !in marks) return outer
            val ticks = BACKTICKS.findAll(words).maxOfOrNull { it.value.length } ?: 0
            val pad = if (words.startsWith('`') || words.endsWith('`')) " " else ""
            return outer + "`".repeat(ticks + 1) + pad
        }

        companion object {
            private val BACKTICKS = Regex("`+")

            fun of(line: String, at: Int, from: Int, to: Int): Part? {
                val content = NoteTyping.markerLength(line)
                val spans = MarkdownHighlight.inline(line, content)
                val marks = spans.filter { it.kind in KINDS }
                val syntax = BooleanArray(line.length)
                val fixed = BooleanArray(line.length)
                for (span in spans) {
                    val own = span.kind == Kind.MARKER && marks.any { it.start == span.start || it.end == span.end }
                    if (own) syntax.fill(true, span.start, span.end)
                    if (span.kind == Kind.IMAGE || span.kind == Kind.MARKER && !own) fixed.fill(true, span.start, span.end)
                }
                // The spaces that keep a backtick apart from the fence are not part of the code.
                for (code in marks.filter { it.kind == Kind.INLINE_CODE }) {
                    val inside = (code.start until code.end).filterNot { syntax[it] }
                    (inside.takeWhile { line[it] == ' ' } + inside.takeLastWhile { line[it] == ' ' }).forEach { syntax[it] = true }
                }
                val picked = (maxOf(from, content) until to).filter { !syntax[it] && !fixed[it] && !line[it].isWhitespace() }
                if (picked.isEmpty()) return null

                // A marker inside an address, or between a backslash and what it escapes, would become part of them.
                var first = picked.first()
                var last = picked.last()
                for (address in spans.filter { it.kind == Kind.LINK && line[it.start] != '[' }) {
                    if (first in address.start until address.end) first = address.start
                    if (last in address.start until address.end) last = address.end - 1
                }
                if (escaped(line, first)) first -= 1
                if (line[last] == '\\' && !escaped(line, last) && last + 1 < line.length) last += 1
                return Part(line, at, picked, first, last, marks, syntax, fixed)
            }

            private fun escaped(line: String, i: Int) = line.substring(0, i).takeLastWhile { it == '\\' }.length % 2 == 1
        }
    }
}
