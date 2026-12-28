package com.sealbook.app.data.note

import com.sealbook.app.data.note.MarkdownEditing.Edit
import com.sealbook.app.data.note.MarkdownHighlight.Kind
import com.sealbook.app.data.note.MarkdownHighlight.Span

/**
 * Makes typing in the markdown source act as it does in desktop's blocks (its
 * `editor/ops/keys.rs`): the blank line between two paragraphs is the space
 * between them, not a line the cursor can be on.
 */
object NoteTyping {

    /** Whether a table or photo sits [above] or [below] the text, which takes a gap of its own. */
    data class Place(val above: Boolean = false, val below: Boolean = false)

    internal val LIST = Regex("^([ \t]*)(?:([-*+])|(\\d{1,9})([.)]))([ \t]+)(\\[[ xX]][ \t])?")
    private val HEADING = Regex("^#{1,6}[ \t]+")
    private val QUOTE = Regex("^ {0,3}(?:> ?)+")

    /** How much of [line] is a list, heading or quote marker, ahead of its text. */
    internal fun markerLength(line: String): Int =
        (LIST.find(line) ?: HEADING.find(line) ?: QUOTE.find(line))?.value?.length ?: 0

    private class Line(val text: String, val start: Int, val end: Int) {
        val words = text.substring(start, end)
        val list = LIST.find(words)
        val prefix = markerLength(words)
        val quoted = list == null && QUOTE.containsMatchIn(words)
        val heading = HEADING.containsMatchIn(words)
        val content = start + prefix
        val empty = words.substring(prefix).isBlank()
    }

    private fun lineAt(text: String, offset: Int): Line {
        val start = if (offset == 0) 0 else text.lastIndexOf('\n', offset - 1) + 1
        return Line(text, start, text.indexOf('\n', offset).let { if (it == -1) text.length else it })
    }

    private fun blank(text: String, start: Int, end: Int): Boolean =
        (start until end).all { text[it] == ' ' || text[it] == '\t' || text[it] == '>' }

    private fun Line.blank() = blank(text, start, end)

    /**
     * The lines that only separate, each from its start to its newline. In a run
     * of blank lines every other one does, and those between are empty paragraphs.
     */
    fun gaps(text: String, spans: List<Span>, place: Place): List<IntRange> {
        val code = spans.filter { it.kind == Kind.CODE_BLOCK }.mapTo(HashSet()) { it.start }
        val out = mutableListOf<IntRange>()
        var run = if (place.above) 0 else 1
        var landing = false
        var start = 0
        while (true) {
            val end = text.indexOf('\n', start).let { if (it == -1) text.length else it }
            val last = end == text.length
            if (start !in code && blank(text, start, end)) {
                if (run % 2 == 0 && !(last && !place.below)) out += start..end else landing = true
                run += 1
            } else {
                run = 0
                landing = true
            }
            if (last) break
            start = end + 1
        }
        if (!landing) out.removeAt(out.lastIndex)
        return out
    }

    /** What the field should hold after it went from [old] to [new]. */
    fun settle(old: Edit, new: Edit, place: Place): Edit {
        val result = if (new.text == old.text) {
            new
        } else {
            enter(old, new, place) ?: backspace(old, new, place) ?: delete(old, new, place) ?: new
        }
        return snap(result, forward = result.start >= old.start, place)
    }

    /** Moves the ends of the selection off any gap: on past it when [forward]. */
    fun snap(edit: Edit, forward: Boolean, place: Place): Edit {
        val (text, start, end) = edit
        if (!lineAt(text, start).blank() && !lineAt(text, end).blank()) return edit
        val gaps = gaps(text, MarkdownHighlight.spans(text), place)
        fun move(offset: Int, on: Boolean): Int {
            val gap = gaps.firstOrNull { offset in it } ?: return offset
            val after = gap.last + 1
            val before = gap.first - 1
            return if (after <= text.length && (on || before < 0)) after else before
        }
        if (start == end) return move(start, forward).let { Edit(text, it, it) }
        val from = move(start, true)
        return Edit(text, from, move(end, false).coerceAtLeast(from))
    }

    private fun caret(text: String, at: Int) = Edit(text, at, at)

    private fun List<Span>.kindAt(line: Line): Kind? =
        firstOrNull { it.start == line.start && it.kind in setOf(Kind.CODE_BLOCK, Kind.CODE_FENCE, Kind.RULE) }?.kind

    private fun enter(old: Edit, new: Edit, place: Place): Edit? {
        val at = new.start - 1
        if (new.start != new.end || at != old.start || new.text[at] != '\n') return null
        val text = new.text.removeRange(at, at + 1)
        if (text != old.text.removeRange(old.start, old.end)) return null

        val line = lineAt(text, at)
        val spans = MarkdownHighlight.spans(text)
        when (spans.kindAt(line)) {
            Kind.CODE_BLOCK -> return null
            Kind.CODE_FENCE -> {
                val fences = spans.filter { it.kind == Kind.CODE_FENCE }
                val opens = fences.indexOfFirst { it.start == line.start } % 2 == 0
                if (at < line.end) return null
                if (opens && fences.last().start == line.start) {
                    val fence = line.words.trim().let { words -> words.takeWhile { it == words[0] } }
                    return caret(text.substring(0, at) + "\n\n" + fence + text.substring(at), at + 1)
                }
                if (opens) return null
            }
            else -> Unit
        }
        if (line.prefix > 0 && line.empty) return lift(line, place)
        val cut = at.coerceAtLeast(line.content)
        val before = text.substring(0, cut)
        val after = text.substring(cut)
        line.list?.let { list ->
            val (indent, bullet, number, dot, space, task) = list.destructured
            val marker = indent + bullet.ifEmpty { "${number.toLong() + 1}$dot" } + space + if (task.isEmpty()) "" else "[ ] "
            val rest = if (number.isEmpty()) after else renumber(after, indent, number.toLong() + 2)
            return caret("$before\n$marker$rest", cut + 1 + marker.length)
        }
        if (line.quoted) {
            val mark = line.words.take(line.prefix).trimEnd()
            val tail = if (runsOn(after)) "\n$mark" else ""
            val lead = "\n$mark\n$mark "
            return caret(before + lead + after.substringBefore('\n') + tail + after.dropWhile { it != '\n' }, cut + lead.length)
        }
        // Enter at the start of a heading makes room above it.
        if (line.heading && at <= line.content) {
            return caret(text.substring(0, line.start) + "\n\n" + text.substring(line.start), line.content + 2)
        }
        return caret(before + "\n\n" + after + tail(after, place), cut + 2).let {
            if (runsOn(after) && cut == line.end) caret("$before\n\n\n$after", cut + 2) else it
        }
    }

    /** Whether the line after the one [after] begins in follows it with no blank line. */
    private fun runsOn(after: String): Boolean {
        val next = after.indexOf('\n') + 1
        return next > 0 && !lineAt(after, next).blank()
    }

    private fun tail(after: String, place: Place) = if (place.below && '\n' !in after) "\n" else ""

    /** The items that follow in the same list, counted on from [from]. */
    private fun renumber(after: String, indent: String, from: Long): String {
        val lines = after.split("\n").toMutableList()
        var number = from
        for (i in 1..lines.lastIndex) {
            val match = LIST.find(lines[i]) ?: break
            val (inset, _, digits, dot) = match.destructured
            if (inset.length > indent.length) continue
            if (inset != indent || digits.isEmpty()) break
            lines[i] = "$indent${number++}$dot" + lines[i].substring(indent.length + digits.length + 1)
        }
        return lines.joinToString("\n")
    }

    /** Takes the marker off [line], or one level off a nested item, with the cursor at its start. */
    private fun lift(line: Line, place: Place): Edit {
        val text = line.text
        val indent = line.list?.groupValues?.get(1).orEmpty()
        if (indent.isNotEmpty()) {
            val outer = text.substring(0, line.start).split("\n").asReversed()
                .firstNotNullOfOrNull { above -> LIST.find(above)?.groupValues?.get(1)?.takeIf { it.length < indent.length } }
            if (outer != null) {
                val out = text.replaceRange(line.start, line.start + indent.length, outer)
                return caret(out, line.content - indent.length + outer.length)
            }
        }
        var before = text.substring(0, line.start)
        if (before.isEmpty()) {
            if (place.above) before = "\n"
        } else {
            val above = lineAt(text, line.start - 1)
            if (above.blank()) before = text.substring(0, above.start) + "\n" else before += "\n"
        }
        val after = text.substring(line.end)
        val body = text.substring(line.content, line.end)
        val end = if (runsOn(after)) "\n" else tail(after, place)
        return caret(before + body + end + after, before.length)
    }

    private fun backspace(old: Edit, new: Edit, place: Place): Edit? {
        val at = old.start
        if (at != old.end || at == 0 || new.start != at - 1 || new.end != at - 1) return null
        val text = old.text
        if (new.text != text.removeRange(at - 1, at)) return null

        val line = lineAt(text, at)
        if (at != line.start && at != line.content) return null
        val spans = MarkdownHighlight.spans(text)
        val kind = spans.kindAt(line)
        if (kind == Kind.CODE_BLOCK || kind == Kind.CODE_FENCE) {
            return if (at == line.start && !line.empty) old else null
        }
        val above = if (line.start == 0) null else lineAt(text, line.start - 1)
        val gap = above?.takeIf { it.start in gaps(text, spans, place).map(IntRange::first) }
        if (line.prefix > 0 && kind != Kind.RULE && !(line.quoted && gap?.quoted == true)) return lift(line, place)
        if (above == null) return null
        if (gap == null) return if (spans.kindAt(above) == Kind.CODE_FENCE && !line.empty) old else null
        if (gap.start == 0) return old

        val upper = lineAt(text, gap.start - 1)
        return when (spans.kindAt(upper)) {
            Kind.RULE -> caret(text.removeRange(upper.start, line.start), upper.start)
            Kind.CODE_FENCE, Kind.CODE_BLOCK ->
                if (line.empty) caret(text.removeRange(upper.end, line.end), upper.end) else old
            else -> caret(text.removeRange(upper.end, if (kind == Kind.RULE) line.start else line.content), upper.end)
        }
    }

    private fun delete(old: Edit, new: Edit, place: Place): Edit? {
        val at = old.start
        val text = old.text
        if (at != old.end || new.start != at || new.end != at || text.getOrNull(at) != '\n') return null
        if (new.text != text.removeRange(at, at + 1)) return null

        val spans = MarkdownHighlight.spans(text)
        val gap = gaps(text, spans, place).firstOrNull { it.first == at + 1 } ?: return null
        if (gap.last == text.length) return old
        val next = lineAt(text, gap.last + 1)
        return when (spans.kindAt(next)) {
            Kind.RULE -> caret(text.removeRange(at, next.end), at)
            Kind.CODE_FENCE, Kind.CODE_BLOCK -> old
            else -> caret(text.removeRange(at, next.content), at)
        }
    }
}
